# KMP desktop Steam deep pages and form/Dock closure — 2026-11-24

This slice aligns Steam secondary dialogs with Android and makes their long content usable with a desktop mouse. It also closes the inherited unified-form and Dock validation. It does not certify complete Android/desktop parity for the whole application.

## Result

- Restored Android's key-only import explanation, field order and full-width fields. Existing secret masking, validation and generation-checked save remain.
- Saved-login and binding selection share continuous 24dp outer / 4dp inner corners, 2dp gaps and a draggable desktop scrollbar. Saved-login search stays outside the scrolling list.
- Login-request details scroll; bottom approve/reject/cancel actions wrap when needed. Responding still opens the separate password review. Account/session changes or a refreshed request list that no longer contains the request discard its old dialog.
- Identity details, native identity import review, credential/QR login, enrollment, device removal, confirmation/inventory details, sale pricing, protected access/action review, native session progress, replacement history and recovery use the same constrained scroll body.
- Native session replacement keeps password input and footer outside the summary's scroll region. The summary receives only the height left after the input is measured.
- Desktop list, grid and content scrollbars use current theme outline/primary colors, with 10dp pointer width and separate content padding.
- Inherited Dock labels now use short resources and the whole 76dp rail width at large text. Full labels remain in description/tooltip. Right-click editing, close/restore, cross-divider dragging, cancelled drag, cold persistence and fixed Settings remain covered.
- Unified credential forms retain structured unknown SSH metadata and share standalone/embedded controls. Sensitive reveal/menu state resets on background or disable.

Android references: `steam/ui/SteamScreen.kt` (`SteamKeyOnlyImportDialog`, login approval, authorized devices, login/enrollment dialogs), inventory/market UI and identity card. The KMP dialogs retain existing provider authorization, revision/source checks, explicit write confirmation and retained recovery journals. No encryption, KDF, data-format or Steam protocol implementation changed in this slice.

## Verification

Raw logs, before/after input hashes and copied XML: `D:/MonicaEvidence/20261119-kmp-complete-pc/raw/`.

| Run | Result |
| --- | --- |
| `dock-width-focused08` | 11/11, 228.913s, 1459 frozen inputs |
| `steam-deep-focused05` | 4/4, 107.981s, 1461 frozen inputs |
| `steam-dock-forms-final06` | 135/136, 144.253s; caught password input outside the visible area in protected native-session review; packaging did not run |
| `steam-dock-forms-final07` | 137/137, 27 suites, zero failure/error/skip; Windows packaging succeeded; 436.919s; 1461 frozen inputs |
| `dock-editor-android01` | KMP Android main and instrumentation-test Kotlin compilation succeeded, without a device |

The final batch includes Steam local/native/protected/provider entry, login, enrollment, online mouse actions, history/recovery, unified password forms, Dock persistence, utility/wallet split layouts and desktop workspace safety. Existing encrypted temporary vault and synthetic provider-server tests exercise source-preserving writes and cancellation. The new five methods cover 780×540 windows at 1.5 font scale, five-language long request text, scrollbar thumb dragging, search/reopen, secret cancellation, disappeared requests, separate mutation review and pinned native-session password/footer.

Final package production JAR SHA-256: `69222a92c0d688105878ed70585cc28cf37f9f9206c2fe96735de098659e7f0d`. Its 7,442 production classes matched the compiled desktop class bytes. The earlier `dock-forms-final04` package is superseded.

First Steam focused01 failed production compilation due to an omitted scroll-body `horizontalAlignment` slot; focused02/03 failed new fixture compilation due to API/import mistakes. Focused04 passed 3/4; its online fixture lacked the required shared secret, correctly disabling the response button. These failures are retained, and the corrected fixture passed focused05. The final06 layout regression was fixed without relaxing its original visibility assertion; the added short-window test and original protected five-language test both passed final07. Older inherited Dock/form failures also remain in the raw evidence directory.

## Visuals and preview

The local M3E Canvas was actually loaded and checked as clear single-page security/import previews, including enter/cancel paths. Corrected missing required `icon` properties before accepting the design. JSON, local URL and images remain in ignored `docs/design/20261124-steam-deep-pages/`; no screenshot is linked for repository rendering.

Inspected Compose Desktop rasters of the short import form, long Russian and Chinese request details, and the short native-session review with visible password/footer. New tests also capture password-selection and all five language variants. These are production Compose controls in the test host, not Android device screenshots or native Windows interaction acceptance.

An independent copy of the existing synthetic fixture launched the latest executable at `D:/MonicaEvidence/20261123-kmp-dock-editor/distribution/main/app/Monica KMP/Monica KMP.exe`, PID 104916. Three copied fixture files matched their source hashes before/after copying; the source fixture was preserved. The native window was listed, but Windows screenshot capture returned black and bound window control reported access denied. Therefore native interaction is explicitly unverified. The preview remains running for user inspection; launch receipt is `D:/MonicaEvidence/20261123-kmp-dock-editor/preview-launch.json`.

## Scope still outside this acceptance

No real Steam account/network, real cloud account, user database, MuMu/AVD operation, Android device comparison, release/R8 build, commit, push or publication was performed. The Android main chat's instances and inherited user16 were untouched. The preview uses synthetic data only.

This is acceptance of the listed surfaces, rather than a claim that every secondary page in the application is replicated. Remaining app-wide work includes full native-window walkthroughs, remaining detail/filter/settings paths and desktop cloud OAuth registration/real-service validation. The desktop OAuth client IDs remain unconfirmed under the user's earlier instruction to finish code and local validation first. Data format/provider interoperability evidence comes from existing synthetic tests, not real user-account synchronization in this run.
