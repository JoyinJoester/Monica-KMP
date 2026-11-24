# KeePass and local Steam account copies — 2026-11-21

Later native online-source selection and original-entry session updates have bounded acceptance in [Native Steam sources](kmp-pc-steam-native-source-20261121.md). The report below retains this earlier copy-only scope and its original verification.

Windows now offers explicit copies in both directions between the local Steam vault and an opened KeePass database. The incoming dialog selects an existing local account and creates a new independent KeePass entry in the reviewed group. An existing native account is never overwritten by this operation. The outgoing dialog imports only the marked account's maFile credentials through the existing local Steam import policy. Source accounts, unrelated fields, attachments, bindings and other items are retained.

The Android reference is SteamExternalMaFileContract and SteamKeePassAccountStore. The entry uses Monica.Type=steam_mafile_v1, a separate sanitized .maFile attachment and the 1 MiB maFile limit. Pending or conflicting markers, recycled entries, ambiguous filenames and damaged payloads are refused. A database with duplicate fields or unsupported XML cannot supply a Steam copy, even when its projected marker appears valid; a source that is only read-only can still supply a validated copy. Vendor JSON, including integer values larger than the JavaScript exact-integer range, is preserved.

Fields and the attachment are persisted in one native conditional save. Encoding, cold decoding and the existing complete semantic comparison occur before the source write; local encrypted recovery and conditional replacement remain in the source adapter. The reviewed revision and original encrypted bytes are checked inside the native session mutex. An uncertain result revokes the session and cannot automatically create a second entry.

Copying back to the local vault reads the detail and bounded attachment together after source revalidation, then compares them with the reviewed payload. The local generation and full item baseline are captured before confirmation and checked by the existing import CAS. An existing locally changed account is preserved. Source validation and local CAS are separate operations; this does not provide an atomic transaction across two stores or exclude a non-cooperating external writer after the final source read.

Cancellation, focus loss, backgrounding, changing workspaces and locking clear the copy review. Pending work checks its review owner and provider session before publication or writes. Canceling an older operation also clears its running owner immediately, so its late completion cannot cancel a subsequent unrelated reopen. Tests hold a source read before the final write or local import; they do not establish rollback after an already completed atomic replace.

## KDBX3 attachment compatibility

The first real KDBX3 positive copy was refused by the complete semantic comparison. Kotpass 0.10.0 XML Binaries.kt writes no binary memory-protection bit and decodes that bit as false; the original code created a true bit for every format. New binaries now request that bit only for KDBX4, where it is represented in the inner header. This applies to the new combined save and the ordinary attachment path. File encryption, existing field protection and the complete semantic comparison remain intact. KDBX3/4 first-save, cold-read and recovery tests pass, as does ordinary KDBX3 attachment addition.

## UI and resources

The local M3E Canvas was loaded and its full preview inspected before UI implementation. The dialogs use the existing Android-style 28dp alert shape, bounded scrolling body, 12dp source surfaces, 14/10dp row padding and standard confirmation buttons. Selection shows the account title and name; credential secrets are absent from the dialog. Incoming-only wording states that KeePass receives a new entry; the outgoing explanation describes the actual local destination.

English, Chinese, Japanese, Russian and Vietnamese are covered, plus the Chinese region alias. All 30 compiled resource values match their source XML. The actual two-way UI and five 1.5x dark locale configurations were exercised. Twelve current native images were generated; representative normal English, large Chinese, Russian and Vietnamese views were inspected. Canvas JSON, its complete URL and all images remain only in ignored docs/design.

## Verification

| Run | Result | Build / runner | Frozen inputs |
| --- | --- | --- | --- |
| keepass-steam-copy01 | Desktop code compiled; test compilation failed because positional waitUntil selected the description argument | 203.052 s / no runner | 1286 unchanged |
| keepass-steam-copy02 | 19/22; KDBX3 binary-bit mismatch and two screenshot selectors matching both window roots | 246.426 s / failed batch retained | 1286 unchanged |
| keepass-steam-copy03 | 24/24, 3 suites; initial native/UI failures corrected | 235.794 s / 6.638 s | 1286 unchanged |
| keepass-steam-regression01 | 211/211, 32 suites; no failures, errors or skips | 279.777 s / 50.545 s | 1286 unchanged |

The final filter was *Steam*, all KeePass provider tests, ProviderWorkspaceStateTest, ProviderWorkspaceInteractionTest and ProviderSearchStateTest. It includes the later real encrypted duplicate/unknown XML tests and UI action rejection. Counts overlap with previous batches and are not cumulative. Original failures, the failed fixtures, XML, receipts and input hashes are retained under D:/MonicaEvidence/20261119-kmp-complete-pc/raw. The machine-readable audit is tasks/steam/keepass-evidence.json in the active epic directory; it also records the three current Android reference hashes and checks that final project inputs still match the successful run.

Coverage includes one-save entry/attachment creation, exact encrypted recovery, caller byte wiping during a slow read, independent repeated copies, unrelated native fields/protection/tags/history/attachment preservation, stale revisions, changed ciphertext under a fixed adapter revision, failed and uncertain writes, 1 MiB/plus-one native reads, read-only/recycled targets, local conflicts, cancellation in both directions, overlapping reopen ownership and actual UI submission. The native and local fixtures are synthetic; temporary fixture directories were removed.

This is explicit copy support, not direct online Steam operations against KeePass/MDBX account sources. Full Steam source selection, source-bound session updates, existing-token replacement, genuine Steam/server behavior and complete-PC integration remain open. The previous 64 MiB MDBX positive write failure remains unresolved and is not covered by this run. Android/F-Droid production files, devices and real user accounts were not operated on. No commit, push, release or installer delivery was performed.
