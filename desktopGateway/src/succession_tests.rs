use super::*;
use crate::{admin, vault::Vault};
use serde_json::json;

fn input(store: &ConfigStore, passwords: BTreeMap<String,&str>) -> ImportInput {
    ImportInput { fingerprint:inspect(store.path.clone()).unwrap().fingerprint,
        credentials:passwords.into_iter().map(|(id,p)|(id,Credential { password:Zeroizing::new(p.into()),key_file:None })).collect() }
}

#[test]
fn migration_preserves_multiple_databases_and_unknown_receipts_and_never_revives_grants() {
    let d=tempfile::tempdir().unwrap(); let source=d.path().join("old");fs::create_dir(&source).unwrap();
    let store=ConfigStore::new(source.join("custom.json"));
    admin::quick_add(&store,&admin::AddOptions { name:"work".into(),title:"Synthetic".into(),provider:crate::model::Provider::Github,api_base:None,note:String::new(),repositories:vec!["org/repo".into()],allow_write:false,ttl_minutes:60 },"first",Some("first"),Zeroizing::new(crate::test_support::TOKEN.into())).unwrap();
    let first=store.load().unwrap();
    let second=source.join("second.mdbx");admin::initialize(&store,&second,47831,"second","second").unwrap();
    let history=crate::databases::list(&store).unwrap();
    let old_id=history.iter().find(|db| !db.current).unwrap().id.clone();
    // Preserve pending/unknown write outcomes byte for byte.
    let receipts=json!({"records":{"synthetic-request":{"completed":false,"operation":"save"}}});
    config::write_json(&store.path.with_extension("browser-receipts.json"),&receipts,false).unwrap();
    let segment=store.path.with_extension("sync").join("pending.mdbxsync");config::ensure_parent(&segment).unwrap();fs::write(&segment,b"immutable-segment").unwrap();
    config::write_json(&store.path.with_extension("sync.json"),&json!({"vault_id":"synthetic","pending":{"file":segment,"remote":"remote","digest":hex::encode(Sha256::digest(b"immutable-segment")),"size":17}}),false).unwrap();
    let before=files(&store).unwrap(); let first_bytes=fs::read(&first.vault).unwrap();let second_bytes=fs::read(&second).unwrap();
    let destination=d.path().join("new");
    import(store.path.clone(),destination.clone(),input(&store,[("current".into(),"second"),(old_id.clone(),"first")].into())).unwrap();
    assert_eq!(files(&store).unwrap(),before);assert_eq!(fs::read(&first.vault).unwrap(),first_bytes);assert_eq!(fs::read(&second).unwrap(),second_bytes);
    let next=ConfigStore::new(destination.join("gateway.json"));
    let held=hold_verified(&next.path).unwrap();
    assert!(store.acquire_broker_lock().is_err());
    drop(held);
    assert!(store.acquire_broker_lock().is_ok());
    let migrated=crate::databases::list(&next).unwrap();assert_eq!(migrated.len(),2);
    for db in migrated { let vault=Vault::open(&db.path,if db.current {"second"} else {"first"}).unwrap();vault.lock().unwrap();assert!(db.path.starts_with(&destination)); }
    let saved:Config=config::read_json(&next.path.with_extension("history").join(format!("{old_id}.json")),256*1024).unwrap();
    // A history configuration may already have discarded grants; it still keeps the original connection.
    assert!(saved.connections.contains_key("work"));assert!(saved.grants.iter().all(|g|g.expires_at<chrono::Utc::now().timestamp() && g.client_file.is_none()));
    assert_eq!(fs::read(next.path.with_extension("browser-receipts.json")).unwrap(),fs::read(store.path.with_extension("browser-receipts.json")).unwrap());
    let cursor:serde_json::Value=config::read_json(&next.path.with_extension("sync.json"),8192).unwrap();
    assert_eq!(cursor["pending"]["file"],json!(next.path.with_extension("sync").join("pending.mdbxsync")));
    // A source change between migration and activation must leave the old CLI usable.
    config::write_json(&store.path.with_extension("preferences.json"),&json!({"language":"zh-CN"}),true).unwrap();
    assert!(matches!(hold_verified(&next.path),Err(E::ObjectChanged)));
    assert!(import(store.path.clone(),destination,input(&store,[("current".into(),"second"),(old_id,"first")].into())).is_err());
}

#[test]
fn failed_password_stale_preview_and_running_service_never_activate_or_change_source() {
    let d=tempfile::tempdir().unwrap();let store=ConfigStore::new(d.path().join("gateway.json"));
    admin::initialize(&store,&d.path().join("vault.mdbx"),47831,"correct","correct").unwrap();
    let bytes=fs::read(store.load().unwrap().vault).unwrap();let before=files(&store).unwrap();
    let target=d.path().join("bad");
    assert!(import(store.path.clone(),target.clone(),input(&store,[("current".into(),"wrong")].into())).is_err());
    assert!(!target.join("gateway.json").exists());
    let state:serde_json::Value=config::read_json(&target.join("migration.json"),8192).unwrap();assert_eq!(state["state"],"staging");
    assert_eq!(files(&store).unwrap(),before);assert_eq!(fs::read(store.load().unwrap().vault).unwrap(),bytes);
    let stale=input(&store,[("current".into(),"correct")].into());
    config::write_json(&store.path.with_extension("preferences.json"),&json!({"language":"en"}),false).unwrap();
    assert_eq!(import(store.path.clone(),d.path().join("stale"),stale).unwrap_err(),E::ObjectChanged);
    let _guard=store.acquire_broker_lock().unwrap();
    assert_eq!(import(store.path.clone(),d.path().join("busy"),input(&store,[("current".into(),"correct")].into())).unwrap_err(),E::BrokerBusy);
}
