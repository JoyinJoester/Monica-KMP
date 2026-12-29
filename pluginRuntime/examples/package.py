"""Build the example packages using only the Python standard library."""
from pathlib import Path
import sys
from zipfile import ZIP_DEFLATED, ZipFile

examples = Path(__file__).resolve().parent
output = Path(sys.argv[1]) if len(sys.argv) == 2 else Path.cwd()
output.mkdir(parents=True, exist_ok=True)
for example, entry in (
    ("lua54", "main.lua"),
    ("luau", "main.luau"),
    ("format-lines", "main.lua"),
    ("entry-label", "main.luau"),
):
    with ZipFile(output / f"{example}.monicaplugin", "w", ZIP_DEFLATED) as package:
        for name in ("manifest.json", entry):
            package.write(examples / example / name, name)
