//! The GUI owns only a single on-demand server. Never return client file contents.
use super::*;
use crate::error::GatewayError::ClientConfigUnusable as Unusable;
use sha2::{Digest, Sha256};
use std::io::{Read, Write};
use uuid::Uuid;

const SERVER: &str = "monica-desktop";
const PROFILE: &str = "MONICA_MCP_PROFILE";

#[derive(Clone, Copy, PartialEq, Eq, clap::ValueEnum)]
pub(crate) enum Action {
    Inspect,
    Connect,
    Disconnect,
}

fn client_path(client: Client) -> Result<PathBuf> {
    let home = home_directory().ok_or(Unusable)?;
    let path = match client {
        Client::Cursor => client.config_path(&home),
        Client::Codex => std::env::var_os("CODEX_HOME")
            .filter(|v| !v.is_empty())
            .map(PathBuf::from)
            .unwrap_or_else(|| home.join(".codex"))
            .join("config.toml"),
        Client::VsCode => {
            #[cfg(windows)]
            let base = PathBuf::from(std::env::var_os("APPDATA").ok_or(Unusable)?);
            #[cfg(target_os = "macos")]
            let base = home.join("Library/Application Support");
            #[cfg(not(any(windows, target_os = "macos")))]
            let base = std::env::var_os("XDG_CONFIG_HOME")
                .filter(|v| !v.is_empty())
                .map(PathBuf::from)
                .unwrap_or_else(|| home.join(".config"));
            base.join("Code/User/mcp.json")
        }
        Client::Claude => return Err(Unusable),
    };
    Ok(path)
}

fn snapshot(path: &Path) -> Result<Option<String>> {
    if !path.is_absolute()
        || path
            .components()
            .any(|c| c == std::path::Component::ParentDir)
    {
        return Err(Unusable);
    }
    for part in path.ancestors() {
        match fs::symlink_metadata(part) {
            Ok(meta) => {
                #[cfg(windows)]
                {
                    use std::os::windows::fs::MetadataExt;
                    if meta.file_attributes() & 0x400 != 0 {
                        return Err(Unusable);
                    }
                }
                if (part == path && !meta.is_file()) || (part != path && !meta.is_dir()) {
                    return Err(Unusable);
                }
            }
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => (),
            Err(_) => return Err(Unusable),
        }
    }
    let file = match fs::File::open(path) {
        Ok(file) => file,
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => return Ok(None),
        Err(_) => return Err(Unusable),
    };
    let mut text = String::new();
    file.take(MAX_CLIENT_FILE_BYTES + 1)
        .read_to_string(&mut text)
        .map_err(|_| Unusable)?;
    if text.len() as u64 > MAX_CLIENT_FILE_BYTES {
        return Err(Unusable);
    }
    Ok(Some(text))
}

fn fingerprint(value: &str) -> String {
    hex::encode(Sha256::digest(value.as_bytes()))
}

// Accept the exact public entry shape, including the older manual format without a profile.
fn owned(entry: &Value, args: &[&str], vscode: bool) -> Result<Option<Uuid>> {
    let command = entry["command"].as_str().ok_or(Unusable)?;
    let program = Path::new(command);
    if !program.is_absolute()
        || program.file_stem().and_then(|v| v.to_str()) != Some("monica-desktop-access")
        || entry["args"] != json!(args)
        || entry
            .as_object()
            .ok_or(Unusable)?
            .keys()
            .any(|k| !matches!(k.as_str(), "command" | "args" | "env" | "type"))
        || entry.get("type").is_some_and(|v| !vscode || v != "stdio")
    {
        return Err(Unusable);
    }
    match entry.get("env") {
        None => Ok(None),
        Some(env) if env.as_object().is_some_and(|v| v.len() == 1) => Ok(Some(
            Uuid::parse_str(env[PROFILE].as_str().ok_or(Unusable)?).map_err(|_| Unusable)?,
        )),
        _ => Err(Unusable),
    }
}

fn toml_entry(document: &DocumentMut) -> Result<Option<Value>> {
    let Some(servers) = document.get("mcp_servers") else {
        return Ok(None);
    };
    let Some(entry) = servers.as_table_like().ok_or(Unusable)?.get(SERVER) else {
        return Ok(None);
    };
    let entry = entry.as_table_like().ok_or(Unusable)?;
    if entry
        .iter()
        .any(|(k, _)| !matches!(k, "command" | "args" | "env"))
    {
        return Err(Unusable);
    }
    let mut result = json!({
        "command":entry.get("command").and_then(Item::as_str).ok_or(Unusable)?,
        "args":entry.get("args").and_then(Item::as_array).ok_or(Unusable)?.iter().map(|v|v.as_str()).collect::<Option<Vec<_>>>().ok_or(Unusable)?
    });
    if let Some(env) = entry.get("env") {
        let table = env
            .as_table_like()
            .filter(|v| v.len() == 1)
            .ok_or(Unusable)?;
        result["env"] =
            json!({(PROFILE):table.get(PROFILE).and_then(Item::as_str).ok_or(Unusable)?});
    }
    Ok(Some(result))
}

