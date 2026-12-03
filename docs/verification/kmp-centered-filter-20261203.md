# Centered desktop filter — 2026-12-03

Base commit: `9d4e08164f61a303cb81821b7bfca8e7c7cd8331`.

## Behavior and design

Desktop filters now open in the center of the entire application window. Their
position no longer depends on the master-pane toolbar or the interface direction.
The former left section rail is replaced by three connected Material3 Expressive
toggle buttons. Quick conditions and item types use two columns of tonal icon
tiles; narrow windows and large effective text sizes use one column. Sources and
folders retain searchable full-width rows.

The panel uses the theme's extra-large shape, surface-container colors, headline
typography and existing entrance motion. Official `ToggleButton`, connected group
shapes, `FilledTonalToggleButton` and `ButtonDefaults.shapes()` provide component
feedback. The workspace receives the existing modal backdrop blur. The short
desktop category label avoids the former awkward Chinese wrap at 150% text size.

Selections still take effect immediately. Done and the close icon dismiss the
panel; clear, new category and customization actions remain available in a fixed
footer. Search, arrows, Ctrl+F, Escape, native-provider filtering and encrypted
customization remain covered by the existing interaction tests. Dismissal and
lock revoke the modal and its blur without retaining outgoing content snapshots.
The Android-specific popup rendering and anchor policy are retained; shared
option spacing is updated. No database, encryption or CLI behavior changes.

## Validation

Final build, package audit and source hashes are recorded in the adjacent JSON.

| Check | Result |
| --- | --- |
| Final desktop tests | 44 passed; zero failures, errors or skips across centered layout, password filters, native filters, unified vault, modal lifecycle and horizontal wheel suites |
| Actual raster inspection | Whole app and filter screenshots inspected in Chinese dark, English light, small Chinese 150% text and Arabic RTL 150% text configurations |
| Windows package | 5,449 application classes match the current build; 41,542 unique dependency/application classes, zero duplicates; centered filter class present |
| Packaged smoke | Runtime starts, three CLI aliases/manifest hashes match, DPAPI round trip passes, browser invalid-origin and locked-session rejection passes |
| Android | Shared UI compiled and Debug application assembled successfully; APK hash recorded in the adjacent JSON |
| Modal boundary | Direct bottom-sheet APIs remain isolated to Android |

The first-pass screenshots exposed the visual issues described below; the final
screenshots confirm the corrected connected shapes, footer alignment and label wrap.
The final combined test/package/Android invocation exited successfully in
1,008.974 seconds. All 4,396 build input files retain their captured hashes.

## Attempts and limits

The first compile rejected a positional Modifier argument at the new
`FilledTonalButton` shapes overload. Named arguments fixed this. No tests ran in
that attempt and existing test reports are not counted as its results.
The next invocation passed all 44 focused tests in 671.685 seconds. Screenshot
inspection then prompted a final visual refinement: visible tonal connected
segments, a leading-aligned clear action, a short category label and more space
under the type heading. The final invocation validates these refinements.

Tests use real Compose raster rendering and mouse/keyboard/semantics input with
synthetic Windows fixtures. Whole-scene pixel checks verify centering, margins,
unblurred restoration and immediate revocation with a frozen animation clock.
They do not establish macOS/Linux native-window behavior. Android validation for
this task is compilation and assembly only. Full backend, cryptography, CLI and
full-app regression suites are not repeated for this filter-only change.

Screenshots remain in the ignored local design directory and are not committed.
The current user application was not restarted by this task.

## Storage

The existing D-drive checkout, build directories, native targets, JDK and shared
Gradle/Cargo caches are reused. Windows output and validation logs go directly to
D. No clean build, source copy or shared-cache deletion is performed. The disk
audit found no verified unnecessary duplicate APK or mapping eligible for
removal. Recent build output, original failure diagnostics and recovery materials
remain protected; local storage records include the retained-artifact reasons.
