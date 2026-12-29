use mlua::{Lua, LuaOptions, StdLib, Value, VmState, chunk::ChunkMode};
use std::io::{self, Read, Write};
use std::process::ExitCode;
use std::time::{Duration, Instant};

const SOURCE_LIMIT: usize = 64 * 1024;
const TEXT_LIMIT: usize = 4096;

const FORM_FLAG: u32 = 1 << 31;
const MAX_FIELDS: usize = 16;
const MAX_ID: usize = 48;
// Count, then for each field: id length, id, type and (for strings) a u16 byte length.
const FORM_OVERHEAD: usize = 1 + MAX_FIELDS * (1 + MAX_ID + 1 + 2);

// One invocation per process. Only source and explicitly submitted values cross stdin.
pub fn run() -> ExitCode {
    #[cfg(windows)]
    if confine().is_err() || restrict_vm_thread().is_err() {
        return ExitCode::from(2);
    }
    let mut packet = Vec::new();
    let mut input = io::stdin().take((SOURCE_LIMIT + TEXT_LIMIT + FORM_OVERHEAD + 5) as u64);
    if input.read_to_end(&mut packet).is_err() || packet.len() < 4 {
        return ExitCode::FAILURE;
    }
    let header = u32::from_be_bytes(packet[..4].try_into().unwrap());
    let form = header & FORM_FLAG != 0;
    let len = (header & !FORM_FLAG) as usize;
    if !(1..=SOURCE_LIMIT).contains(&len) || packet.len() < 4 + len {
        return ExitCode::FAILURE;
    }
    let (source, payload) = packet[4..].split_at(len);
    let Ok(source) = str::from_utf8(source) else {
        return ExitCode::FAILURE;
    };
    match execute(source, payload, form) {
        Ok(output) if io::stdout().write_all(output.as_bytes()).is_ok() => ExitCode::SUCCESS,
        _ => ExitCode::FAILURE,
    }
}

fn decode_form(lua: &Lua, mut data: &[u8]) -> mlua::Result<mlua::Table> {
    let invalid = || mlua::Error::runtime("invalid form");
    let count = *data.split_off_first().ok_or_else(invalid)? as usize;
    if !(1..=MAX_FIELDS).contains(&count) {
        return Err(invalid());
    }
    let values = lua.create_table()?;
    let mut remaining = TEXT_LIMIT;
    for _ in 0..count {
        let len = *data.split_off_first().ok_or_else(invalid)? as usize;
        let key =
            str::from_utf8(data.split_off(..len).ok_or_else(invalid)?).map_err(|_| invalid())?;
        if !(1..=MAX_ID).contains(&len)
            || !key.starts_with(|c: char| c.is_ascii_lowercase())
            || !key
                .bytes()
                .all(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || b"._-".contains(&c))
            || values.contains_key(key)?
        {
            return Err(invalid());
        }
        match *data.split_off_first().ok_or_else(invalid)? {
            0 => {
                let mut length = [0; 2];
                data.read_exact(&mut length)?;
                let size = u16::from_be_bytes(length) as usize;
                remaining = remaining.checked_sub(size).ok_or_else(invalid)?;
                let text = str::from_utf8(data.split_off(..size).ok_or_else(invalid)?)
                    .map_err(|_| invalid())?;
                values.set(key, text)?;
            }
            tag @ (1 | 2) => {
                remaining = remaining.checked_sub(1).ok_or_else(invalid)?;
                values.set(key, tag == 2)?;
            }
            3 => {
                let number = *data.split_off_first().ok_or_else(invalid)?;
                if !(1..=100).contains(&number) {
                    return Err(invalid());
                }
                remaining = remaining.checked_sub(1).ok_or_else(invalid)?;
                values.set(key, number)?;
            }
            _ => return Err(invalid()),
        }
    }
    if !data.is_empty() {
        return Err(invalid());
    }
    Ok(values)
}

fn execute(source: &str, payload: &[u8], form: bool) -> mlua::Result<String> {
    let lua = Lua::new_with(
        StdLib::MATH | StdLib::STRING | StdLib::TABLE | StdLib::UTF8,
        LuaOptions::default(),
    )?;
    lua.set_memory_limit(8 * 1024 * 1024)?;
    let deadline = Instant::now() + Duration::from_millis(150);
    let budget = move || {
        if Instant::now() >= deadline {
            return Err(mlua::Error::runtime("deadline"));
        }
        Ok(VmState::Continue)
    };
    #[cfg(feature = "lua54")]
    lua.set_hook(
        mlua::HookTriggers::new().every_nth_instruction(4096),
        move |_, _| budget(),
    )?;
    #[cfg(feature = "luau")]
    lua.set_interrupt(move |_| budget());

    // No fallback to the VM globals or module search paths.
    let globals = lua.globals();
    let env = lua.create_table()?;
    for name in [
        "assert", "error", "ipairs", "next", "pairs", "select", "tonumber", "tostring", "type",
        "math", "string", "table", "utf8",
    ] {
        env.set(name, globals.get::<Value>(name)?)?;
    }
    #[cfg(feature = "lua54")]
    globals
        .get::<mlua::Table>("string")?
        .set("dump", Value::Nil)?;
    if form {
        env.set("values", decode_form(&lua, payload)?)?;
        env.set("input", "")?;
    } else {
        if payload.len() > TEXT_LIMIT {
            return Err(mlua::Error::runtime("input too large"));
        }
        env.set(
            "input",
            str::from_utf8(payload).map_err(mlua::Error::external)?,
        )?;
    }
    #[cfg(feature = "luau")]
    lua.sandbox(true)?;
    let finish: mlua::Function = lua
        .load(include_str!("sdk.lua"))
        .set_environment(env.clone())
        .eval()?;
    let result: Value = lua
        .load(source)
        .set_mode(ChunkMode::Text)
        .set_environment(env)
        .call(())?;
    let Value::String(output) = finish.call::<Value>(result)? else {
        return Err(mlua::Error::runtime("expected text"));
    };
    if output.as_bytes().len() > TEXT_LIMIT {
        return Err(mlua::Error::runtime("result too large"));
    }
    Ok(output.to_str()?.to_string())
}

