//! Private automatic recovery families. User exports remain complete backups.
//! A checkpoint owns its database and authenticated inventory, and references
//! immutable ciphertext copied into a source-independent, family-owned pool.
use crate::{
    backup::{BackupService, VaultBackupInfo},
    blob_lifecycle::{collect_backup_blob_references, BlobLifecycleLimits},
    blob_store::{EncryptedBlobStore, FileSystemBlobStore},
    connection::VaultConnection,
    error::{StorageError, StorageResult},
};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::{
    collections::{BTreeMap, BTreeSet},
    fs,
    io::{Read, Write},
    path::{Path, PathBuf},
};

const DOMAIN: &[u8] = b"monica-recovery-family-v1";
const LIMIT: usize = 256;
const KEEP: usize = 8;
const MAX_DOCUMENT: u64 = 32 * 1024 * 1024;

#[derive(Serialize, Deserialize, Clone)]
#[serde(deny_unknown_fields)]
struct Checkpoint {
    version: u32,
    vault: String,
    family: String,
    operation: String,
    created: i64,
    database_sha256: String,
    database_bytes: u64,
    content_checkpoint: Vec<u8>,
    blobs: BTreeMap<String, u64>,
}

#[derive(Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
struct Sealed {
    payload: Vec<u8>,
    tag: Vec<u8>,
}

