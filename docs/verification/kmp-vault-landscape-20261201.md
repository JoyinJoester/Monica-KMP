# Aggregate Vault landscape layout — 2026-12-01

Wide windows previously stretched the aggregate Vault list across the full content width. At 900dp and wider, Vault now keeps its searchable/filterable list beside the existing local item detail/editor. The left pane starts at 420dp, can be dragged between bounded widths, and leaves at least 370dp for the detail. Below the breakpoint the same routes return to sequential navigation.

The aggregate list keeps selection highlighting, a desktop scrollbar, search, folder/type filters and scroll position. Local passwords (including specialized login types), notes, authenticators, wallet items and passkeys reuse their original detail components. The aggregate Dock position and status breadcrumb remain active while a detail is open; Ctrl+Tab and Ctrl+Shift+Tab use that same position. Nested secondary lists are suppressed inside the aggregate detail, and the note tools panel starts collapsed there. Password drafts survive resize; leaving a dirty editor requires the existing confirmation.

## Validation history

- Round 01: desktop production compilation passed; new test code failed compilation because this Compose version exposes DpRect edges, not a width property. No tests ran in that round.
- Round 02: 63 tests ran; 60 passed. Two failures were test selectors (Dock wrapper instead of selectable child, and conflicting split-handle tags). The third expected a bottom-edge list item to remain visible after shrinking the viewport.
- Round 03: 64 tests ran; 63 passed, including all five local detail kinds, split dragging, 900dp minimum detail width, keyboard page navigation, draft resize and cancel/discard. The remaining scroll assertion was invalid: compact top status and bottom navigation shorten the list viewport. The screenshot showed the preserved scroll position with the target just below the viewport, not a reset to the top. Tests now compare actual scroll semantics and target bounds after returning to the same wide size. The scroll state is also explicitly owned by the shell while the compact list is absent.
- Round 04: all 64 related UI tests passed; Windows distribution and Android compatibility compilation both passed. The combined run completed in 27m23s. A JVM thread/heap snapshot during the long Android compilation showed active compiler work and a full old generation; it completed normally before the guarded stop command could act. No process was stopped.

- Round 05: all 15 tests passed (14 aggregate UI, one existing real synthetic KeePass filter interaction), and Windows packaging passed. Final Android compilation passed; the combined run completed in 24m18s. The added test verifies source tiles/settings cancel and confirmed discard beside a dirty editor without opening a user file. Task-specific JVM heap increased from 3584m to 4608m with NewRatio=3; shared/global settings and caches are unchanged. Combined with unchanged related suites from round 04, 66 distinct methods passed; this is not a claim that all 66 ran together after the last source-tile change.

## Scope

Tests use synthetic local in-memory vaults and one synthetic on-disk KeePass fixture. Android compilation checks shared-source compatibility, not Android device visual behavior. Native KeePass, MDBX and Bitwarden entries retain their existing provider detail navigation; this change does not embed their provider workspaces into the local detail pane. No user vault or real cloud account is used by tests. No APK, release or tag is created.

Actual local Compose screenshots and editable M3E Canvas remain in the ignored design folder. The existing D-drive checkout and caches are reused. Prior failures and recovery evidence are retained. No duplicate APK or R8 mapping is created; no shared cache or user data is removed.

The previous trial was closed through its normal tray Exit action without force-killing the app. The final tested desktop distribution was launched and its Monica KMP window confirmed. No user content was captured for verification.

## Final checks

The final packaged desktop JAR matches the tested JAR (SHA256 b572b945690c31b450bf6b4984260196f0a88208079c0aa02d99694a1eedfa42). All nine changed source/test file hashes match the frozen final validation manifest. Screenshots reviewed include the empty 1180dp layout, password/note/authenticator/passkey details, 1660dp resized wallet detail, compact return and 390dp at 1.5 text scale. Screenshot and Canvas files stay local; no image references are committed.

Local evidence: D:/MonicaEvidence/20261201-kmp-vault-landscape. Task scripts and storage record: .codex-tasks/20261201-kmp-vault-landscape. Final task metadata is below 100 KiB and evidence including the active desktop distribution is approximately 220 MiB. Existing protected historical artifacts remain as recorded by the preceding storage audit; no confirmed duplicate APK/mapping content was eligible for deletion.
