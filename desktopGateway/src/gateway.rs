use std::collections::BTreeMap;
use std::fs::OpenOptions;
use std::io::Write;
use std::path::PathBuf;
use std::sync::Arc;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::time::{Duration, Instant};

use serde::Serialize;
use serde_json::{Value, json};
use tokio::sync::{Mutex, MutexGuard};

use crate::config::{
    ConfigStore, Connection, Grant, connection_fingerprint, private_file, read_json, write_json,
};
use crate::error::{GatewayError, Result};
use crate::model::{Arguments, CONNECTION_CATALOG_TOOL, Operation, ToolCall};
use crate::upstream;
use crate::vault::Vault;

mod proxy;

const MAX_STATE_BYTES: u64 = 8 * 1024 * 1024;
/// How long a call queues behind the one in flight before it gives up with
/// `broker_busy`. The broker still runs one call at a time, which keeps journal
/// and lock decisions ordered, but a client that sends two calls at once should
/// see the second one run rather than bounce.
pub(crate) const QUEUE_WAIT: Duration = Duration::from_secs(5);
/// Calls allowed to queue at once; the next one is turned away immediately.
pub(crate) const MAX_QUEUED: usize = 8;
struct RateWindow {
    started: Instant,
    requests: u32,
}

#[derive(Default)]
struct ExecutionState {
    rates: BTreeMap<String, RateWindow>,
    /// Calls already spent by each capped capability; the broker's 300 second
    /// session ends and restarts far sooner than a grant window, so this cannot
    /// live only in memory.
    usage: BTreeMap<String, u32>,
}

#[derive(Serialize)]
struct AuditEvent {
    timestamp: i64,
    grant: Option<String>,
    operation: Option<Operation>,
    repository: Option<String>,
    request_id: Option<String>,
    stage: &'static str,
    error: Option<GatewayError>,
}

pub struct Gateway {
    pub store: ConfigStore,
    vault: Vault,
    vault_path: PathBuf,
    listen: std::net::SocketAddrV4,
    http: reqwest::Client,
    state: Mutex<ExecutionState>,
    /// Callers currently queued for `state`, bounded by `MAX_QUEUED`.
    queued: AtomicUsize,
    pub(crate) stopped: tokio_util::sync::CancellationToken,
    proxy_slots: Arc<tokio::sync::Semaphore>,
    pub(crate) selected_grant: Option<String>,
    proxy_leases: BTreeMap<String, proxy::ProxyAuthorization>,
}

impl Gateway {
    pub fn new(store: ConfigStore, vault: Vault) -> Result<Self> {
        Self::with_client(store, vault, upstream::client()?)
    }

    pub(crate) fn with_client(
        store: ConfigStore,
        vault: Vault,
        http: reqwest::Client,
    ) -> Result<Self> {
        let config = store.load()?;
        let mut usage = load_call_usage(&store)?;
        usage.retain(|hash, _| {
            config
                .grants
                .iter()
                .any(|grant| grant.max_calls != 0 && &grant.capability_hash == hash)
        });
        Ok(Self {
            store,
            vault,
            vault_path: config.vault,
            listen: config.listen,
            http,
            stopped: tokio_util::sync::CancellationToken::new(),
            proxy_slots: Arc::new(tokio::sync::Semaphore::new(4)),
            selected_grant: None,
            proxy_leases: BTreeMap::new(),
            queued: AtomicUsize::new(0),
            state: Mutex::new(ExecutionState {
                usage,
                ..Default::default()
            }),
        })
    }

    pub fn access(&self, capability: &str) -> Result<(Grant, Connection)> {
        if self.stopped.is_cancelled() || self.store.lock_marker().exists() {
            return Err(GatewayError::UnlockRequired);
        }
        let config = self.store.load()?;
        if config.vault != self.vault_path || config.listen != self.listen {
            return Err(GatewayError::InvalidConfig);
        }
        let grant = config
            .authenticate(capability, chrono::Utc::now().timestamp())?
            .clone();
        let binding = config
            .connections
            .get(&grant.connection)
            .ok_or(GatewayError::Unauthorized)?
            .clone();
        if self.selected_grant.as_ref() != Some(&grant.capability_hash)
            || grant.approval != crate::model::ApprovalPolicy::Off
            || grant.connection_fingerprint != connection_fingerprint(&binding)
        {
            return Err(GatewayError::Unauthorized);
        }
        if binding.provider == crate::model::Provider::ApiKey {
            if !self.proxy_leases.contains_key(&grant.capability_hash) {
                return Err(GatewayError::PermissionDenied);
            }
        } else {
            crate::config::require_repository_grant(&grant, &binding)?;
        }
        Ok((grant, binding))
    }

    pub fn observe_lock(&self) -> Result<()> {
        if self.store.lock_marker().exists() {
            self.lock()?;
        }
        Ok(())
    }

