# Offline icons and independent credential interface

This slice ports the bundled brand icon picker, artwork and Emoji validation from Monica Android to common Kotlin/Compose. The original Android source is read-only.

## Implemented behavior

- Password and authenticator editor buttons and list cards share one icon renderer. Explicit icons take precedence; automatic brand matching uses the website before title or associated application, with the original aliases and limited multipart suffix list. An explicit unknown type or slug is retained during unrelated edits and does not acquire a different brand.
- The offline catalog contains 837 unique slugs and all 1078 original light/dark PNG files, totaling 5,589,358 bytes. Search, two-column rows, selected state, batches of 120, and clear-to-automatic are connected. Public bundled artwork uses an 80-entry cache; user image data is not cached there.
- Password Emoji entry uses the original Unicode 17.0 properties, registered sequences and 24 quick choices. It rejects multiple icons, dangling modifiers, unregistered ZWJ sequences and invalid flags. Authenticators do not acquire an Emoji or installed-app icon action.
- Existing manual website-icon fetching remains connected to its original callback and URL save behavior. This slice does not add favicon rendering, uploads, installed-app snapshotting or image subscriptions. Existing external icon metadata is preserved. Those capabilities remain future work, not permanently excluded product scope.
- Password icon timestamps now update when the type changes with the same value. An in-flight favicon callback cannot overwrite a later explicit icon selection.

## Independent credential layout correction

The original `PasswordCredentialPickerSheet.kt` and `AddEditPasswordScreen.kt` are the layout reference, checked against the local MuMu captures `reference21-password-independent-b-167`, `reference21-independent-picker-168` and their KMP counterparts. Those images remain local and ignored.

The independent editor removes its added scope hint and separate common-template heading; normal field actions remain. Add content is a right-aligned capsule. The footer uses the original 20dp rounded switcher, 3dp elevation, account/shared artwork, current/total ordinal, upward chevron, and checkmark save. The sheet uses the original Edit heading, close action, Common Info card, Credentials heading, 76dp grouped account rows, 36dp selection artwork and bottom Add credential action. Only the selected removable draft shows delete. Adding a credential focuses and brings its username field into view after the original 80ms delay. Existing draft isolation, pending attachment ownership and save gates remain intact.

The shared sheet shape and drag handle follow Android's `BottomSheetStability.kt`; icon actions, library rows and Emoji dialog follow `CustomIconActionDialog.kt`. Selected credential rows use the source's primaryContainer, rather than an inferred color from screenshots.

## Verification status at handoff

Static verification confirms every copied PNG matches the original file bytes, manifest SHA-256 and size. The two generated Unicode Kotlin files match after package-name adaptation. Resource XML parses without duplicate names. Kotlin syntax parsing has no errors after in-memory handling of known parser limitations for existing `open` identifiers and newline-separated `catch` clauses; this is not Kotlin compilation.

Twenty-six meaningful tests are added for the unified build owner: 12 original Emoji vector tests, five catalog/metadata tests, two complete packaged image/variant tests, and seven Compose interaction tests. Interactions cover password selection/clear/cold reopening, Emoji rejection and parent cancellation, unknown slug preservation, authenticator actions/cold reopening, selected dark artwork, the retained favicon callback, and the independent sheet/add/focus behavior. Existing independent save and late-result tests are retained.

The build owner ran build23: 545 tests completed with 13 failures overall. This slice had three interaction waits incorrectly querying the unmerged semantics tree for a text-field label plus its parent edit action, and one catalog expectation incorrectly preferring the legacy Twitter alias over the available exact X slug. The existing independent-account test also attempted to scroll the now-fixed Common Info row. These fixtures were corrected without changing timeouts or removing focus, account-isolation, cancellation-byte or cold-read assertions.

Coordinated build24 passed all 76 targeted tests, including all 26 icon tests and 13 password interaction tests. Build25 then passed 550/550 tests across 111 suites with no errors or skips and produced the Android debug APK and desktop distribution. The packaged-art tests validated every original PNG, SHA-256, size and decode. The implementation agent did not run Gradle or devices separately. The build owner is performing native MuMu comparison; these desktop results alone do not establish final visual parity. No commit, push, release or APK delivery was performed.

After build25 captures, a source-based follow-up restores the OTP field's original `Icons.Default.VpnKey`, the 4dp spacer after the type chip, and the Add content button's 20dp icon and original 4dp vertical row padding at the end of the content list. These changes belong to the next build; build25 screenshots do not depict them.

## Attribution

Original README_ZH.md explicitly attributes the PNGs to Stratum Auth app v1.4.0 (GPL-3.0). The exact upstream tag LICENSE was retrieved and retained with bundled NOTICE; brand names/logos remain their owners' trademarks. Unicode notices and complete license are retained. See [brand-icons.md](../licenses/brand-icons.md).
