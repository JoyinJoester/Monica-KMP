//! Import legacy data into a new desktop profile. Never open the source with the
//! writable vault API, restore old bearer grants, or remove source files.
use crate::{config::{self, Config, ConfigStore}, credentials::VaultCredentials, error::{GatewayError as E, Result}, sync::Snapshot};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::{collections::BTreeMap, fs::{self, File, OpenOptions}, io::Read, path::{Component, Path, PathBuf}};
use zeroize::Zeroizing;

const SIDECARS: &[&str] = &["preferences.json", "webdav.json", "device.json", "sync.json", "usage.json", "operations.json", "audit.jsonl", "browser-receipts.json"];
const MAX_BYTES: u64 = 64 * 1024 * 1024;

/// Refuse junctions as well as symbolic links, including every existing ancestor.
pub(crate) fn regular_path(path: &Path) -> Result<()> {
    if !path.is_absolute() || path.components().any(|c| matches!(c, Component::ParentDir)) { return Err(E::InvalidConfig); }
    for ancestor in path.ancestors() {
        match fs::symlink_metadata(ancestor) {
            Ok(m) => {
                #[cfg(windows)]
                { use std::os::windows::fs::MetadataExt; if m.file_attributes() & 0x400 != 0 { return Err(E::InvalidConfig); } }
                if m.file_type().is_symlink() { return Err(E::InvalidConfig); }
            }
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => {},
            Err(_) => return Err(E::StateUnavailable),
        }
    }
    Ok(())
}

fn digest(path: &Path) -> Result<String> {
    regular_path(path)?;
    let mut f = File::open(path).map_err(|_| E::StateUnavailable)?;
    if !f.metadata().is_ok_and(|m| m.is_file()) { return Err(E::InvalidConfig); }
    let mut h = Sha256::new(); let mut buf = [0; 65536];
    loop { let n = f.read(&mut buf).map_err(|_| E::StateUnavailable)?; if n == 0 { break; } h.update(&buf[..n]); }
    Ok(hex::encode(h.finalize()))
}

fn inventory(path: &Path, result: &mut BTreeMap<PathBuf,String>, total: &mut u64) -> Result<()> {
    regular_path(path)?;
    let m = match fs::symlink_metadata(path) { Ok(m) => m, Err(e) if e.kind() == std::io::ErrorKind::NotFound => return Ok(()), Err(_) => return Err(E::StateUnavailable) };
    if result.len() >= 10000 { return Err(E::ResponseTooLarge); }
    if m.is_dir() {
        for e in fs::read_dir(path).map_err(|_| E::StateUnavailable)? { inventory(&e.map_err(|_| E::StateUnavailable)?.path(),result,total)?; }
    } else if m.is_file() {
        *total = total.checked_add(m.len()).ok_or(E::ResponseTooLarge)?;
        if *total > MAX_BYTES { return Err(E::ResponseTooLarge); }
        result.insert(path.to_owned(),digest(path)?);
    } else { return Err(E::InvalidConfig); }
    Ok(())
}

fn blob_fingerprint(vault: &Path) -> Result<BTreeMap<PathBuf,String>> {
    let root = PathBuf::from(format!("{}.blobs",vault.display()));
    let mut files = BTreeMap::new();
    // Blob trees use the native transfer limits, not the small sidecar budget.
    fn walk(root: &Path, path: &Path, result: &mut BTreeMap<PathBuf,String>, bytes: &mut u64) -> Result<()> {
        regular_path(path)?;
        if !path.exists() { return Ok(()); }
        let metadata = fs::symlink_metadata(path).map_err(|_|E::StateUnavailable)?;
        if metadata.is_dir() {
            for entry in fs::read_dir(path).map_err(|_|E::StateUnavailable)? {
                walk(root,&entry.map_err(|_|E::StateUnavailable)?.path(),result,bytes)?;
            }
        } else if metadata.is_file() {
            *bytes=bytes.checked_add(metadata.len()).ok_or(E::ResponseTooLarge)?;
            if *bytes>4*1024*1024*1024 || result.len()>=100_000 { return Err(E::ResponseTooLarge); }
            result.insert(path.strip_prefix(root).map_err(|_|E::InvalidConfig)?.to_owned(),digest(path)?);
        } else { return Err(E::InvalidConfig); }
        Ok(())
    }
    walk(&root,&root,&mut files,&mut 0)?;
    Ok(files)
}

