use crate::{admin, ai_proxy, api_keys, config, desktop_access as desktop, error, library, model, protocol, sync};
// Private desktop control protocol and scoped client transports.

use clap::{Parser, Subcommand};
use error::{GatewayError as E, Result};
use serde_json::{Value, json};
use std::{
    io::{self, BufRead, Read, Write},
    path::PathBuf,
};
use zeroize::Zeroizing;

#[derive(Parser)]
struct Request {
    #[arg(long)]
    config: Option<PathBuf>,
    #[arg(long)]
    json: bool,
    #[arg(long)]
    secrets_stdin: bool,
    #[command(subcommand)]
    command: Command,
}

#[derive(Subcommand)]
enum Command {
    DesktopSetup {
        #[arg(long)]
        target: crate::install::Client,
        #[arg(long)]
        descriptor: PathBuf,
        #[arg(long)]
        action: crate::install::desktop::Action,
        #[arg(long)]
        expected: Option<String>,
    },
    SourceServe { directory: PathBuf, channel: PathBuf },
    LegacyInspect { source: PathBuf },
    LegacyImport { source: PathBuf, destination: PathBuf },
    LegacyHold { profile: PathBuf },
    Status,
    Lock,
    Revoke {
        name: String,
    },
    Add {
        name: String,
        #[arg(long)]
        provider: model::Provider,
        #[arg(long)]
        repo: String,
    },
    Grant {
        name: String,
        #[arg(long)]
        connection: String,
        #[arg(long)]
        repo: String,
    },
    Open {
        vault: PathBuf,
    },
    Library,
    Bind {
        name: String,
        #[arg(long)]
        entry: String,
        #[arg(long)]
        protocol: api_keys::ApiProtocol,
    },
    Serve {
        #[arg(long)]
        grant: String,
    },
    McpConfig {
        name: String,
        #[arg(long)]
        preview_repository: bool,
    },
    ProxyConfig {
        name: String,
        #[arg(long)]
        output: PathBuf,
    },
    Mcp {
        #[arg(long)]
        client: PathBuf,
        #[arg(long)]
        repository_only: bool,
    },
    Desktop {
        #[arg(long)]
        client: PathBuf,
        #[command(subcommand)]
        command: DesktopCommand,
    },
}

#[derive(Subcommand)]
pub(crate) enum DesktopCommand {
    Sources,
    Search {
        #[arg(default_value = "")]
        query: String,
        #[arg(long, default_value_t = 0)]
        offset: u32,
    },
    Open {
        handle: String,
    },
    Rename {
        handle: String,
        title: String,
    },
    Mcp,
}

#[derive(serde::Deserialize, zeroize::ZeroizeOnDrop)]
#[serde(deny_unknown_fields)]
struct Secrets {
    password: String,
    token: Option<String>,
}

fn secrets(expect_token: bool) -> Result<Secrets> {
    let mut frame = Zeroizing::new(Vec::new());
    io::stdin()
        .lock()
        .take(16386)
        .read_until(b'\n', &mut frame)
        .map_err(|_| E::InvalidRequest)?;
    if frame.pop() != Some(b'\n') || frame.len() > 16384 {
        return Err(E::InvalidRequest);
    }
    let input: Secrets = serde_json::from_slice(&frame).map_err(|_| E::InvalidRequest)?;
    if input.password.trim().is_empty() || expect_token != input.token.is_some() {
        return Err(E::InvalidRequest);
    }
    Ok(input)
}

pub(crate) fn reply(command: &str, data: Value) -> Result<()> {
    writeln!(
        io::stdout().lock(),
        "{}",
        json!({"ok":true,"command":command,"data":data})
    )
    .map_err(|_| E::StateUnavailable)
}

