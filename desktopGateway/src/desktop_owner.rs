//! The installed command interface shares the unlocked desktop's lifetime.
//! The descriptor contains a local IPC capability, never a vault secret.
use crate::desktop_access::{descriptor, exchange, Descriptor};
use crate::error::{GatewayError, Result};
use serde_json::json;
use std::path::PathBuf;
use std::sync::{Arc, atomic::{AtomicBool, Ordering}};
use std::time::Duration;
use std::sync::{OnceLock, RwLock};

static ACTIVE: OnceLock<RwLock<Option<Arc<Descriptor>>>> = OnceLock::new();
pub(crate) fn verify_current() -> Result<()> {
    let current = ACTIVE.get_or_init(|| RwLock::new(None)).read().map_err(|_| GatewayError::StateUnavailable)?.clone();
    if let Some(d) = current { alive(&d)?; }
    Ok(())
}

pub(crate) fn default_descriptor() -> Result<PathBuf> {
    // A public descriptor path supports portable desktop profiles and isolated tests.
    if let Some(path) = std::env::var_os("MONICA_KMP_OWNER") {
        let path = PathBuf::from(path);
        return if path.is_absolute() { Ok(path) } else { Err(GatewayError::InvalidConfig) };
    }
    let exe = std::env::current_exe().map_err(|_| GatewayError::StateUnavailable)?;
    let marker = exe.parent().ok_or(GatewayError::InvalidConfig)?.join("monica-kmp-install.json");
    if marker.exists() {
        let value: serde_json::Value = crate::config::read_json(&marker, 8192)?;
        let path = value["owner"].as_str().ok_or(GatewayError::InvalidConfig)?;
        if !PathBuf::from(path).is_absolute() { return Err(GatewayError::InvalidConfig); }
        return Ok(PathBuf::from(path));
    }
    #[cfg(windows)]
    let root = std::env::var_os("APPDATA").map(PathBuf::from).map(|p| p.join("Monica Pass"));
    #[cfg(target_os = "macos")]
    let root = std::env::var_os("HOME").map(PathBuf::from).map(|p| p.join("Library/Application Support/Monica Pass"));
    #[cfg(all(unix, not(target_os = "macos")))]
    let root = std::env::var_os("XDG_DATA_HOME").map(PathBuf::from)
        .or_else(|| std::env::var_os("HOME").map(|p| PathBuf::from(p).join(".local/share")))
        .map(|p| p.join("Monica Pass"));
    Ok(root.ok_or(GatewayError::DesktopGrantUnavailable)?.join("cli-runtime/owner-session"))
}

fn alive(d: &Descriptor) -> Result<()> {
    let data = exchange(d, json!({"op":"owner"}))?;
    if data["unlocked"] == true { Ok(()) } else { Err(GatewayError::UnlockRequired) }
}

pub struct DesktopLease { stopped: Arc<AtomicBool>, descriptor: Arc<Descriptor> }
impl DesktopLease {
    pub fn acquire() -> Result<Self> {
        let d = Arc::new(descriptor(&default_descriptor()?)?);
        alive(&d)?;
        *ACTIVE.get_or_init(|| RwLock::new(None)).write().map_err(|_| GatewayError::StateUnavailable)? = Some(d.clone());
        let stopped = Arc::new(AtomicBool::new(false));
        let flag = stopped.clone();
        let descriptor = d.clone();
        std::thread::spawn(move || {
            while !flag.load(Ordering::Acquire) {
                std::thread::sleep(Duration::from_millis(200));
                if !flag.load(Ordering::Acquire) && alive(&d).is_err() {
                    // No new desktop session can revive this process's old descriptor.
                    std::process::exit(1);
                }
            }
        });
        Ok(Self { stopped, descriptor })
    }
}
impl Drop for DesktopLease {
    fn drop(&mut self) {
        self.stopped.store(true, Ordering::Release);
        if let Ok(mut active) = ACTIVE.get_or_init(|| RwLock::new(None)).write() {
            if active.as_ref().is_some_and(|d| Arc::ptr_eq(d,&self.descriptor)) { *active = None; }
        }
    }
}