fn invalid(message: &str) -> StorageError {
    StorageError::Validation(message.into())
}
fn suffix(path: &Path, value: &str) -> PathBuf {
    let mut name = path.as_os_str().to_os_string();
    name.push(value);
    PathBuf::from(name)
}
fn regular(path: &Path, directory: bool) -> StorageResult<()> {
    let m = fs::symlink_metadata(path)?;
    #[cfg(windows)]
    {
        use std::os::windows::fs::MetadataExt;
        if m.file_attributes() & 0x400 != 0 {
            return Err(invalid("recovery reparse point is not permitted"));
        }
    }
    if m.file_type().is_symlink() || (directory && !m.is_dir()) || (!directory && !m.is_file()) {
        return Err(invalid("recovery path is not a regular owned member"));
    }
    Ok(())
}
fn exists(path: &Path) -> StorageResult<bool> {
    match fs::symlink_metadata(path) {
        Ok(_) => Ok(true),
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(false),
        Err(e) => Err(e.into()),
    }
}
fn absent(path: &Path) -> StorageResult<()> {
    if exists(path)? {
        return Err(invalid("recovery destination already exists"));
    }
    Ok(())
}
fn sync_directory(path: &Path) -> StorageResult<()> {
    regular(path, true)?;
    #[cfg(not(windows))]
    fs::File::open(path)?.sync_all()?;
    // Windows publications below use same-volume WRITE_THROUGH. This is not
    // certification of directory durability after physical power loss.
    Ok(())
}
fn digest(path: &Path) -> StorageResult<String> {
    regular(path, false)?;
    let mut input = fs::File::open(path)?;
    let mut hash = Sha256::new();
    let mut buffer = [0u8; 65536];
    loop {
        let n = input.read(&mut buffer)?;
        if n == 0 {
            break;
        }
        hash.update(&buffer[..n]);
    }
    Ok(format!("{:x}", hash.finalize()))
}
fn publish(source: &Path, target: &Path) -> StorageResult<()> {
    regular(source, false)?;
    absent(target)?;
    #[cfg(windows)]
    {
        use std::os::windows::ffi::OsStrExt;
        #[link(name = "kernel32")]
        extern "system" {
            fn MoveFileExW(from: *const u16, to: *const u16, flags: u32) -> i32;
        }
        let from: Vec<_> = source.as_os_str().encode_wide().chain(Some(0)).collect();
        let to: Vec<_> = target.as_os_str().encode_wide().chain(Some(0)).collect();
        // No REPLACE_EXISTING and no cross-volume copy fallback.
        if unsafe { MoveFileExW(from.as_ptr(), to.as_ptr(), 8) } == 0 {
            return Err(std::io::Error::last_os_error().into());
        }
    }
    #[cfg(not(windows))]
    {
        if let Err(error) =
            tempfile::TempPath::try_from_path(source.to_path_buf())?.persist_noclobber(target)
        {
            // This primitive also moves durable checkpoint markers. On failure
            // keep the original; dropping TempPath would silently unlink it.
            error.path.keep().map_err(|e| StorageError::Io(e.error))?;
            return Err(StorageError::Io(error.error));
        }
    }
    sync_directory(
        target
            .parent()
            .ok_or_else(|| invalid("missing recovery parent"))?,
    )
}
fn encode(conn: &VaultConnection, domain: &[u8], payload: Vec<u8>) -> StorageResult<Vec<u8>> {
    let key = &conn
        .keyring()
        .ok_or_else(|| invalid("recovery requires unlock"))?
        .integrity_subkey;
    let tag = mdbx_crypto::integrity::hmac_sha256(key, &[DOMAIN, domain, &payload])?;
    let encoded = serde_json::to_vec(&Sealed { payload, tag })
        .map_err(|_| invalid("cannot encode recovery record"))?;
    if encoded.len() as u64 > MAX_DOCUMENT {
        return Err(invalid("recovery record is too large"));
    }
    Ok(encoded)
}
fn decode(conn: &VaultConnection, domain: &[u8], path: &Path) -> StorageResult<Vec<u8>> {
    regular(path, false)?;
    if fs::metadata(path)?.len() > MAX_DOCUMENT {
        return Err(invalid("recovery record is too large"));
    }
    let sealed: Sealed = serde_json::from_reader(fs::File::open(path)?.take(MAX_DOCUMENT + 1))
        .map_err(|_| invalid("invalid recovery record"))?;
    let key = &conn
        .keyring()
        .ok_or_else(|| invalid("recovery requires unlock"))?
        .integrity_subkey;
    mdbx_crypto::integrity::verify_hmac_sha256(
        key,
        &[DOMAIN, domain, &sealed.payload],
        &sealed.tag,
    )?;
    Ok(sealed.payload)
}
fn write_new(path: &Path, bytes: &[u8]) -> StorageResult<()> {
    absent(path)?;
    let mut temporary =
        tempfile::NamedTempFile::new_in(path.parent().ok_or_else(|| invalid("missing parent"))?)?;
    temporary.write_all(bytes)?;
    temporary.as_file().sync_all()?;
    publish(temporary.path(), path)
}
fn validate_family(family: &str) -> StorageResult<()> {
    crate::blob_store::validate_blob_id(family)
}
fn checkpoint_path(destination: &Path) -> StorageResult<(PathBuf, String)> {
    let parent = destination
        .parent()
        .ok_or_else(|| invalid("missing recovery parent"))?;
    for ancestor in parent.ancestors() {
        regular(ancestor, true)?;
    }
    if parent
        .parent()
        .and_then(Path::file_name)
        .and_then(|s| s.to_str())
        != Some(".monica-mdbx-recovery")
    {
        return Err(invalid(
            "checkpoint is outside the private recovery directory",
        ));
    }
    validate_family(
        parent
            .file_name()
            .and_then(|s| s.to_str())
            .ok_or_else(|| invalid("invalid family directory"))?,
    )?;
    let name = destination
        .file_name()
        .and_then(|s| s.to_str())
        .ok_or_else(|| invalid("invalid checkpoint name"))?;
    let operation = name
        .strip_suffix(".mdbx")
        .ok_or_else(|| invalid("invalid checkpoint suffix"))?;
    if uuid::Uuid::parse_str(operation)
        .map(|id| id.to_string())
        .ok()
        .as_deref()
        != Some(operation)
    {
        return Err(invalid("invalid checkpoint operation"));
    }
    Ok((fs::canonicalize(parent)?.join(name), operation.into()))
}

