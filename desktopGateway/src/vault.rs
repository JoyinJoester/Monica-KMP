use std::collections::BTreeMap;
use std::path::Path;

use mdbx_core::model::{ObjectSummary, ObjectTypeId};
use mdbx_core::tiga::{DeviceAssurance, DeviceContext, TigaMode};
use mdbx_storage::connection::{PendingVaultCreation, VaultConnection};
use mdbx_storage::error::StorageError;
use mdbx_storage::init::{VaultInitParams, initialize_vault};
use mdbx_storage::object_disclosure::{ObjectDisclosureLimits, ObjectDisclosureService};
use mdbx_storage::repo::{
    CollectionSummaryRepo, CommitContext, ObjectSummaryRepo, OperationCoordinator, WriteCommand,
    WriteOperationRequest,
};
use mdbx_storage::runtime::VaultRuntime;
use mdbx_storage::unlock::UnlockService;
use serde::{Deserialize, Serialize};
use zeroize::{Zeroize, Zeroizing};

use crate::config::{Connection, private_file};
use crate::error::{GatewayError, Result};
use crate::model::{Provider, validate_api_base, validate_name, validate_note, validate_title};
use crate::upstream::reject_secret_value;

const GATEWAY_PAYLOAD_LIMIT_BYTES: u64 = 16 * 1024;
const CREDENTIAL_SCHEMA: &str = "monica.gateway.credential.v1";

#[derive(Serialize, Deserialize)]
struct StoredCredential {
    schema: String,
    /// ASCII connection handle, stored so a Chinese display title never breaks vault re-import.
    /// Empty in pre-title vaults, where the entry title still equals the handle.
    #[serde(default, skip_serializing_if = "String::is_empty")]
    name: String,
    provider: Provider,
    api_base: String,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    note: String,
    token: String,
}

impl Drop for StoredCredential {
    fn drop(&mut self) {
        self.token.zeroize();
    }
}

/// Intentionally has no Serialize or Debug implementation.
pub(crate) struct Credential {
    pub token: Zeroizing<String>,
}

#[derive(Clone)]
pub struct Vault {
    pub(crate) runtime: VaultRuntime,
}

/// A human import can recover gateway bindings without returning any payloads.
pub(crate) struct GatewayInventory {
    pub collection_id: Option<String>,
    pub connections: BTreeMap<String, Connection>,
    pub api_key_heads: BTreeMap<String, ObjectSummary>,
}

/// Why a payload is being decrypted. The two purposes never share a size limit or a type check,
/// so key material cannot be read through the gateway path and a gateway token cannot be read
/// through the wider key limit. Which `login_type` a key record may carry is a separate question
/// and is settled by the caller that reads the payload.
#[derive(Clone, Copy, Debug)]
pub(crate) enum RevealPurpose {
    GatewayToken,
}

pub(crate) struct Disclosed {
    pub(crate) payload: Zeroizing<Vec<u8>>,
    pub(crate) project_id: String,
}

/// What a person may see about one key entry. Carries public metadata only, never key text.
impl Vault {
    pub fn create(
        path: &Path,
        password: &(impl crate::credentials::VaultPassword + ?Sized),
        mode: TigaMode,
    ) -> Result<Self> {
        crate::glitter::require_terminal_mode(mode)?;
        if password.as_ref().is_empty() || path.exists() {
            return Err(GatewayError::InvalidRequest);
        }
        let mut pending =
            PendingVaultCreation::begin(path).map_err(|_| GatewayError::StateUnavailable)?;
        private_file(path)?;
        initialize_vault(
            pending.connection(),
            &VaultInitParams {
                default_tiga_mode: mode.to_string(),
                ..Default::default()
            },
        )
        .map_err(|_| GatewayError::StateUnavailable)?;
        if let Some(key) = password.security_key() {
            UnlockService::setup_password_security_key(
                pending.connection_mut(),
                password.as_ref(),
                key,
                mode,
            )
        } else {
            UnlockService::setup_password_with_mode(
                pending.connection_mut(),
                password.as_ref(),
                mode,
            )
        }
        .map_err(|_| GatewayError::UnlockRequired)?;
        let vault = Self {
            runtime: VaultRuntime::from_connection(pending.commit()),
        };

        Ok(vault)
    }

