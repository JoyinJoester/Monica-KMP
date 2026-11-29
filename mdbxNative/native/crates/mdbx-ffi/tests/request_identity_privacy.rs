//! Synthetic proof of the legacy unkeyed request identity. The attacker phase
//! opens only raw SQLite after all unlocked handles have been dropped.
use mdbx_ffi::*;
use sha2::{Digest, Sha256};
use uuid::Uuid;

fn hash(parts: &[&[u8]]) -> Vec<u8> {
    let mut digest = Sha256::new();
    for part in parts { digest.update((part.len() as u64).to_le_bytes()); digest.update(part); }
    digest.finalize().to_vec()
}

fn command(entry: &str, project: &str, candidate: &str) -> MdbxWriteCommand {
    MdbxWriteCommand::CreateEntry { entry_id: entry.into(), project_id: project.into(),
        entry_type: "login".into(), title: "known synthetic metadata".into(),
        payload_json: format!("{{\"password_plain\":\"{candidate}\"}}") }
}

#[test]
fn legacy_request_identity_allows_dictionary_check_after_lock() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("synthetic.mdbx");
    let entry = Uuid::new_v4().to_string();
    let operation = Uuid::new_v4().to_string();
    let project;
    {
        let vault = create_vault(path.display().to_string(), "synthetic-independent-master".into(), "fixture".into()).unwrap();
        project = vault.create_project("known".into()).unwrap().project_id;
        let revision = vault.get_vault_revision().unwrap();
        let branch = revision.branches.iter().find(|b| b.branch_name == "main").unwrap().branch_id.clone();
        let outcome = vault.execute_guarded_external_native_operation_reported(revision, branch,
            operation.clone(), "pc-native-editor".into(), vec![command(&entry, &project, "dictionary-choice-b")],
            vec![], default_composite_write_operation_limits());
        assert!(matches!(outcome, MdbxNativeWriteOutcome::Committed { .. }));
    }
    run_attacker(&path, &operation, 1);
}

fn run_attacker(path: &std::path::Path, operation: &str, matches: usize) {
    let result = std::process::Command::new(std::env::current_exe().unwrap())
        .args(["--exact", "raw_sqlite_dictionary_attacker", "--nocapture"])
        .env("MDBX_SYNTHETIC_ATTACK_PATH", path)
        .env("MDBX_SYNTHETIC_OPERATION", operation)
        .env("MDBX_SYNTHETIC_MATCHES", matches.to_string())
        .output().unwrap();
    assert!(result.status.success(), "independent raw-SQLite assertion failed: {}", String::from_utf8_lossy(&result.stdout));
}

#[test]
fn private_request_identity_rejects_public_dictionary_and_retains_idempotence() {
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("private-synthetic.mdbx");
    let operation = Uuid::new_v4().to_string();
    {
        let vault = create_vault(path.display().to_string(), "synthetic-independent-master".into(), "fixture".into()).unwrap();
        let project = vault.create_project("known".into()).unwrap().project_id;
        let entry = Uuid::new_v4().to_string();
        let commands = vec![command(&entry, &project, "dictionary-choice-b")];
        let revision = vault.get_vault_revision().unwrap();
        let branch = revision.branches.iter().find(|b| b.branch_name == "main").unwrap().branch_id.clone();
        let source = "synthetic-source-instance".to_string();
        let prepare = |cmd| vault.kmp_prepare_private_operation(revision.clone(), branch.clone(), operation.clone(), source.clone(), cmd, vec![], default_composite_write_operation_limits()).unwrap();
        let proof = prepare(commands.clone());
        assert_eq!(proof, prepare(commands.clone()));
        let kind = format!("pc-journal-v2:{proof}");
        let write = |cmd| vault.execute_kmp_private_native_operation_reported(revision.clone(), branch.clone(), operation.clone(), kind.clone(), source.clone(), cmd, vec![], default_composite_write_operation_limits());
        let before = vault.list_branches().unwrap();
        assert!(matches!(write(vec![command(&entry,&project,"different-first-intent")]), MdbxNativeWriteOutcome::NotApplied { .. }));
        assert!(vault.get_operation_receipt(operation.clone()).unwrap().is_none());
        assert_eq!(before.iter().map(|b| &b.head_commit_id).collect::<Vec<_>>(), vault.list_branches().unwrap().iter().map(|b| &b.head_commit_id).collect::<Vec<_>>());
        let MdbxNativeWriteOutcome::Committed { result } = write(commands.clone()) else { panic!("private write failed") };
        assert!(!result.operation.already_committed);
        let MdbxNativeWriteOutcome::Committed { result: again } = write(commands) else { panic!("private replay failed") };
        assert!(again.operation.already_committed);
        assert_eq!(result.operation.commit_id, again.operation.commit_id);
        assert!(matches!(write(vec![command(&entry,&project,"changed")]), MdbxNativeWriteOutcome::Unknown { .. }));
        let receipt = vault.get_operation_receipt(operation.clone()).unwrap().unwrap();
        assert_eq!(receipt.item.operation_kind, Some(kind.clone()));
        assert_eq!(receipt.item.commit_id, result.operation.commit_id);
        let legacy = vault.execute_guarded_external_native_operation_reported(revision, branch, operation.clone(), kind,
            vec![command(&entry,&project,"dictionary-choice-b")], vec![], default_composite_write_operation_limits());
        assert!(matches!(legacy, MdbxNativeWriteOutcome::Unknown { .. }));
    }
    run_attacker(&path, &operation, 0);
}