struct Family {
    root: PathBuf,
    pool: FileSystemBlobStore,
    _lease: rusqlite::Connection,
}
impl Family {
    fn acquire(parent: &Path, family: &str) -> StorageResult<Self> {
        validate_family(family)?;
        if parent.file_name().and_then(|s| s.to_str()) != Some(family) {
            return Err(invalid("recovery family directory mismatch"));
        }
        let root = parent.join(".pool");
        match fs::create_dir(&root) {
            Ok(()) => (),
            Err(e) if e.kind() == std::io::ErrorKind::AlreadyExists => (),
            Err(e) => return Err(e.into()),
        }
        regular(&root, true)?;
        sync_directory(parent)?;
        let lock = root.join("lease.sqlite");
        for sidecar in ["", "-journal", "-wal", "-shm"] {
            let path = suffix(&lock, sidecar);
            if exists(&path)? {
                regular(&path, false)?;
            }
        }
        // Payload-free SQLite lease gives all supported platforms an OS lock;
        // crash releases it. It never contains vault data or credentials.
        let lease = rusqlite::Connection::open(&lock)?;
        lease.busy_timeout(std::time::Duration::from_secs(10))?;
        lease.execute_batch("PRAGMA journal_mode=DELETE; BEGIN EXCLUSIVE;")?;
        regular(&lock, false)?;
        sync_directory(&root)?;
        Ok(Self {
            pool: FileSystemBlobStore::new(root.join("ciphertext")),
            root,
            _lease: lease,
        })
    }
    fn check_blob_directories(&self, id: &str) -> StorageResult<()> {
        let path = self.pool.blob_path(id)?;
        for directory in [
            self.pool.root(),
            path.parent()
                .and_then(Path::parent)
                .ok_or_else(|| invalid("invalid blob path"))?,
            path.parent().ok_or_else(|| invalid("invalid blob path"))?,
        ] {
            regular(directory, true)?;
        }
        Ok(())
    }
    fn verify_blobs(&self, document: &Checkpoint) -> StorageResult<()> {
        for (id, bytes) in &document.blobs {
            self.check_blob_directories(id)?;
            if verify_blob(&self.pool.blob_path(id)?, id, *bytes)? != *bytes {
                return Err(invalid("recovery blob length mismatch"));
            }
        }
        Ok(())
    }
}

fn verify_blob(path: &Path, id: &str, maximum: u64) -> StorageResult<u64> {
    regular(path, false)?;
    let size = fs::metadata(path)?.len();
    if size > maximum || digest(path)? != id || fs::metadata(path)?.len() != size {
        return Err(invalid("recovery ciphertext differs"));
    }
    Ok(size)
}

// Create each directory only after checking its parent, including Windows
// junctions. Do not follow a pre-existing reparse point while creating children.
fn prepare_blob_path(store: &FileSystemBlobStore, id: &str) -> StorageResult<()> {
    let path = store.blob_path(id)?;
    for directory in [
        store.root(),
        path.parent()
            .and_then(Path::parent)
            .ok_or_else(|| invalid("invalid blob path"))?,
        path.parent().ok_or_else(|| invalid("invalid blob path"))?,
    ] {
        regular(
            directory
                .parent()
                .ok_or_else(|| invalid("missing blob parent"))?,
            true,
        )?;
        match fs::create_dir(directory) {
            Ok(()) => (),
            Err(e) if e.kind() == std::io::ErrorKind::AlreadyExists => (),
            Err(e) => return Err(e.into()),
        }
        regular(directory, true)?;
    }
    if exists(&path)? {
        regular(&path, false)?;
    }
    Ok(())
}

fn family_members(parent: &Path) -> StorageResult<Vec<PathBuf>> {
    let paths = fs::read_dir(parent)?
        .take(LIMIT * 8 + 1)
        .map(|r| r.map(|e| e.path()))
        .collect::<Result<Vec<_>, _>>()?;
    if paths.len() > LIMIT * 8 {
        return Err(invalid(
            "recovery directory limit reached; preserve pending materials",
        ));
    }
    Ok(paths)
}

