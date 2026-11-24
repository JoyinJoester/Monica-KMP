# Saved cloud library continuation — 2026-11-23

Implementation and regression/package validation are in progress. This remains part of the full PC parity epic; it does not close native cloud writes, new files, MDBX, backup, real OAuth or MuMu acceptance.

The ordinary Android OneDrive/Google attachment dialogs provide a display name, database password, description and optional key-file copy. KMP now exposes those connection fields and explicit password/key-copy choices using the shared cloud credential dialog. Saved connection records live inside the encrypted local snapshot, keyed by provider account, drive and file ID. Credentials do not enter desktop preference files or ordinary portable data exports.

Saving a connection follows a verified native open. Wrong database credentials cannot leave a remembered record. Whole-provider page saves preserve the latest cloud-library records; library updates/removal use exact prior-record and vault-generation checks. Two files with the same display name remain distinct by ID. Account disconnect retains library configurations and recovery journals; another account cannot take over the original connection.

Saved connection selection and refresh check the current account, stat the original file ID, reread the original KDBX and adopt the normal native pane. Refresh closes the old native session before starting the new read. An unsaved native cloud file also gets a stat-and-credential reopen path. Library replacement/removal, cancellation and lock prevent late native results from being published.

The UI receives connection summaries and remembered-state flags. Saved passwords are never prefilled into the Compose input. Complete remembered credentials may be used by the owned native-open job after the user selects the connection. Missing credentials prompt the user; explicit connection editing can change the name/description or remembered options. Optional decoded key bytes and caller-provided key arrays are wiped after the operation. Without an encrypted key copy, reopening currently requires choosing the key file again: retained desktop original-file permissions/locations are still open and are not claimed equivalent to Android persisted URI access.

Limits: 64 saved cloud libraries, a 32,768-character password, 255-character display name, 4,096-character description, at most 4 MiB per retained key and 16 MiB aggregate retained key content. These are bounded local records, not provider file limits.

Three new independent 1050×940 Canvas drafts were individually viewed: saved libraries, attachment/credential options and disconnected original account. Original import lacked `icon:null`, and title text used a width as a font size; both draft mistakes were fixed before implementation. Initial invalid JSON was not separately retained. The final JSON and screenshots remain in ignored design files. Saved→attach→cancel and saved→disconnected routes were inspected. Draft checkboxes are illustrations; actual runtime behavior requires the Compose tests.

`cloud-library01` is compiling with 1,411 frozen inputs. Added five encrypted persistence tests, five native lifecycle/state tests and two Compose UI tests; existing cloud, vault, KeePass, backup and provider regressions are included. No pass claim is made until the authoritative receipt is complete.

No Android source/build/emulator/user-data mutation, real cloud credential use, commit, push, release or installer delivery. The prior MuMu application access rejection remains in effect and was not bypassed.
