use std::path::{Path, PathBuf};

use mdbx_storage::backup::BackupService;

use crate::config::{Config, ConfigStore, ensure_parent, private_file, write_json};
use crate::error::{GatewayError, Result};
use crate::vault::{GatewayInventory, Vault};
pub(crate) const MAX_VAULT_BYTES: u64 = 64 * 1024 * 1024;

/// A completed snapshot has no required WAL/SHM sidecars. Validation happens on
/// a separate copy so opening/migrating/auditing it cannot change upload bytes.
struct Snapshot {
    directory: tempfile::TempDir,
    path: PathBuf,
}

impl Snapshot {
    fn new(store: &ConfigStore, source: &Path) -> Result<Self> {
        ensure_parent(&store.path)?;
        let parent = store.path.parent().ok_or(GatewayError::InvalidConfig)?;
        let directory = tempfile::Builder::new()
            .prefix(".monica-snapshot-")
            .tempdir_in(parent)
            .map_err(|_| GatewayError::StateUnavailable)?;
        private_file(directory.path())?;
        if std::fs::metadata(source)
            .map_err(|_| GatewayError::StateUnavailable)?
            .len()
            > MAX_VAULT_BYTES
        {
            return Err(GatewayError::ResponseTooLarge);
        }
        let path = directory.path().join("portable.mdbx");
        let info = BackupService::create_portable_copy_path(source, &path)
            .map_err(|_| GatewayError::InvalidVault)?;
        private_file(&path)?;
        if info.file_size_bytes > MAX_VAULT_BYTES {
            return Err(GatewayError::ResponseTooLarge);
        }
        crate::blobs::copy_all(source, &path)?;
        Ok(Self { directory, path })
    }

    fn validation_path(&self) -> Result<PathBuf> {
        let validation = self
            .directory
            .path()
            .join(format!("verify-{}.mdbx", uuid::Uuid::new_v4()));
        // Only an already verified portable snapshot is copied here, never a live main file.
        BackupService::create_portable_copy_path(&self.path, &validation)
            .map_err(|_| GatewayError::InvalidVault)?;
        private_file(&validation)?;
        crate::blobs::copy_all(&self.path, &validation)?;
        Ok(validation)
    }

    fn inspect(
        &self,
        password: &(impl crate::credentials::VaultPassword + ?Sized),
    ) -> Result<GatewayInventory> {
        let validation = self.validation_path()?;
        let vault = Vault::open(&validation, password)?;
        let inventory = vault.gateway_inventory()?;
        crate::blobs::verify(&vault)?;
        vault.lock()?;
        Ok(inventory)
    }

    fn install(&self, store: &ConfigStore) -> Result<PathBuf> {
        let destination = store
            .path
            .with_extension("vaults")
            .join(format!("{}.mdbx", uuid::Uuid::new_v4()));
        ensure_parent(&destination)?;
        BackupService::create_portable_copy_path(&self.path, &destination)
            .map_err(|_| GatewayError::StateUnavailable)?;
        private_file(&destination)?;
        crate::blobs::copy_all(&self.path, &destination)?;
        Ok(destination)
    }
}

pub(crate) fn remember_previous(store: &ConfigStore, previous: &Config) -> Result<()> {
    let history = store
        .path
        .with_extension("history")
        .join(format!("{}.json", uuid::Uuid::new_v4()));
    write_json(&history, previous, false)
}

fn replace_vault(
    store: &ConfigStore,
    path: PathBuf,
    inventory: GatewayInventory,
    remote: Option<serde_json::Value>,
    name: Option<String>,
) -> Result<usize> {
    let count = inventory.connections.len();
    store.update(|previous| {
        let mut config = Config::new(path);
        config.database_name = name;
        if let Some(previous) = previous {
            remember_previous(store, &previous)?;
            config.listen = previous.listen;
            config.webdav_device_id = previous.webdav_device_id;
        }
        // Switching vaults requires fresh explicit grants, even for the same vault ID.
        config.connections = inventory.connections;
        config.collection_id = inventory.collection_id;
        config.webdav = remote;
        Ok((config, count))
    })
}

/// Copies an existing vault into managed local storage; the original stays untouched.
pub fn open_local(
    store: &ConfigStore,
    source: &Path,
    password: &(impl crate::credentials::VaultPassword + ?Sized),
) -> Result<usize> {
    crate::glitter::require_terminal_file(source)?;
    let _guard = store.acquire_broker_lock()?;
    if store.path.exists() {
        let state = store.load()?;
        if !state.grants.is_empty() || !state.connections.is_empty() {
            return Err(GatewayError::PermissionDenied);
        }
    }
    let snapshot = Snapshot::new(store, source)?;
    let inventory = snapshot.inspect(password)?;
    let path = snapshot.install(store)?;
    replace_vault(
        store,
        path,
        inventory,
        None,
        source
            .file_stem()
            .and_then(|name| name.to_str())
            .map(str::to_owned),
    )
}