fn validate_document(conn: &VaultConnection, d: &Checkpoint, family: &str) -> StorageResult<()> {
    validate_family(&d.family)?;
    validate_family(&d.database_sha256)?;
    if d.version != 1
        || d.family != family
        || d.vault != conn.vault_id()?
        || d.blobs.len() > 250_000
        || uuid::Uuid::parse_str(&d.operation)
            .map(|id| id.to_string())
            .ok()
            .as_deref()
            != Some(&d.operation)
        || d.database_bytes == 0
        || d.content_checkpoint.len() > 4096
    {
        return Err(invalid("checkpoint identity mismatch"));
    }
    for (id, size) in &d.blobs {
        crate::blob_store::validate_blob_id(id)?;
        if *size == 0 || usize::try_from(*size).is_err() {
            return Err(invalid("invalid checkpoint blob size"));
        }
    }
    Ok(())
}

fn read_document(conn: &VaultConnection, path: &Path, family: &str) -> StorageResult<Checkpoint> {
    let bytes = decode(conn, b"checkpoint", path)?;
    let d: Checkpoint =
        serde_json::from_slice(&bytes).map_err(|_| invalid("invalid checkpoint document"))?;
    validate_document(conn, &d, family)?;
    let filename = path
        .file_name()
        .and_then(|s| s.to_str())
        .ok_or_else(|| invalid("invalid checkpoint path"))?;
    if filename != format!("{}.mdbx.recovery.json", d.operation)
        && filename != format!("{}.mdbx.retiring", d.operation)
    {
        return Err(invalid("checkpoint operation mismatch"));
    }
    Ok(d)
}

/// Full independent DB plus family ciphertext, without per-checkpoint blob copies.
pub fn create(
    conn: &VaultConnection,
    destination: &Path,
    family: &str,
) -> StorageResult<VaultBackupInfo> {
    let (destination, operation) = checkpoint_path(destination)?;
    let parent = destination
        .parent()
        .ok_or_else(|| invalid("missing recovery parent"))?;
    let store = Family::acquire(parent, family)?;
    // Crashes may leave staging directories. They are recovery material, not
    // automatically disposable. Bound admission instead of deleting unknowns.
    if family_members(&store.root)?.len() > LIMIT {
        return Err(invalid(
            "recovery staging limit reached; preserve unfinished materials",
        ));
    }
    for suffix_value in [
        "",
        ".blobs",
        ".recovery.json",
        ".backup.json",
        ".recovery.acked",
        ".recovery.opening",
        ".recovery.materialized",
        ".retiring",
        "-wal",
        "-shm",
    ] {
        absent(&suffix(&destination, suffix_value))?;
    }
    if family_members(parent)?
        .iter()
        .filter(|p| p.to_string_lossy().ends_with(".recovery.json"))
        .count()
        >= LIMIT
    {
        return Err(invalid(
            "recovery directory limit reached; preserve pending materials",
        ));
    }
    let staging = tempfile::tempdir_in(&store.root)?;
    let database = staging.path().join("database");
    let (info, document) = conn.with_read_transaction(|| {
        let inventory = collect_backup_blob_references(conn, BlobLifecycleLimits::default())?;
        let source = conn.external_blob_store()?;
        let mut blobs = BTreeMap::new();
        let mut directories = BTreeSet::new();
        for (id, maximum) in inventory.blobs {
            let source_file = source.blob_path(&id)?;
            for p in [
                source.root(),
                source_file
                    .parent()
                    .and_then(Path::parent)
                    .ok_or_else(|| invalid("invalid source blob path"))?,
                source_file
                    .parent()
                    .ok_or_else(|| invalid("invalid source blob path"))?,
            ] {
                regular(p, true)?;
            }
            let target = store.pool.blob_path(&id)?;
            let size;
            if exists(&target)? {
                store.check_blob_directories(&id)?;
                size = verify_blob(&source_file, &id, maximum as u64)?;
                if verify_blob(&target, &id, maximum as u64)? != size {
                    return Err(invalid("recovery ciphertext mismatch"));
                }
            } else {
                let bytes = source.get(&id, maximum)?;
                size = bytes.len() as u64;
                prepare_blob_path(&store.pool, &id)?;
                store.pool.put(&id, &bytes)?;
                if verify_blob(&target, &id, maximum as u64)? != size {
                    return Err(invalid("recovery ciphertext mismatch"));
                }
                for p in [
                    target.parent(),
                    target.parent().and_then(Path::parent),
                    Some(store.pool.root()),
                ]
                .into_iter()
                .flatten()
                {
                    directories.insert(p.to_path_buf());
                }
            }
            blobs.insert(id, size);
        }
        // Children before their parents; reconfirm barriers even after a prior
        // interrupted creation, including reuse of existing pool members.
        for (id, _) in &blobs {
            let p = store.pool.blob_path(id)?;
            directories.insert(
                p.parent()
                    .ok_or_else(|| invalid("invalid blob path"))?
                    .to_path_buf(),
            );
            directories.insert(
                p.parent()
                    .and_then(Path::parent)
                    .ok_or_else(|| invalid("invalid blob path"))?
                    .to_path_buf(),
            );
        }
        if !blobs.is_empty() {
            directories.insert(store.pool.root().to_path_buf());
        }
        for p in directories.iter().rev() {
            sync_directory(p)?;
        }
        sync_directory(&store.root)?;
        let info = BackupService::create_portable_copy(conn, &database)?;
        let document = Checkpoint {
            version: 1,
            vault: info.vault_id.clone(),
            family: family.into(),
            operation,
            created: chrono::Utc::now().timestamp_millis(),
            database_sha256: digest(&database)?,
            database_bytes: info.file_size_bytes,
            content_checkpoint: crate::vault_content_manifest::VaultContentManifestService::issue(
                conn,
            )?,
            blobs,
        };
        Ok((info, document))
    })?;
    boundary("POOL_VERIFIED")?;
    let manifest = suffix(&destination, ".recovery.json");
    validate_document(conn, &document, family)?;
    write_new(
        &manifest,
        &encode(
            conn,
            b"checkpoint",
            serde_json::to_vec(&document).map_err(|_| invalid("cannot encode checkpoint"))?,
        )?,
    )?;
    // On interruption a manifest without its DB remains unacknowledged. No
    // native business write occurs until this call and journal prepare succeed.
    boundary("MANIFEST_PUBLISHED")?;
    publish(&database, &destination)?;
    boundary("DATABASE_PUBLISHED")?;
    Ok(info)
}

