//! Optimistic editor writes. The causal frontier is checked inside the same
//! IMMEDIATE transaction as objects, history, branch heads and sync deltas.
use std::collections::BTreeMap;

use mdbx_storage::error::StorageError;
use mdbx_storage::repo::{
    BranchRepo, CommitContext, CommitOperation, OperationCoordinator, OperationExecution,
    WriteOperationRequest,
};
use sha2::{Digest, Sha256};
use hmac::{Hmac, Mac};
use zeroize::Zeroizing;

use super::{MdbxBranchInfo, MdbxFfiError, MdbxVault, MdbxWriteCommand, MdbxWriteOperationResult};

/// The complete causal frontier, captured before the reads used to edit.
/// Names are display metadata; immutable IDs select the write branch.
#[derive(Debug, Clone, uniffi::Record)]
pub struct MdbxVaultRevision {
    pub vault_id: String,
    pub branches: Vec<MdbxBranchInfo>,
}

pub(crate) struct PreparedRevision {
    vault_id: String,
    branch_id: String,
    heads: BTreeMap<String, String>,
    private_intent_key: Option<Zeroizing<Vec<u8>>>,
}

impl PreparedRevision {
    pub(crate) fn new(
        vault: &MdbxVault,
        revision: MdbxVaultRevision,
        branch_id: String,
    ) -> Result<Self, MdbxFfiError> {
        if revision.vault_id != vault.vault_id
            || revision.branches.is_empty()
            || revision.branches.len() > 256
        {
            return Err(StorageError::Validation("invalid vault revision".into()).into());
        }
        let mut heads = BTreeMap::new();
        for branch in revision.branches {
            super::validate_uuid(&branch.branch_id, "branch_id")?;
            super::validate_uuid(&branch.head_commit_id, "head_commit_id")?;
            if heads
                .insert(branch.branch_id, branch.head_commit_id)
                .is_some()
            {
                return Err(StorageError::Validation("duplicate revision branch".into()).into());
            }
        }
        if !heads.contains_key(&branch_id) {
            return Err(
                StorageError::Validation("write branch missing from revision".into()).into(),
            );
        }
        Ok(Self {
            vault_id: revision.vault_id,
            branch_id,
            heads,
            private_intent_key: None,
        })
    }

    /// KMP private operations keep the legacy receipt encoding, but their
    /// request identity is not an offline verifier of low-entropy payloads.
    pub(crate) fn private(mut self, vault: &MdbxVault) -> Result<Self, MdbxFfiError> {
        let conn = vault.conn.lock().map_err(MdbxFfiError::from)?;
        let keyring = conn.keyring().ok_or_else(|| StorageError::Validation("private operation requires an unlocked encrypted vault".into()))?;
        let mut mac = Hmac::<Sha256>::new_from_slice(&keyring.metadata_subkey)
            .map_err(|_| StorageError::Validation("invalid private operation key".into()))?;
        mac.update(b"mdbx-kmp-private-request-key-v1");
        mac.update(self.vault_id.as_bytes());
        self.private_intent_key = Some(Zeroizing::new(mac.finalize().into_bytes().to_vec()));
        Ok(self)
    }

    pub(crate) fn guard_intent(&self, intent: &[u8]) -> Vec<u8> {
        let mut hash = Sha256::new();
        let mut part = |bytes: &[u8]| {
            hash.update((bytes.len() as u64).to_le_bytes());
            hash.update(bytes);
        };
        part(b"mdbx-guarded-native-operation-v1");
        part(self.vault_id.as_bytes());
        part(self.branch_id.as_bytes());
        for (id, head) in &self.heads {
            part(id.as_bytes());
            part(head.as_bytes());
        }
        part(intent);
        let guarded = hash.finalize();
        if let Some(key) = &self.private_intent_key {
            let mut mac = Hmac::<Sha256>::new_from_slice(key).expect("SHA256 HMAC accepts all key lengths");
            mac.update(b"mdbx-kmp-private-guarded-intent-v1");
            mac.update(&guarded);
            mac.finalize().into_bytes().to_vec()
        } else {
            guarded.to_vec()
        }
    }

    pub(crate) fn check(
        &self,
        conn: &mdbx_storage::connection::VaultConnection,
    ) -> mdbx_storage::error::StorageResult<()> {
        let actual: BTreeMap<_, _> = BranchRepo::list(conn)?
            .into_iter()
            .map(|branch| (branch.branch_id, branch.head_commit_id))
            .collect();
        if actual != self.heads || conn.vault_id()? != self.vault_id {
            return Err(StorageError::RevisionConflict);
        }
        Ok(())
    }
}

