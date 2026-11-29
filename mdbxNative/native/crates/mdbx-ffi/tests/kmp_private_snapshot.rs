use mdbx_ffi::*;
use uuid::Uuid;

fn device() -> MdbxDeviceContext { MdbxDeviceContext { assurance: MdbxDeviceAssurance::Standard,
    secure_clipboard_available: false, screen_capture_protection_available: false, secure_temp_files_available: false } }

#[test]
fn snapshot_actions_have_one_exact_receipt_and_replay_without_side_effects() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("snapshot.mdbx").display().to_string();
    let vault = create_vault(path.clone(), "synthetic-secret".into(), "stable-installation".into()).unwrap();
    let project = vault.create_project("fixture".into()).unwrap().project_id;
    let entry = vault.create_entry(project.clone(), "login".into(), "original".into(), "{\"future\":9007199254740993}".into()).unwrap();
    let removed = vault.create_entry(project.clone(), "login".into(), "retained".into(), "{}".into()).unwrap().entry_id;
    let added = Uuid::new_v4().to_string();
    let asset = Uuid::new_v4().to_string();
    let original_bytes = vec![47; 2 * 1024 * 1024];
    let mut limits = default_composite_write_operation_limits();
    limits.attachment_limits.max_plaintext_bytes_per_command = 4 * 1024 * 1024;
    limits.attachment_limits.max_plaintext_bytes = 4 * 1024 * 1024;
    let rev = vault.get_vault_revision().unwrap();
    let branch = rev.branches.iter().find(|b| b.branch_name == "main").unwrap().branch_id.clone();
    assert!(matches!(vault.execute_guarded_external_native_operation_reported(rev, branch, Uuid::new_v4().to_string(), "fixture".into(), vec![],
        vec![MdbxAttachmentBatchCommand::Create { attachment_id: asset.clone(), project_id: project.clone(), entry_id: Some(entry.entry_id.clone()),
            file_name: "original.bin".into(), media_type: None, content: original_bytes.clone() }], limits), MdbxNativeWriteOutcome::Committed { .. }));
    let mut snapshot = String::new();
    for action in ["create", "restore", "delete"] {
        let revision = vault.get_vault_revision().unwrap();
        let branch = revision.branches.iter().find(|b| b.branch_name == "main").unwrap().branch_id.clone();
        let op = Uuid::new_v4().to_string();
        let value = if action == "create" { "synthetic-snapshot".into() } else { snapshot.clone() };
        let proof = vault.kmp_prepare_private_snapshot(revision.clone(), branch.clone(), op.clone(), "source".into(), action.into(), value.clone(), device()).unwrap();
        let kind = format!("pc-journal-v2:{proof}");
        let count = vault.list_commit_history(100, None).unwrap().items.len();
        // Proof from the accepted operation cannot authorize a different first request.
        assert!(matches!(vault.execute_kmp_private_snapshot_reported(revision.clone(), branch.clone(), op.clone(), kind.clone(),
            "other-source".into(), action.into(), value.clone(), device()), MdbxNativeWriteOutcome::NotApplied { .. }));
        assert_eq!(count, vault.list_commit_history(100, None).unwrap().items.len());
        let invoke = || vault.execute_kmp_private_snapshot_reported(revision.clone(), branch.clone(), op.clone(), kind.clone(), "source".into(), action.into(), value.clone(), device());
        let MdbxNativeWriteOutcome::Committed { result } = invoke() else { panic!("{action} failed") };
        assert!(!result.operation.already_committed);
        assert_eq!(count + 1, vault.list_commit_history(100, None).unwrap().items.len());
        if action == "restore" {
            assert_eq!(vault.get_object_summary(entry.entry_id.clone()).unwrap().unwrap().title, "original");
            assert_eq!(vault.reveal_object(entry.entry_id.clone()).unwrap().object.unwrap().payload_json, "{\"future\":9007199254740993}");
            assert!(!vault.get_object_summary(removed.clone()).unwrap().unwrap().deleted);
            assert!(vault.get_object_summary(added.clone()).unwrap().map(|s| s.deleted).unwrap_or(true));
            assert_eq!(vault.get_collection_summary(project.clone()).unwrap().unwrap().title, "fixture");
            assert_eq!(vault.read_attachment_content(asset.clone(), 4 * 1024 * 1024).unwrap(), original_bytes);
            vault.execute_write_operation(Uuid::new_v4().to_string(), "later-edit".into(), vec![MdbxWriteCommand::UpdateEntry {
                entry_id: entry.entry_id.clone(), project_id: project.clone(), entry_type: "login".into(), title: "later".into(), payload_json: "{\"future\":9007199254740993}".into() }]).unwrap();
        }
        let before_replay = vault.list_commit_history(100, None).unwrap().items.len();
        let MdbxNativeWriteOutcome::Committed { result: replay } = invoke() else { panic!("{action} replay failed") };
        assert!(replay.operation.already_committed);
        assert_eq!(result.operation.commit_id, replay.operation.commit_id);
        assert_eq!(before_replay, vault.list_commit_history(100, None).unwrap().items.len());
        if action == "restore" { assert_eq!(vault.get_object_summary(entry.entry_id.clone()).unwrap().unwrap().title, "later"); }
        let receipt = vault.get_operation_receipt(op.clone()).unwrap().unwrap();
        assert_eq!(receipt.item.commit_id, result.operation.commit_id);
        assert_eq!(receipt.item.operation_kind, Some(kind));
        if action == "create" {
            let snapshots = vault.list_managed_snapshots(100, None).unwrap();
            assert_eq!(snapshots.items.len(), 1);
            snapshot = snapshots.items[0].snapshot_id.clone();
            assert_eq!(snapshots.items[0].base_commit_id, result.operation.commit_id);
            let rev = vault.get_vault_revision().unwrap();
            let branch = rev.branches.iter().find(|b| b.branch_name == "main").unwrap().branch_id.clone();
            assert!(matches!(vault.execute_guarded_external_native_operation_reported(rev, branch, Uuid::new_v4().to_string(), "mutate-after-snapshot".into(), vec![
                MdbxWriteCommand::UpdateEntry { entry_id: entry.entry_id.clone(), project_id: project.clone(), entry_type: "login".into(), title: "changed".into(), payload_json: "{\"future\":1}".into() },
                MdbxWriteCommand::DeleteEntry { entry_id: removed.clone(), project_id: project.clone() },
                MdbxWriteCommand::CreateEntry { entry_id: added.clone(), project_id: project.clone(), entry_type: "login".into(), title: "new-after-snapshot".into(), payload_json: "{}".into() },
                MdbxWriteCommand::RenameProject { project_id: project.clone(), title: "changed-folder".into() }],
                vec![MdbxAttachmentBatchCommand::Replace { attachment_id: asset.clone(), content: vec![19; 3 * 1024 * 1024] }], limits), MdbxNativeWriteOutcome::Committed { .. }));
        }
        if action == "delete" { assert!(vault.list_managed_snapshots(100, None).unwrap().items.is_empty()); }
        let reopened = open_vault(path.clone(), "synthetic-secret".into(), "independent-reader".into()).unwrap();
        assert_eq!(reopened.get_operation_receipt(op).unwrap().unwrap().item.commit_id, result.operation.commit_id);
        assert!(reopened.get_object_summary(entry.entry_id.clone()).unwrap().is_some());
    }
    drop(vault);
    let cold = open_vault(path, "synthetic-secret".into(), "cold-reader".into()).unwrap();
    assert_eq!(cold.get_object_summary(entry.entry_id.clone()).unwrap().unwrap().title, "later");
    assert_eq!(cold.reveal_object(entry.entry_id).unwrap().object.unwrap().payload_json, "{\"future\":9007199254740993}");
    assert_eq!(cold.read_attachment_content(asset, 4 * 1024 * 1024).unwrap(), original_bytes);
    assert!(!cold.get_object_summary(removed).unwrap().unwrap().deleted);
    assert!(cold.get_object_summary(added).unwrap().map(|s| s.deleted).unwrap_or(true));
}