/// Called explicitly after password/key authentication, before a KMP session
/// exposes an automatic checkpoint. Hydration makes a normal complete copy;
/// the original live vault is never required and sibling checkpoints are untouched.
pub fn materialize(conn: &VaultConnection) -> StorageResult<()> {
    materialize_locked(conn, None)
}

// Lock before SQLite open/KDF, so collection cannot unlink the DB or its blobs
// between authentication and materialization. A missing marker inside the private
// family is not permission to return a partially collected database handle.
fn lease_for_open(path: &Path) -> StorageResult<Option<Family>> {
    let private = path
        .parent()
        .and_then(Path::parent)
        .and_then(Path::file_name)
        .and_then(|s| s.to_str())
        == Some(".monica-mdbx-recovery");
    if !private && !exists(&suffix(path, ".recovery.json"))? {
        return Ok(None);
    }
    let (path, _) = checkpoint_path(path)?;
    let parent = path
        .parent()
        .ok_or_else(|| invalid("missing checkpoint parent"))?;
    let family = parent
        .file_name()
        .and_then(|s| s.to_str())
        .ok_or_else(|| invalid("invalid family"))?;
    let lease = Family::acquire(parent, family)?;
    regular(&path, false)?;
    if exists(&suffix(&path, ".retiring"))?
        || (!exists(&suffix(&path, ".recovery.json"))?
            && !exists(&suffix(&path, ".recovery.materialized"))?)
    {
        return Err(invalid("checkpoint is incomplete or retired"));
    }
    Ok(Some(lease))
}

/// Standard vault open plus serialized automatic-checkpoint authentication and
/// materialization. Authentication errors retain all recovery materials.
pub fn open_with(
    path: &Path,
    authenticate: impl FnOnce(&mut VaultConnection) -> StorageResult<()>,
) -> StorageResult<VaultConnection> {
    let lease = lease_for_open(path)?;
    let mut conn = VaultConnection::open(path)?;
    authenticate(&mut conn)?;
    materialize_locked(&conn, lease)?;
    Ok(conn)
}