#[uniffi::export]
impl MdbxVault {
    /// Native canonical preparation and execution use the same full request.
    /// Only a keyed proof leaves the vault; clients persist no credential digest.
    pub fn kmp_prepare_private_operation(
        &self, revision: MdbxVaultRevision, branch_id: String, operation_id: String,
        source_binding: String, commands: Vec<MdbxWriteCommand>,
        attachment_commands: Vec<super::MdbxAttachmentBatchCommand>,
        limits: super::MdbxCompositeWriteOperationLimits,
    ) -> Result<String, MdbxFfiError> {
        private_operation_proof(self, &revision, &branch_id, &operation_id, &source_binding,
            &commands, &attachment_commands, limits)
    }

    /// Backward-compatible KMP adapter extension. Existing operation APIs and
    /// old receipts remain untouched; the private request uses a keyed guard.
    pub fn execute_kmp_private_native_operation_reported(
        &self, revision: MdbxVaultRevision, branch_id: String, operation_id: String,
        operation_kind: String, source_binding: String, commands: Vec<MdbxWriteCommand>,
        attachment_commands: Vec<super::MdbxAttachmentBatchCommand>,
        limits: super::MdbxCompositeWriteOperationLimits,
    ) -> super::MdbxNativeWriteOutcome {
        let recovery_id = operation_id.clone();
        let execute = || -> Result<_, super::operation_outcome::NativeWriteFailure> {
            let proof = operation_kind.strip_prefix("pc-journal-v2:")
                .ok_or_else(|| StorageError::Validation("invalid private operation domain".into()))?;
            if proof.len() != 64 || !proof.bytes().all(|byte| byte.is_ascii_hexdigit() && !byte.is_ascii_uppercase()) {
                return Err(StorageError::Validation("invalid private operation proof".into()).into());
            }
            let expected = private_operation_proof(self, &revision, &branch_id, &operation_id,
                &source_binding, &commands, &attachment_commands, limits)?;
            if proof.as_bytes() != expected.as_bytes() {
                return Err(StorageError::Validation("private intent proof does not match request".into()).into());
            }
            let guard = PreparedRevision::new(self, revision, branch_id.clone())?.private(self)?;
            super::write_facade::execute_native_write_operation_reported_with_storage(self,
                super::write_facade::CompositeWriteOperation { branch_id: Some(branch_id), operation_id,
                    operation_kind, commands, attachment_commands, write_limits: limits.write_limits.into_internal()?,
                    attachment_limits: limits.attachment_limits }, Some(guard), true)
        };
        super::operation_outcome::outcome(self, recovery_id, execute())
    }
    /// The same guarded atomic operation, with content-addressed external ciphertext.
    /// Object/attachment references, receipt and sync delta commit together. Rolled-back
    /// immutable ciphertext may remain unreferenced for the existing lease-aware GC.
    pub fn execute_guarded_external_native_operation_reported(
        &self, revision: MdbxVaultRevision, branch_id: String, operation_id: String,
        operation_kind: String, commands: Vec<MdbxWriteCommand>,
        attachment_commands: Vec<super::MdbxAttachmentBatchCommand>,
        limits: super::MdbxCompositeWriteOperationLimits,
    ) -> super::MdbxNativeWriteOutcome {
        let recovery_id=operation_id.clone();
        let execute=|| -> Result<_,super::operation_outcome::NativeWriteFailure> {
            let guard=PreparedRevision::new(self,revision,branch_id.clone())?;
            super::write_facade::execute_native_write_operation_reported_with_storage(self,
                super::write_facade::CompositeWriteOperation { branch_id:Some(branch_id),operation_id,
                    operation_kind,commands,attachment_commands,write_limits:limits.write_limits.into_internal()?,
                    attachment_limits:limits.attachment_limits },Some(guard),true)
        };
        super::operation_outcome::outcome(self,recovery_id,execute())
    }
    /// Report a checked rejection/rollback separately from an uncertain failure.
    /// The legacy throwing API and on-disk operation identities are unchanged.
    pub fn execute_guarded_native_operation_reported(
        &self,
        revision: MdbxVaultRevision,
        branch_id: String,
        operation_id: String,
        operation_kind: String,
        commands: Vec<MdbxWriteCommand>,
        attachment_commands: Vec<super::MdbxAttachmentBatchCommand>,
        limits: super::MdbxCompositeWriteOperationLimits,
    ) -> super::MdbxNativeWriteOutcome {
        let recovery_id = operation_id.clone();
        let execute = || -> Result<_, super::operation_outcome::NativeWriteFailure> {
            let guard = PreparedRevision::new(self, revision, branch_id.clone())?;
            super::write_facade::execute_native_write_operation_reported(self,
                super::write_facade::CompositeWriteOperation {
                    branch_id: Some(branch_id), operation_id, operation_kind, commands, attachment_commands,
                    write_limits: limits.write_limits.into_internal()?, attachment_limits: limits.attachment_limits,
                }, Some(guard))
        };
        super::operation_outcome::outcome(self, recovery_id, execute())
    }

