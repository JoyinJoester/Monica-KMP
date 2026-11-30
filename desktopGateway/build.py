"""Build the desktop console from a pinned Git tree, using KMP's MDBX crates."""
import argparse
import re
import tomllib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

PIN = "341c4c008807885a86e0a1b7bcce232b9c439026"
ORIGIN = "https://github.com/Monica-Pass/Monica-cli.git"
HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
SOURCES = ("Cargo.toml", "Cargo.lock", "build.rs", "src", "tests", "LICENSE",
           "THIRD_PARTY_NOTICES.md", "docs", "README.md", "README.en.md")


def write_changed(path, data):
    if path.is_file() and path.read_bytes() == data:
        return
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data)


def bundled_manifest(data, crates):
    """Resolve the pinned CLI's MDBX dependency declarations against this distribution's engine."""
    source = data.decode('utf-8')
    dependencies = tomllib.loads(source)['dependencies']
    local = {name: spec['path'] for name, spec in dependencies.items()
             if isinstance(spec, dict) and 'path' in spec}
    if not local:
        raise ValueError("Expected local MDBX engine dependencies in the CLI")
    for name, relative in local.items():
        package = dependencies[name].get('package', name)
        if not re.fullmatch(r'mdbx-[a-z0-9-]+', package) or relative != '../mdbx/crates/' + package:
            raise ValueError("Unsupported local CLI dependency: " + name)
        target = crates / package
        if tomllib.loads((target / 'Cargo.toml').read_text('utf-8'))['package']['name'] != package:
            raise ValueError("Bundled engine package does not match " + name)
        # Preserve other TOML and quoting; verify the resulting manifest semantically.
        substitution = re.compile(r"""(\bpath\s*=\s*)(["'])""" + re.escape(relative) + r"""\2""")
        source = substitution.sub(lambda match: match[1] + '"' + target.as_posix().replace('"', '\\"') + '"', source)
    adjusted = tomllib.loads(source)
    expected = tomllib.loads(data.decode('utf-8'))
    for name in local:
        spec = expected['dependencies'][name]
        spec['path'] = (crates / spec.get('package', name)).as_posix()
    if adjusted != expected:
        raise ValueError("Unrecognized MDBX dependency manifest")
    return source.encode('utf-8')


def materialize(repo, dest):
    # Read blobs by object ID, never from a developer's working files.
    def git(*args):
        return subprocess.check_output(["git", "--no-replace-objects", "-C", str(repo), *args])
    if git("rev-parse", PIN + "^{commit}").decode().strip() != PIN:
        raise ValueError("Gateway revision is not available")
    records = git("ls-tree", "-rz", PIN, "--", *SOURCES).split(b"\0")
    entries = []
    for record in filter(None, records):
        meta, rawname = record.split(b"\t", 1)
        mode, kind, oid = meta.split()
        name = rawname.decode("utf-8")
        if kind != b"blob" or mode not in (b"100644", b"100755") or not (dest / name).resolve().is_relative_to(dest.resolve()):
            raise ValueError("Unsafe source entry")
        entries.append((name, oid))
    assert len(entries) > 100
    batch = subprocess.run(["git", "--no-replace-objects", "-C", str(repo), "cat-file", "--batch"],
                           input=b"".join(oid + b"\n" for _, oid in entries), capture_output=True, check=True).stdout
    pos = 0
    engine = ROOT / "mdbxNative/native/crates"
    for name, oid in entries:
        end = batch.index(b"\n", pos)
        got, kind, size = batch[pos:end].split()
        assert got == oid and kind == b"blob"
        pos = end + 1
        data = batch[pos:pos + int(size)]
        pos += int(size) + 1
        if name == "Cargo.toml":
            data = bundled_manifest(data, engine)
        write_changed(dest / name, data)
    assert pos == len(batch)


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--source", type=Path, help="existing Git checkout containing the pinned commit")
    p.add_argument("--work", required=True, type=Path)
    p.add_argument("--target", required=True, type=Path)
    p.add_argument("--output", required=True, type=Path)
    p.add_argument("--toolchain", help="optional rustup toolchain (default: 1.97.0)")
    p.add_argument("--test", action="store_true")
    args = p.parse_args()
    work = args.work.resolve()
    work.mkdir(parents=True, exist_ok=True)
    repo = args.source
    if repo is None:
        repo = work / "source.git"
        if not repo.exists():
            subprocess.run(["git", "init", "--bare", str(repo)], check=True)
        if subprocess.run(["git", "-C", str(repo), "cat-file", "-e", PIN + "^{commit}"],
                          stderr=subprocess.DEVNULL).returncode:
            subprocess.run(["git", "-C", str(repo), "fetch", "--depth=1", ORIGIN, PIN], check=True)
    dest = work / ("cli-" + PIN[:12])
    materialize(repo, dest)
    cmd = ["cargo", "+" + (args.toolchain or "1.97.0"), "test" if args.test else "build",
           "--release", "--locked", "--manifest-path", str(dest / "Cargo.toml"),
           "--target-dir", str(args.target.resolve())]
    if args.test:
        cmd += ["--lib", "--bin", "monica-pass", "--", "--test-threads=1"]
    else:
        cmd += ["--bin", "monica-pass"]
    # No Cargo invocation uses the source checkout or the profile directory as a target.
    subprocess.run(cmd, cwd=dest, env={**os.environ, "CARGO_INCREMENTAL": "0"}, check=True)
    if not args.test:
        output = args.output.resolve()
        output.mkdir(parents=True, exist_ok=True)
        name = "monica-pass.exe" if os.name == "nt" else "monica-pass"
        binary = args.target.resolve() / "release" / name
        with tempfile.TemporaryDirectory(dir=output) as staging:
            staged = Path(staging) / name
            shutil.copy2(binary, staged)
            os.replace(staged, output / name)
        for file in ("LICENSE", "THIRD_PARTY_NOTICES.md", "README.md", "README.en.md"):
            write_changed(output / file, (dest / file).read_bytes())
        write_changed(output / "SOURCE.txt", (ORIGIN + "\n" + PIN + "\n" +
                      "Built against the desktop distribution's mdbxNative/native crates.\n").encode())


if __name__ == "__main__":
    main()