fn materialize_locked(conn: &VaultConnection, lease: Option<Family>) -> StorageResult<()> {
    let source: String = conn.inner().query_row(
        "SELECT file FROM pragma_database_list WHERE name='main'",
        [],
        |r| r.get(0),
    )?;
    let source = Path::new(&source);
    let manifest = suffix(source, ".recovery.json");
    if !exists(&manifest)? {
        return Ok(());
    }
    let (source, _) = checkpoint_path(source)?;
    let raw = decode(conn, b"checkpoint", &manifest)?;
    let identity: Checkpoint =
        serde_json::from_slice(&raw).map_err(|_| invalid("invalid checkpoint"))?;
    let parent = source
        .parent()
        .ok_or_else(|| invalid("missing recovery parent"))?;
    let store = match lease {
        Some(lease) => {
            if lease.root != parent.join(".pool") {
                return Err(invalid("checkpoint open lease mismatch"));
            }
            lease
        }
        None => Family::acquire(parent, &identity.family)?,
    };
    let document = read_document(conn, &manifest, &identity.family)?;
    conn.with_read_transaction(|| {
        crate::vault_content_manifest::VaultContentManifestService::verify(
            conn,
            &document.content_checkpoint,
        )?;
        let inventory = collect_backup_blob_references(conn, BlobLifecycleLimits::default())?;
        if inventory.blobs.len() != document.blobs.len()
            || inventory.blobs.keys().ne(document.blobs.keys())
            || inventory
                .blobs
                .iter()
                .any(|(id, maximum)| document.blobs[id] > *maximum as u64)
        {
            return Err(invalid("checkpoint reference mismatch"));
        }
        store.verify_blobs(&document)?;
        let opening = suffix(&source, ".recovery.opening");
        let companion = suffix(&source, ".blobs");
        absent(&suffix(&source, ".recovery.materialized"))?;
        if exists(&opening)? {
            if decode(conn, b"opening", &opening)? != raw {
                return Err(invalid("checkpoint hydration identity mismatch"));
            }
        } else {
            absent(&companion)?;
            write_new(&opening, &encode(conn, b"opening", raw.clone())?)?;
        }
        let target = FileSystemBlobStore::new(&companion);
        for (id, bytes) in &document.blobs {
            let maximum = usize::try_from(*bytes).map_err(|_| invalid("blob too large"))?;
            prepare_blob_path(&target, id)?;
            target.put(id, &store.pool.get(id, maximum)?)?;
            if target.get(id, maximum)?.len() as u64 != *bytes {
                return Err(invalid("hydrated ciphertext mismatch"));
            }
            let file = target.blob_path(id)?;
            for p in [
                file.parent(),
                file.parent().and_then(Path::parent),
                Some(target.root()),
            ]
            .into_iter()
            .flatten()
            {
                sync_directory(p)?;
            }
        }
        boundary("HYDRATED_BLOBS")?;
        crate::complete_backup::seal_materialized_copy(conn, &source)?;
        sync_directory(parent)?;
        boundary("HYDRATED_MANIFEST")?;
        let opened = suffix(&source, ".recovery.materialized");
        publish(&manifest, &opened)?;
        fs::remove_file(opening)?;
        sync_directory(parent)?;
        Ok(())
    })
}

/// Exact terminal ACK is supplied only by the authorized source journal. Keep
/// every unacknowledged checkpoint, legacy backup and independently opened copy.
pub fn acknowledge(
    conn: &VaultConnection,
    destination: &Path,
    family: &str,
    pending: &[String],
) -> StorageResult<()> {
    let manifest = suffix(destination, ".recovery.json");
    // Old journals predate family checkpoints. Their complete backups are never
    // candidates for the new retention mechanism.
    if !destination.parent().is_some_and(|p| p.exists()) {
        return Ok(());
    }
    let (destination, _) = checkpoint_path(destination)?;
    let parent = destination
        .parent()
        .ok_or_else(|| invalid("missing recovery parent"))?;
    let store = Family::acquire(parent, family)?;
    if exists(&manifest)? {
        let document = read_document(conn, &manifest, family)?;
        let acknowledgement = suffix(&destination, ".recovery.acked");
        let identity = serde_json::to_vec(&document).map_err(|_| invalid("invalid checkpoint"))?;
        if exists(&acknowledgement)? {
            if decode(conn, b"acked", &acknowledgement)? != identity {
                return Err(invalid("checkpoint ACK mismatch"));
            }
        } else {
            write_new(&acknowledgement, &encode(conn, b"acked", identity)?)?;
        }
    }
    maintain(conn, parent, family, pending, &store)
}

