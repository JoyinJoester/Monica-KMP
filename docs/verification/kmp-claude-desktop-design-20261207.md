# Claude-led desktop redesign — 2026-12-07

The desktop UI now has an optional expanded navigation rail, connected theme controls and a shared visual treatment for local and external vaults. Claude Code used its configured default model and owned the layout and visual direction; Codex reviewed functional behavior and completed verification.

## Changes

- The Dock expands from 80dp to 208dp when the viewport is at least 1120dp wide. It displays full destination labels, retains ordering and visibility controls, and keeps Settings anchored. The workspace measures its actual remaining width during expansion. Crossing the width breakpoint collapses the rail immediately and preserves search and editor state.
- Passwords, authenticator/passkey details, wallet, settings, generator and external database pages share tonal surfaces, title treatments, section cards and fixed action areas. The lock form and empty states use official Material shapes. Desktop filters retain their centered presentation and keyboard controls.
- Official `WideNavigationRailItem`, `TopAppBar`, `NavigationDrawerItem`, `FilterChip`, connected `ToggleButton`, buttons and slider primitives supply interaction. Gradients, card decoration and the compact database tool ribbon are custom compositions chosen by Claude. This change does not claim every visual element is an official component or add dependency upgrades.
- Dense slider ticks are hidden through `SliderDefaults.Track`, while integer keyboard/accessibility steps remain intact. Reduced-motion feedback settles directly; detail selection does not introduce a new spring entrance.
- Status breadcrumbs retain the vault, page, folder and item path. Spacing before the breadcrumb is now layout spacing rather than a leading text space.

Provider authorization, vault formats, encryption and gateway implementation are unchanged.

## Verification

Verification used the existing D: checkout, shared dependency/native caches, JDK 25 and Windows desktop test runtime. No clean build or repository copy was created.

The initial compile failed on an unavailable `ToggleButtonDefaults.toggleButtonColors` API; it was corrected to `colors`. The first focused run passed 40/41 tests; a new navigation test used a nonexistent search tag. Correcting the real selectors produced **41/41 passing tests** in `m3e-verify-2`.

Review then caught the loss of integer stepping when dense ticks were hidden by setting steps to zero. The final implementation preserves the original integer steps and only suppresses tick drawing. Claude also adjusted expanded navigation label alignment after reviewing its screenshot.

The broader `regression-final` run passed **126/135** tests. Its nine failures came from three fixture assumptions: three lock-screen tests sampled a pixel now inside the decorative radial wash, five breadcrumb tests expected the removed leading space, and one generator test searched for `Passphrase` although the actual resource label is `Phrase`. The fixes sample both uncovered bottom corners without relaxing exact palette equality, retain exact full path assertions with the current spacing, and resolve the generator label from the resource. Authentication, vault-byte preservation, directory navigation and keyboard assertions remain in place.

Final `acceptance` passed **53/53** tests with no failures or skips: Dock 15, status 27, appearance 3 and utility pages 8. Windows `:composeApp:createDistributable` succeeded in the same invocation (146.077 seconds). All **168 distinct tests** across the applicable runs have passing results. This is a combined result, not a single all-green 168-test invocation. SHA256 manifests confirm the final production sources match the broader regression; the final acceptance reran all corrected tests and the last Dock alignment change.

Coverage includes filtering, keyboard navigation, resizing and editor retention, settings ownership, immediate selection rendering, generator options and exact integer stepping, status paths and lock handling, plus 22 encrypted synthetic KeePass/MDBX/Bitwarden workspace tests. Actual Compose screenshots were inspected for expanded navigation, local/password/passkey/wallet details, settings, generator, filters, MDBX and connected vault search, including light/dark/OLED and large-text examples. Screenshots use synthetic data and remain outside Git.

This verification is limited to Windows desktop. It does not establish macOS/Linux/Android runtime coverage, real cloud account behavior or whole-application performance benchmarks. No additional user-facing Monica instance was launched.

## Evidence and storage

Local evidence: `D:/MonicaEvidence/20261207-kmp-claude-free-design/`. It contains the design handoff, failed and successful logs, test XML, source hashes, coverage receipt, screenshots, gallery and one Windows distribution. Recent artifacts and recovery evidence remain protected. No obsolete APK or duplicate R8 mapping was generated, and previously rejected historical cleanup was not retried. Storage inspection and retention reasons are recorded in `storage.json`.
