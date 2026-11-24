# Desktop cloud workspace continuation — 2026-11-23

Status: reachable workspace and broad regression/package correspondence verified with synthetic accounts; mouse wheel and scrollbar thumb dragging also verified against the same production package. This continues the full PC parity epic and does not close cloud or MuMu acceptance.

## Reachable behavior

The Connections page now opens a shared cloud workspace. OneDrive and Google Drive each show their saved encrypted account summaries, sign-in/reauthorization and explicit local disconnect confirmation. The desktop adapter uses only explicitly configured desktop registrations. Missing or malformed configuration leaves the relevant sign-in button disabled without preventing application startup.

A wide window has a bounded account sidebar and a file panel; a narrow window shows account selection before the file panel. Directory breadcrumbs, search, stable file-ID selection, double-click/Enter activation, actual right-click and visible action menus, scrollbars, open-selection/new-folder/reload/back/cancel/lock controls use the existing desktop primitives. Right-click does not open a file or alter selection. Password input follows the existing composition-aware Enter policy; optional key bytes are revoked on dismissal, blur, cancellation and open failure.

Cloud KDBX opens the real native session and existing KeePass pane. The provider conditional writer is still absent, so the source and visible editing actions remain read-only. This is an incomplete implementation stage, not an accepted replacement for cloud editing. Saved cloud-file connections and refresh/reopen integration remain open.

## Operation ownership and recovery

A system-browser authorization handoff can temporarily unmount the page behind the desktop privacy shield. Only the owned authorization job is preserved across this blur/unmount; a real lock, explicit cancel or page hide revokes it. The existing automatic lock timer is unchanged. Other cloud jobs are canceled on blur and file summaries/selection are cleared. Generation and navigation checks reject late results.

Folder creation records an encrypted pending intent before contacting the provider. It clears the intent only after successful returned-ID/name/type metadata verification. Cancellation and unknown results retain the marker across vault reopen. The user can list exact-name matches and IDs, then explicitly acknowledge a freshly repeated matching review. This action changes only the local marker and never creates or removes a remote folder. No automatic retry occurs.

## Validation and limitations

- Reviewed local Canvas: original four mobile drafts and five desktop states, as previously recorded. Draft/source images remain ignored.
- New resources: 31 keys in each of six resource directories, 186 values; current prepared resources match source values.
- `cloud-ui01`: main program and resource compilation succeeded; test compilation failed because fifteen `waitUntil` calls used the description parameter position. No tests ran. All 1,401 frozen inputs remained unchanged; the relevant original sources and resources are preserved with a manifest.
- `cloud-ui02`: 144/147 passed. Native fixture metadata lacked its byte length; the image helper selected two roots; single-click was asserted before the combined-click event completed. Original sources and all frozen inputs were retained.
- `cloud-ui03`: focused 10/11 passed, including both UI methods after event-idle waiting and popup-root capture. Native fixture lacked the normal workspace hydration step. Original sources retained; no production guards or assertions relaxed.
- `cloud-ui04`: broad 147/147 in 22 suites, no failures/errors/skips. Runner 50.328 seconds; Windows build/package 151.974 seconds. All 1,401 inputs, 609 production classes and 186 compiled/packaged resource values matched. Tested/packaged JAR SHA-256: `ba30578b3e327460076a315fb5ff24b434974afbe0736db86e1ab6fbe1dc29d1`.
- `cloud-ui05`: both strengthened UI methods passed with actual wheel down/up and thumb drag to the last item. Runner 6.310 seconds; build/package 107.882 seconds. Only this test source changed; all 1,401 current inputs and all 609 production/package class hashes match the paired receipts. Production JAR remains unchanged. These are the same two methods, not two additional distinct methods.

Desktop browser, scrollbar at the final file, and 1.5-font folder review screenshots were actually viewed. Images remain ignored; no user vault data was used.

Real Microsoft/Google authorization and provider operations have not been tested with registered desktop clients. Provider conditional writes, cloud-file creation, MDBX, OneDrive selective backup/history/delete/restore, complete cloud UI acceptance and current MuMu visual comparison remain open. Computer Use rejected `mumunxdevice` access earlier; no alternative tool has bypassed that rejection. No Android source/build/emulator/user-data mutation, commit, push, release or installer delivery was performed.

Truth artifacts: `.codex-tasks/20261119-kmp-complete-pc/tasks/cloud/TODO.csv`, `PROGRESS.md` and the final `CURRENT.json` receipt. Raw receipts, failures and frozen input manifests remain in the local evidence directory.

Subsequent saved-library, refresh and key-only cold-reopen implementation is verified in `kmp-pc-cloud-libraries-20261123.md`. Its 160-method receipt supersedes the workspace-only current-input checkpoint above; the preceding 147-method evidence and failures remain historical.
