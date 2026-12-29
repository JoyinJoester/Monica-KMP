use mlua::{Lua, LuaOptions, StdLib, Value, VmState, chunk::ChunkMode};
use std::io::{self, Read, Write};
use std::process::ExitCode;
use std::time::{Duration, Instant};

const SOURCE_LIMIT: usize = 64 * 1024;
const TEXT_LIMIT: usize = 4096;

// One invocation per process. Only the entry point and explicitly supplied text cross stdin.
pub fn run() -> ExitCode {
    #[cfg(windows)]
    if confine().is_err() {
        return ExitCode::from(2);
    }
    let mut packet = Vec::new();
    let mut input = io::stdin().take((SOURCE_LIMIT + TEXT_LIMIT + 5) as u64);
    if input.read_to_end(&mut packet).is_err() || packet.len() < 4 {
        return ExitCode::FAILURE;
    }
    let len = u32::from_be_bytes(packet[..4].try_into().unwrap()) as usize;
    if !(1..=SOURCE_LIMIT).contains(&len)
        || !(4 + len..=4 + len + TEXT_LIMIT).contains(&packet.len())
    {
        return ExitCode::FAILURE;
    }
    let (source, text) = packet[4..].split_at(len);
    let (Ok(source), Ok(text)) = (str::from_utf8(source), str::from_utf8(text)) else {
        return ExitCode::FAILURE;
    };
    match execute(source, text) {
        Ok(output) if io::stdout().write_all(output.as_bytes()).is_ok() => ExitCode::SUCCESS,
        _ => ExitCode::FAILURE,
    }
}

fn execute(source: &str, text: &str) -> mlua::Result<String> {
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
    env.set("input", lua.create_string(text)?)?;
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