    pub fn open(
        path: &Path,
        password: &(impl crate::credentials::VaultPassword + ?Sized),
    ) -> Result<Self> {
        if password
            .expected_vault_path()
            .is_some_and(|expected| expected != path)
        {
            return Err(GatewayError::ObjectChanged);
        }
        if !path.is_file() || password.as_ref().is_empty() {
            return Err(GatewayError::UnlockRequired);
        }
        crate::glitter::require_terminal_file(path)?;
        let mut connection = VaultConnection::open(path).map_err(|error| match error {
            // The early Android MDBX-1 variant stores PBKDF2/AES metadata in
            // vault_meta instead of the native unlock table. Never synthesize
            // an empty table or treat that connection as unlocked.
            StorageError::Database(error)
                if error.to_string() == "no such table: unlock_methods" =>
            {
                GatewayError::VaultSchemaUnsupported
            }
            StorageError::Validation(_) => GatewayError::InvalidVault,
            _ => GatewayError::StateUnavailable,
        })?;
        // Recheck after open; a public header hint is never authentication.
        if UnlockService::is_glitter(&connection).map_err(|_| GatewayError::InvalidVault)? {
            return Err(GatewayError::GlitterUnavailable);
        }
        if let Some(key) = password.security_key() {
            UnlockService::unlock_with_password_security_key(
                &mut connection,
                password.as_ref(),
                key,
            )
        } else {
            UnlockService::unlock_with_password(&mut connection, password.as_ref())
        }
        .map_err(|_| GatewayError::UnlockRequired)?;
        if connection.keyring().is_none() || connection.active_session().is_none() {
            return Err(GatewayError::UnlockRequired);
        }
        let vault = Self {
            runtime: VaultRuntime::from_connection(connection),
        };
        if password
            .expected_vault_id()
            .is_some_and(|expected| vault.vault_id().as_deref() != Ok(expected))
        {
            vault.lock()?;
            return Err(GatewayError::ObjectChanged);
        }

        Ok(vault)
    }

    /// Local management only. The broker/MCP protocol has no route to this method.
    #[allow(clippy::too_many_arguments)]
    pub fn store_credential(
        &self,
        collection_id: Option<&str>,
        name: &str,
        title: &str,
        provider: Provider,
        api_base: &str,
        note: &str,
        token: Zeroizing<String>,
    ) -> Result<(String, Connection)> {
        validate_name(name)?;
        let title = if title.trim().is_empty() {
            name.to_owned()
        } else {
            validate_title(title)?;
            title.trim().to_owned()
        };
        let api_base = validate_api_base(api_base, provider)?.to_string();
        validate_token(&token)?;
        validate_note(note)?;
        reject_secret_value(&serde_json::json!([name, &title, &api_base, note]), &token)
            .map_err(|_| GatewayError::SensitiveMetadata)?;
        let collection = collection_id
            .map(str::to_owned)
            .unwrap_or_else(|| uuid::Uuid::new_v4().to_string());
        let credential_id = uuid::Uuid::new_v4().to_string();
        let stored = StoredCredential {
            schema: CREDENTIAL_SCHEMA.to_owned(),
            name: name.to_owned(),
            provider,
            api_base: api_base.clone(),
            note: note.to_owned(),
            token: token.to_string(),
        };
        let payload =
            serde_json::to_string(&stored).map_err(|_| GatewayError::CredentialUnavailable)?;
        let mut commands = Vec::new();
        if collection_id.is_none() {
            commands.push(WriteCommand::CreateProject {
                project_id: collection.clone(),
                title: "Monica Credential Gateway".to_owned(),
            });
        }
        commands.push(WriteCommand::CreateEntry {
            entry_id: credential_id.clone(),
            project_id: collection.clone(),
            entry_type: ObjectTypeId::ApiToken.to_string(),
            title,
            payload_json: payload,
        });
        let connection = self
            .runtime
            .read()
            .map_err(|_| GatewayError::StateUnavailable)?;
        if connection.keyring().is_none() || connection.active_session().is_none() {
            return Err(GatewayError::UnlockRequired);
        }
        OperationCoordinator::execute(
            &connection,
            &CommitContext::new("monica-pass-admin".to_owned()),
            WriteOperationRequest::new(
                uuid::Uuid::new_v4().to_string(),
                "gateway-add-credential",
                commands,
            ),
        )
        .map_err(|_| GatewayError::StateUnavailable)?;
        Ok((
            collection,
            Connection {
                api_key: None,
                provider,
                credential_id,
                api_base,
                note: note.to_owned(),
            },
        ))
    }

    /// Called only after the gateway grant and repository have been checked.
    pub(crate) fn credential(&self, binding: &Connection, now: i64) -> Result<Credential> {
        if binding.api_key.is_some() {
            return self.bound_api_key(binding, now);
        }
        let (mut stored, _) = self.reveal_stored(binding, now)?;
        Ok(Credential {
            token: Zeroizing::new(std::mem::take(&mut stored.token)),
        })
    }

    fn reveal_stored(&self, binding: &Connection, now: i64) -> Result<(StoredCredential, String)> {
        let (stored, disclosed) = self.credential_document(binding, now)?;
        Ok((stored, disclosed.project_id))
    }