    pub fn lock(&self) -> Result<()> {
        self.stopped.cancel();
        for authorization in self.proxy_leases.values() {
            authorization.lease.revoke();
        }
        self.vault.lock()
    }

    /// Takes the broker's single execution slot, queueing at most `wait` behind
    /// the call in flight. The queue is bounded in length as well as in time.
    async fn turn(&self, wait: Duration) -> Result<MutexGuard<'_, ExecutionState>> {
        struct Leave<'a>(&'a AtomicUsize);
        impl Drop for Leave<'_> {
            fn drop(&mut self) {
                self.0.fetch_sub(1, Ordering::AcqRel);
            }
        }
        if let Ok(state) = self.state.try_lock() {
            return Ok(state);
        }
        let ahead = self.queued.fetch_add(1, Ordering::AcqRel);
        let _leave = Leave(&self.queued);
        if ahead >= MAX_QUEUED {
            return Err(GatewayError::BrokerBusy);
        }
        tokio::time::timeout(wait, self.state.lock())
            .await
            .map_err(|_| GatewayError::BrokerBusy)
    }

    /// Tool discovery is authenticated, rate-limited and disclosure-checked too.
    pub(crate) async fn discovery_access(&self, capability: &str) -> Result<(Grant, Connection)> {
        let mut state = self.turn(QUEUE_WAIT).await?;
        let (grant, binding) = self.access(capability)?;
        crate::config::require_repository_grant(&grant, &binding)?;
        Self::charge_rate(&mut state, &grant)?;
        self.validate_public_access(capability, &grant, &binding)?;
        Ok((grant, binding))
    }

    fn validate_public_access(
        &self,
        capability: &str,
        grant: &Grant,
        binding: &Connection,
    ) -> Result<()> {
        self.observe_lock()?;
        if self.store.lock_marker().exists() {
            return Err(GatewayError::UnlockRequired);
        }
        let credential = self
            .vault
            .credential(binding, chrono::Utc::now().timestamp())?;
        upstream::reject_secret(&catalog(grant, binding), &credential)?;
        let (current, current_binding) = self.access(capability)?;
        if &current != grant || &current_binding != binding {
            return Err(GatewayError::PermissionDenied);
        }
        if self.store.lock_marker().exists() {
            return Err(GatewayError::UnlockRequired);
        }
        Ok(())
    }

    fn charge_rate(state: &mut ExecutionState, grant: &Grant) -> Result<()> {
        state
            .rates
            .retain(|_, window| window.started.elapsed() < Duration::from_secs(60));
        if !state.rates.contains_key(&grant.capability_hash) && state.rates.len() >= 1024 {
            return Err(GatewayError::RateLimited);
        }
        let window = state
            .rates
            .entry(grant.capability_hash.clone())
            .or_insert_with(|| RateWindow {
                started: Instant::now(),
                requests: 0,
            });
        if window.requests >= grant.requests_per_minute {
            return Err(GatewayError::RateLimited);
        }
        window.requests += 1;
        Ok(())
    }

    /// Spends one of the grant's allowed upstream calls. Reads and writes both
    /// count; discovery and the connection catalog do not, so a cap measures real
    /// service traffic. Uncapped grants are not recorded at all.
    fn charge_calls(&self, state: &mut ExecutionState, grant: &Grant) -> Result<()> {
        if grant.max_calls == 0 {
            return Ok(());
        }
        let key = grant.capability_hash.clone();
        let previous = state.usage.get(&key).copied();
        if previous.unwrap_or(0) >= grant.max_calls {
            return Err(GatewayError::ReauthorizationRequired);
        }
        // Charge before dispatch: a call the upstream rejects has still reached
        // the upstream, and a budget the caller could refund would not bound it.
        state.usage.insert(key, previous.unwrap_or(0) + 1);
        if self.save_usage(state).is_err() {
            match previous {
                Some(count) => state.usage.insert(grant.capability_hash.clone(), count),
                None => state.usage.remove(&grant.capability_hash),
            };
            return Err(GatewayError::StateUnavailable);
        }
        Ok(())
    }

    fn recheck_access(
        &self,
        capability: &str,
        binding: &Connection,
        operation: Operation,
        repository: &str,
        repository_only: bool,
    ) -> Result<()> {
        self.observe_lock()?;
        if self.store.lock_marker().exists() {
            return Err(GatewayError::UnlockRequired);
        }
        let (current, current_binding) = self.access(capability)?;
        if repository_only {
            crate::config::require_repository_grant(&current, &current_binding)?;
        }
        if &current_binding != binding
            || !current.operations.contains(&operation)
            || !current.repositories.contains(repository)
        {
            return Err(GatewayError::PermissionDenied);
        }
        Ok(())
    }

    pub async fn call(&self, capability: &str, call: ToolCall) -> Result<Value> {
        let mut state = self.turn(QUEUE_WAIT).await?;
        let (grant, binding) = self.access(capability)?;
        crate::config::require_repository_grant(&grant, &binding)?;
        Self::charge_rate(&mut state, &grant)?;
        if call.tool == CONNECTION_CATALOG_TOOL {
            if !call
                .arguments
                .as_object()
                .is_some_and(|args| args.is_empty())
            {
                return Err(GatewayError::InvalidRequest);
            }
            self.validate_public_access(capability, &grant, &binding)?;
            return Ok(catalog(&grant, &binding));
        }
        let op = Operation::from_tool(&call.tool, binding.provider)?;
        let args = Arguments::parse(op, resolve_scope(&grant, call.arguments)?, binding.provider)?;
        self.recheck_access(capability, &binding, op, args.repository(), true)?;
        let credential = self
            .vault
            .credential(&binding, chrono::Utc::now().timestamp())?;
        self.charge_calls(&mut state, &grant)?;
        let mut event = AuditEvent {
            timestamp: chrono::Utc::now().timestamp(),
            grant: Some(grant.name),
            operation: Some(op),
            repository: Some(args.repository().to_string()),
            request_id: None,
            stage: "authorized",
            error: None,
        };
        self.audit(&event)?;
        self.recheck_access(capability, &binding, op, args.repository(), true)?;
        let result = tokio::select! {
            _ = self.stopped.cancelled() => Err(GatewayError::UnlockRequired),
            response = upstream::execute(&self.http,&binding,&credential,&args,upstream::TIMEOUT) => response,
        };
        event.stage = "finished";
        event.error = result.as_ref().err().copied();
        self.audit(&event)?;
        self.recheck_access(capability, &binding, op, args.repository(), true)?;
        result
    }

    fn save_usage(&self, state: &ExecutionState) -> Result<()> {
        let bytes =
            serde_json::to_vec_pretty(&state.usage).map_err(|_| GatewayError::StateUnavailable)?;
        if bytes.len() as u64 > MAX_STATE_BYTES {
            return Err(GatewayError::StateUnavailable);
        }
        write_json(&self.store.usage_path(), &state.usage, true)
    }

    fn audit(&self, event: &AuditEvent) -> Result<()> {
        let path = self.store.audit_path();
        let mut file = OpenOptions::new()
            .create(true)
            .append(true)
            .open(&path)
            .map_err(|_| GatewayError::StateUnavailable)?;
        private_file(&path)?;
        let length = file
            .metadata()
            .map_err(|_| GatewayError::StateUnavailable)?
            .len();
        let mut bytes = serde_json::to_vec(event).map_err(|_| GatewayError::StateUnavailable)?;
        bytes.push(b'\n');
        if length.saturating_add(bytes.len() as u64) > MAX_STATE_BYTES {
            return Err(GatewayError::StateUnavailable);
        }
        file.write_all(&bytes)
            .map_err(|_| GatewayError::StateUnavailable)?;
        file.sync_data().map_err(|_| GatewayError::StateUnavailable)
    }
}

