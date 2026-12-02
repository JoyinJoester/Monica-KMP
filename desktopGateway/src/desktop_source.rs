//! Provider-backed credentials, selected by the person in the desktop. No vault
//! replica is created: each use revalidates the exact source generation and field.
use crate::{admin, api_keys::{ApiKeyBinding,ApiProtocol,Authentication,SourceFormat}, config::{self,Config,ConfigStore,Connection}, desktop_access::{descriptor,exchange,Descriptor}, error::{GatewayError as E,Result}, gateway::Gateway, model::{ApprovalPolicy,Operation,Provider}, vault::Credential};
use serde::Deserialize;
use serde_json::json;
use std::{io::{BufRead,Write},path::PathBuf,sync::Arc,time::Duration};

pub(crate) struct Source { descriptor: Descriptor, binding: Connection }
impl Source {
    pub(crate) fn check(&self,binding: &Connection) -> Result<()> {
        if binding != &self.binding { return Err(E::ObjectChanged); }
        let data=exchange(&self.descriptor,json!({"op":"credential-check"}))?;
        if data["current"] != true { return Err(E::ObjectChanged); }
        Ok(())
    }
    pub(crate) fn credential(&self,binding: &Connection) -> Result<Credential> {
        self.check(binding)?;
        let mut data=exchange(&self.descriptor,json!({"op":"credential"}))?;
        let token=match data["token"].take() { serde_json::Value::String(s) => zeroize::Zeroizing::new(s),_=>return Err(E::CredentialUnavailable) };
        crate::vault::validate_token(&token)?;
        Ok(Credential { token })
    }
}

#[derive(Deserialize, serde::Serialize)]
#[serde(deny_unknown_fields)]
pub struct Options {
    pub name: String, pub provider: Provider, pub api_base: String,
    pub protocol: ApiProtocol, pub repositories: Vec<String>, pub operations: Vec<Operation>,
    pub minutes: u32, pub requests_per_minute: u32, pub max_calls: u32, pub approval: ApprovalPolicy,
}

pub async fn serve(directory: PathBuf, channel: PathBuf, options: Options) -> Result<()> {
    crate::succession::regular_path(&directory)?;crate::succession::regular_path(&channel)?;
    if directory.exists() || !(1..=1440).contains(&options.minutes) { return Err(E::InvalidRequest); }
    crate::model::validate_name(&options.name)?;
    crate::model::validate_api_base(&options.api_base,options.provider)?;
    let public=serde_json::to_value(&options).map_err(|_|E::InvalidRequest)?;
    let listener=tokio::net::TcpListener::bind("127.0.0.1:0").await.map_err(|_|E::ListenUnavailable)?;
    let address=match listener.local_addr().map_err(|_|E::ListenUnavailable)? { std::net::SocketAddr::V4(v)=>v,_=>return Err(E::InvalidConfig) };
    let descriptor=descriptor(&channel)?;
    let binding=Connection { provider:options.provider, credential_id:uuid::Uuid::new_v4().to_string(),api_base:options.api_base,note:String::new(),api_key:if options.provider==Provider::ApiKey {Some(ApiKeyBinding {format:SourceFormat::NativeApiToken,protocol:options.protocol,auth:if options.protocol==ApiProtocol::Anthropic {Authentication::XApiKey} else {Authentication::Bearer},head_commit_id:uuid::Uuid::new_v4().to_string()})} else {None} };
    let source=Source {descriptor,binding:binding.clone()};source.check(&binding)?;
    crate::upstream::reject_secret_value(&public,&source.credential(&binding)?.token).map_err(|_|E::SensitiveMetadata)?;
    let args=admin::GrantOptions { name:options.name.clone(),connection:options.name.clone(),repositories:options.repositories,operations:options.operations,ttl_minutes:options.minutes,requests_per_minute:options.requests_per_minute,max_calls:options.max_calls,approval:options.approval,out:None };
    crate::model::validate_grant_scope(&args.repositories,&args.operations,options.provider)?;
    if options.provider==Provider::ApiKey && args.operations.iter().any(|op|!matches!(op,Operation::ModelList|Operation::ModelInvoke)) {return Err(E::InvalidRequest);}
    std::fs::create_dir_all(&directory).map_err(|_|E::StateUnavailable)?;config::private_file(&directory)?;
    let store=ConfigStore::new(directory.join("gateway.json"));
    // Config's vault field is an opaque source identity here; it is never passed to Vault::open.
    let mut config=Config::new(channel);config.listen=address;config.connections.insert(options.name.clone(),binding);
    let client_file=directory.join("client.json");let capability=config::new_capability();
    let client=admin::prepare_grant(&mut config,&args,&capability,&client_file)?;
    config::write_json(&store.path,&config,false)?;config::write_json(&client_file,&client,false)?;
    let gateway=Arc::new(Gateway::with_desktop_source(store,source)?);
    let approvals=gateway.approvals();
    let (stop,mut receiver)=tokio::sync::mpsc::channel(1);
    std::thread::spawn(move || {
        for line in std::io::stdin().lock().lines() {
            let Ok(line)=line else {break};if line.len()>4096 {break;}
            let Ok(value)=serde_json::from_str::<serde_json::Value>(&line) else {break};
            if value["op"]=="stop" {break;}
            if value["op"]=="approve" {if let (Some(id),Some(allow))=(value["id"].as_u64(),value["allow"].as_bool()) {
                approvals.decide(id,if allow {crate::approval::Decision::Approved} else {crate::approval::Decision::Denied});
            }}
        }
        let _=stop.blocking_send(());
    });
    writeln!(std::io::stdout(),"{}",json!({"ok":true,"event":"ready","client":client_file,"port":address.port(),"expires":config.grants[0].expires_at})).map_err(|_|E::StateUnavailable)?;
    let report=gateway.approvals();
    let reporter=tokio::spawn(async move {
        loop {
            tokio::time::sleep(Duration::from_millis(300)).await;
            let requests=report.waiting();
            if !requests.is_empty() {
                let data:Vec<_>=requests.into_iter().map(|r|json!({"id":r.id,"grant":r.grant,"tool":r.tool,"repository":r.repository,"write":r.is_write,"preview":r.preview})).collect();
                let _=writeln!(std::io::stdout(),"{}",json!({"event":"approvals","requests":data}));
            }
        }
    });
    let monitor=gateway.clone();
    let result=crate::protocol::serve_broker(gateway,listener,async move {
        let expiry=tokio::time::sleep(Duration::from_secs(u64::from(options.minutes)*60));tokio::pin!(expiry);
        loop { tokio::select! {
            _=receiver.recv()=>break,
            _=&mut expiry=>break,
            _=tokio::time::sleep(Duration::from_millis(300))=>{
                let check=monitor.clone();
                let valid=tokio::task::spawn_blocking(move ||check.desktop_source_check()).await;
                if !matches!(valid,Ok(Ok(()))) {break;}
            }
        } }
    }).await;
    reporter.abort(); result
}

impl Gateway {
    pub(crate) fn desktop_source_check(&self) -> Result<()> {
        crate::desktop_owner::verify_current()?;
        let config=self.store.load()?;
        let binding=config.connections.values().next().ok_or(E::InvalidConfig)?;
        self.check_desktop_binding(binding)
    }
}