fn configs(store: &ConfigStore) -> Result<Vec<(String,Config)>> {
    regular_path(&store.path)?;
    let mut items: Vec<(String, Config)> = vec![("current".into(),store.load()?)];
    let history = store.path.with_extension("history"); regular_path(&history)?;
    if history.exists() {
        for e in fs::read_dir(history).map_err(|_| E::StateUnavailable)? {
            let p = e.map_err(|_| E::StateUnavailable)?.path(); regular_path(&p)?;
            let id = p.file_stem().and_then(|s| s.to_str()).ok_or(E::InvalidConfig)?;
            if p.extension().is_none_or(|s| s != "json") || uuid::Uuid::parse_str(id).is_err() || items.len() >= 2049 { return Err(E::InvalidConfig); }
            let c: Config = config::read_json(&p,256*1024)?; c.validate()?; items.push((id.into(),c));
        }
    }
    items.sort_by(|a,b| a.0.cmp(&b.0));
    for (_,c) in &items { regular_path(&c.vault)?; regular_path(&PathBuf::from(format!("{}.blobs",c.vault.display())))?; }
    Ok(items)
}

fn files(store: &ConfigStore) -> Result<BTreeMap<PathBuf,String>> {
    let mut map = BTreeMap::new(); let mut total = 0;
    inventory(&store.path,&mut map,&mut total)?;
    for ext in SIDECARS.iter().copied().chain(["history","sync"]) { inventory(&store.path.with_extension(ext),&mut map,&mut total)?; }
    Ok(map)
}

#[derive(Serialize)]
pub struct Preview { pub fingerprint: String, pub databases: Vec<Database>, pub broker_running: bool, pub grants: usize }
#[derive(Serialize)]
pub struct Database { pub id: String, pub name: String, pub path: PathBuf }
pub fn inspect(path: PathBuf) -> Result<Preview> {
    let store = ConfigStore::new(path); let configs = configs(&store)?;
    let bytes = serde_json::to_vec(&files(&store)?).map_err(|_| E::InvalidConfig)?;
    let grants = configs.iter().map(|(_,c)|c.grants.len()).sum();
    Ok(Preview { fingerprint: hex::encode(Sha256::digest(bytes)), broker_running: store.broker_running()?, grants,
        databases: configs.into_iter().map(|(id,c)| Database { name:c.database_name.unwrap_or_else(||c.vault.file_stem().unwrap_or_default().to_string_lossy().into()),id,path:c.vault }).collect() })
}

#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
pub struct ImportInput { pub fingerprint: String, pub credentials: BTreeMap<String,Credential> }
#[derive(Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Credential { pub password: Zeroizing<String>, pub key_file: Option<PathBuf> }

fn exclusive(store: &ConfigStore, ext: &str) -> Result<File> {
    let p = store.path.with_extension(ext); regular_path(&p)?;
    let f = OpenOptions::new().read(true).write(true).create(true).truncate(false).open(&p).map_err(|_| E::StateUnavailable)?;
    config::private_file(&p)?; f.try_lock().map_err(|_| E::BrokerBusy)?; Ok(f)
}

