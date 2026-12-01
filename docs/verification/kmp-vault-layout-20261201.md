# KMP vault layout correction — 2026-12-01

The compact desktop workspace previously placed the status strip above the page toolbar. The unified Vault page also retained a two-button capsule, ordinary rectangular filter chips and full-width folder rows after the password page had gained its newer filter controls.

## Changes

- Password and unified Vault lists now place the compact path/status strip immediately below the toolbar, followed by quick filters, folder shortcuts and the item list. The redundant page crumb is omitted inside these lists. Wide windows retain the bottom status bar with separate path, activity/sync, local security check and lock actions. Other routes retain a footer so editor/detail actions remain available.
- Inline placement follows the actual list composition. The app body keeps the same composition location across responsive transitions; unsaved editors survive resizing. Lock/privacy still dispose sensitive paths and menus immediately. One content-size animation owns strip height changes and respects reduced animations.
- Password and aggregate filters share Android's expressive chip tokens: 20dp resting/12dp selected or pressed corners, outlined surfaceContainerLow at rest, secondaryContainer selection, 24dp leading icons, and filled selected favorites.
- The unified Vault capsule now has folder, search and more actions. Its filter popup groups databases, local category folders, quick conditions and all supported item kinds, with accessible fixed-footer create/edit/clear/done actions. Local category changes reuse the existing guarded mutation dialog. Filter values remain separate from the password page. Existing native source open/unlock behavior remains authoritative; this change does not add native category metadata to aggregate items.
- Local folder shortcuts form a horizontal row; item groups use 24dp outside/4dp inside corners and round type icons. The aggregate source crumb returns within the aggregate instead of navigating to Passwords.

## Validation

- Round 01 compiled desktop production sources; new test compilation failed because waitUntil requires a named timeoutMillis argument. The original log is retained. Round 02 corrected only those two test calls.
- Round 02: 36 tests, zero failures/errors/skips: WorkspaceStatusInteractionTest (13), UnifiedVaultInteractionTest (8), PasswordFilterMenuInteractionTest (6), PasswordFilterNativeInteractionTest (1), PasswordFilterProviderTest (5), PasswordFilterOptionsTest (3).
- Coverage includes measured toolbar/path/shortcut/folder/list ordering; the three capsule actions; aggregate menu/shortcut state sharing and isolation from password filters; category create/rename; native password filtering; detail return; locked/private content disposal; keyboard activity navigation; local security refresh; and preserving a real unsaved editor across the breakpoint.
- Windows createDistributable passed. Packaged composeApp desktop JAR SHA256 matches the tested JAR. Android compileDebugKotlinAndroid passed. The combined second run completed in 1178.54 seconds.
- Actual Compose screenshots inspected: Chinese 390dp normal text; English 390dp at 1.5 text scale; Chinese 1180dp; aggregate popup normal and 1.5 Chinese text; password shortcut/menu light-theme controls; long-path compact status at 1.5 text scale. Screenshot and editable Canvas artifacts stay in the ignored local design directory.
- All 15 menu resource keys resolve in 20 locale configurations, including zh-CN inheriting zh. No new untranslated literal labels.

## Scope and evidence

Synthetic in-memory vaults and local provider fixtures only. Android compilation is a compatibility check, not Android device visual verification. No user database or real cloud account was used. No APK delivery or release/tag was performed.

Local run evidence: D:/MonicaEvidence/20261201-kmp-vault-layout. Task scripts, storage audit and recovery notes: .codex-tasks/20261201-kmp-vault-layout. Design source and screenshots: Monica-KMP/docs/design/20261201-vault-layout. No screenshot files or links are committed.

Existing D-drive checkout and dependency/build caches were reused. Prior failed logs/recovery artifacts are protected. The broader .codex-tasks budget audit located large historical tasks; an apparent duplicate R8 pair is already hard-linked to one underlying file, so deleting one reference would reclaim no content. No confirmed redundant task APK/mapping content was produced by this task.
