//! PC-only entry point retaining the pinned engine transaction and sync-delta rules.
use std::collections::BTreeMap;
use crate::connection::VaultConnection;
use crate::error::{StorageError, StorageResult};
use crate::repo::BranchRepo;

pub fn with_revision<T>(conn: &VaultConnection, vault_id: &str,
    expected: BTreeMap<String, String>, action: impl FnOnce() -> StorageResult<T>) -> StorageResult<T> {
    if expected.is_empty() || expected.len() > 256 {
        return Err(StorageError::Validation("invalid PC review revision".into()));
    }
    conn.with_immediate_transaction(|| {
        let actual: BTreeMap<_, _> = BranchRepo::list(conn)?.into_iter()
            .map(|branch| (branch.branch_id, branch.head_commit_id)).collect();
        if conn.vault_id()? != vault_id || expected != actual {
            return Err(StorageError::ConstraintViolation("review revision changed; reopen preview".into()));
        }
        action()
    })
}


/// A recovery database becomes visible only after its referenced ciphertext has
/// been copied and verified. The read transaction pins the inventory and backup.
/// Only a newly created companion directory is cleaned on ordinary errors.
pub fn recovery_copy(conn: &VaultConnection, destination: &std::path::Path)
    -> StorageResult<crate::backup::VaultBackupInfo> {
    crate::complete_backup::create_recovery_copy(conn, destination)
}
