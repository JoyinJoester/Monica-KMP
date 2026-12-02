# Desktop status location and stable Settings layout

Entering Settings hid the status strip and gave its height back to the shell, moving the bottom Dock button downward. Wide windows now keep the same bottom inset while removing the status labels, actions and activity dialog. The inset uses the same typography and separate divider/row pixel rounding as the visible strip. Compact windows still reclaim all of that space. The content composition stays in place, preserving editor drafts.

The status breadcrumb follows the current location: local page/category/item and editor location, all MDBX ancestors, KeePass groups, Bitwarden folder selection or record folder, cloud directory navigation, and WebDAV directories. Provider roots and recycle-bin views have explicit location labels. Paths use already-loaded presentation data and disappear on lock/privacy shielding; rendering does not read a database or contact a server.

## Verification

- 47 desktop interaction tests passed: 25 status/location, 14 Dock and 8 Settings ownership tests; no failures or skips in the final run.
- Actual mouse navigation compares the complete Settings-button bounds before entering Settings, in its Database & Backup detail page, and after returning, twice. Normal text, 1.4x text and 115% interface scale pass with identical bounds.
- Real synthetic KDBX/MDBX navigation, simulated Bitwarden folder selection and cloud forward/back paths pass. Editor drafts survive resize; compact layouts reserve no status space; Settings exposes no hidden status labels/actions; locking and privacy shielding clear location state.
- Windows distributable and Android Kotlin compilation passed. The packaged desktop JAR matches the verified build by SHA256. Representative actual Compose screenshots were inspected and remain local only.

The initial test compilation failed on unsupported DpRect size accessors. After correcting them, 42/47 tests passed; failures exposed a one-pixel inset discrepancy at 115% scale and the missing Bitwarden folder filter, plus two test assertions that ran before Compose became idle and an existing Dock test expecting preferences version 4 instead of the already-current version 5. The next run passed 46/47; its sole failure compared pixel-rounded height to an exact 37dp minimum. The test now allows that rounding while retaining exact before/after button and body rectangle comparisons. The final complete run passed. Original logs, XML and prior screenshots remain in local evidence.

## Scope and storage

Validation used synthetic data on Windows. Bitwarden/cloud backends were in-process fixtures; this is not a live-server, user-vault or macOS/Linux runtime claim. The existing older desktop process was not replaced or terminated; launch the new package after normally exiting it to see the changes.

The existing D-drive checkout and dependency caches were reused without a clean build or source copy. C/D capacity was checked before and after validation. No duplicate APK or R8 mapping was produced or eligible for collection. Recent builds, test fixtures, failure diagnostics and recovery evidence were retained under the seven-day protection policy. Local task storage records contain artifact locations and the inherited audit of protected historical material.