pub fn import(source: PathBuf, destination: PathBuf, input: ImportInput) -> Result<serde_json::Value> {
    regular_path(&source)?; regular_path(&destination)?;
    if destination.exists() || !destination.parent().is_some_and(Path::is_dir) { return Err(E::InvalidConfig); }
    let store = ConfigStore::new(source);
    // All legacy mutation paths take one of these locks. Never wait on an active old service.
    let _broker = exclusive(&store,"broker-lock")?;
    let _config = exclusive(&store,"config-lock")?;
    let _receipts = exclusive(&store,"browser-receipts-lock")?;
    let preview = inspect(store.path.clone())?;
    if preview.fingerprint != input.fingerprint { return Err(E::ObjectChanged); }
    let before = files(&store)?; let configs = configs(&store)?;
    if input.credentials.len() != configs.len() { return Err(E::InvalidRequest); }
    fs::create_dir(&destination).map_err(|_| E::StateUnavailable)?;
    config::private_file(&destination)?;
    let target = ConfigStore::new(destination.join("gateway.json"));
    // Failure evidence stays in this private staging directory. No installed profile points here until success.
    config::write_json(&destination.join("migration.json"),&serde_json::json!({"version":1,"state":"staging","source":store.path,"fingerprint":preview.fingerprint}),false)?;
    let mut snapshots = Vec::new(); let mut migrated = BTreeMap::new();
    for (id, mut c) in configs {
        let credential = input.credentials.get(&id).ok_or(E::InvalidRequest)?;
        if let Some(p) = &credential.key_file { regular_path(p)?; }
        let password = VaultCredentials::from_key_file(credential.password.clone(),credential.key_file.as_deref())?;
        let blobs=blob_fingerprint(&c.vault)?;
        let snapshot = Snapshot::new(&target,&c.vault)?;
        snapshot.inspect(&password)?;
        let (new_path, _) = snapshot.install(&target)?;
        if blob_fingerprint(&new_path)? != blobs || blob_fingerprint(&c.vault)? != blobs { return Err(E::ObjectChanged); }
        snapshots.push((c.vault.clone(),snapshot,blobs));
        c.vault = new_path;
        // Preserve policy for review, invalidate every bearer and exported client path.
        let now = chrono::Utc::now().timestamp();
        for grant in &mut c.grants { grant.capability_hash = config::capability_hash(&config::new_capability()); grant.issued_at=now-2; grant.expires_at=now-1; grant.client_file=None; }
        c.validate()?; migrated.insert(id,c);
    }
    for (source, expected) in &before {
        if source == &store.path || source.starts_with(store.path.with_extension("history")) { continue; }
        let root = store.path.parent().ok_or(E::InvalidConfig)?;
        let relative = source.strip_prefix(root).map_err(|_| E::InvalidConfig)?;
        // Config names can be custom (-C); normalize their sidecars to gateway.*.
        let first = relative.components().next().ok_or(E::InvalidConfig)?.as_os_str().to_string_lossy();
        let prefix = store.path.file_stem().ok_or(E::InvalidConfig)?.to_string_lossy();
        let suffix = first.strip_prefix(prefix.as_ref()).ok_or(E::InvalidConfig)?;
        if !suffix.starts_with('.') { return Err(E::InvalidConfig); }
        let mut dest = destination.join(format!("gateway{suffix}"));
        for part in relative.iter().skip(1) { dest.push(part); }
        config::ensure_parent(&dest)?;
        fs::copy(source,&dest).map_err(|_| E::StateUnavailable)?; config::private_file(&dest)?;
        if digest(&dest)? != *expected { return Err(E::ObjectChanged); }
    }
    crate::segment::relocate_pending(&store,&target)?;
    for (id,c) in &migrated {
        let p = if id == "current" {target.path.clone()} else {target.path.with_extension("history").join(format!("{id}.json"))};
        config::write_json(&p,c,false)?;
    }
    if files(&store)? != before { return Err(E::ObjectChanged); }
    let mut vaults=Vec::new();
    for (source,snapshot,blobs) in &snapshots {
        if Snapshot::new(&target,source)?.sha256 != snapshot.sha256 || &blob_fingerprint(source)? != blobs { return Err(E::ObjectChanged); }
        vaults.push(serde_json::json!({"path":source,"snapshot":snapshot.sha256,"blobs":blobs}));
    }
    let mut targets=files(&target)?;
    for c in migrated.values() {
        targets.insert(c.vault.clone(),digest(&c.vault)?);
        let root=PathBuf::from(format!("{}.blobs",c.vault.display()));
        for (relative,hash) in blob_fingerprint(&c.vault)? { targets.insert(root.join(relative),hash); }
    }
    config::write_json(&destination.join("migration.json"),&serde_json::json!({"version":1,"state":"verified","source":store.path,"fingerprint":preview.fingerprint,"source_files":before,"source_vaults":vaults,"target_files":targets,"databases":migrated.len(),"originals_retained":true,"grants_require_renewal":true}),true)?;
    Ok(serde_json::json!({"config":target.path,"databases":migrated.len(),"originals_retained":true,"grants_require_renewal":true}))
}

/// Retain all legacy CLI mutation locks while the desktop activates the new installation.
pub(crate) fn hold_verified(profile: &Path) -> Result<Vec<File>> {
    regular_path(profile)?;
    let receipt:serde_json::Value=config::read_json(&profile.parent().ok_or(E::InvalidConfig)?.join("migration.json"),16*1024*1024)?;
    if receipt["version"]!=1 || receipt["state"]!="verified" { return Err(E::InvalidConfig); }
    let source=ConfigStore::new(PathBuf::from(receipt["source"].as_str().ok_or(E::InvalidConfig)?));
    let locks=vec![exclusive(&source,"broker-lock")?,exclusive(&source,"config-lock")?,exclusive(&source,"browser-receipts-lock")?];
    let expected:BTreeMap<PathBuf,String>=serde_json::from_value(receipt["source_files"].clone()).map_err(|_|E::InvalidConfig)?;
    if files(&source)?!=expected { return Err(E::ObjectChanged); }
    let target=ConfigStore::new(profile.to_owned());
    for vault in receipt["source_vaults"].as_array().ok_or(E::InvalidConfig)? {
        let path=PathBuf::from(vault["path"].as_str().ok_or(E::InvalidConfig)?);
        let blobs:BTreeMap<PathBuf,String>=serde_json::from_value(vault["blobs"].clone()).map_err(|_|E::InvalidConfig)?;
        if Snapshot::new(&target,&path)?.sha256!=vault["snapshot"].as_str().ok_or(E::InvalidConfig)? || blob_fingerprint(&path)?!=blobs { return Err(E::ObjectChanged); }
    }
    let targets:BTreeMap<PathBuf,String>=serde_json::from_value(receipt["target_files"].clone()).map_err(|_|E::InvalidConfig)?;
    for (path,hash) in targets { if !path.starts_with(profile.parent().ok_or(E::InvalidConfig)?) || digest(&path)?!=hash { return Err(E::ObjectChanged); } }
    Ok(locks)
}

#[cfg(test)]
#[path="succession_tests.rs"]
mod tests;
