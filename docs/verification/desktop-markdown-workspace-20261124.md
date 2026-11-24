# Desktop Markdown workspace — 2026-11-24

Desktop notes now use a full-page list and a full-page reading/editing workspace. Opening a note removes the list/detail split and application Dock. Optional splits support both independent notes and source/live-preview comparison, in either horizontal or vertical orientation. Dividers have directional mouse cursors and an 8dp drag target around a 1dp line.

The workspace uses Monica's MaterialTheme colors in both light and dark modes. M3E rounded mode controls and grouped formatting tools retain the application's visual language. The right sidebar provides formatting, outline navigation, literal find/replace, attachments and note properties. Source uses a monospace font, syntax accents and line numbers. Reading content is centered within 760dp. All 62 new resource keys cover English, Chinese (both existing resource qualifiers), Japanese, Russian and Vietnamese; their format placeholders were checked.

Each document owns its draft, editor slots, save target and history. Only the active document registers save/find shortcuts. Persistent drafts continue to use the existing encrypted checkpoint path; locked sessions unload both panes and clear retained workspace state. Embedded notes retain their existing editor. This change does not alter note serialization, authentication or cryptography.

## Validation

`markdown-workspace-final02` ran desktop compilation, tests and `createDistributable` successfully in 244.624 seconds, using one worker. All 56 tests passed with no skips:

- 7 workspace interaction tests: full-page navigation, independent saves and cold reads, draft restoration on close, lock cleanup, both split orientations and mouse resizing, active-document find/replace/undo/formatting, light/dark and narrow-window rendering.
- 5 Markdown transformation tests: source offsets, literal replacements, reversed selections, tables/task positions and Chinese composing-input undo history.
- 8 note-detail and 2 checkpoint tests: attachment bytes and owner guards, task persistence, original note identity, protected fields and drafts.
- 4 selection-rendering, 8 keyboard, 15 mouse/layout, 5 wallet split and 2 non-desktop note-motion regressions.

The final build's 1,477 source/resource input hashes matched before and after validation. Native component screenshots were examined at 1440×900 (dark workspace with two documents) and 760×900 (light source with properties); additional reading/outline/stacked captures remain locally in the ignored design directory. The local M3E Canvas was separately rendered and its source/preview navigation checked. Images and Canvas data are not committed evidence.

`markdown-workspace-android01` successfully compiled `compileDebugKotlinAndroid` in 140.772 seconds, with the same 1,477 inputs unchanged. It verifies common source and Android actual declarations, including the desktop-only cursor fallback. It did not run device tests or produce an Android delivery package. Repository `git diff --check` passed; existing line-ending warnings were not treated as source changes.

The packaged application was launched as PID 19920 with a separate copy of the existing synthetic native fixture. The launch receipt records a nonzero native window handle and the `Monica KMP` title. Source files were hash-checked before/after copying. Unlocking and interacting with this launched application remains a user check; component tests, rather than manual use of the launched window, establish the interaction results above.

## Earlier runs and limits

Earlier failures are retained under `D:/MonicaEvidence/20261119-kmp-complete-pc/raw`: `tests01` failed to compile its cold-reader fixture; `tests02` reported 8/47 failures, `tests03` 1/47, and `final01` 2/56. Old split-layout expectations were updated for the requested full-page design, and the detail tests now follow the actual sidebar attachment/edit/back controls while preserving byte, identity and cold-storage assertions. The final workspace lock test waits for both queued encrypted draft commits rather than treating the first atomic commit as completion. None of these earlier batches is described as fully passing.

`compile01` only compiled production desktop code. Its copied test XML came from an earlier run and is not test evidence. The validation driver now only copies test XML for an executed test task.

This is local Windows/JVM validation with synthetic encrypted data plus Android compilation. No user vault, remote account, Android emulator, real cross-device synchronization, released installer or published build was tested. No commit or push was made.
