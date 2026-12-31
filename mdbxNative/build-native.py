#!/usr/bin/env python3
"""Build the pinned MDBX tree and PC overlay for the current desktop host."""
import argparse
import hashlib
import json
import platform
import shutil
import subprocess
from pathlib import Path


def host_target(system=None, machine=None):
    system = system or platform.system()
    machine = (machine or platform.machine()).lower()
    arch = {'amd64': 'x86_64', 'x86_64': 'x86_64', 'arm64': 'aarch64', 'aarch64': 'aarch64'}.get(machine)
    if arch is None or (system == 'Windows' and arch != 'x86_64'):
        raise ValueError('Unsupported desktop architecture')
    names = {'Windows': ('windows', 'mdbx_ffi.dll'), 'Linux': ('linux', 'libmdbx_ffi.so'),
             'Darwin': ('macos', 'libmdbx_ffi.dylib')}
    if system not in names:
        raise ValueError('Unsupported desktop operating system')
    os_id, library = names[system]
    return os_id + '-' + arch, library


def verify_sources(source):
    manifest = json.loads((source / 'ANDROID_SOURCE_MANIFEST.json').read_text())
    binaries = json.loads((source / 'BINARY_SOURCE_MANIFEST.json').read_text())
    for name, expected in binaries.items():
        if hashlib.sha256((source / name).read_bytes()).hexdigest() != expected:
            raise ValueError('Pinned binary fixture changed: ' + name)
    for name, expected in manifest['files'].items():
        data = (source / name).read_bytes().replace(b'\r\n', b'\n')
        if hashlib.sha256(data).hexdigest() != expected:
            raise ValueError('Pinned native source changed: ' + name)


def apply_tree_overlay(root, compiled):
    # Apply only to the verified generated copy; discovery must not reach the user's git index.
    import os
    for crate, parent, source in [
        ('mdbx-storage-core', 'connection/mod.rs', 'recovery_connection'),
        ('mdbx-ffi', 'vault_facade.rs', 'recovery_reader'),
        ('mdbx-ffi', 'object_facade.rs', 'pc_object_search'),
        ('mdbx-storage-ops', 'repo/object_summary.rs', 'pc_title_scan'),
    ]:
        entry = compiled / 'crates' / crate / 'src' / parent
        target = entry.parent / (source + '.rs')
        shutil.copyfile(root / 'native-overlay' / target.name, target)
        with entry.open('a', encoding='utf-8') as stream:
            stream.write('\n#[path = "' + target.name + '"] mod ' + source + ';\n')
    subprocess.run(['git', 'apply', '--no-index', '--ignore-space-change',
                    str(root / 'native-overlay/tree-retirement.patch')], cwd=compiled, check=True,
                   env={**os.environ, 'GIT_CEILING_DIRECTORIES': str(compiled.parent)})


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--target-dir', required=True, type=Path)
    parser.add_argument('--bindings', required=True, type=Path)
    parser.add_argument('--resources', required=True, type=Path)
    args = parser.parse_args()
    root = Path(__file__).resolve().parent
    source = root / 'native'
    host, library = host_target()
    verify_sources(source)
    if subprocess.check_output(['uniffi-bindgen', '--version'], text=True).strip() != 'uniffi-bindgen 0.31.1':
        raise ValueError('Install uniffi-bindgen 0.31.1 before building')
    compiled = root / 'build' / ('native-pc-source-' + host)
    # Only generated source below this module's build directory is replaced.
    if compiled.exists():
        if compiled.is_symlink() or compiled.resolve().parent != (root / 'build').resolve():
            raise ValueError('Unsafe generated source directory')
        shutil.rmtree(compiled)
    shutil.copytree(source, compiled)
    overlays = [('pc_guarded_composite.rs', 'mdbx-ffi', 'mod'), ('pc_revision.rs', 'mdbx-storage', 'pub mod'),
                ('pc_snapshots.rs', 'mdbx-ffi', 'mod')]
    for name, crate, visibility in overlays:
        destination = compiled / 'crates' / crate / 'src'
        shutil.copy2(root / 'native-overlay' / name, destination / name)
        with (destination / 'lib.rs').open('a', encoding='utf-8') as output:
            output.write('\n' + visibility + ' ' + Path(name).stem + ';\n')
    apply_tree_overlay(root, compiled)
    subprocess.run(['cargo', 'build', '--manifest-path', str(compiled / 'Cargo.toml'), '--locked', '--release',
                    '-p', 'mdbx-ffi', '--jobs', '1', '--target-dir', str(args.target_dir)], check=True)
    binary = args.target_dir / 'release' / library
    subprocess.run(['uniffi-bindgen', 'generate', '--library', str(binary), '--language', 'kotlin',
                    '--config', str(source / 'bindings-windows.toml'), '--out-dir', str(args.bindings)],
                   cwd=compiled, check=True)
    resource = args.resources / 'monica-native' / host
    resource.mkdir(parents=True, exist_ok=True)
    shutil.copy2(binary, resource / library)
    (resource / 'mdbx_ffi.sha256').write_text(hashlib.sha256(binary.read_bytes()).hexdigest() + '\n')
    shutil.copy2(source / 'LICENSE', resource / 'LICENSE')


if __name__ == '__main__':
    import sys
    if len(sys.argv) == 3 and sys.argv[1] == '--apply-tree-overlay':
        apply_tree_overlay(Path(__file__).resolve().parent, Path(sys.argv[2]).resolve())
    else:
        main()
