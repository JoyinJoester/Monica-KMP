mod support;
use monica_pass_cli::{admin,config::ConfigStore};
use serde_json::{json,Value};
use std::{io::{BufRead,BufReader,Write},process::{Command,Stdio},time::{Duration,Instant}};

#[test]
fn public_discovery_works_offline_but_secret_commands_cannot_create_a_vault() {
    let dir=tempfile::tempdir().unwrap();
    let execute=|args:&[&str],secret:bool| {
        let mut child=Command::new(env!("CARGO_BIN_EXE_monica-pass"))
            .env("MONICA_KMP_OWNER",dir.path().join("missing"))
            .arg("--config").arg(dir.path().join("gateway.json")).args(args)
            .stdin(Stdio::piped()).stdout(Stdio::piped()).stderr(Stdio::piped()).spawn().unwrap();
        if secret {child.stdin.take().unwrap().write_all(br#"{"password":"synthetic"}"#).unwrap();}
        child.wait_with_output().unwrap()
    };
    assert!(execute(&["commands","--summary","--json"],false).status.success());
    assert!(!execute(&["init","--json","--secrets-stdin"],true).status.success());
    assert_eq!(std::fs::read_dir(dir.path()).unwrap().count(),0);
}

#[test]
fn an_old_broker_dies_when_its_desktop_session_is_replaced() {
    let dir=tempfile::tempdir().unwrap();let owner=support::Owner::start();
    let store=ConfigStore::new(dir.path().join("gateway.json"));
    let listener=std::net::TcpListener::bind("127.0.0.1:0").unwrap();let port=listener.local_addr().unwrap().port();drop(listener);
    admin::initialize(&store,&dir.path().join("vault.mdbx"),port,"synthetic","synthetic").unwrap();
    let mut child=Command::new(env!("CARGO_BIN_EXE_monica-pass"))
        .env("MONICA_KMP_OWNER",&owner.path).arg("--config").arg(&store.path)
        .args(["serve","--json","--secrets-stdin"])
        .stdin(Stdio::piped()).stdout(Stdio::piped()).stderr(Stdio::null()).spawn().unwrap();
    child.stdin.take().unwrap().write_all(json!({"password":"synthetic"}).to_string().as_bytes()).unwrap();
    let (tx,rx)=std::sync::mpsc::channel();let output=child.stdout.take().unwrap();
    std::thread::spawn(move||{let mut line=String::new();let _=BufReader::new(output).read_line(&mut line);let _=tx.send(line);});
    let result=(|| {
        let ready:Value=serde_json::from_str(&rx.recv_timeout(Duration::from_secs(30)).unwrap()).unwrap();
        assert_eq!(ready["event"],"ready");
        owner.stop();let replacement=support::Owner::start();
        std::fs::copy(&replacement.path,&owner.path).unwrap();
        let until=Instant::now()+Duration::from_secs(5);
        while child.try_wait().unwrap().is_none() && Instant::now()<until {std::thread::sleep(Duration::from_millis(25));}
        assert!(child.try_wait().unwrap().is_some(),"old broker survived desktop lock/reunlock");
    });
    let finished=std::panic::catch_unwind(std::panic::AssertUnwindSafe(result));
    let _=child.kill();let _=child.wait();finished.unwrap();
}
