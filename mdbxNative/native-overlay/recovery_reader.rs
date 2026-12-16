use super::*;

/// Same unlock methods and device assurance as a normal open. No installation identity is minted.
#[uniffi::export]
pub fn open_vault_recovery_reader(path: String, password: String, key_material: Option<Vec<u8>>, device_context: MdbxDeviceContext) -> Result<Arc<MdbxVault>, MdbxFfiError> {
    let password = Zeroizing::new(password);
    let key = key_material.map(Zeroizing::new);
    let mut conn = VaultConnection::open_recovery_reader(Path::new(&path))?;
    let device_id = "read-only-recovery".to_string();
    match key {
        Some(k) if password.is_empty() => UnlockService::unlock_with_security_key(&mut conn, k.as_slice())?,
        Some(k) => UnlockService::unlock_with_password_security_key_and_device_context(&mut conn, password.as_str(), k.as_slice(), &device_context.into_core(&device_id))?,
        None => UnlockService::unlock_with_password(&mut conn, password.as_str())?,
    };
    let vault_id = read_vault_id(&conn)?;
    Ok(Arc::new(MdbxVault {conn: VaultRuntime::from_connection(conn), device_id, vault_id}))
}

/// Inspect the database before any upgrade or writable connection is attempted.
#[uniffi::export]
pub fn kmp_allows_open(path: String, upgrading: bool, allow_glitter: bool) -> Result<bool, MdbxFfiError> {
    let (sealed, glitter) = VaultConnection::kmp_inspect_open(Path::new(&path))?;
    Ok((!upgrading || sealed) && (allow_glitter || !glitter))
}
