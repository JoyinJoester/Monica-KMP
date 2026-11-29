use super::*;
use crate::{
    connection::PendingVaultCreation,
    init::{initialize_vault, VaultInitParams},
    repo::attachment::AttachmentWriteOptions,
    repo::{AttachmentRepo, CommitContext, ProjectRepo},
    unlock::UnlockService,
};
use std::io::Cursor;

fn read_attachment(conn: &VaultConnection, id: &str) -> StorageResult<Vec<u8>> {
    AttachmentRepo::read_content_with_blob_store(conn, id, &conn.external_blob_store()?)
}

const PASSWORD: &str = "synthetic-family-recovery-password";
const FAMILY: &str = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";

struct Fixture {
    conn: VaultConnection,
    source: PathBuf,
    parent: PathBuf,
    attachment: String,
    data: Vec<u8>,
    _root: tempfile::TempDir,
}
impl Fixture {
    fn new() -> Self {
        let root = tempfile::tempdir().unwrap();
        let source = root.path().join("source.mdbx");
        let mut creation = PendingVaultCreation::begin(&source).unwrap();
        initialize_vault(creation.connection(), &VaultInitParams::default()).unwrap();
        UnlockService::setup_password(creation.connection_mut(), PASSWORD).unwrap();
        let conn = creation.commit();
        let ctx = CommitContext::new("recovery-family-test".into());
        let project = ProjectRepo::create(&conn, &ctx, "Synthetic", None, None).unwrap();
        let data: Vec<u8> = (0..16384).map(|n| (n % 251) as u8).collect();
        let attachment = AttachmentRepo::add(
            &conn,
            &ctx,
            &project.project_id,
            None,
            "test.bin",
            None,
            "",
            data.len() as u64,
        )
        .unwrap()
        .attachment_id;
        AttachmentRepo::write_external_content_from_reader_with_options(
            &conn,
            &ctx,
            &attachment,
            &mut Cursor::new(&data),
            AttachmentWriteOptions::exact(4096, data.len() as u64),
            &conn.external_blob_store().unwrap(),
        )
        .unwrap();
        let parent = root.path().join(".monica-mdbx-recovery").join(FAMILY);
        fs::create_dir_all(&parent).unwrap();
        Self {
            conn,
            source,
            parent,
            attachment,
            data,
            _root: root,
        }
    }
    fn path(&self) -> PathBuf {
        self.parent.join(format!("{}.mdbx", uuid::Uuid::new_v4()))
    }
    fn checkpoint(&self) -> PathBuf {
        let path = self.path();
        create(&self.conn, &path, FAMILY).unwrap();
        path
    }
    fn document(&self, path: &Path) -> Checkpoint {
        read_document(&self.conn, &suffix(path, ".recovery.json"), FAMILY).unwrap()
    }
    fn open(&self, path: &Path) -> VaultConnection {
        let mut conn = VaultConnection::open(path).unwrap();
        UnlockService::unlock_with_password(&mut conn, PASSWORD).unwrap();
        conn
    }
    fn acknowledge(&self, path: &Path) {
        acknowledge(&self.conn, path, FAMILY, &[]).unwrap();
    }
    fn pool_file(&self, id: &str) -> PathBuf {
        FileSystemBlobStore::new(self.parent.join(".pool/ciphertext"))
            .blob_path(id)
            .unwrap()
    }
}

