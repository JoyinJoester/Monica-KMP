//! Local management for desktop settings. None of these operations
//! is reachable from the broker or MCP transport.
use std::collections::BTreeSet;
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::time::Duration;

use mdbx_core::tiga::TigaMode;
use serde_json::{Value, json};
use zeroize::Zeroizing;

use crate::config::{
    ClientConfig, Config, ConfigStore, Connection, DEFAULT_GRANT_TTL_MINUTES, Grant,
    MAX_GRANT_CALLS, capability_hash, connection_fingerprint, new_capability, write_json,
};
use crate::error::{GatewayError, Result};
use crate::gateway::Gateway;
use crate::model::{
    ApprovalPolicy, Operation, Provider, validate_api_base, validate_name, validate_note,
    validate_repository, validate_title,
};
use crate::protocol::serve_broker;
use crate::upstream::reject_secret_value;
use crate::vault::Vault;

pub struct GrantOptions {
    pub name: String,
    pub connection: String,
    /// Exact repository paths, or * for an explicit service-wide API grant.
    pub repositories: Vec<String>,
    /// Read-only Issue tools by default. Explicit api-read/api-write grants enable service API access.
    pub operations: Vec<Operation>,
    pub ttl_minutes: u32,
    pub requests_per_minute: u32,
    /// Upstream calls this grant may make before a person refreshes it; 0 is uncapped.
    pub max_calls: u32,
    /// Ask a person before a call leaves the machine: off, write, or all.
    pub approval: ApprovalPolicy,
    /// A new capability file. Existing files are never overwritten.
    pub out: Option<PathBuf>,
}

#[derive(Clone)]
pub struct AddOptions {
    /// A short name the AI will use, such as work-github.
    pub name: String,
    /// Optional human-facing display title (Chinese allowed). The name stays the ASCII handle.
    pub title: String,
    pub provider: Provider,
    /// Optional HTTPS API root for a self-hosted service.
    pub api_base: Option<String>,
    /// Public purpose/context visible to AI. Never put a secret here.
    pub note: String,
    /// Exact repository scope; repeat for multiple repositories.
    pub repositories: Vec<String>,
    pub ttl_minutes: u32,
}

impl AddOptions {
    pub fn validate(&self) -> Result<()> {
        validate_name(&self.name)?;
        if !self.title.trim().is_empty() {
            validate_title(&self.title)?;
        }
        validate_note(&self.note)?;
        validate_api_base(
            self.api_base
                .as_deref()
                .unwrap_or(self.provider.default_api_base()),
            self.provider,
        )?;
        if self.repositories.is_empty()
            || self.repositories.len() > 128
            || !(0..=1440).contains(&self.ttl_minutes)
        {
            return Err(GatewayError::InvalidRequest);
        }
        for repository in &self.repositories {
            validate_repository(repository, self.provider)?;
        }
        Ok(())
    }

    fn grant_options(&self) -> GrantOptions {
        GrantOptions {
            name: self.name.clone(),
            connection: self.name.clone(),
            repositories: self.repositories.clone(),
            operations: vec![Operation::ListIssues, Operation::GetIssue],
            ttl_minutes: self.ttl_minutes,
            requests_per_minute: 60,
            max_calls: 0,
            approval: ApprovalPolicy::default(),
            out: None,
        }
    }
}

pub fn absolute(path: &Path) -> Result<PathBuf> {
    std::path::absolute(path).map_err(|_| GatewayError::InvalidConfig)
}

pub fn validate_new_password(password: &str, confirmation: &str) -> Result<()> {
    if password.trim().is_empty() || password != confirmation {
        return Err(GatewayError::PasswordRequirements);
    }
    Ok(())
}
fn check_public(value: &Value, secrets: &[&str]) -> Result<()> {
    for secret in secrets.iter().filter(|secret| !secret.is_empty()) {
        reject_secret_value(value, secret).map_err(|_| GatewayError::SensitiveMetadata)?;
    }
    Ok(())
}

