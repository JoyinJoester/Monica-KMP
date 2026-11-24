//! PC snapshot actions: the reviewed frontier, native policy, object changes,
//! history and sync delta commit in the same engine transaction.
use std::collections::BTreeMap;
use mdbx_storage::error::StorageError;
use mdbx_storage::repo::{BranchRepo, CommitContext, SnapshotRepo};
use mdbx_storage::tiga_policy::TigaAuthorizationContext;
use super::*;

#[uniffi::export]
impl MdbxVault {
    pub fn execute_pc_guarded_snapshot(&self, expected_vault_id: String,
        expected_branches: Vec<MdbxBranchInfo>, action: String, value: String,
        device: MdbxDeviceContext) -> Result<String, MdbxFfiError> {
        if expected_vault_id != self.vault_id {
            return Err(StorageError::ConstraintViolation("snapshot vault changed".into()).into());
        }
        let mut expected = BTreeMap::new();
        for branch in expected_branches {
            validate_uuid(&branch.branch_id, "branch_id")?;
            validate_uuid(&branch.head_commit_id, "head_commit_id")?;
            if expected.insert(branch.branch_id, branch.head_commit_id).is_some() {
                return Err(StorageError::Validation("duplicate snapshot branch".into()).into());
            }
        }
        if action != "create" { validate_uuid(&value, "snapshot_id")?; }
        let conn = self.conn.lock().map_err(MdbxFfiError::from)?;
        let session = conn.active_session().cloned();
        let device = device.into_core(&self.device_id);
        let ctx = CommitContext::new(self.device_id.clone());
        let result = mdbx_storage::pc_revision::with_revision(&conn, &expected_vault_id, expected, || {
            let authorization = TigaAuthorizationContext { session: session.as_ref(), device: &device,
                now_unix_secs: unix_now() };
            match action.as_str() {
                "create" => { SnapshotRepo::create_manual_snapshot_authorized(&conn, &ctx, &value, authorization)?; }
                "restore" => { SnapshotRepo::restore_snapshot_with_result_authorized(&conn, &ctx, &value, authorization)?; }
                "delete" => { SnapshotRepo::delete_snapshot_authorized(&conn, &ctx, &value, authorization)?; }
                _ => return Err(StorageError::Validation("unsupported snapshot action".into())),
            }
            let main: Vec<_> = BranchRepo::list(&conn)?.into_iter().filter(|b| b.branch_name == "main").collect();
            if main.len() != 1 { return Err(StorageError::ConstraintViolation("ambiguous snapshot branch".into())); }
            Ok(main[0].head_commit_id.clone())
        })?;
        Ok(result)
    }
}
