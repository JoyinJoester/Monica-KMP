//! Compatible KMP snapshot entry: one outer transaction, one scoped commit,
//! keyed intent and an exact durable receipt. Legacy snapshot APIs are intact.
use hmac::{Hmac, Mac};
use sha2::{Digest, Sha256};
use mdbx_storage::error::StorageError;
use mdbx_storage::repo::{CommitContext, CommitOperation, OperationExecution, SnapshotRepo};
use mdbx_storage::tiga_policy::TigaAuthorizationContext;
use super::guarded_write_facade::PreparedRevision;
use super::operation_outcome::{NativeWriteFailure, outcome};
use super::*;

#[uniffi::export]
impl MdbxVault {
    pub fn kmp_prepare_private_snapshot(&self, revision: MdbxVaultRevision, branch_id: String,
        operation_id: String, source_binding: String, action: String, value: String,
        device: MdbxDeviceContext) -> Result<String, MdbxFfiError> {
        snapshot_proof(self, &revision, &branch_id, &operation_id, &source_binding, &action, &value, &device)
    }

    pub fn execute_kmp_private_snapshot_reported(&self, revision: MdbxVaultRevision, branch_id: String,
        operation_id: String, operation_kind: String, source_binding: String,
        action: String, value: String, device: MdbxDeviceContext) -> MdbxNativeWriteOutcome {
        let recovery_id = operation_id.clone();
        let execute = || -> Result<MdbxNativeWriteResult, NativeWriteFailure> {
            let proof = snapshot_proof(self, &revision, &branch_id, &operation_id, &source_binding, &action, &value, &device)?;
            if operation_kind != format!("pc-journal-v2:{proof}") {
                return Err(StorageError::Validation("snapshot proof mismatch".into()).into());
            }
            let guard = PreparedRevision::new(self, revision, branch_id.clone())?.private(self)?;
            let operation = CommitOperation::new(operation_id, operation_kind, "", "multi", "snapshot", vec![])
                .with_branch_id(branch_id)
                .with_intent_hash(guard.guard_intent(proof.as_bytes()));
            let conn = self.conn.lock().map_err(|error| {
                let mut failure = NativeWriteFailure::from(MdbxFfiError::from(error));
                failure.not_applied = false; failure
            })?;
            let ctx = CommitContext::new(self.device_id.clone());
            let session = conn.active_session().cloned();
            let device = device.into_core(&self.device_id);
            // From transaction entry onward rollback/COMMIT failures are Unknown.
            // This connection API cannot prove that rollback itself succeeded.
            let execution = ctx.run_scoped_transaction_operation(&conn, operation, |scoped| {
                    guard.check(&conn)?;
                    let authorization = TigaAuthorizationContext { session: session.as_ref(), device: &device, now_unix_secs: unix_now() };
                    match action.as_str() {
                        "create" => { SnapshotRepo::create_manual_snapshot_authorized(&conn, scoped, &value, authorization)?; }
                        "restore" => { SnapshotRepo::restore_snapshot_with_result_authorized(&conn, scoped, &value, authorization)?; }
                        "delete" => { SnapshotRepo::delete_snapshot_authorized(&conn, scoped, &value, authorization)?; }
                        _ => unreachable!("validated snapshot action"),
                    }
                    Ok(())
            }).map_err(|error| { let mut failure = NativeWriteFailure::from(error); failure.not_applied = false; failure })?;
            let (commit, replay) = match execution {
                OperationExecution::Applied { commit_id, .. } => (commit_id, false),
                OperationExecution::AlreadyCommitted { commit_id } => (commit_id, true),
            };
            Ok(MdbxNativeWriteResult { operation: super::write_facade::write_operation_result(&[], commit, replay), attachment_ids: vec![] })
        };
        outcome(self, recovery_id, execute())
    }
}

fn snapshot_proof(vault: &MdbxVault, revision: &MdbxVaultRevision, branch: &str,
    operation: &str, source: &str, action: &str, value: &str, device: &MdbxDeviceContext) -> Result<String, MdbxFfiError> {
    validate_uuid(operation, "operation_id")?;
    let guard = PreparedRevision::new(vault, revision.clone(), branch.into())?;
    if source.is_empty() || source.len() > 4096 { return Err(StorageError::Validation("invalid source binding".into()).into()); }
    match action {
        "create" if !value.trim().is_empty() && value.len() <= 256 => (),
        "restore" | "delete" => validate_uuid(value, "snapshot_id")?,
        _ => return Err(StorageError::Validation("invalid snapshot action".into()).into()),
    }
    let mut hash = Sha256::new();
    for bytes in [b"mdbx-kmp-private-snapshot-v1".as_slice(), operation.as_bytes(), source.as_bytes(),
        action.as_bytes(), value.as_bytes(), vault.device_id.as_bytes()] {
        hash.update((bytes.len() as u64).to_le_bytes()); hash.update(bytes);
    }
    hash.update([match device.assurance { MdbxDeviceAssurance::Unknown => 0, MdbxDeviceAssurance::Standard => 1, MdbxDeviceAssurance::TrustedHardware => 2 },
        device.secure_clipboard_available as u8, device.screen_capture_protection_available as u8, device.secure_temp_files_available as u8]);
    let guarded = guard.guard_intent(&hash.finalize());
    let conn = vault.conn.lock().map_err(MdbxFfiError::from)?;
    let keyring = conn.keyring().ok_or_else(|| StorageError::Validation("snapshot requires unlocked encrypted vault".into()))?;
    let mut mac = Hmac::<Sha256>::new_from_slice(&keyring.metadata_subkey).expect("HMAC key length");
    mac.update(b"mdbx-kmp-private-snapshot-proof-v1"); mac.update(&guarded);
    Ok(mac.finalize().into_bytes().iter().map(|b| format!("{b:02x}")).collect())
}