/// Shared one-action human setup. All public input is validated before vault creation.
pub fn quick_add(
    store: &ConfigStore,
    options: &AddOptions,
    password: &(impl crate::credentials::VaultPassword + ?Sized),
    confirmation: Option<&str>,
    token: Zeroizing<String>,
) -> Result<PathBuf> {
    options.validate()?;
    crate::vault::validate_token(&token)?;
    let base = validate_api_base(
        options
            .api_base
            .as_deref()
            .unwrap_or(options.provider.default_api_base()),
        options.provider,
    )?
    .to_string();
    check_public(
        &json!([
            &options.name,
            &options.title,
            &options.note,
            &base,
            &options.repositories
        ]),
        &[password.as_ref(), &token],
    )?;
    let output = client_path(store, &options.name)?;
    let settings_path = output.with_extension("mcp.json");
    if output.exists() || settings_path.exists() {
        return Err(GatewayError::AlreadyExists);
    }
    let settings = mcp_settings(&options.name, &output)?;
    let _guard = store.acquire_broker_lock()?;
    let capability = new_capability();
    let mut client_written = false;
    let mut settings_written = false;
    let result = store.update(|previous| {
        let creating = previous.is_none();
        if creating {
            validate_new_password(
                password.as_ref(),
                confirmation.ok_or(GatewayError::PasswordRequirements)?,
            )?;
        }
        let mut config =
            previous.unwrap_or_else(|| Config::new(store.path.with_file_name("gateway.mdbx")));
        if config.connections.contains_key(&options.name)
            || config.grants.iter().any(|grant| grant.name == options.name)
            || config.connections.len() >= 64
            || config.grants.len() >= 128
            || (creating && config.vault.exists())
        {
            return Err(GatewayError::AlreadyExists);
        }
        let vault = if creating {
            Vault::create(&config.vault, password, TigaMode::Multi)?
        } else {
            Vault::open(&config.vault, password)?
        };
        let stored = vault.store_credential(
            config.collection_id.as_deref(),
            &options.name,
            &options.title,
            options.provider,
            &base,
            &options.note,
            token,
        );
        vault.lock()?;
        let (collection, connection) = stored?;
        config.collection_id = Some(collection);
        config.connections.insert(options.name.clone(), connection);
        let client = prepare_grant(&mut config, &options.grant_options(), &capability, &output)?;
        write_json(&output, &client, false)?;
        client_written = true;
        write_json(&settings_path, &settings, false)?;
        settings_written = true;
        Ok((config, ()))
    });
    if result.is_err() {
        // These files were created by this call and have no committed grant.
        if client_written {
            let _ = std::fs::remove_file(&output);
        }
        if settings_written {
            let _ = std::fs::remove_file(&settings_path);
        }
    }
    result?;
    Ok(output)
}

fn window_minutes(ttl_minutes: u32) -> u32 {
    if ttl_minutes == 0 {
        DEFAULT_GRANT_TTL_MINUTES
    } else {
        ttl_minutes
    }
}

/// Proves a person holding the master password authorized this scope, and that
/// no AI-visible field carries that password or the upstream token.
fn confirm_scope<R: serde::Serialize>(
    config: &Config,
    binding: &Connection,
    name: &str,
    connection: &str,
    repositories: &R,
    password: &(impl crate::credentials::VaultPassword + ?Sized),
) -> Result<()> {
    let vault = Vault::open(&config.vault, password)?;
    // A human must prove that this binding is an available credential.
    let credential = vault.credential(binding, chrono::Utc::now().timestamp())?;
    check_public(
        &json!([name, connection, repositories]),
        &[password.as_ref(), &credential.token],
    )?;
    drop(credential);
    vault.lock()
}

fn prepare_grant(
    config: &mut Config,
    options: &GrantOptions,
    capability: &str,
    output: &Path,
) -> Result<ClientConfig> {
    if config.grants.iter().any(|grant| grant.name == options.name) {
        return Err(GatewayError::AlreadyExists);
    }
    let binding = config
        .connections
        .get(&options.connection)
        .ok_or(GatewayError::NotFound)?;
    let now = chrono::Utc::now().timestamp();
    config.grants.push(Grant {
        name: options.name.clone(),
        capability_hash: capability_hash(capability),
        connection: options.connection.clone(),
        connection_fingerprint: connection_fingerprint(binding),
        repositories: options
            .repositories
            .iter()
            .cloned()
            .collect::<BTreeSet<_>>(),
        operations: options.operations.iter().copied().collect(),
        issued_at: now,
        expires_at: now + i64::from(window_minutes(options.ttl_minutes)) * 60,
        requests_per_minute: options.requests_per_minute,
        max_calls: options.max_calls,
        approval: options.approval,
        client_file: Some(output.to_owned()),
    });
    config.validate()?;
    let client = ClientConfig {
        version: 1,
        endpoint: format!("http://{}/", config.listen),
        capability: capability.to_owned(),
    };
    client.validate()?;
    Ok(client)
}