#[cfg(windows)]
fn confine() -> io::Result<()> {
    use windows_sys::Win32::System::{JobObjects::*, Threading::GetCurrentProcess};
    // The job handle lives for this one-shot process. Fail closed before reading any code.
    unsafe {
        let job = CreateJobObjectW(std::ptr::null(), std::ptr::null());
        let mut limits = JOBOBJECT_EXTENDED_LIMIT_INFORMATION::default();
        limits.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_ACTIVE_PROCESS
            | JOB_OBJECT_LIMIT_PROCESS_MEMORY
            | JOB_OBJECT_LIMIT_PROCESS_TIME;
        limits.BasicLimitInformation.ActiveProcessLimit = 1;
        limits.BasicLimitInformation.PerProcessUserTimeLimit = 5_000_000; // 500 ms in 100 ns units
        limits.ProcessMemoryLimit = 64 * 1024 * 1024;
        let ui = JOBOBJECT_BASIC_UI_RESTRICTIONS {
            UIRestrictionsClass: JOB_OBJECT_UILIMIT_READCLIPBOARD
                | JOB_OBJECT_UILIMIT_WRITECLIPBOARD
                | JOB_OBJECT_UILIMIT_HANDLES
                | JOB_OBJECT_UILIMIT_DESKTOP,
        };
        if job.is_null()
            || SetInformationJobObject(
                job,
                JobObjectExtendedLimitInformation,
                (&limits as *const JOBOBJECT_EXTENDED_LIMIT_INFORMATION).cast(),
                std::mem::size_of_val(&limits) as u32,
            ) == 0
            || SetInformationJobObject(
                job,
                JobObjectBasicUIRestrictions,
                (&ui as *const JOBOBJECT_BASIC_UI_RESTRICTIONS).cast(),
                std::mem::size_of_val(&ui) as u32,
            ) == 0
            || AssignProcessToJobObject(job, GetCurrentProcess()) == 0
        {
            return Err(io::Error::last_os_error());
        }
    }
    Ok(())
}

// The VM runs synchronously on this thread. The extra access check uses a
// restricting SID that ordinary user files do not grant. Existing stdio pipes
// remain usable. Do not start VM work on unconfined threads.
#[cfg(windows)]
fn restrict_vm_thread() -> io::Result<()> {
    use std::os::windows::io::{AsRawHandle, FromRawHandle, OwnedHandle};
    use std::ptr::{null, null_mut};
    use windows_sys::Win32::{Security::*, System::Threading::*};
    unsafe {
        let mut token = null_mut();
        if OpenProcessToken(
            GetCurrentProcess(),
            TOKEN_DUPLICATE | TOKEN_QUERY,
            &mut token,
        ) == 0
        {
            return Err(io::Error::last_os_error());
        }
        let token = OwnedHandle::from_raw_handle(token);
        let mut sid_storage = [0u32; SECURITY_MAX_SID_SIZE as usize / 4];
        let mut length = SECURITY_MAX_SID_SIZE;
        let sid = sid_storage.as_mut_ptr().cast();
        if CreateWellKnownSid(WinNullSid, null_mut(), sid, &mut length) == 0 {
            return Err(io::Error::last_os_error());
        }
        let restriction = SID_AND_ATTRIBUTES {
            Sid: sid,
            Attributes: 0,
        };
        let mut restricted = null_mut();
        if CreateRestrictedToken(
            token.as_raw_handle(),
            DISABLE_MAX_PRIVILEGE,
            0,
            null(),
            0,
            null(),
            1,
            &restriction,
            &mut restricted,
        ) == 0
        {
            return Err(io::Error::last_os_error());
        }
        let restricted = OwnedHandle::from_raw_handle(restricted);
        if IsTokenRestricted(restricted.as_raw_handle()) == 0
            || ImpersonateLoggedOnUser(restricted.as_raw_handle()) == 0
        {
            return Err(io::Error::last_os_error());
        }
    }
    Ok(())
}

#[cfg(all(windows, test))]
#[test]
fn vm_thread_cannot_reopen_an_ordinary_host_file() {
    let path = std::env::current_exe().unwrap();
    std::fs::File::open(&path).unwrap();
    restrict_vm_thread().unwrap();
    let opened = std::fs::File::open(path);
    assert_ne!(unsafe { windows_sys::Win32::Security::RevertToSelf() }, 0);
    assert_eq!(opened.unwrap_err().kind(), io::ErrorKind::PermissionDenied);
}
