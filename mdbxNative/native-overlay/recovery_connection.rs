use super::*;

impl VaultConnection {
    pub fn kmp_inspect_open(path: &Path) -> StorageResult<(bool, bool)> {
        let conn = Connection::open_with_flags(path, OpenFlags::SQLITE_OPEN_READ_ONLY)?;
        let sealed: bool = conn.query_row(
            "SELECT header_integrity_profile = 'mdbx-vault-header-hmac-sha256-v1' FROM vault_meta",
            [], |row| row.get(0))?;
        Ok((sealed, crate::format_meta::is_glitter_db(&conn)?))
    }

    /// Open an existing, current vault without migrations, persistent pragmas, journal replay or mutation.
    pub fn open_recovery_reader(path: &Path) -> StorageResult<Self> {
        let invalid = || StorageError::Validation("A complete current vault is required for read-only recovery".into());
        if path.ancestors().any(|p| p.file_name().is_some_and(|n| n == ".monica-mdbx-recovery")) {
            return Err(invalid());
        }
        let mut manifest = path.as_os_str().to_owned();
        manifest.push(".recovery.json");
        match std::fs::symlink_metadata(&manifest) {
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => (),
            _ => return Err(invalid()),
        }
        crate::migration::preflight_existing_vault(path)?;
        let conn = Connection::open_with_flags(path, OpenFlags::SQLITE_OPEN_READ_ONLY)?;
        Self::apply_connection_pragmas(&conn)?;
        conn.execute_batch("PRAGMA query_only=ON;")?;
        let info = crate::migration::inspect_migration(&conn)?;
        if !info.initialized || info.unknown_critical_extensions || info.requires_upgrade
            || info.schema_version != Some(info.target_schema_version) {
            return Err(invalid());
        }
        Ok(Self {
            conn,
            #[cfg(feature = "filesystem-blob-store")]
            path: Some(path.to_path_buf()),
            keyring: None, active_key_epoch_id: None, epoch_keyrings: HashMap::new(), active_session: None,
            credential_use_epoch: uuid::Uuid::new_v4(), metadata_cache: Mutex::new(crate::metadata_cache::MetadataCache::default()),
            summary_pages: Mutex::new(summary_page_cache::SummaryPageCache::default()),
            authenticated_device: None, glitter_auth_deadline: None, glitter_runtime: false,
            extension_capabilities: BTreeSet::new(), extension_registry: ExtensionRegistry::default(),
        })
    }
}