fn maintain(
    conn: &VaultConnection,
    parent: &Path,
    family: &str,
    pending: &[String],
    store: &Family,
) -> StorageResult<()> {
    let paths = family_members(parent)?;
    // Count only to decide whether maintenance can possibly delete anything.
    // Untrusted names may overcount and trigger full validation, never authorize
    // retirement. Below the threshold there is no need to read every historical
    // inventory on every ACK. Interrupted retirement always resumes validation.
    let mut acknowledged_names = 0;
    let mut has_retirement = false;
    for path in &paths {
        if let Some(name) = path.file_name().and_then(|name| name.to_str()) {
            acknowledged_names += usize::from(name.ends_with(".recovery.acked"));
            has_retirement |= name.ends_with(".retiring");
        }
    }
    if acknowledged_names <= KEEP * 2 && !has_retirement {
        return Ok(());
    }
    let mut checkpoints = BTreeMap::new();
    let mut tombstones = BTreeMap::new();
    for path in &paths {
        let name = path
            .file_name()
            .and_then(|v| v.to_str())
            .ok_or_else(|| invalid("invalid recovery member"))?;
        if name.ends_with(".recovery.json") {
            let d = read_document(conn, path, family)?;
            checkpoints.insert(d.operation.clone(), d);
        } else if name.ends_with(".retiring") {
            // Separate authentication domain proves this was an accepted GC
            // decision, not an unacknowledged manifest renamed by an attacker.
            let bytes = decode(conn, b"retiring", path)?;
            let d: Checkpoint =
                serde_json::from_slice(&bytes).map_err(|_| invalid("invalid retirement record"))?;
            validate_document(conn, &d, family)?;
            if name != format!("{}.mdbx.retiring", d.operation) {
                return Err(invalid("retirement identity mismatch"));
            }
            if pending.contains(&d.operation) {
                return Err(invalid("retirement conflicts with pending operation"));
            }
            tombstones.insert(d.operation.clone(), d);
        }
    }
    if checkpoints.len() + tombstones.len() > LIMIT * 2 {
        return Err(invalid("recovery checkpoint limit reached"));
    }
    for (id, d) in &tombstones {
        if let Some(original) = checkpoints.remove(id) {
            if serde_json::to_vec(&original).ok() != serde_json::to_vec(d).ok() {
                return Err(invalid("retirement checkpoint differs"));
            }
        }
    }
    let mut terminal = Vec::new();
    for (id, d) in &checkpoints {
        let ack = parent.join(format!("{id}.mdbx.recovery.acked"));
        if exists(&ack)? {
            if decode(conn, b"acked", &ack)?
                != serde_json::to_vec(d).map_err(|_| invalid("invalid checkpoint"))?
            {
                return Err(invalid("checkpoint ACK differs"));
            }
            if !pending.contains(id) {
                terminal.push(d);
            }
        }
    }
    if terminal.len() <= KEEP * 2 && tombstones.is_empty() {
        return Ok(());
    }
    terminal.sort_by(|a, b| (b.created, &b.operation).cmp(&(a.created, &a.operation)));
    let new_retired: BTreeSet<_> = if terminal.len() > KEEP * 2 {
        terminal
            .iter()
            .skip(KEEP)
            .map(|d| d.operation.clone())
            .collect()
    } else {
        BTreeSet::new()
    };
    let mut retained_blobs = BTreeMap::new();
    let mut retired_blobs = BTreeSet::new();
    // Authenticate inventories and verify every survivor BEFORE deleting any
    // member. Verify each distinct ciphertext once, not once per checkpoint.
    for (id, d) in &checkpoints {
        let db = parent.join(format!("{id}.mdbx"));
        if digest(&db)? != d.database_sha256 || fs::metadata(&db)?.len() != d.database_bytes {
            return Err(invalid("checkpoint database changed; retained"));
        }
        if new_retired.contains(id) {
            retired_blobs.extend(d.blobs.keys().cloned());
        } else {
            for (blob, bytes) in &d.blobs {
                if retained_blobs
                    .insert(blob.clone(), *bytes)
                    .is_some_and(|prior| prior != *bytes)
                {
                    return Err(invalid("conflicting recovery blob lengths"));
                }
            }
        }
    }
    for (id, d) in &tombstones {
        let db = parent.join(format!("{id}.mdbx"));
        if exists(&db)? && digest(&db)? != d.database_sha256 {
            return Err(invalid("retiring database changed; retained"));
        }
        retired_blobs.extend(d.blobs.keys().cloned());
    }
    for (id, bytes) in &retained_blobs {
        store.check_blob_directories(id)?;
        if verify_blob(&store.pool.blob_path(id)?, id, *bytes)? != *bytes {
            return Err(invalid("survivor ciphertext differs"));
        }
    }
    for id in new_retired.iter().chain(tombstones.keys()) {
        let db = parent.join(format!("{id}.mdbx"));
        for extension in [
            ".blobs",
            ".recovery.opening",
            ".recovery.materialized",
            ".backup.json",
            "-wal",
            "-shm",
        ] {
            if exists(&suffix(&db, extension))? {
                return Err(invalid("checkpoint in use; retained"));
            }
        }
    }
    for id in new_retired {
        let d = checkpoints
            .remove(&id)
            .ok_or_else(|| invalid("missing retirement candidate"))?;
        let db = parent.join(format!("{id}.mdbx"));
        write_new(
            &suffix(&db, ".retiring"),
            &encode(
                conn,
                b"retiring",
                serde_json::to_vec(&d).map_err(|_| invalid("invalid checkpoint"))?,
            )?,
        )?;
        tombstones.insert(id, d);
        boundary("RETIREMENT_PUBLISHED")?;
    }
    for id in tombstones.keys() {
        let db = parent.join(format!("{id}.mdbx"));
        for path in [
            suffix(&db, ".recovery.json"),
            db.clone(),
            suffix(&db, ".recovery.acked"),
        ] {
            if exists(&path)? {
                regular(&path, false)?;
                fs::remove_file(path)?;
            }
        }
        sync_directory(parent)?;
        boundary("RETIRED_DATABASE_REMOVED")?;
    }
    for id in retired_blobs {
        if retained_blobs.contains_key(&id) {
            continue;
        }
        let file = store.pool.blob_path(&id)?;
        if exists(&file)? {
            store.check_blob_directories(&id)?;
            // Never remove a replaced/corrupt unknown file, even at a known name.
            if digest(&file)? != id {
                return Err(invalid("retired ciphertext changed; retained"));
            }
            fs::remove_file(&file)?;
            sync_directory(
                file.parent()
                    .ok_or_else(|| invalid("missing blob parent"))?,
            )?;
        }
    }
    boundary("RETIRED_BLOBS_REMOVED")?;
    for id in tombstones.keys() {
        fs::remove_file(parent.join(format!("{id}.mdbx.retiring")))?;
    }
    sync_directory(parent)
}

#[cfg(test)]
thread_local! {
    static FAILURE: std::cell::Cell<Option<&'static str>> = const { std::cell::Cell::new(None) };
    static CRASH: std::cell::Cell<bool> = const { std::cell::Cell::new(false) };
}
fn boundary(_phase: &'static str) -> StorageResult<()> {
    #[cfg(test)]
    if FAILURE.with(|v| v.get() == Some(_phase)) {
        if CRASH.with(|v| v.get()) {
            std::process::exit(91);
        }
        return Err(invalid("injected checkpoint failure"));
    }
    Ok(())
}

#[cfg(test)]
mod tests;