#[test]
fn raw_sqlite_dictionary_attacker() {
    let Ok(path) = std::env::var("MDBX_SYNTHETIC_ATTACK_PATH") else { return };
    let operation = std::env::var("MDBX_SYNTHETIC_OPERATION").unwrap();
    let expected_matches: usize = std::env::var("MDBX_SYNTHETIC_MATCHES").unwrap().parse().unwrap();
    // This process never receives the master password, a key, or an unlocked
    // handle. The fixture contains only one entry with known non-secret fields.
    let db = rusqlite::Connection::open_with_flags(&path, rusqlite::OpenFlags::SQLITE_OPEN_READ_ONLY).unwrap();
    let (kind, branch, commit_kind, scope, stored, commit): (String,String,String,String,Vec<u8>,String) = db.query_row(
        "SELECT o.operation_kind,o.branch_id,c.commit_kind,c.change_scope,o.request_hash,c.commit_id FROM commit_operations o JOIN commits c ON c.commit_id=o.commit_id WHERE o.operation_id=?1",
        [&operation], |r| Ok((r.get(0)?,r.get(1)?,r.get(2)?,r.get(3)?,r.get(4)?,r.get(5)?))).unwrap();
    let vault_id: String = db.query_row("SELECT vault_id FROM vault_meta", [], |r| r.get(0)).unwrap();
    let parent: String = db.query_row("SELECT parent_commit_id FROM commit_parents WHERE commit_id=?1", [&commit], |r| r.get(0)).unwrap();
    let (entry, project): (String,String) = db.query_row("SELECT entry_id,project_id FROM entries", [], |r| Ok((r.get(0)?,r.get(1)?))).unwrap();
    let mut matches = 0;
    for candidate in ["dictionary-choice-a", "dictionary-choice-b", "dictionary-choice-c"] {
        let generic = Sha256::digest(serde_json::to_vec(&vec![command(&entry,&project,candidate)]).unwrap());
        let attachments = hash(&[b"mdbx-ffi-attachment-batch-v1", operation.as_bytes(), &(256_u64*1024).to_le_bytes(), &0_u64.to_le_bytes()]);
        let composite = hash(&[b"mdbx-ffi-composite-write-v1",operation.as_bytes(),kind.as_bytes(),&generic,&attachments]);
        let mut external = Sha256::new(); external.update(b"mdbx-external-native-operation-v1"); external.update(composite);
        let guarded = hash(&[b"mdbx-guarded-native-operation-v1",vault_id.as_bytes(),branch.as_bytes(),branch.as_bytes(),parent.as_bytes(),&external.finalize()]);
        let digest = hash(&[b"mdbx-operation-intent-v2",operation.as_bytes(),kind.as_bytes(),branch.as_bytes(),commit_kind.as_bytes(),scope.as_bytes(),&guarded]);
        matches += usize::from(stored == [b"MDBXORI1".as_slice(), &digest].concat());
    }
    assert_eq!(matches, expected_matches);
}