pub fn issue_grant(
    store: &ConfigStore,
    options: &GrantOptions,
    password: &(impl crate::credentials::VaultPassword + ?Sized),
) -> Result<PathBuf> {
    validate_name(&options.name)?;
    if !(0..=1440).contains(&options.ttl_minutes)
        || !(1..=600).contains(&options.requests_per_minute)
        || options.max_calls > MAX_GRANT_CALLS
        || options.operations.is_empty()
        || options.repositories.is_empty()
    {
        return Err(GatewayError::InvalidRequest);
    }
    let output = match &options.out {
        Some(path) => absolute(path)?,
        None => client_path(store, &options.name)?,
    };
    if output.exists() {
        return Err(GatewayError::AlreadyExists);
    }
    let _guard = store.acquire_broker_lock()?;
    let capability = new_capability();
    let mut client_written = false;
    let result = store.update(|config| {
        let mut config = config.ok_or(GatewayError::NotFound)?;
        if config.grants.iter().any(|grant| grant.name == options.name) {
            return Err(GatewayError::AlreadyExists);
        }
        let binding = config
            .connections
            .get(&options.connection)
            .ok_or(GatewayError::NotFound)?;
        crate::model::validate_grant_scope(
            &options.repositories,
            &options.operations,
            binding.provider,
        )?;
        confirm_scope(
            &config,
            binding,
            &options.name,
            &options.connection,
            &options.repositories,
            password,
        )?;
        let client = prepare_grant(&mut config, options, &capability, &output)?;
        write_json(&output, &client, false)?;
        client_written = true;
        Ok((config, ()))
    });
    if result.is_err() && client_written {
        let _ = std::fs::remove_file(&output);
    }
    result?;
    Ok(output)
}

pub fn client_path(store: &ConfigStore, name: &str) -> Result<PathBuf> {
    validate_name(name)?;
    Ok(store
        .path
        .parent()
        .ok_or(GatewayError::InvalidConfig)?
        .join("clients")
        .join(format!("{name}.client.json")))
}

/// The single server entry this grant needs. It names the broker binary and the
/// client file to read, never the capability itself, so copying it into another
/// program's configuration moves no secret.
pub fn mcp_entry(name: &str, client: &Path) -> Result<Value> {
    validate_name(name)?;
    let executable = std::env::current_exe().map_err(|_| GatewayError::StateUnavailable)?;
    Ok(json!({name: {
        "command": executable, "args": ["mcp", "--client", client, "--repository-only"]
    }}))
}

/// Only the executable and the pathname of an already bound capability leave this process.
/// This path is deliberately read-only, including for GUI callers that merely show a preview.
pub fn preview_repository_settings(store: &ConfigStore, name: &str) -> Result<Value> {
    let path = grant_client(store, name)?;
    let client: crate::config::ClientConfig = crate::config::read_json(&path, 16 * 1024)?;
    let config = store.load()?;
    let grant = config.authenticate(&client.capability, chrono::Utc::now().timestamp())?;
    let binding = config
        .connections
        .get(&grant.connection)
        .ok_or(GatewayError::Unauthorized)?;
    if grant.name != name
        || grant.connection_fingerprint != crate::config::connection_fingerprint(binding)
    {
        return Err(GatewayError::Unauthorized);
    }
    crate::config::require_repository_grant(grant, binding)?;
    if crate::config::grant_state(
        grant,
        &crate::gateway::load_call_usage(store)?,
        chrono::Utc::now().timestamp(),
    )
    .refresh_required()
    {
        return Err(GatewayError::ReauthorizationRequired);
    }
    let entry = mcp_entry(name, &absolute(&path)?)?;
    Ok(json!({"mcp":{"mcpServers":entry}}))
}

pub fn mcp_settings(name: &str, client: &Path) -> Result<Value> {
    Ok(json!({"mcpServers": mcp_entry(name, client)?}))
}

/// Resolve only an exact grant name; never silently select a different grant.
pub fn grant_client(store: &ConfigStore, name: &str) -> Result<PathBuf> {
    validate_name(name)?;
    let config = store.load()?;
    let grant = config
        .grants
        .iter()
        .find(|grant| grant.name == name)
        .ok_or(GatewayError::NotFound)?;
    let path = grant
        .client_file
        .clone()
        .map(Ok)
        .unwrap_or_else(|| client_path(store, name))?;
    let client: ClientConfig = crate::config::read_json(&path, 16 * 1024)?;
    client.validate()?;
    if capability_hash(&client.capability) != grant.capability_hash
        || client.endpoint != format!("http://{}/", config.listen)
    {
        return Err(GatewayError::InvalidConfig);
    }
    Ok(path)
}

pub async fn lock_broker(store: &ConfigStore) -> Result<()> {
    if !store
        .path
        .try_exists()
        .map_err(|_| GatewayError::StateUnavailable)?
    {
        return Ok(());
    }
    store.request_lock()?;
    let deadline = tokio::time::Instant::now() + Duration::from_secs(50);
    loop {
        match store.acquire_broker_lock() {
            Ok(_guard) => return Ok(()),
            Err(GatewayError::BrokerAlreadyRunning) if tokio::time::Instant::now() < deadline => {
                tokio::time::sleep(Duration::from_millis(100)).await;
            }
            Err(error) => return Err(error),
        }
    }
}

pub fn revoke(store: &ConfigStore, name: &str) -> Result<()> {
    revoke_in_vault(store, name, None)
}

