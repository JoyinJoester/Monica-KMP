"""Build the desktop-owned access service from this checkout."""
import argparse
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
BINARY = "monica-desktop-access" + (".exe" if os.name == "nt" else "")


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
        for src in [target / "release" / BINARY, HERE / "LICENSE", HERE / "NOTICE.md", HERE / "THIRD_PARTY_NOTICES.md"]:
            staged = Path(tmp) / src.name
            shutil.copy2(src, staged)
            os.replace(staged, output / src.name)


if __name__ == "__main__":
    main()
