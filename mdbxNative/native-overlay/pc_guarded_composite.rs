//! PC extension of the pinned Android engine. Same transaction owns the causal
//! frontier check, object edit, encrypted attachments, history and branch head.
use std::collections::BTreeMap;
use mdbx_storage::error::StorageError;
use mdbx_storage::repo::{BranchRepo, CommitContext, CommitOperation, OperationCoordinator, OperationExecution, WriteOperationRequest};
use sha2::{Digest, Sha256};
use super::*;
use super::attachment_facade::{attachment_batch_changes, attachment_batch_ids,
    execute_attachment_batch_commands, hash_attachment_batch_intent,
    validate_attachment_batch_operation_inputs};

#[uniffi::export]
impl MdbxVault {
    pub fn execute_pc_guarded_composite_write(
        &self, expected_vault_id: String, expected_branches: Vec<MdbxBranchInfo>,
        operation_id: String, commands: Vec<MdbxWriteCommand>,
        attachments: Vec<MdbxAttachmentBatchCommand>,
    ) -> Result<MdbxWriteOperationResult, MdbxFfiError> {
        if expected_vault_id != self.vault_id || expected_branches.is_empty()
            || expected_branches.len() > 256 || commands.is_empty() || attachments.is_empty() {
            return Err(StorageError::Validation("invalid editor revision or intent".into()).into());
        }
        let mut expected = BTreeMap::new();
        for branch in &expected_branches {
            validate_uuid(&branch.branch_id, "branch_id")?;
            validate_uuid(&branch.head_commit_id, "head_commit_id")?;
            if expected.insert(branch.branch_id.clone(), branch.head_commit_id.clone()).is_some() {
                return Err(StorageError::Validation("duplicate editor branch".into()).into());
            }
        }
        let main: Vec<_> = expected_branches.iter().filter(|b| b.branch_name == "main").collect();
        if main.len() != 1 { return Err(StorageError::Validation("editor branch is ambiguous".into()).into()); }
        let prepared = OperationCoordinator::prepare(WriteOperationRequest::new(operation_id.clone(),
            "pc-native-attachment-editor", commands.into_iter().map(Into::into).collect())
            .with_branch_id(main[0].branch_id.clone()))?;
        let limits = MdbxAttachmentBatchLimits { max_commands: 256, max_plaintext_bytes_per_command: 64 * 1024 * 1024,
            max_plaintext_bytes: 64 * 1024 * 1024, chunk_size: 256 * 1024 };
        let chunk_size = validate_attachment_batch_operation_inputs(&operation_id, &attachments, limits)?;
        let attachment_hash = hash_attachment_batch_intent(&operation_id, &attachments, limits);
        let mut hash = Sha256::new();
        hash.update(b"monica-pc-guarded-composite-v1");
        hash.update(expected_vault_id.as_bytes());
        for (id, head) in &expected { hash.update(id.as_bytes()); hash.update(head.as_bytes()); }
        hash.update(prepared.intent_hash()); hash.update(attachment_hash);
        let attachment_ids = attachment_batch_ids(&attachments);
        let mut changes = prepared.changed_objects().to_vec();
        changes.extend(attachment_batch_changes(&attachments));
        let operation = CommitOperation::new(prepared.operation_id(), prepared.operation_kind(), "",
            "multi", mdbx_storage::repo::write_operation_scope(&changes), changes).with_branch_id(main[0].branch_id.clone())
            .with_intent_hash(hash.finalize().to_vec());
        let conn = self.conn.lock().map_err(MdbxFfiError::from)?;
        let ctx = CommitContext::new(self.device_id.clone());
        let execution = ctx.run_operation(&conn, operation, |scoped| {
            let actual: BTreeMap<_, _> = BranchRepo::list(&conn)?.into_iter()
                .map(|b| (b.branch_id, b.head_commit_id)).collect();
            if actual != expected || conn.vault_id()? != expected_vault_id {
                return Err(StorageError::ConstraintViolation("editor revision changed; reload before saving".into()));
            }
            prepared.apply(&conn, scoped)?;
            execute_attachment_batch_commands(&conn, scoped, attachments, chunk_size, &attachment_ids)
        })?;
        let (commit_id, replay) = match execution {
            OperationExecution::Applied { commit_id, .. } => (commit_id, false),
            OperationExecution::AlreadyCommitted { commit_id } => (commit_id, true),
        };
        Ok(super::write_facade::write_operation_result(prepared.changed_objects(), commit_id, replay))
    }
}