pub(crate) fn revoke_in_vault(
    store: &ConfigStore,
    name: &str,
    expected_path: Option<&Path>,
) -> Result<()> {
    validate_name(name)?;
    store.update(|config| {
        let mut config = config.ok_or(GatewayError::NotFound)?;
        if expected_path.is_some_and(|expected| expected != config.vault) {
            return Err(GatewayError::ObjectChanged);
        }
        let count = config.grants.len();
        config.grants.retain(|grant| grant.name != name);
        if count == config.grants.len() {
            return Err(GatewayError::NotFound);
        }
        Ok((config, ()))
    })
}

pub fn status(store: &ConfigStore) -> Result<Value> {
    let config = store.load()?;
    let connections: Vec<_> = config
        .connections
        .iter()
        .map(|(name, connection)| {
            json!({
                "name": name, "provider": connection.provider, "api_base": connection.api_base, "note": connection.note,
            })
        })
        .collect();
    let usage = crate::gateway::load_call_usage(store)?;
    let now = chrono::Utc::now().timestamp();
    let grants: Vec<_> = config
        .grants
        .iter()
        .map(|grant| {
            let state = crate::config::grant_state(grant, &usage, now);
            json!({
                "name": grant.name, "connection": grant.connection, "repositories": grant.repositories,
                "operations": grant.operations, "expires_at_unix": grant.expires_at,
                "expired": state.expired, "max_calls": grant.max_calls, "calls_used": state.used,
                "approval": grant.approval.name(),
                "refresh_required": state.refresh_required(),
            })
        })
        .collect();
    Ok(
        json!({"lock_requested":store.lock_marker().exists(), "broker_running":store.broker_running()?,
        "connections":connections, "grants":grants}),
    )
}

/// Owns the broker lock until in-flight operations have drained. Dropping this
/// handle requests a lock.
pub struct BrokerSession {
    stop: Option<tokio::sync::oneshot::Sender<()>>,
    task: Option<tokio::task::JoinHandle<Result<()>>>,
}

impl BrokerSession {
    pub async fn start_selected(
        store: ConfigStore,
        password: Zeroizing<String>,
        grant: String,
        models: bool,
    ) -> Result<Self> {
        Self::start_using(
            store,
            password.into(),
            Duration::from_secs(600),
            move |store, vault| {
                let mut gateway = Gateway::new(store, vault)?;
                if models {
                    gateway.authorize_proxy_grants(
                        std::slice::from_ref(&grant),
                        600,
                        chrono::Utc::now().timestamp(),
                    )?;
                } else {
                    preview_repository_settings(&gateway.store, &grant)?;
                }
                let client_path = grant_client(&gateway.store, &grant)?;
                let client: ClientConfig = crate::config::read_json(&client_path, 16384)?;
                gateway.selected_grant = Some(capability_hash(&client.capability));
                Ok(gateway)
            },
        )
        .await
    }

    async fn start_using(
        store: ConfigStore,
        password: crate::credentials::VaultCredentials,
        lifetime: Duration,
        build: impl FnOnce(ConfigStore, Vault) -> Result<Gateway> + Send + 'static,
    ) -> Result<Self> {
        let guard = store.acquire_broker_lock()?;
        let config = store.load()?;
        match std::fs::remove_file(store.lock_marker()) {
            Ok(()) => {}
            Err(error) if error.kind() == std::io::ErrorKind::NotFound => {}
            Err(_) => return Err(GatewayError::StateUnavailable),
        }
        let listener = tokio::net::TcpListener::bind(config.listen)
            .await
            .map_err(|_| GatewayError::ListenUnavailable)?;
        let gateway = tokio::task::spawn_blocking(move || {
            let vault = Vault::open(&config.vault, &password)?;
            build(store, vault).map(Arc::new)
        })
        .await
        .map_err(|_| GatewayError::StateUnavailable)??;
        let (stop, receiver) = tokio::sync::oneshot::channel();
        let task = tokio::spawn(async move {
            let _guard = guard;
            serve_broker(gateway, listener, async move {
                tokio::select! {
                    _ = receiver => {}
                    _ = tokio::time::sleep(lifetime) => {}
                }
            })
            .await
        });
        Ok(Self {
            stop: Some(stop),
            task: Some(task),
        })
    }

    pub async fn wait(&mut self) -> Result<()> {
        let result = if let Some(task) = self.task.as_mut() {
            task.await.map_err(|_| GatewayError::StateUnavailable)?
        } else {
            Ok(())
        };
        self.task = None;
        result
    }
}

impl Drop for BrokerSession {
    fn drop(&mut self) {
        // Nobody is left to answer a prompt the session is taking with it.
        if let Some(stop) = self.stop.take() {
            let _ = stop.send(());
        }
    }
}
