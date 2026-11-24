# KMP compact mouse menus and settings navigation — 2026-11-24

The Dock edit context menu stretched to its maximum width, and the Windows tray used a large touch-style panel. Settings navigation in the real desktop shell also discarded the selected page immediately after a mouse click.

## Changes

- Desktop context menus now size to intrinsic content within 160–300dp. A one-action Dock popup measures 160×40 at the test host's normal density. Outer padding is 4dp, base row height 32dp, icons 18dp and menu labels 13sp. Density and font scaling remain active; longer text grows or scrolls.
- The native Windows tray popup uses 208×176 logical units before application scaling, replacing 328×340. Its four actions share the compact spacing and keep existing keyboard navigation, focus, latest callbacks and authorization behavior.
- Settings has a stable shell content key. Its navigation still clears editor drafts, but incrementing editorGeneration no longer recreates SettingsScreen's remembered page/history. Other secondary editors retain their generation keys. Locking still disposes the settings tree.
- Three desktop test files cover menu size, five-language mouse targets, the actual enabled desktop workspace, sixteen wide settings entries and compact navigation/back at 1.5 font scale. Existing unsaved-change and Steam mouse regressions remain covered.

No encryption, KDF, storage format, provider or Steam protocol was changed. Eight source/test paths differ from the preceding Steam/Dock acceptance snapshot; the task-local source-changes.json records their before/after hashes.

## Verification

| Run | Passing/total | Elapsed |
| --- | --- | --- |
| `compact-menus-focused01` | 42/43 | 629.629s |
| `settings-shell-before01` | 0/1 | 134.924s |
| `compact-menus-settings-final02` | 56/58 | 439.749s |
| `compact-menus-settings-final03` | 57/58 | 529.652s |
| `compact-settings-narrow-final04` | 0/1 | 393.475s |
| `compact-settings-narrow-final05` | 1/1 | 412.950s |
| `compact-settings-android01` | Android main and instrumentation-test Kotlin compilation passed; no device | 293.851s |

The settings-shell-before01 test used production PasswordVaultScreen with LocalDesktopWorkspace enabled. It failed immediately after selecting SECURITY because settingsDetailVisible returned false. This confirms the disposal problem in the actual shell; the earlier standalone settings fixture had not enabled this shell state.

Final03 passed 57/58 across eight suites, including the sixteen wide settings entry paths and unchanged encrypted vault bytes. The remaining compact method passed final05 after test-only locator/label corrections. All 58 distinct methods therefore have passing results, with 1152 identical non-desktop-test input hashes between the two final runs. The full batch was not green, and no such claim is made.

The initial settings-analysis test selected two same-name controls in the split layout; its locator now selects the detail-pane action. Later fixture failures involved a duplicate Passkey body/top-bar title, a narrow layout using bottom navigation, its description appearing only in the unmerged semantics tree, and the actual Appearance resource being incorrectly written as Theme. Original page visibility, return behavior and unchanged-file assertions were retained. Failed runs and screenshots remain in the raw/local evidence.

Final05 packaged Windows successfully with 1462 unchanged before/after input hashes. Production JAR SHA-256: `addce850f902cc29be4de44e426d52dfbf1b755902f61560da2f38bc2a6d5f8a`. Its 7443 production classes match the compiled desktop bytes. Raw logs, copied XML and snapshots are under `D:/MonicaEvidence/20261119-kmp-complete-pc/raw`. Android compilation used no MuMu/AVD and retained the inherited device/user16 constraint.

## Design and preview

The local M3E Canvas was loaded and inspected before implementing the menu geometry. Editable JSON, the local project URL and Canvas/Compose rasters are retained only in ignored `docs/design/20261124-compact-menus/`. Inspected all five tray language variants, the 160×40 Dock popup, the real shell's wide Security detail and compact Appearance page. These are production Compose controls in test hosts, not native Windows interaction acceptance.

The independent synthetic fixture's three copied files matched their original hashes before/after copying. The new executable is `D:\MonicaEvidence\20261124-kmp-compact-menus\distribution\main\app\Monica KMP\Monica KMP.exe`; process 90836, native window 27733032, title `Monica KMP · 菜单与设置修复预览`. The old preview PID104916 and its data/distribution were preserved at launch. The new window was shown; initial foreground activation was rejected, followed by a separate normal AppActivate request. No native tray click or authenticated native walkthrough is claimed. Two tray icons can remain until the user exits the old preview.

No user vault, real Steam/cloud account, Android device, commit, push, release or APK delivery was involved. Existing unrelated working changes and earlier evidence remain preserved.