#[test]
fn unchanged_ciphertext_is_stored_once_and_restores_without_source() {
    let f = Fixture::new();
    let first = f.checkpoint();
    let second = f.checkpoint();
    let before = f.document(&first);
    let after = f.document(&second);
    assert_eq!(before.blobs, after.blobs);
    for path in [&first, &second] {
        assert!(!suffix(path, ".blobs").exists());
    }
    let total: u64 = before
        .blobs
        .iter()
        .map(|(id, bytes)| {
            assert_eq!(fs::metadata(f.pool_file(id)).unwrap().len(), *bytes);
            *bytes
        })
        .sum();
    assert!(total >= f.data.len() as u64 && total < f.data.len() as u64 + 4096);
    let source_blobs = suffix(&f.source, ".blobs");
    fs::rename(&source_blobs, suffix(&f.source, ".unavailable-blobs")).unwrap();
    // Close the original DB before moving it; no live source can satisfy reads.
    let Fixture {
        conn,
        source,
        parent: _,
        attachment,
        data,
        _root,
    } = f;
    drop(conn);
    fs::rename(&source, suffix(&source, ".unavailable")).unwrap();
    for path in [&first, &second] {
        let mut restored = VaultConnection::open(path).unwrap();
        UnlockService::unlock_with_password(&mut restored, PASSWORD).unwrap();
        materialize(&restored).unwrap();
        assert_eq!(read_attachment(&restored, &attachment).unwrap(), data);
        assert!(suffix(path, ".backup.json").is_file());
        assert!(!suffix(path, ".recovery.json").exists());
    }
}

#[test]
fn publication_failures_preserve_source_and_never_claim_an_incomplete_database() {
    for phase in ["POOL_VERIFIED", "MANIFEST_PUBLISHED", "DATABASE_PUBLISHED"] {
        let f = Fixture::new();
        let path = f.path();
        FAILURE.with(|v| v.set(Some(phase)));
        let result = create(&f.conn, &path, FAMILY);
        FAILURE.with(|v| v.set(None));
        assert!(result.is_err());
        assert_eq!(read_attachment(&f.conn, &f.attachment).unwrap(), f.data);
        assert_eq!(path.exists(), phase == "DATABASE_PUBLISHED");
        assert_eq!(
            suffix(&path, ".recovery.json").exists(),
            phase != "POOL_VERIFIED"
        );
        assert!(!suffix(&path, ".recovery.acked").exists());
        if path.exists() {
            materialize(&f.open(&path)).unwrap();
        }
        // A distinct user action still works. Never overwrite abandoned material.
        f.checkpoint();
    }
}

#[test]
fn interrupted_materialization_retries_and_becomes_an_independent_complete_backup() {
    for phase in ["HYDRATED_BLOBS", "HYDRATED_MANIFEST"] {
        let f = Fixture::new();
        let path = f.checkpoint();
        {
            let conn = f.open(&path);
            FAILURE.with(|v| v.set(Some(phase)));
            let result = materialize(&conn);
            FAILURE.with(|v| v.set(None));
            assert!(result.is_err());
        }
        let conn = f.open(&path);
        materialize(&conn).unwrap();
        assert_eq!(read_attachment(&conn, &f.attachment).unwrap(), f.data);
        assert!(!suffix(&path, ".recovery.opening").exists());
        let exported = f._root.path().join("standalone.mdbx");
        crate::complete_backup::restore_complete_copy(&conn, &exported).unwrap();
        drop(conn);
        // The restored user backup no longer needs the automatic recovery pool.
        fs::rename(f.parent.join(".pool"), f.parent.join("pool-unavailable")).unwrap();
        let independent = f.open(&exported);
        assert_eq!(
            read_attachment(&independent, &f.attachment).unwrap(),
            f.data
        );
    }
}

