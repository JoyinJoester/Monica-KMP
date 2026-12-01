# KMP screenshot protection toggle — 2026-12-01

Screenshot Protection previously opened a second settings page containing a single switch. The Settings overview and its search results now show the switch directly. Clicking the row or the visible switch changes the existing preference immediately and leaves the current settings navigation in place. The subtitle reflects the current state.

The overview reuses the existing accessible switch row, including its single toggle action, disabled state, connected group corners and compact/large-text layout. Other overview entries retain their navigation behavior. The obsolete detail rendering is removed. Legacy `SCREENSHOT_PROTECTION` page requests locate the control in a filtered overview without changing its value. Quick setup keeps its existing switch. No new user-visible strings or preference format changes.

## Validation

11 desktop UI tests passed, zero failures/errors/skips. Windows packaging and Android shared-source compilation passed. The run completed in 1153.664 seconds. Packaged desktop JAR SHA256 matches the tested JAR: 5070155cd9c492d6ee4abab174335d508829c74c1a3be32fe0eabc871e93ee1a. All changed source/test hashes match the frozen validation manifest.

The updated existing tests cover displaying/searching without preference or encrypted-file writes, direct row and switch-area toggling, persisted off state after opening the encrypted vault in an independent service, compact large text, window resizing, Chinese text, legacy navigation without changing the preference, quick setup and the other settings pages.

Local M3E Canvas was rendered and inspected using the editable sketch and link under `C:/Users/joyins/Desktop/Monica-all/Monica-KMP/docs/design/20261201-capture-toggle`. Initial preview lacked its icon font; the final preview loaded the font and was checked again. Canvas and actual Compose screenshots remain local and are not committed.

Actual Compose screenshots inspected: `settings-capture-en.png` shows the wide overview search result with a direct switch and no capture detail page; `settings-capture-compact-large-zh.png` shows the Chinese overview at 390dp/1.5 text scale, including the off state and an accessible switch below its text. The updated Windows executable was launched after normal tray exit of the previous trial, its `Monica KMP` window was confirmed and brought forward. The launch receipt is retained locally in `trial-launch.json`. Trial launch is distinct from the automated synthetic-data assertions.

Tests use synthetic vaults, with no user database or real cloud account. Android compilation checks compatibility only; no Android device UI or operating-system capture-blocking behavior is claimed by these tests. Existing capture enforcement and locked-screen behavior are unchanged. No release, tag or APK delivery.

The D-drive checkout, incremental build directory and shared dependency caches were reused. Task records are under `C:/Users/joyins/Desktop/Monica-all/.codex-tasks/20261201-kmp-capture-toggle`; logs, frozen hashes, test XML and the Windows distribution are under `D:/MonicaEvidence/20261201-kmp-capture-toggle`. Recent source/build/log/recovery material and the active desktop trial are retained. No duplicate APK or R8 mapping was created.