fn edit(
    client: Client,
    original: Option<&str>,
    program: &str,
    descriptor: &str,
    action: Action,
) -> Result<(Option<String>, Option<Uuid>, bool)> {
    let args = ["desktop", "--client", descriptor, "mcp"];
    let json_key = client.servers_key();
    let mut root = json!({});
    let mut document = DocumentMut::new();
    let entry = if let Some(key) = json_key {
        root = mdbx_core::json::from_str(original.unwrap_or("{}")).map_err(|_| Unusable)?;
        let servers = root
            .as_object_mut()
            .ok_or(Unusable)?
            .entry(key)
            .or_insert(json!({}));
        servers.as_object().ok_or(Unusable)?.get(SERVER).cloned()
    } else {
        document = original.unwrap_or("").parse().map_err(|_| Unusable)?;
        toml_entry(&document)?
    };
    let id = entry
        .as_ref()
        .map(|v| owned(v, &args, client == Client::VsCode))
        .transpose()?
        .flatten();
    let ready = entry.as_ref().is_some_and(|e| {
        id.is_some()
            && e["command"] == program
            && (client != Client::VsCode || e["type"] == "stdio")
    });
    if action == Action::Inspect
        || (action == Action::Connect && ready)
        || (action == Action::Disconnect && entry.is_none())
    {
        return Ok((None, id, entry.is_some() && !ready));
    }
    let next = (action == Action::Connect).then(|| id.unwrap_or_else(Uuid::new_v4));
    let changed = if let Some(key) = json_key {
        if let Some(profile) = next {
            let mut body = json!({"command":program,"args":args,"env":{(PROFILE):profile}});
            if client == Client::VsCode {
                body["type"] = json!("stdio");
            }
            root[key][SERVER] = body;
        } else {
            root[key].as_object_mut().ok_or(Unusable)?.remove(SERVER);
        }
        serde_json::to_string_pretty(&root).map_err(|_| Unusable)? + "\n"
    } else {
        if let Some(profile) = next {
            set_server(&mut document, SERVER, program, &args)?;
            let mut env = toml_edit::InlineTable::new();
            env.insert(PROFILE, profile.to_string().into());
            document["mcp_servers"][SERVER]["env"] = value(env);
        } else {
            document["mcp_servers"]
                .as_table_like_mut()
                .ok_or(Unusable)?
                .remove(SERVER);
        }
        document.to_string()
    };
    if changed.len() as u64 > MAX_CLIENT_FILE_BYTES {
        return Err(Unusable);
    }
    let (_, saved, repair) = edit(client, Some(&changed), program, descriptor, Action::Inspect)?;
    if saved != next || repair {
        return Err(Unusable);
    }
    Ok((Some(changed), next, false))
}

fn write_checked(path: &Path, original: Option<&str>, contents: &str) -> Result<()> {
    ensure_parent(path)?;
    let directory = path.parent().ok_or(Unusable)?;
    let stage = |text: &str| -> Result<tempfile::NamedTempFile> {
        let mut temp = tempfile::NamedTempFile::new_in(directory).map_err(|_| Unusable)?;
        private_file(temp.path())?;
        temp.write_all(text.as_bytes()).map_err(|_| Unusable)?;
        temp.as_file().sync_all().map_err(|_| Unusable)?;
        Ok(temp)
    };
    let temp = stage(contents)?;
    if let Some(previous) = original {
        let mut name = path.file_name().ok_or(Unusable)?.to_os_string();
        name.push(format!(".monica-{}", Uuid::new_v4()));
        stage(previous)?
            .persist_noclobber(path.with_file_name(name))
            .map_err(|_| Unusable)?;
        if snapshot(path)?.as_deref() != original {
            return Err(Unusable);
        }
        temp.persist(path).map_err(|_| Unusable)?;
    } else {
        temp.persist_noclobber(path).map_err(|_| Unusable)?;
    }
    Ok(())
}

pub(crate) fn setup(
    client: Client,
    descriptor: &Path,
    action: Action,
    expected: Option<&str>,
) -> Result<Value> {
    if !descriptor.is_absolute()
        || descriptor
            .file_name()
            .is_none_or(|n| n != "mcp-on-demand.json")
    {
        return Err(Unusable);
    }
    let path = client_path(client)?;
    let program = std::env::current_exe().map_err(|_| Unusable)?;
    let original = snapshot(&path)?;
    let revision = |value: Option<&str>| {
        fingerprint(&format!("{}\0{}", path.display(), value.unwrap_or("\0")))
    };
    if action != Action::Inspect && expected != Some(&revision(original.as_deref())) {
        return Err(Unusable);
    }
    let (changed, profile, repair) = edit(
        client,
        original.as_deref(),
        program.to_str().ok_or(Unusable)?,
        descriptor.to_str().ok_or(Unusable)?,
        action,
    )?;
    if let Some(contents) = &changed {
        write_checked(&path, original.as_deref(), contents)?;
    }
    Ok(
        json!({"path":path,"profile":profile.map(|id|fingerprint(&id.to_string())),"repair":repair,
        "revision":revision(changed.as_deref().or(original.as_deref()))}),
    )
}