#[test]
fn tampered_missing_and_cross_family_materials_are_rejected() {
    for mode in [
        "manifest",
        "blob",
        "missing",
        "database",
        "family",
        "collision",
        "opening",
        "materialized",
    ] {
        let f = Fixture::new();
        let mut path = f.checkpoint();
        let original_source =
            crate::vault_content_manifest::VaultContentManifestService::issue(&f.conn).unwrap();
        let d = f.document(&path);
        match mode {
            "manifest" => {
                let p = suffix(&path, ".recovery.json");
                let mut b = fs::read(&p).unwrap();
                b[20] ^= 1;
                fs::write(p, b).unwrap();
            }
            "blob" => {
                fs::write(f.pool_file(d.blobs.keys().next().unwrap()), b"corrupt").unwrap();
            }
            "missing" => {
                fs::remove_file(f.pool_file(d.blobs.keys().next().unwrap())).unwrap();
            }
            "database" => {
                let c = f.open(&path);
                ProjectRepo::create(
                    &c,
                    &CommitContext::new("tamper".into()),
                    "different",
                    None,
                    None,
                )
                .unwrap();
            }
            "family" => {
                let other = f.parent.with_file_name("b".repeat(64));
                fs::create_dir(&other).unwrap();
                let moved = other.join(path.file_name().unwrap());
                fs::rename(&path, &moved).unwrap();
                fs::rename(
                    suffix(&path, ".recovery.json"),
                    suffix(&moved, ".recovery.json"),
                )
                .unwrap();
                path = moved;
            }
            "collision" => {
                fs::create_dir(suffix(&path, ".blobs")).unwrap();
            }
            "opening" => {
                fs::write(suffix(&path, ".recovery.opening"), b"foreign").unwrap();
            }
            "materialized" => {
                fs::write(suffix(&path, ".recovery.materialized"), b"foreign").unwrap();
            }
            _ => unreachable!(),
        }
        let conn = f.open(&path);
        assert!(materialize(&conn).is_err(), "{mode}");
        assert!(path.exists());
        assert!(suffix(&path, ".recovery.json").exists());
        crate::vault_content_manifest::VaultContentManifestService::verify(
            &f.conn,
            &original_source,
        )
        .unwrap();
    }
}

#[test]
fn retention_bounds_acknowledged_points_and_preserves_pending_and_opened_points() {
    let f = Fixture::new();
    let pending = f.checkpoint();
    let explicit_pending = f.checkpoint();
    let operation = f.document(&explicit_pending).operation;
    acknowledge(&f.conn, &explicit_pending, FAMILY, &[operation.clone()]).unwrap();
    let opened = f.checkpoint();
    materialize(&f.open(&opened)).unwrap();
    let unknown = f.parent.join("unknown-user-material");
    fs::write(&unknown, b"keep").unwrap();
    let mut last = pending.clone();
    for _ in 0..24 {
        last = f.checkpoint();
        acknowledge(&f.conn, &last, FAMILY, &[operation.clone()]).unwrap();
    }
    let count = family_members(&f.parent)
        .unwrap()
        .iter()
        .filter(|p| p.to_string_lossy().ends_with(".recovery.json"))
        .count();
    assert!(count <= KEEP * 2 + 2 && count >= KEEP + 2, "{count}");
    for p in [&pending, &explicit_pending, &opened, &unknown, &last] {
        assert!(p.exists());
    }
    for p in [&pending, &explicit_pending, &last] {
        let conn = f.open(p);
        materialize(&conn).unwrap();
        assert_eq!(read_attachment(&conn, &f.attachment).unwrap(), f.data);
    }
}

#[test]
fn retirement_failures_resume_without_losing_surviving_recovery() {
    for phase in [
        "RETIREMENT_PUBLISHED",
        "RETIRED_DATABASE_REMOVED",
        "RETIRED_BLOBS_REMOVED",
    ] {
        let f = Fixture::new();
        let pending = f.checkpoint();
        for _ in 0..KEEP * 2 {
            f.acknowledge(&f.checkpoint());
        }
        let last = f.checkpoint();
        FAILURE.with(|v| v.set(Some(phase)));
        let result = acknowledge(&f.conn, &last, FAMILY, &[]);
        FAILURE.with(|v| v.set(None));
        assert!(result.is_err(), "{phase}");
        f.acknowledge(&last);
        assert!(!family_members(&f.parent)
            .unwrap()
            .iter()
            .any(|p| p.to_string_lossy().ends_with(".retiring")));
        for p in [&pending, &last] {
            let c = f.open(p);
            materialize(&c).unwrap();
            assert_eq!(read_attachment(&c, &f.attachment).unwrap(), f.data);
        }
    }
}

