"""Reject mobile sheet rendering in source sets compiled into the desktop app."""
from pathlib import Path
import re

root = Path(__file__).resolve().parents[1]
sources = root / "composeApp/src"
sheet_api = re.compile(r"\b(?:ModalBottomSheet|BottomSheetScaffold)\b")
violations = []
for source_set in ("commonMain", "desktopMain", "jvmMain", "nativeJvmMain"):
    for path in (sources / source_set).rglob("*.kt"):
        if sheet_api.search(path.read_text(encoding="utf-8")):
            violations.append(path.relative_to(root).as_posix())
if violations:
    raise SystemExit("Desktop/shared code must use AdaptiveModalPanel or a desktop popup/page:\n" + "\n".join(violations))
android_panel = sources / "androidMain/kotlin/com/monicapass/kmp/ui/AdaptiveModalPanel.android.kt"
assert "ModalBottomSheet(" in android_panel.read_text(encoding="utf-8")
print("PASS: bottom sheet rendering is isolated to Android; desktop/shared source sets contain no direct sheet API.")
