fn main() {
    // Prefer static archives over MinGW's import libraries, even for transitive links.
    let target = std::env::var("TARGET").unwrap();
    if target.ends_with("windows-gnu") && cfg!(feature = "luau") {
        let compiler = std::env::var_os("CXX").unwrap_or_else(|| "g++".into());
        let out = std::path::PathBuf::from(std::env::var_os("OUT_DIR").unwrap());
        for name in ["libstdc++.a", "libwinpthread.a"] {
            let output = std::process::Command::new(&compiler)
                .arg(format!("-print-file-name={name}"))
                .output()
                .expect("locate MinGW runtime");
            let archive = String::from_utf8(output.stdout).unwrap();
            std::fs::copy(archive.trim(), out.join(name)).expect("stage static runtime");
        }
        println!("cargo:rustc-link-search=native={}", out.display());
        println!("cargo:rustc-link-arg=-lwinpthread");
    }
}