#[test]
fn corrupted_survivor_blocks_all_retirement() {
    let f = Fixture::new();
    let pending = f.checkpoint();
    for _ in 0..KEEP * 2 {
        f.acknowledge(&f.checkpoint());
    }
    let last = f.checkpoint();
    let d = f.document(&pending);
    fs::write(
        f.pool_file(d.blobs.keys().next().unwrap()),
        b"not-owned-content",
    )
    .unwrap();
    assert!(acknowledge(&f.conn, &last, FAMILY, &[]).is_err());
    assert_eq!(
        family_members(&f.parent)
            .unwrap()
            .iter()
            .filter(|p| p.extension().is_some_and(|v| v == "mdbx"))
            .count(),
        KEEP * 2 + 2
    );
    assert!(!family_members(&f.parent)
        .unwrap()
        .iter()
        .any(|p| p.to_string_lossy().ends_with(".retiring")));
}

#[test]
fn unreferenced_retired_ciphertext_is_collected_but_foreign_bytes_are_preserved() {
    for corrupt in [false, true] {
        let f = Fixture::new();
        let old = f.checkpoint();
        let old_document = f.document(&old);
        f.acknowledge(&old);
        // Construct a fixture whose older exported history has been pruned.
        // This does not add a production pruning API or bypass the real backup
        // inventory. The old recovery DB still owns its original full history.
        AttachmentRepo::write_inline_content(
            &f.conn,
            &CommitContext::new("replace".into()),
            &f.attachment,
            b"replacement",
        )
        .unwrap();
        f.conn
            .inner()
            .execute_batch("DELETE FROM sync_delta_batches;")
            .unwrap();
        assert!(
            collect_backup_blob_references(&f.conn, BlobLifecycleLimits::default())
                .unwrap()
                .blobs
                .is_empty()
        );
        let changed = f.pool_file(old_document.blobs.keys().next().unwrap());
        if corrupt {
            fs::write(&changed, b"foreign-replacement").unwrap();
        }
        let unknown = f.parent.join(".pool/ciphertext/unknown-user-file");
        fs::write(&unknown, b"preserve").unwrap();
        for _ in 0..KEEP * 2 - 1 {
            f.acknowledge(&f.checkpoint());
        }
        let last = f.checkpoint();
        let result = acknowledge(&f.conn, &last, FAMILY, &[]);
        if corrupt {
            assert!(result.is_err());
            assert_eq!(fs::read(changed).unwrap(), b"foreign-replacement");
            assert!(suffix(&old, ".retiring").exists());
        } else {
            result.unwrap();
            assert!(!old.exists());
            for id in old_document.blobs.keys() {
                assert!(!f.pool_file(id).exists());
                assert!(f
                    .conn
                    .external_blob_store()
                    .unwrap()
                    .blob_path(id)
                    .unwrap()
                    .exists());
            }
        }
        assert_eq!(fs::read(unknown).unwrap(), b"preserve");
        let conn = f.open(&last);
        materialize(&conn).unwrap();
        assert_eq!(
            read_attachment(&conn, &f.attachment).unwrap(),
            b"replacement"
        );
    }
}

#[test]
fn foreign_destinations_and_unbounded_directory_are_preserved() {
    let f = Fixture::new();
    for extension in [
        "",
        ".blobs",
        ".backup.json",
        ".retiring",
        ".recovery.opening",
    ] {
        let p = f.path();
        let collision = suffix(&p, extension);
        fs::write(&collision, b"foreign").unwrap();
        assert!(create(&f.conn, &p, FAMILY).is_err());
        assert_eq!(fs::read(collision).unwrap(), b"foreign");
    }
    for n in 0..LIMIT * 8 {
        fs::write(f.parent.join(format!("unknown-{n}")), b"").unwrap();
    }
    assert!(create(&f.conn, &f.path(), FAMILY).is_err());
    assert_eq!(read_attachment(&f.conn, &f.attachment).unwrap(), f.data);
}

