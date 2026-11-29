"""Build Android ABI libraries from the same verified tree as the host bindings."""
import argparse
import hashlib
import json
import os
import platform
import shutil
import subprocess
from pathlib import Path

from importlib.util import module_from_spec, spec_from_file_location


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--target-dir', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--ndk', type=Path, required=True)
    args = parser.parse_args()
    root = Path(__file__).resolve().parent
    spec = spec_from_file_location('native_builder', root / 'build-native.py')
    builder = module_from_spec(spec)
    spec.loader.exec_module(builder)
    builder.verify_sources(root / 'native')
    host, _ = builder.host_target()
    source = root / 'build' / ('native-pc-source' if platform.system() == 'Windows' else 'native-pc-source-' + host)
    files = {str(p.relative_to(source)): hashlib.sha256(p.read_bytes()).hexdigest()
             for p in source.rglob('*') if p.is_file()}
    assert files and (source / 'Cargo.toml').is_file()
    tool_host = {'Windows': 'windows-x86_64', 'Linux': 'linux-x86_64', 'Darwin': 'darwin-x86_64'}[platform.system()]
    tools = args.ndk / 'toolchains/llvm/prebuilt' / tool_host / 'bin'
    suffix = '.cmd' if platform.system() == 'Windows' else ''
    records = []
    for triple, abi in [('x86_64-linux-android', 'x86_64'), ('aarch64-linux-android', 'arm64-v8a')]:
        normalized = triple.replace('-', '_')
        linker = str(tools / (triple + '26-clang' + suffix))
        env = dict(os.environ, CARGO_BUILD_JOBS='1')
        env['CARGO_TARGET_' + normalized.upper() + '_LINKER'] = linker
        env['CC_' + normalized] = linker
        env['AR_' + normalized] = str(tools / ('llvm-ar.exe' if suffix else 'llvm-ar'))
        env['CARGO_TARGET_' + normalized.upper() + '_RUSTFLAGS'] = '-C link-arg=-Wl,-z,max-page-size=16384'
        subprocess.run(['cargo', 'build', '--locked', '--release', '--manifest-path', str(source / 'Cargo.toml'),
                        '-p', 'mdbx-ffi', '--target', triple, '--jobs', '1', '--target-dir', str(args.target_dir)],
                       env=env, check=True)
        library = args.target_dir / triple / 'release/libmdbx_ffi.so'
        digest = hashlib.sha256(library.read_bytes()).hexdigest()
        destination = args.output / 'jniLibs' / abi / library.name
        destination.parent.mkdir(parents=True, exist_ok=True)
        if not destination.exists() or hashlib.sha256(destination.read_bytes()).hexdigest() != digest:
            shutil.copy2(library, destination)
        assets = args.output / 'assets/mdbx-native'
        assets.mkdir(parents=True, exist_ok=True)
        (assets / (abi + '.sha256')).write_text(digest + '\n')
        records.append(dict(abi=abi, triple=triple, sha256=digest, bytes=library.stat().st_size))
    assert files == {str(p.relative_to(source)): hashlib.sha256(p.read_bytes()).hexdigest()
                     for p in source.rglob('*') if p.is_file()}, 'Native inputs changed during build'
    (args.output / 'assets/mdbx-native/build.json').write_text(json.dumps(dict(libraries=records, sources=files), indent=2))


if __name__ == '__main__':
    main()