    /// Read before and after a group of native reads; matching frontiers establish
    /// a stable editor baseline. The write checks it again inside its transaction.
    pub fn get_vault_revision(&self) -> Result<MdbxVaultRevision, MdbxFfiError> {
        Ok(MdbxVaultRevision {
            vault_id: self.vault_id.clone(),
            branches: self.list_branches()?,
        })
    }

    /// Object-only, attachment-only or combined native mutation. Returns only
    /// committed identities: projection/disclosure is a separate, retryable read.
    pub fn execute_guarded_native_operation(
        &self,
        revision: MdbxVaultRevision,
        branch_id: String,
        operation_id: String,
        operation_kind: String,
        commands: Vec<MdbxWriteCommand>,
        attachment_commands: Vec<super::MdbxAttachmentBatchCommand>,
        limits: super::MdbxCompositeWriteOperationLimits,
    ) -> Result<super::MdbxNativeWriteResult, MdbxFfiError> {
        let guard = PreparedRevision::new(self, revision, branch_id.clone())?;
        super::write_facade::execute_native_write_operation(
            self,
            super::write_facade::CompositeWriteOperation {
                branch_id: Some(branch_id),
                operation_id,
                operation_kind,
                commands,
                attachment_commands,
                write_limits: limits.write_limits.into_internal()?,
                attachment_limits: limits.attachment_limits,
            },
            Some(guard),
        )
    }

    /// A stale editor never overwrites an intervening commit, including a commit
    /// on another branch. Replaying the same operation ID and intent is idempotent.
    pub fn execute_guarded_write_operation(
        &self,
        expected_vault_id: String,
        expected_branches: Vec<MdbxBranchInfo>,
        operation_id: String,
        commands: Vec<MdbxWriteCommand>,
    ) -> Result<MdbxWriteOperationResult, MdbxFfiError> {
        if expected_vault_id != self.vault_id
            || expected_branches.is_empty()
            || expected_branches.len() > 256
        {
            return Err(StorageError::Validation("invalid editor revision".into()).into());
        }
        let mut expected = BTreeMap::new();
        for branch in &expected_branches {
            super::validate_uuid(&branch.branch_id, "branch_id")?;
            super::validate_uuid(&branch.head_commit_id, "head_commit_id")?;
            if expected
                .insert(branch.branch_id.clone(), branch.head_commit_id.clone())
                .is_some()
            {
                return Err(StorageError::Validation("duplicate editor branch".into()).into());
            }
        }
        let main: Vec<_> = expected_branches
            .iter()
            .filter(|b| b.branch_name == "main")
            .collect();
        if main.len() != 1 {
            return Err(StorageError::Validation("editor branch is ambiguous".into()).into());
        }
        let prepared = OperationCoordinator::prepare(
            WriteOperationRequest::new(
                operation_id,
                "native-password-editor",
                commands.into_iter().map(Into::into).collect(),
            )
            .with_branch_id(main[0].branch_id.clone()),
        )?;
        let mut hash = Sha256::new();
        hash.update(b"mdbx-guarded-editor-v1");
        hash.update(expected_vault_id.as_bytes());
        for (id, head) in &expected {
            hash.update(id.as_bytes());
            hash.update(head.as_bytes());
        }
        hash.update(prepared.intent_hash());
        let operation = CommitOperation::new(
            prepared.operation_id(),
            prepared.operation_kind(),
            "",
            prepared.commit_kind(),
            prepared.change_scope(),
            prepared.changed_objects().to_vec(),
        )
        .with_branch_id(main[0].branch_id.clone())
        .with_intent_hash(hash.finalize().to_vec());
        let conn = self.conn.lock().map_err(MdbxFfiError::from)?;
        let ctx = CommitContext::new(self.device_id.clone());
        let execution = ctx.run_operation(&conn, operation, |scoped| {
            let actual: BTreeMap<_, _> = BranchRepo::list(&conn)?
                .into_iter()
                .map(|b| (b.branch_id, b.head_commit_id))
                .collect();
            if actual != expected || conn.vault_id()? != expected_vault_id {
                return Err(StorageError::ConstraintViolation(
                    "editor revision changed; reload before saving".into(),
                ));
            }
            prepared.apply(&conn, scoped)
        })?;
        let (commit_id, already_committed) = match execution {
            OperationExecution::Applied { commit_id, .. } => (commit_id, false),
            OperationExecution::AlreadyCommitted { commit_id } => (commit_id, true),
        };
        Ok(super::write_facade::write_operation_result(
            prepared.changed_objects(),
            commit_id,
            already_committed,
        ))
    }
}