async fn run(request: Request) -> Result<()> {
    use Command::*;
    if let DesktopSetup { target, descriptor, action, expected } = &request.command {
        if !request.json || request.config.is_some() || request.secrets_stdin {
            return Err(E::InvalidRequest);
        }
        return reply("desktop-setup", crate::install::desktop::setup(*target, descriptor, *action, expected.as_deref())?);
    }
    if let Desktop { client, command } = &request.command {
        if !client.is_absolute()
            || request.config.is_some()
            || request.secrets_stdin
            || (request.json && matches!(command, DesktopCommand::Mcp))
        {
            return Err(E::InvalidRequest);
        }
        return desktop::run(client, command).await;
    }
    if let Mcp {
        client,
        repository_only,
    } = &request.command
    {
        if !client.is_absolute()
            || !repository_only
            || request.config.is_some()
            || request.secrets_stdin
            || request.json
        {
            return Err(E::InvalidRequest);
        }
        return protocol::serve_repository_mcp(client).await;
    }
    match &request.command {
        LegacyHold { profile } if request.json && !request.secrets_stdin && request.config.is_none() => {
            let _lease = crate::desktop_owner::DesktopLease::acquire()?;
            let _locks = crate::succession::hold_verified(profile)?;
            reply("legacy-hold",json!({"verified":true}))?;
            io::stdout().flush().map_err(|_|E::StateUnavailable)?;
            let mut byte=[0;1];
            io::stdin().read_exact(&mut byte).map_err(|_|E::StateUnavailable)?;
            return Ok(());
        }
        SourceServe { directory, channel } if request.json && request.secrets_stdin && request.config.is_none() => {
            let _lease = crate::desktop_owner::DesktopLease::acquire()?;
            let mut bytes = Zeroizing::new(Vec::new());
            io::stdin().lock().take(65537).read_until(b'\n',&mut bytes).map_err(|_| E::InvalidRequest)?;
            if bytes.len() > 65536 { return Err(E::InvalidRequest); }
            let options=serde_json::from_slice(&bytes).map_err(|_|E::InvalidRequest)?;
            return crate::desktop_source::serve(directory.clone(),channel.clone(),options).await;
        }
        LegacyInspect { source } if request.json && !request.secrets_stdin && request.config.is_none() =>
            return reply("legacy-inspect", serde_json::to_value(crate::succession::inspect(source.clone())?).map_err(|_| E::InvalidRequest)?),
        LegacyImport { source, destination } if request.json && request.secrets_stdin && request.config.is_none() => {
            let _lease = crate::desktop_owner::DesktopLease::acquire()?;
            let mut bytes = Zeroizing::new(Vec::new());
            io::stdin().lock().take(1048577).read_to_end(&mut bytes).map_err(|_| E::InvalidRequest)?;
            if bytes.len() > 1048576 { return Err(E::InvalidRequest); }
            let input = serde_json::from_slice(&bytes).map_err(|_| E::InvalidRequest)?;
            return reply("legacy-import", crate::succession::import(source.clone(),destination.clone(),input)?);
        }
        _ => {}
    }
    let path = request
        .config
        .filter(|p| p.is_absolute() && p.file_name().is_some_and(|n| n == "config.json"))
        .ok_or(E::InvalidConfig)?;
    let models = match path
        .parent()
        .and_then(|p| p.file_name())
        .and_then(|p| p.to_str())
    {
        Some("issues") => false,
        Some("models") => true,
        _ => return Err(E::InvalidConfig),
    };
    if !request.json
        || request.secrets_stdin
            != matches!(
                request.command,
                Add { .. } | Grant { .. } | Open { .. } | Bind { .. } | Library | Serve { .. }
            )
    {
        return Err(E::InvalidRequest);
    }
    let store = config::ConfigStore::new(path);
    match request.command {
        Status => reply("status", admin::status(&store)?),
        Lock => {
            admin::lock_broker(&store).await?;
            reply("lock", Value::Null)
        }
        Revoke { name } => {
            admin::revoke(&store, &name)?;
            reply("revoke", Value::Null)
        }
        Add {
            name,
            provider,
            repo,
        } if !models => {
            let mut input = secrets(true)?;
            let token = Zeroizing::new(input.token.take().ok_or(E::InvalidRequest)?);
            let options = admin::AddOptions {
                name,
                provider,
                repositories: vec![repo],
                title: String::new(),
                api_base: None,
                note: String::new(),
                ttl_minutes: 60,
                allow_write: false,
            };
            admin::quick_add(
                &store,
                &options,
                &input.password,
                Some(&input.password),
                token,
            )?;
            reply("add", Value::Null)
        }
        Grant {
            name,
            connection,
            repo,
        } => {
            let input = secrets(false)?;
            let operations = if models {
                vec![model::Operation::ModelList, model::Operation::ModelInvoke]
            } else {
                vec![model::Operation::ListIssues, model::Operation::GetIssue]
            };
            let options = admin::GrantOptions {
                name,
                connection,
                repositories: vec![repo],
                operations,
                ttl_minutes: 60,
                requests_per_minute: 60,
                max_calls: 100,
                approval: Default::default(),
                out: None,
            };
            admin::issue_grant(&store, &options, &input.password)?;
            reply("grant", Value::Null)
        }
        Open { vault } if models && vault.is_absolute() => {
            sync::open_local(&store, &vault, &secrets(false)?.password)?;
            reply("open", Value::Null)
        }
        Library if models => reply(
            "library",
            json!(library::read(&store, &secrets(false)?.password)?),
        ),
        Bind {
            name,
            entry,
            protocol,
        } if models => {
            let options = api_keys::BindOptions {
                name,
                entry,
                protocol,
                auth: None,
                api_base: None,
                note: String::new(),
                replace: false,
            };
            api_keys::bind(&store, &options, &secrets(false)?.password)?;
            reply("bind", Value::Null)
        }
        McpConfig {
            name,
            preview_repository: true,
        } if !models => reply(
            "settings",
            admin::preview_repository_settings(&store, &name)?,
        ),
        ProxyConfig { name, output } if models && output.is_absolute() => reply(
            "proxy-config",
            ai_proxy::write_client_config(&store, &name, &output, false)?,
        ),
        Serve { grant } => {
            let password = Zeroizing::new(std::mem::take(&mut secrets(false)?.password));
            // The GUI keeps this pipe open. Its loss must also terminate streaming requests
            // when the GUI is killed without running its normal lock/exit handlers.
            std::thread::spawn(|| {
                let _ = io::stdin().read(&mut [0u8]);
                std::process::exit(0);
            });
            let mut session =
                admin::BrokerSession::start_selected(store, password, grant, models).await?;
            writeln!(
                io::stdout().lock(),
                "{}",
                json!({"ok":true,"event":"ready","command":"serve"})
            )
            .map_err(|_| E::StateUnavailable)?;
            session.wait().await
        }
        _ => Err(E::InvalidRequest),
    }
}

pub async fn main() {
    let request = Request::parse();
    let json_errors = request.json;
    if let Err(error) = run(request).await {
        if json_errors {
            println!("{}", error.response());
        } else {
            eprintln!("{}", error);
        }
        std::process::exit(1);
    }
}