#[test]
fn os_family_lease_serializes_independent_connections() {
    let f = Fixture::new();
    let lease = Family::acquire(&f.parent, FAMILY).unwrap();
    let path = f.path();
    let source = f.source.clone();
    let destination = path.clone();
    let (ready, started) = std::sync::mpsc::channel();
    let worker = std::thread::spawn(move || {
        let mut conn = VaultConnection::open(&source).unwrap();
        UnlockService::unlock_with_password(&mut conn, PASSWORD).unwrap();
        ready.send(()).unwrap();
        create(&conn, &destination, FAMILY).unwrap();
    });
    started
        .recv_timeout(std::time::Duration::from_secs(10))
        .unwrap();
    std::thread::sleep(std::time::Duration::from_millis(100));
    assert!(!path.exists());
    drop(lease);
    worker.join().unwrap();
    assert!(path.exists());
}

#[test]
fn below_threshold_ack_leaves_unrelated_material_unread_but_collection_authenticates_it() {
    let f = Fixture::new();
    let pending = f.checkpoint();
    let manifest = suffix(&pending, ".recovery.json");
    let original = fs::read(&manifest).unwrap();
    fs::write(&manifest, b"unreadable pending recovery material").unwrap();
    let mut confirmed = Vec::new();
    for _ in 0..KEEP * 2 {
        let point = f.checkpoint();
        f.acknowledge(&point);
        confirmed.push(point);
    }
    assert_eq!(
        fs::read(&manifest).unwrap(),
        b"unreadable pending recovery material"
    );
    let last = f.checkpoint();
    assert!(acknowledge(&f.conn, &last, FAMILY, &[]).is_err());
    assert!(pending.exists() && last.exists());
    assert!(confirmed.iter().all(|path| path.exists()));
    fs::write(&manifest, original).unwrap();
    f.acknowledge(&last);
    assert_eq!(
        family_members(&f.parent)
            .unwrap()
            .iter()
            .filter(|path| { path.to_string_lossy().ends_with(".recovery.json") })
            .count(),
        KEEP + 1
    );
    let restored = f.open(&pending);
    materialize(&restored).unwrap();
    assert_eq!(read_attachment(&restored, &f.attachment).unwrap(), f.data);
}

#[test]
fn native_open_holds_family_lease_before_authentication_and_rejects_retired_points() {
    let f = Fixture::new();
    let path = f.checkpoint();
    let lease = Family::acquire(&f.parent, FAMILY).unwrap();
    let (entered, observed) = std::sync::mpsc::channel();
    let target = path.clone();
    let worker = std::thread::spawn(move || {
        open_with(&target, |conn| {
            entered.send(()).unwrap();
            UnlockService::unlock_with_password(conn, PASSWORD)?;
            Ok(())
        })
        .unwrap()
    });
    assert!(observed
        .recv_timeout(std::time::Duration::from_millis(100))
        .is_err());
    drop(lease);
    observed
        .recv_timeout(std::time::Duration::from_secs(10))
        .unwrap();
    let conn = worker.join().unwrap();
    assert_eq!(read_attachment(&conn, &f.attachment).unwrap(), f.data);
    drop(conn);
    let retired = f.checkpoint();
    let manifest = suffix(&retired, ".recovery.json");
    fs::rename(&manifest, suffix(&retired, ".retiring")).unwrap();
    let called = std::cell::Cell::new(false);
    assert!(open_with(&retired, |_| {
        called.set(true);
        Ok(())
    })
    .is_err());
    assert!(!called.get());
    assert!(retired.exists());
    let wrong = f.checkpoint();
    assert!(open_with(&wrong, |conn| {
        UnlockService::unlock_with_password(conn, "wrong")?;
        Ok(())
    })
    .is_err());
    assert!(suffix(&wrong, ".recovery.json").exists());
    assert!(!suffix(&wrong, ".blobs").exists());
}