    fn credential_document(
        &self,
        binding: &Connection,
        now: i64,
    ) -> Result<(StoredCredential, Disclosed)> {
        let disclosed = self.reveal(&binding.credential_id, RevealPurpose::GatewayToken, now)?;
        let stored: StoredCredential = serde_json::from_slice(&disclosed.payload)
            .map_err(|_| GatewayError::CredentialUnavailable)?;
        if stored.schema != CREDENTIAL_SCHEMA || stored.provider == Provider::ApiKey {
            return Err(GatewayError::ObjectReadOnly);
        }
        if stored.provider != binding.provider
            || stored.api_base != binding.api_base
            || stored.note != binding.note
        {
            return Err(GatewayError::CredentialUnavailable);
        }
        validate_token(&stored.token)?;
        validate_note(&stored.note)?;
        Ok((stored, disclosed))
    }

    /// The only path that turns stored ciphertext into plaintext. Every caller must state which
    /// kind of record it expects, and a record of another kind is refused before any bytes of it
    /// leave this function.
    pub(crate) fn reveal(
        &self,
        entry_id: &str,
        purpose: RevealPurpose,
        now: i64,
    ) -> Result<Disclosed> {
        let (device_id, limit, expected_type) = match purpose {
            RevealPurpose::GatewayToken => (
                "monica-pass-gateway",
                GATEWAY_PAYLOAD_LIMIT_BYTES,
                ObjectTypeId::ApiToken,
            ),
        };
        let mut connection = self
            .runtime
            .write()
            .map_err(|_| GatewayError::StateUnavailable)?;
        if connection.keyring().is_none() || connection.active_session().is_none() {
            return Err(GatewayError::UnlockRequired);
        }
        let snapshot = ObjectSummaryRepo::get(&connection, entry_id)
            .map_err(|_| GatewayError::StateUnavailable)?
            .ok_or(GatewayError::NotFound)?;
        if snapshot.payload_schema_version != 1 {
            return Err(GatewayError::ObjectReadOnly);
        }
        let device = DeviceContext {
            device_id: Some(device_id.to_owned()),
            assurance: DeviceAssurance::Standard,
            ..Default::default()
        };
        let limits =
            ObjectDisclosureLimits::new(limit).map_err(|_| GatewayError::StateUnavailable)?;
        let disclosed = ObjectDisclosureService::reveal_with_active_session_and_limits(
            &mut connection,
            entry_id,
            &device,
            now,
            limits,
        )
        .map_err(|error| match (&error, purpose) {
            (StorageError::NotFound(_), _) => GatewayError::NotFound,
            (StorageError::ResourceLimit { .. }, RevealPurpose::GatewayToken) => {
                GatewayError::CredentialUnavailable
            }
            _ => GatewayError::UnlockRequired,
        })?;
        if disclosed.object.entry_type != expected_type {
            return Err(match purpose {
                RevealPurpose::GatewayToken => GatewayError::CredentialUnavailable,
            });
        }
        if disclosed.object.payload_schema_version != 1
            || disclosed.object.head_commit_id != snapshot.head_commit_id
            || disclosed.object.project_id != snapshot.collection_id
        {
            return Err(GatewayError::ObjectChanged);
        }
        Ok(Disclosed {
            payload: Zeroizing::new(disclosed.object.payload_ct),
            project_id: disclosed.object.project_id,
        })
    }

    /// Edit only public context, retaining the encrypted token and credential identity.
    pub(crate) fn vault_id(&self) -> Result<String> {
        let connection = self
            .runtime
            .read()
            .map_err(|_| GatewayError::StateUnavailable)?;
        connection
            .vault_id()
            .map_err(|_| GatewayError::InvalidVault)
    }
    pub fn lock(&self) -> Result<()> {
        match self.runtime.write() {
            Ok(mut connection) => {
                connection.clear_session();
                Ok(())
            }
            // The native runtime clears all keyrings before reporting this state. Lock is
            // idempotent during broker drain, expiry, and the final shutdown cleanup.
            Err(mdbx_storage::runtime::RuntimeLockPoisoned::AuthenticationRequired) => Ok(()),
            Err(mdbx_storage::runtime::RuntimeLockPoisoned::Poisoned) => {
                Err(GatewayError::StateUnavailable)
            }
        }
    }