/// Calls already spent by each capped capability, for local status reporting.
pub fn load_call_usage(store: &ConfigStore) -> Result<BTreeMap<String, u32>> {
    let path = store.usage_path();
    if !path.exists() {
        return Ok(BTreeMap::new());
    }
    read_json(&path, MAX_STATE_BYTES)
}

fn resolve_scope(grant: &Grant, mut value: Value) -> Result<Value> {
    let arguments = value.as_object_mut().ok_or(GatewayError::InvalidRequest)?;
    if let Some(name) = arguments.remove("connection") {
        let name = name.as_str().ok_or(GatewayError::InvalidRequest)?;
        if name != grant.connection {
            return Err(GatewayError::PermissionDenied);
        }
    }
    if !arguments.contains_key("repository") {
        if grant.repositories.len() != 1 {
            return Err(GatewayError::RepositoryRequired);
        }
        arguments.insert("repository".to_owned(), json!(grant.repositories.first()));
    }
    Ok(value)
}

fn catalog(grant: &Grant, binding: &Connection) -> Value {
    let tools: Vec<_> = grant
        .operations
        .iter()
        .filter(|operation| !operation.is_proxy())
        .map(|operation| {
            json!({
                "name": operation.tool_name(binding.provider), "read_only": !operation.is_write(),
            })
        })
        .collect();
    json!({
        "connections": [{
            "name": grant.connection, "provider": binding.provider, "note": binding.note,
            "repositories": grant.repositories,
            "default_repository": if grant.repositories.len() == 1 { grant.repositories.first() } else { None },
            "tools": tools,
        }],
        "authorization": {
            "grant": grant.name,
            "expires_at_unix": grant.expires_at,
            "approval": grant.approval,
        },
        "usage": "Use the authorized repository. Ask the user to renew expired access in Monica desktop settings."
    })
}