// Executed only by the parent below. Failure injection is compiled out of
// production and deliberately exits without dropping connections/temp paths.
#[test]
fn process_crash_child() {
    let Ok(source) = std::env::var("MDBX_RECOVERY_TEST_SOURCE") else {
        return;
    };
    let destination = PathBuf::from(std::env::var("MDBX_RECOVERY_TEST_DESTINATION").unwrap());
    let phase = std::env::var("MDBX_RECOVERY_TEST_PHASE").unwrap();
    let phase: &'static str = Box::leak(phase.into_boxed_str());
    let mut conn = VaultConnection::open(Path::new(&source)).unwrap();
    UnlockService::unlock_with_password(&mut conn, PASSWORD).unwrap();
    FAILURE.with(|v| v.set(Some(phase)));
    CRASH.with(|v| v.set(true));
    match phase {
        "POOL_VERIFIED" | "MANIFEST_PUBLISHED" | "DATABASE_PUBLISHED" => {
            create(&conn, &destination, FAMILY).unwrap();
        }
        "HYDRATED_BLOBS" | "HYDRATED_MANIFEST" => {
            materialize(&conn).unwrap();
        }
        _ => {
            acknowledge(&conn, &destination, FAMILY, &[]).unwrap();
        }
    }
    panic!("requested crash boundary was not reached");
}

#[test]
fn real_process_exit_at_every_native_boundary_preserves_recoverability() {
    for phase in [
        "POOL_VERIFIED",
        "MANIFEST_PUBLISHED",
        "DATABASE_PUBLISHED",
        "HYDRATED_BLOBS",
        "HYDRATED_MANIFEST",
        "RETIREMENT_PUBLISHED",
        "RETIRED_DATABASE_REMOVED",
        "RETIRED_BLOBS_REMOVED",
    ] {
        let f = Fixture::new();
        let creation = matches!(
            phase,
            "POOL_VERIFIED" | "MANIFEST_PUBLISHED" | "DATABASE_PUBLISHED"
        );
        let hydration = phase.starts_with("HYDRATED");
        let pending = f.checkpoint();
        if !creation && !hydration {
            for _ in 0..KEEP * 2 {
                f.acknowledge(&f.checkpoint());
            }
        }
        let path = if creation { f.path() } else { f.checkpoint() };
        let output = std::process::Command::new(std::env::current_exe().unwrap())
            .args([
                "--exact",
                "recovery_checkpoint::tests::process_crash_child",
                "--nocapture",
                "--test-threads=1",
            ])
            .env(
                "MDBX_RECOVERY_TEST_SOURCE",
                if hydration { &path } else { &f.source },
            )
            .env("MDBX_RECOVERY_TEST_DESTINATION", &path)
            .env("MDBX_RECOVERY_TEST_PHASE", phase)
            .output()
            .unwrap();
        assert_eq!(
            output.status.code(),
            Some(91),
            "{phase}: {}",
            String::from_utf8_lossy(&output.stdout)
        );
        if creation {
            assert_eq!(path.exists(), phase == "DATABASE_PUBLISHED");
        } else if !hydration {
            f.acknowledge(&path);
        }
        if path.exists() {
            let c = f.open(&path);
            materialize(&c).unwrap();
            assert_eq!(read_attachment(&c, &f.attachment).unwrap(), f.data);
        }
        let c = f.open(&pending);
        materialize(&c).unwrap();
        assert_eq!(read_attachment(&c, &f.attachment).unwrap(), f.data);
        assert_eq!(read_attachment(&f.conn, &f.attachment).unwrap(), f.data);
    }
}

#[cfg(unix)]
#[test]
fn symlink_pool_and_manifest_are_never_followed() {
    use std::os::unix::fs::symlink;
    let f = Fixture::new();
    let path = f.checkpoint();
    let manifest = suffix(&path, ".recovery.json");
    let foreign = f._root.path().join("foreign.json");
    fs::rename(&manifest, &foreign).unwrap();
    symlink(&foreign, &manifest).unwrap();
    assert!(materialize(&f.open(&path)).is_err());
    fs::remove_file(&manifest).unwrap();
    fs::rename(&foreign, &manifest).unwrap();
    let pool = f.parent.join(".pool/ciphertext");
    let moved = f.parent.join("ciphertext-moved");
    fs::rename(&pool, &moved).unwrap();
    symlink(&moved, &pool).unwrap();
    assert!(create(&f.conn, &f.path(), FAMILY).is_err());
    assert!(materialize(&f.open(&path)).is_err());
}
