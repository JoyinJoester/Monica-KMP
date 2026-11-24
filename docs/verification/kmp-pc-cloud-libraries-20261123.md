# Saved cloud libraries on Windows

This continuation adds reachable saved OneDrive/Google Drive KDBX connections to the existing cloud browser and native KeePass workspace. Connection names, descriptions and credential preferences follow the current ordinary Android attach dialog. Windows supports ordinary click, double-click, action menus and the existing keyboard/scroll controls.

## Saved connection behavior

Each connection binds the registered cloud account identity, drive ID and file ID. It keeps its chosen local name when the remote file is renamed. Optional password and key-file copy live only in the encrypted local vault snapshot. The UI receives summaries and remembered flags; remembered passwords are never populated into the editor. Portable record export excludes these credentials.

Saving a connection follows a successful native KDBX open. Updates and local removal compare the exact existing connection and vault generation; stale provider-page snapshots preserve current connections. Disconnecting an account retains its local connection settings. Refresh first revokes the old native workspace, then reads the original file ID. Unsaved open files request fresh credentials when reloaded. Lock, blur, cancel and replaced connections reject late results.

## Credential requirements

A verified key-file-only KDBX connection records `passwordRequired=false`; reopening uses the empty password and original copied key. Removing its copied key requests only the original key file. No password is remembered for this connection. Existing saved records default to `passwordRequired=true`, so the new behavior does not reinterpret old or unknown credential requirements. The underlying KDBX encryption and original cloud bytes are unchanged.

## Verification

`cloud-library01` ran 159 methods: 158 passed and one large-font language-loop method failed. The missing option node occurred because changing the language rebuilds the page and revokes its credential editor. `cloud-library03` reproduced the transition: English had an open editor and one matching node; Chinese had a closed editor and no matching node, with neither state busy. The test now asserts that revocation and explicitly reopens settings for each language. It retains the original display, credential and enabled-state assertions and adds mouse toggles.

`cloud-library02` failed to compile the added diagnostic because of a Kotlin quote-escaping mistake; no tests ran. All failed build receipts and frozen input manifests remain in the evidence directory, with original source copies checked against their own manifests. Diagnostics have been removed from the current test.

`cloud-library04` passed 7/8 focused methods, including both UI methods. Its new real key-only KDBX cold-reopen test failed because the old implementation requested a password. Original production and test sources were preserved before the fix. The final regression also removes the copied key and reselects it without requiring a password, checks caller-byte wiping and original ciphertext preservation, and verifies old-record defaults.

`cloud-library05` passed 160/160 methods in 25 suites, with no errors, failures or skips. Runner time: 52.921 seconds. Windows build and packaging: 413.333 seconds. All 1,411 before/after/current inputs matched. All 7,325 compiled production classes matched the packaged JAR, and all 41 cloud resource values in each of six resource directories matched their compiled and packaged values (246 total).

Tested and packaged JAR SHA-256: `af6e7682ceb3a080a7bb2c5d3e5f8cf8f1e89c6e931c7a749038d538700a1ce5`.

The tested UI includes reachable attach/save/open/refresh/local-forget flows, actual mouse toggles, five language variants at 1.5 font scale, and blur/language rebuild revocation. Existing browser methods retain actual single/double/right-click, Enter, wheel and scrollbar-drag checks. Normal-size and 1.5-font connection screenshots were inspected. Three earlier local Canvas library drafts remain recorded separately; all images and JSON remain ignored. These synthetic Compose/native-provider checks do not establish real registered cloud operations or end-to-end Windows system-file-picker acceptance.

The 15 pinned ordinary Android reference hashes and tracked whitespace checks passed. All four failed library receipts and their original source manifests remain retained and independently hash-checked; `cloud-library02` has no test-run result. The older 147-method workspace receipt remains historical and is superseded by this 160-method slice for the current inputs.

## Remaining scope

Actual registered Microsoft/Google account operations, provider conditional replacement, new cloud files, MDBX and OneDrive selective backup/history/delete/restore remain open. The current cloud native adapter remains read-only until provider write protection is implemented and validated. The saved connection slice does not close the cloud child or the complete PC epic.

MuMu visual comparison remains open after the earlier Computer Use rejection of `mumunxdevice`. This continuation has not bypassed that rejection or changed emulator/user data. Android reference sources remain read-only. No commit, push, release or installer delivery.

Truth records: `.codex-tasks/20261119-kmp-complete-pc/tasks/cloud/TODO.csv`, `PROGRESS.md`, `CURRENT.json`. Raw evidence: `D:/MonicaEvidence/20261119-kmp-complete-pc/raw`. Drafts and runtime screenshots remain only in ignored `docs/design`.
