"""Build the desktop-owned access service from this checkout."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
SUFFIX = ".exe" if os.name == "nt" else ""
BINARIES = ["monica-desktop-access", "monica-pass", "monica-browser-host"]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--target", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--toolchain", default="1.97.0")
    args = parser.parse_args()
    target = args.target.resolve()
    subprocess.run(["cargo", "+" + args.toolchain, "build", "--locked", "--release",
                    "--manifest-path", str(HERE / "Cargo.toml"), "--target-dir", str(target)],
                   cwd=HERE, check=True)
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output) as tmp:
        for src in [*(target / "release" / (name + SUFFIX) for name in BINARIES), HERE / "LICENSE", HERE / "NOTICE.md", HERE / "THIRD_PARTY_NOTICES.md"]:
            staged = Path(tmp) / src.name
            shutil.copy2(src, staged)
            os.replace(staged, output / src.name)

    for alias in ["monica", "monicapass"]:
        shutil.copy2(output / ("monica-pass" + SUFFIX), output / (alias + SUFFIX))
    names = [*(name + SUFFIX for name in BINARIES + ["monica", "monicapass"]), "LICENSE", "NOTICE.md", "THIRD_PARTY_NOTICES.md"]
    if os.name == "nt":
        name = "scripts/install-browser.ps1"
        (output / name).parent.mkdir(exist_ok=True)
        shutil.copy2(HERE / name, output / name)
        names.append(name)
    manifest = {"version": 1, "files": {name: hashlib.sha256((output / name).read_bytes()).hexdigest() for name in names}}
    (output / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")

if __name__ == "__main__":
    main()
