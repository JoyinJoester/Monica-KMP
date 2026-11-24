# Native MDBX desktop implementation — incremental evidence

The Windows x64 PC client opens/creates current native MDBX2 databases, including password-plus-key-file Glitter, with the Android runtime source pinned to base5cf8af6 and its200-file overlay. Native summaries remain separate from the local vault; only saved connection paths/names enter encrypted preferences. Individual detail access uses native policy authorization. Unknown schema objects remain read-only; supported schema1 native JSON may be explicitly edited, with login patches preserving unedited extensions and repeated fields. No legacy format is automatically migrated.

The database page follows Android MDBX management tiles,12dp gutters,24dp tile corners and adjacent28dp/8dp action shapes. The editor now follows Android MdbxNativeObjectEditor:16dp field shapes,12dp spacing, bounded desktop width and persistent56dp Save. Local M3E Canvas sources and synthetic native screenshots remain in ignored docs/design. Earlier emulator visual references are Android325, not a claim that all current Android pages were device-tested.

The native adapter validates file identity, lock generation and branch frontier. Every edit creates a portable encrypted recovery file before submission. Atomic guarded writes reject a changed frontier inside the native transaction. Composite attachment edits use the explicitly attributed PC extension native-overlay/pc_guarded_composite.rs; the original200 Android files remain unchanged. The build compiles a generated copy with this module, so the desktop DLL has additional ABI functions. DLL hashes and UniFFI bindings are validated at load. Filesystem path race guarantees are not generalized to hostile local processes.

Attachments support adding/removing up to16 items,16MiB total new bytes, authenticated bounded reads and in-app preview. Byte buffers are cleared after use/cancellation. Export/open-in-other-app is deliberately unavailable until the separate native ExportData policy is integrated; in-memory disclosure is not an export permission. Removing an entry soft-deletes only the entry; attachment ownership/content remain available when restoring it. Native commit history and snapshots have bounded pagination. Snapshot previews bind to the exact reviewed revision; refresh (including failed refresh), lock and close revoke them. Restore checks that revision inside the native transaction and retains an independently readable encrypted recovery copy.

Native schema1 `api-token` objects now have a dedicated editor/detail using the current Android ApiTokenPayload object (package/object name adaptation only). Strict gateway credentials stay separate from app notes/custom fields/favorite labels. Unknown JSON properties and unrelated labels remain; conflicting app-field labels, unsupported schemas and referenced-attachment deletion are rejected. Actual desktop actions cover JSON import, masked token/protected fields, attachment addition, save/rename, unsaved-change cancellation, recycle/restore/cold reopen and immediate background hiding. Tokens never enter the local password table. This does not yet cover the Android token-only collection's stacking/batch/move actions, content/wallet links or Android's128-attachment/64MiB boundary.

Steam credential copies between local vault and native MDBX are explicit, source-retaining and native ExportData-authorized. Android maFile wrapper aliases and outer Steam identity are retained; conflicting identities are rejected. This copies one account's credential payload, not an entire linked project or attachments.

Validation uses real encrypted synthetic MDBX files and packaged Windows native DLL, never user databases or real cloud accounts:

| Run | Result | Scope |
|---|---|---|
| mdbx-jvm04 |4 passed|Native runtime/policy baseline|
| mdbx-session03 |9 passed|Native module including identity/revision/recovery/cancellation|
| mdbx-workspace02 |13 passed|Existing provider/focus only; wildcard failed to select MDBX, not new workspace acceptance|
| mdbx-workspace03 |12 passed|Explicit five classes, native UI create/edit/recycle/cold reopen, locale tiles and login payload preservation|
| mdbx-assets01 |11 passed|Real atomic attachment save/failure rollback, idempotence, stale writer, independent recovery|
| mdbx-assets02 |11 passed|Bounded object/attachment reads and same native regression|
| mdbx-assets-ui01 |25 passed|Six suites, actual upload/text preview, edit/delete/restore/cold reopen, history/background and shared preview regressions|
| mdbx-navigation01 |13 passed|Four suites; folder hierarchy, uncertain-save/no-replay and late-picker cancellation|
| mdbx-steam-copy01 |20 passed|Five suites; native/local credential transfer and source retention|
| mdbx-snapshots01 |12/13 passed|One fixture passed project/entry arguments in reverse; original failure retained|
| mdbx-snapshots02 |13 passed|Real native snapshots, attachment byte restoration, stale revision rejection and independent pre-restore recovery reopen|
| mdbx-snapshot-ui01 |23 passed|Seven suites; actual snapshot and Steam-copy methods executed|
| mdbx-snapshot-review01 |27 passed|Eight suites; exact preview-revision binding and failed-refresh revocation, actual two-pane differences|
| mdbx-token-native01 |14/15 passed|A fixture compared pre-normalized JSON key order against canonical native metadata; failure retained|
| mdbx-token-native02 |15 passed|Five native suites; token/labels/attachment rollback, label conflict refusal and independent recovery reopen|
| mdbx-token-ui01 |29 passed|Eight desktop suites; typed token editor/detail and native preservation through cold reopen, five locales at1.5 font, snapshot/source regressions;354.524s|

These counts overlap and must not be summed as distinct tests. Failed earlier Gradle configuration/native allocation/binary-fixture verifier/nullable-file-key/initial UI compile runs remain in raw evidence. Current directory/navigation and additional cancellation changes are under validation; this report does not close the MDBX child or the complete PC epic. Windows native tests do not establish Linux/macOS support, real hardware factors or Android interoperability through a live device. No commit, push, publication or installer delivery.

Raw logs, XML, immutable input manifests and native hashes: D:/MonicaEvidence/20261119-kmp-complete-pc/raw. Task recovery: .codex-tasks/20261119-kmp-complete-pc/tasks/mdbx.
