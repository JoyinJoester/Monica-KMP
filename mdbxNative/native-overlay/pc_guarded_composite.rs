//! PC extension of the pinned Android engine. Same transaction owns the causal
//! frontier check, object edit, encrypted attachments, history and branch head.
use std::collections::BTreeMap;
use std::io::Cursor;
use mdbx_storage::repo::{AttachmentRepo, AttachmentWriteOptions};
use super::attachment_facade::vault_blob_store;
use mdbx_storage::error::StorageError;
use mdbx_storage::repo::{BranchRepo, CommitContext, CommitOperation, OperationCoordinator, OperationExecution, WriteOperationRequest};
use sha2::{Digest, Sha256};
use super::*;
use super::attachment_facade::{attachment_batch_changes, attachment_batch_ids,
    execute_attachment_batch_commands, hash_attachment_batch_intent,
    validate_attachment_batch_operation_inputs};

#[uniffi::export]
impl MdbxVault {
    pub fn create_pc_recovery_checkpoint(&self, destination: String, family: String) -> Result<MdbxBackupInfo, MdbxFfiError> {
        let conn = self.conn.lock().map_err(MdbxFfiError::from)?;
        Ok(mdbx_storage::recovery_checkpoint::create(&conn, std::path::Path::new(&destination), &family)?.into())
    }

    pub fn acknowledge_pc_recovery_checkpoint(&self, destination: String, family: String, pending: Vec<String>) -> Result<(), MdbxFfiError> {
        let conn = self.conn.lock().map_err(MdbxFfiError::from)?;
        Ok(mdbx_storage::recovery_checkpoint::acknowledge(&conn, std::path::Path::new(&destination), &family, &pending)?)
    }

    /// Database and verified encrypted companion blobs from the same read view.
    pub fn create_pc_recovery_backup(&self, destination: String) -> Result<MdbxBackupInfo, MdbxFfiError> {
        let conn = self.conn.lock().map_err(MdbxFfiError::from)?;
        Ok(mdbx_storage::pc_revision::recovery_copy(&conn, std::path::Path::new(&destination))?.into())
    }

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
        let chunk_size = validate_attachment_batch_operation_inputs(&operation_id, &attachments, limits).map_err(|failure| failure.error)?;
        let attachment_hash = hash_attachment_batch_intent(&operation_id, &attachments, limits);
        let mut hash = Sha256::new();
        hash.update(b"monica-pc-guarded-composite-v1");
        hash.update(expected_vault_id.as_bytes());
        for (id, head) in &expected { hash.update(id.as_bytes()); hash.update(head.as_bytes()); }
        hash.update(prepared.intent_hash()); hash.update(attachment_hash);
        // Keep small saves embedded. Large saves use the engine's existing encrypted
        // Blob references; delta limits, chunk size and peer format remain unchanged.
        let external = attachments.iter().map(|command| match command {
            MdbxAttachmentBatchCommand::Create { content, .. } |
            MdbxAttachmentBatchCommand::Replace { content, .. } => content.len(),
            _ => 0,
        }).sum::<usize>() > 1024 * 1024;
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
            if external {
                execute_external_commands(&conn, scoped, attachments, chunk_size)?;
                Ok(())
            } else {
                execute_attachment_batch_commands(&conn, scoped, attachments, chunk_size, &attachment_ids)?;
                Ok(())
            }
        })?;
        let (commit_id, replay) = match execution {
            OperationExecution::Applied { commit_id, .. } => (commit_id, false),
            OperationExecution::AlreadyCommitted { commit_id } => (commit_id, true),
        };
        Ok(super::write_facade::write_operation_result(prepared.changed_objects(), commit_id, replay))
    }
}

// The existing coordinator owns one revision check, commit and rollback for both
// object edits and attachment references. A failed save may retain unreferenced
// encrypted blobs; deleting them here could race another reader or writer.
fn execute_external_commands(conn: &mdbx_storage::connection::VaultConnection,
    ctx: &CommitContext, commands: Vec<MdbxAttachmentBatchCommand>, chunk_size: usize,
) -> mdbx_storage::error::StorageResult<()> {
    let store = vault_blob_store(conn)?;
    for command in commands {
        match command {
            MdbxAttachmentBatchCommand::Create { attachment_id, project_id, entry_id,
                file_name, media_type, content } => {
                let size = content.len() as u64;
                AttachmentRepo::add_with_id(conn, ctx, &attachment_id,
                    mdbx_storage::repo::AttachmentCreateRequest { project_id: &project_id,
                        entry_id: entry_id.as_deref(), file_name: &file_name,
                        media_type: media_type.as_deref(), content_hash: "", original_size: size })?;
                AttachmentRepo::write_external_content_from_reader_with_options(conn, ctx,
                    &attachment_id, &mut Cursor::new(content), AttachmentWriteOptions::exact(chunk_size, size), &store)?;
            }
            MdbxAttachmentBatchCommand::Replace { attachment_id, content } => {
                let size = content.len() as u64;
                AttachmentRepo::write_external_content_from_reader_with_options(conn, ctx,
                    &attachment_id, &mut Cursor::new(content), AttachmentWriteOptions::exact(chunk_size, size), &store)?;
            }
            MdbxAttachmentBatchCommand::Rename { attachment_id, file_name, media_type } => {
                AttachmentRepo::rename(conn, ctx, &attachment_id, &file_name, media_type.as_deref())?;
            }
            MdbxAttachmentBatchCommand::Delete { attachment_id } => {
                AttachmentRepo::soft_delete(conn, ctx, &attachment_id)?;
            }
        }
    }
    Ok(())
}