    pub(crate) fn gateway_inventory(&self) -> Result<GatewayInventory> {
        let mut connection = self
            .runtime
            .write()
            .map_err(|_| GatewayError::StateUnavailable)?;
        let counts = connection
            .diagnostics_summary()
            .map_err(|_| GatewayError::InvalidVault)?;
        if counts.project_count > 2048 {
            return Err(GatewayError::VaultConnectionsInvalid);
        }
        let mut result = GatewayInventory {
            api_key_heads: BTreeMap::new(),
            collection_id: None,
            connections: BTreeMap::new(),
        };
        let device = DeviceContext {
            device_id: Some("monica-pass-admin".to_owned()),
            assurance: DeviceAssurance::Standard,
            ..Default::default()
        };
        let limits =
            ObjectDisclosureLimits::new(16 * 1024).map_err(|_| GatewayError::StateUnavailable)?;
        let mut cursor = None;
        let mut inspected = 0;
        loop {
            let collections =
                CollectionSummaryRepo::list_active(&connection, 100, cursor.as_deref())
                    .map_err(|_| GatewayError::InvalidVault)?;
            for collection in collections.items {
                // Unrelated passwords and application records are never disclosed.
                // Native categories can be renamed or nested by either client.
                // Only explicitly typed API tokens with our schema are imported.
                let mut object_cursor = None;
                loop {
                    let objects = ObjectSummaryRepo::list(
                        &connection,
                        &collection.collection_id,
                        None,
                        100,
                        object_cursor.as_deref(),
                    )
                    .map_err(|_| GatewayError::InvalidVault)?;
                    for object in objects.items {
                        if object.payload_schema_version != 1 {
                            continue;
                        }
                        if matches!(
                            object.object_type_id,
                            ObjectTypeId::Login | ObjectTypeId::ApiToken
                        ) {
                            if result.api_key_heads.len() >= 16384 {
                                return Err(GatewayError::VaultConnectionsInvalid);
                            }
                            result
                                .api_key_heads
                                .insert(object.object_id.clone(), object.clone());
                        }
                        // Login payloads are never revealed by this scan; only an
                        // explicit bind to one API_KEY record may read that key.
                        if object.object_type_id != ObjectTypeId::ApiToken {
                            continue;
                        }
                        inspected += 1;
                        if inspected > 256 {
                            return Err(GatewayError::VaultConnectionsInvalid);
                        }
                        let disclosed =
                            match ObjectDisclosureService::reveal_with_active_session_and_limits(
                                &mut connection,
                                &object.object_id,
                                &device,
                                chrono::Utc::now().timestamp(),
                                limits,
                            ) {
                                Ok(disclosed) => disclosed,
                                Err(StorageError::ResourceLimit { .. }) => continue,
                                Err(_) => return Err(GatewayError::UnlockRequired),
                            };
                        if disclosed.object.entry_type != ObjectTypeId::ApiToken
                            || disclosed.object.payload_schema_version != 1
                        {
                            continue;
                        }
                        let payload = Zeroizing::new(disclosed.object.payload_ct);
                        let Ok(stored) = serde_json::from_slice::<StoredCredential>(&payload)
                        else {
                            continue;
                        };
                        if stored.schema != CREDENTIAL_SCHEMA || stored.provider == Provider::ApiKey
                        {
                            continue;
                        }
                        let name = if stored.name.is_empty() {
                            // Legacy vaults stored no handle; their title is still the handle.
                            String::from_utf8(object.title.unwrap_or_default())
                                .map_err(|_| GatewayError::VaultConnectionsInvalid)?
                        } else {
                            stored.name.clone()
                        };
                        validate_name(&name).map_err(|_| GatewayError::VaultConnectionsInvalid)?;
                        validate_api_base(&stored.api_base, stored.provider)?;
                        validate_token(&stored.token)?;
                        validate_note(&stored.note)?;
                        reject_secret_value(
                            &serde_json::json!([&name, &stored.note, &stored.api_base]),
                            &stored.token,
                        )
                        .map_err(|_| GatewayError::SensitiveMetadata)?;
                        let binding = Connection {
                            api_key: None,
                            provider: stored.provider,
                            api_base: stored.api_base.clone(),
                            credential_id: object.object_id,
                            note: stored.note.clone(),
                        };
                        if result.connections.insert(name, binding).is_some()
                            || result.connections.len() > 64
                        {
                            return Err(GatewayError::VaultConnectionsInvalid);
                        }
                        result
                            .collection_id
                            .get_or_insert(collection.collection_id.clone());
                    }
                    object_cursor = objects.next_cursor;
                    if object_cursor.is_none() {
                        break;
                    }
                }
            }
            cursor = collections.next_cursor;
            if cursor.is_none() {
                break;
            }
        }
        Ok(result)
    }
}

pub(crate) fn validate_token(token: &str) -> Result<()> {
    if !(16..=4096).contains(&token.len()) || !token.bytes().all(|byte| (33..=126).contains(&byte))
    {
        return Err(GatewayError::CredentialUnavailable);
    }
    Ok(())
}
