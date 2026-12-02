use crate::{
    admin, ai_proxy, api_keys, config, gateway::Gateway, model, protocol, upstream, vault::Vault,
};
use serde_json::json;
use std::{sync::Arc, time::Duration};
use tokio::{
    io::{AsyncBufReadExt, AsyncWriteExt, BufReader},
    net::TcpListener,
};
use tokio_rustls::{
    TlsAcceptor,
    rustls::{ServerConfig, pki_types::PrivatePkcs8KeyDer},
};
use zeroize::Zeroizing;

// Only this test client trusts the self-signed loopback service.
#[tokio::test]
async fn model_client_streams_with_a_scoped_key_and_loses_access_after_revocation() {
    let upstream_listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let address = upstream_listener.local_addr().unwrap();
    let generated = rcgen::generate_simple_self_signed(vec!["127.0.0.1".into()]).unwrap();
    let cert = generated.cert.der().clone();
    let key = PrivatePkcs8KeyDer::from(generated.signing_key.serialize_der());
    let server = ServerConfig::builder()
        .with_no_client_auth()
        .with_single_cert(vec![cert.clone()], key.into())
        .unwrap();
    let http = upstream::client_builder()
        .add_root_certificate(reqwest::Certificate::from_der(&cert).unwrap())
        .build()
        .unwrap();
    let token = "synthetic-token-for-desktop-test";
    let upstream_task = tokio::spawn(async move {
        let (socket, _) = upstream_listener.accept().await.unwrap();
        let stream = TlsAcceptor::from(Arc::new(server))
            .accept(socket)
            .await
            .unwrap();
        let mut reader = BufReader::new(stream);
        let mut header = String::new();
        loop {
            let mut line = String::new();
            assert!(reader.read_line(&mut line).await.unwrap() > 0 && header.len() < 16384);
            if line == "\r\n" {
                break;
            }
            header.push_str(&line);
        }
        assert!(header.starts_with("POST /v1/responses HTTP/1.1"));
        assert!(header.contains(&format!("authorization: Bearer {token}")));
        assert!(!header.contains("Bearer monica-"));
        let events = "data: {\"delta\":\"hello\"}\n\ndata: [DONE]\n\n";
        reader.get_mut().write_all(format!("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{events}",events.len()).as_bytes()).await.unwrap();
        reader.get_mut().shutdown().await.unwrap();
    });
    let directory = tempfile::tempdir().unwrap();
    let store = config::ConfigStore::new(directory.path().join("config.json"));
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let port = listener.local_addr().unwrap().port();
    let password = "synthetic-password";
    admin::quick_add(
        &store,
        &admin::AddOptions {
            allow_write: false,
            name: "fixture".into(),
            title: String::new(),
            provider: model::Provider::Github,
            api_base: Some(format!("https://{address}/")),
            note: String::new(),
            repositories: vec!["test/project".into()],
            ttl_minutes: 60,
        },
        password,
        Some(password),
        Zeroizing::new(token.into()),
    )
    .unwrap();
    let id = store.load().unwrap().connections["fixture"]
        .credential_id
        .clone();
    store
        .update(|state| {
            let mut state = state.unwrap();
            state.listen.set_port(port);
            Ok((state, ()))
        })
        .unwrap();
    api_keys::bind(
        &store,
        &api_keys::BindOptions {
            name: "model".into(),
            entry: id,
            protocol: api_keys::ApiProtocol::Openai,
            auth: None,
            api_base: None,
            note: String::new(),
            replace: false,
        },
        password,
    )
    .unwrap();
    admin::issue_grant(
        &store,
        &admin::GrantOptions {
            name: "client".into(),
            connection: "model".into(),
            repositories: vec!["*".into()],
            operations: vec![model::Operation::ModelInvoke, model::Operation::ModelList],
            ttl_minutes: 60,
            requests_per_minute: 60,
            max_calls: 10,
            approval: Default::default(),
            out: None,
        },
        password,
    )
    .unwrap();
    let client_file = directory.path().join("model-client.json");
    ai_proxy::write_client_config(&store, "client", &client_file, false).unwrap();
    let config: serde_json::Value = config::read_json(&client_file, 16384).unwrap();
    assert!(!config.to_string().contains(token));
    let local_key = config["api_key"].as_str().unwrap();
    let mut gateway = Gateway::with_client(
        store.clone(),
        Vault::open(&store.load().unwrap().vault, password).unwrap(),
        http,
    )
    .unwrap();
    gateway
        .authorize_proxy_grants(&["client".into()], 60, chrono::Utc::now().timestamp())
        .unwrap();
    gateway.selected_grant = Some(config::capability_hash(
        local_key.strip_prefix("monica-").unwrap(),
    ));
    let (stop, done) = tokio::sync::oneshot::channel();
    let service = tokio::spawn(protocol::serve_broker(Arc::new(gateway), listener, async {
        let _ = done.await;
    }));
    let client = reqwest::Client::builder()
        .timeout(Duration::from_secs(8))
        .no_proxy()
        .build()
        .unwrap();
    let send = || {
        client
            .post(format!("http://127.0.0.1:{port}/v1/responses"))
            .bearer_auth(local_key)
            .json(&json!({"model":"demo","stream":true}))
            .send()
    };
    let response = send().await.unwrap();
    assert_eq!(response.status(), 200);
    let body = response.text().await.unwrap();
    assert!(
        body.contains("hello")
            && body.contains("[DONE]")
            && !body.contains(token)
            && !body.contains(local_key)
    );
    upstream_task.await.unwrap();
    admin::revoke(&store, "client").unwrap();
    assert_eq!(send().await.unwrap().status(), 401);
    stop.send(()).unwrap();
    service.await.unwrap().unwrap();
}