/// HMAC covers the actual canonical command bytes, attachment bytes, all limits,
/// original full frontier and source instance. A proof cannot label another
/// request, even on its first submission. This does not perform a write.
fn private_operation_proof(vault: &MdbxVault, revision: &MdbxVaultRevision,
    branch_id: &str, operation_id: &str, source_binding: &str,
    commands: &[MdbxWriteCommand], attachments: &[super::MdbxAttachmentBatchCommand],
    limits: super::MdbxCompositeWriteOperationLimits) -> Result<String, MdbxFfiError> {
    super::validate_uuid(operation_id, "operation_id")?;
    if source_binding.is_empty() || source_binding.len() > 4096 || commands.is_empty() && attachments.is_empty() {
        return Err(StorageError::Validation("invalid private intent binding".into()).into());
    }
    let guard = PreparedRevision::new(vault, revision.clone(), branch_id.to_owned())?;
    let write_limits = limits.write_limits.into_internal()?;
    let generic = if commands.is_empty() { Vec::new() } else {
        OperationCoordinator::prepare(WriteOperationRequest::new(operation_id, "kmp-private-prepare-v1",
            commands.iter().cloned().map(Into::into).collect()).with_limits(write_limits))
            .map_err(MdbxFfiError::from)?.intent_hash().to_vec()
    };
    if !attachments.is_empty() {
        super::attachment_facade::validate_attachment_batch_operation_inputs(operation_id, attachments, limits.attachment_limits)
            .map_err(|failure| failure.error)?;
    }
    let attachment = super::attachment_facade::hash_attachment_batch_intent(operation_id, attachments, limits.attachment_limits);
    let mut canonical = Sha256::new();
    let mut part = |bytes: &[u8]| { canonical.update((bytes.len() as u64).to_le_bytes()); canonical.update(bytes); };
    for value in [b"mdbx-kmp-private-prepare-v1".as_slice(), revision.vault_id.as_bytes(), branch_id.as_bytes(),
        operation_id.as_bytes(), source_binding.as_bytes(), generic.as_slice(), attachment.as_slice()] { part(value); }
    for (id, head) in &guard.heads { part(id.as_bytes()); part(head.as_bytes()); }
    for value in [limits.write_limits.max_commands, limits.write_limits.max_payload_bytes_per_command,
        limits.write_limits.max_payload_bytes, limits.write_limits.max_intent_bytes,
        limits.attachment_limits.max_commands, limits.attachment_limits.max_plaintext_bytes_per_command,
        limits.attachment_limits.max_plaintext_bytes, limits.attachment_limits.chunk_size] { part(&value.to_le_bytes()); }
    let conn = vault.conn.lock().map_err(MdbxFfiError::from)?;
    let keyring = conn.keyring().ok_or_else(|| StorageError::Validation("private operation requires an unlocked encrypted vault".into()))?;
    let mut mac = Hmac::<Sha256>::new_from_slice(&keyring.metadata_subkey)
        .map_err(|_| StorageError::Validation("invalid private operation key".into()))?;
    mac.update(b"mdbx-kmp-journal-commitment-v2"); mac.update(&canonical.finalize());
    Ok(mac.finalize().into_bytes().iter().map(|byte| format!("{byte:02x}")).collect())
}
