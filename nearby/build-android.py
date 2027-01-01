"""Build the LAN and WebRTC dispatcher for Android ABIs."""
import argparse
import hashlib
import json
import os
import platform
import shutil
import subprocess
from pathlib import Path


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--target-dir', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--ndk', type=Path, required=True)
    args = parser.parse_args()
    root = Path(__file__).resolve().parent
    if not (args.ndk / 'toolchains/llvm/prebuilt').is_dir():
        raise SystemExit(f'Android NDK not found at {args.ndk}')
    tool_host = {'Windows': 'windows-x86_64', 'Linux': 'linux-x86_64',
                 'Darwin': 'darwin-x86_64'}[platform.system()]
    tools = args.ndk / 'toolchains/llvm/prebuilt' / tool_host / 'bin'
    suffix = '.cmd' if platform.system() == 'Windows' else ''
    records = []
    for triple, abi in [('x86_64-linux-android', 'x86_64'),
                        ('aarch64-linux-android', 'arm64-v8a')]:
        normalized = triple.replace('-', '_')
        linker = str(tools / (triple + '26-clang' + suffix))
        if not Path(linker).is_file():
            raise SystemExit(f'Android NDK linker not found at {linker}')
        env = dict(os.environ, CARGO_BUILD_JOBS='1')
        env['CARGO_TARGET_' + normalized.upper() + '_LINKER'] = linker
        env['CC_' + normalized] = linker
        env['AR_' + normalized] = str(tools / ('llvm-ar.exe' if suffix else 'llvm-ar'))
        env['CARGO_TARGET_' + normalized.upper() + '_RUSTFLAGS'] = '-C link-arg=-Wl,-z,max-page-size=16384'
        subprocess.run(['cargo', '+1.97.0', 'build', '--lib', '--locked', '--release', '--manifest-path',
                        str(root / 'Cargo.toml'), '--target', triple, '--jobs', '1',
                        '--target-dir', str(args.target_dir)], env=env, check=True)
        library = args.target_dir / triple / 'release/libmonica_lan_sync.so'
        digest = hashlib.sha256(library.read_bytes()).hexdigest()
        destination = args.output / 'jniLibs' / abi / library.name
        destination.parent.mkdir(parents=True, exist_ok=True)
        if not destination.exists() or hashlib.sha256(destination.read_bytes()).hexdigest() != digest:
            shutil.copy2(library, destination)
        records.append(dict(abi=abi, triple=triple, sha256=digest, bytes=library.stat().st_size))
    (args.output / 'build.json').write_text(json.dumps(dict(libraries=records), indent=2) + '\n')


if __name__ == '__main__':
    main()
