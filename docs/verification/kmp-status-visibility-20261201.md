# KMP status visibility — 2026-12-01

Compact windows previously showed the status strip beneath the password/aggregate toolbar, but other pages fell back to a footer below the Dock. Settings also displayed the vault status. The user's accepted simplification is now applied consistently: compact desktop windows show no workspace status strip, and local Settings (root and subpages) show none at any width. Wide data/provider workspaces retain the bottom status bar.

The existing compact threshold is retained: width below 900dp, or width divided by text scale below 800dp. Inline strip registration and the password/aggregate insertion points are removed. When hidden, the bar reserves zero height; the page body keeps the same composition location so responsive transitions retain editors. An open status activity dialog closes when status becomes hidden and does not return on widening. A native provider workspace opened from Settings is still treated as a data workspace.

## Validation

29 desktop UI tests passed, zero failures/errors/skips. Windows packaging and Android shared-source compilation passed. The run completed in 1472.759 seconds. Packaged desktop JAR SHA256 matches the tested JAR: 7e96a85adca3e71925eabdf3a15166366b7a63a2b08949774422d454f52e4b8a. All changed source/test hashes match the frozen validation manifest.

The relevant tests cover every Dock destination at 390dp/1.5 text scale, Settings root and Database & Backup at 1180/620/390dp, exact lack of reserved footer height, large-text compact behavior, activity dialog disposal, wide status restoration, actual password draft retention across resizing, original compact Back navigation, native KeePass breadcrumbs and aggregate list/detail/filter navigation.

Actual Compose screenshots were inspected for the large-text compact Authenticator, Settings at 620dp and 1180dp, and the Chinese compact aggregate vault. The compact pages show their own controls and Dock without an extra status strip or reserved footer gap. Local Canvas previews for the compact Authenticator and Settings were also rendered and inspected. Images and editable sketches remain local under `C:/Users/joyins/Desktop/Monica-all/Monica-KMP/docs/design/20261201-status-visibility`; the compact preview link is saved in `canvas-url.txt`, and the Settings preview link in `canvas-settings-url.txt`.

The previous desktop trial was exited normally using its tray action. The newly packaged executable was launched from `D:/MonicaEvidence/20261201-kmp-status-visibility/distribution/main/app/Monica KMP/Monica KMP.exe`; the `Monica KMP` window was confirmed and brought forward for user testing. The launch receipt is retained in `trial-launch.json`. This confirms launch, while the automated UI coverage uses synthetic data.

No new user-visible strings. Synthetic fixtures only; no user database or real cloud account used by tests. Android compilation is a compatibility check, not device UI validation. Editable local M3E Canvas and actual screenshots remain outside Git in the ignored design folder. No release, tag or APK delivery.

The existing D-drive checkout and shared build/dependency caches are reused. Prior trial, failed logs and recovery evidence are retained. No new duplicate APK or R8 mapping is created; storage checks and retention reasons are recorded locally.

Local task records: `C:/Users/joyins/Desktop/Monica-all/.codex-tasks/20261201-kmp-status-visibility`. Build log, frozen source hashes, test XML and launch receipt: `D:/MonicaEvidence/20261201-kmp-status-visibility`.
