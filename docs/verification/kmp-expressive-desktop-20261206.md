# Expressive desktop UI — 2026-12-06

The desktop UI previously gave navigation, workspace identity and secondary controls similar visual weight. This update uses the existing Material 3 Expressive theme, semantic color roles and Google Sans Flex typography to distinguish current location, record identity and primary actions.

## Changes

- Dock destinations have a filled primary selected shape and a short corner transition. Existing navigation, drag ordering, hidden destinations and fixed settings position are retained.
- Page titles and centered filter sections have a stronger hierarchy. Filter options retain checkbox/radio semantics, keyboard focus and arrow navigation. Mouse focus uses a tonal state; the focus outline is reserved for keyboard input. Existing modal backdrop blur is retained.
- Native database headers and tools use grouped tonal containment. The emphasized create action uses the official expressive filled button. KeePass, MDBX and Bitwarden detail surfaces share the same visual treatment.
- Password and passkey identities use a colored header, with calmer rounded field groups. Wallet and authenticator details use the same shape vocabulary. Record selection continues to render without a page spring.
- Settings has an explicit heading, connected navigation groups and a stronger selected state. Its heading, search and analysis button remain stationary while its directory scrolls.
- Generated values use larger monospaced text, an expressive result surface and a more prominent copy button. Compact results retain bounded scrolling/truncation behavior.

Existing lock-screen branding and controls, desktop status paths, immediate wallet selection, provider authorization and storage behavior are preserved. No new dependency or background agent is required.

## Verification

The original code passed four representative baseline flows. The first visual pass passed seven selected flows. The final production code was then exercised by 124 desktop tests: 120 passed and four failed due to old visual expectations in two test classes (absence of the newly added Settings heading, and the former filter background role).

Those two test classes were updated to the deliberate design changes. The settings test now additionally verifies that the heading stays above the search field and remains stationary while the directory scrolls. Filter pixel centering, minimum margins, RTL/large-text reachability, keyboard navigation, blur release and immediate modal disposal assertions were retained.

A subsequent run passed all 34 tests in CenteredFilterInteractionTest, DesktopDockInteractionTest, PasswordFilterMenuInteractionTest and MigrationGeneratorInteractionTest. Across the final production source, all **141 distinct tests** have passing results, with no remaining failures or skipped tests. Production file hashes are identical between these two runs; only the two test files changed. This was not a single all-green 141-test invocation.

Coverage includes actual encrypted synthetic MDBX and KeePass editing/reopening, synthetic Bitwarden form and authorization flows, multi-language native workspace dialogs, settings ownership, window resize, status paths/insets, first-frame selection, Dock drag persistence, official expressive/reduced motion, theme/OLED persistence, and generator copy/options/history.

Windows `:composeApp:createDistributable` succeeded. This is Windows/Compose synthetic validation, not macOS or Linux runtime validation, real cloud account validation, or a general performance benchmark.

## Visual review and artifacts

Reviewed real Compose screenshots of dark password/passkey details, centered filters with blur, light MDBX and KeePass workspaces, narrow large-text history, English/Chinese settings and generated values. A local before/after gallery contains 15 image references; all resolve. Screenshots and synthetic fixtures remain outside Git.

Evidence: `D:/MonicaEvidence/20261206-kmp-expressive-desktop/`. Baseline, intermediate and initial failed assertions are retained with their XML, input hashes and logs. Final Windows distribution is in that directory's `distribution/main/app/Monica KMP/`.

All builds and build temporary files used D:, with the existing checkout and shared Gradle/Cargo caches. No clean build, complete source copy, duplicate APK or R8 mapping was created. The sole current package and recent diagnostic evidence are retained under the seven-day rule; no confirmed disposable artifact required removal. No additional user-facing Monica instance was launched.
