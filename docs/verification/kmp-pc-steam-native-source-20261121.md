# KeePass and MDBX Steam online sources — 2026-11-21

2026-11-22 follow-up: native read-only Guard list/detail and MuMu UI comparison are now accepted with 255 related methods and Windows package correspondence. See [Steam Guard verification](kmp-pc-steam-guard-20261122.md). The remaining-scope paragraph below describes this earlier source-only checkpoint; native missing-ID binding, Bitwarden sources and token replacement remain open.

Windows can now select Steam accounts directly from an unlocked KeePass or MDBX workspace and conditionally save refreshed or authenticated sessions to their original entries. Native accounts remain process-only projections and do not become editable local mirrors. Existing explicit copy workflows remain separate. The complete-PC epic remains 2/11 and Steam 7/9.

## Source and preservation

Account IDs include the source and original entry ID. Every network operation validates the source before sending credentials. KeePass checks revision, encrypted bytes, complete entry and maFile attachment; replacement uses one conditional native save and retains the old attachment in history and encrypted recovery. KDBX4 binary protection is retained; KDBX3 uses the representable binary flag, with the complete semantic comparison intact.

MDBX enumerates bounded folder/item pages and rejects repeated cursors or IDs. Changes retain ID, folder, type, title, extension fields and unrelated attachments. Equivalent maFile wrappers are patched together. Real native cold reads and independent-session conflict rejection are covered. Native engine files, format and capacity limits were not changed.

Updates require an existing valid Steam ID matching the authenticated result. Equivalent token/cookie aliases are updated; an omitted new refresh token retains the old value. Account metadata, Guard secrets, device fields, session ID and vendor JSON stay intact. Duplicate properties, including escaped equivalent names, are rejected before JSON roundtrip. Sources allow at most 1000 accounts and 8 MiB accumulated maFile JSON; KeePass maFile reads remain bounded to 1 MiB.

Lock, background, source switch and detected conflict revoke native projections and late results. The MDBX detail-to-Steam route temporarily retains that session; leaving Steam or losing foreground releases it. Pending journals identify the original source. Unknown actions block the same Steam ID across sources, but another source cannot acknowledge the original review.

## UI and diagnosis

The local M3E Canvas source selector was loaded and inspected before implementation. Actual KeePass/MDBX detail buttons reach the source card and existing Android-style online sections and credential/QR dialogs. Source changes leave the local CODE selection and show confirmations. Existing accounts use the rebind title. English, Chinese, Japanese, Russian and Vietnamese are covered, plus the Chinese region alias. All 36 new compiled values and five canonical compiled login titles match source; zh-CN inherits its existing login title. Three identical duplicate steam_login_title declarations were removed from supplemental translations. Source/prepared steam_ keys have no duplicates.

A native save changes the revision before rereading finishes. The old UI interpreted the temporary empty projection as an account change and canceled authentication after the file had already been saved. A deterministic read barrier reproduced the absent success publication. Automatic selection now waits while authentication is busy and rechecks live accounts when its queued effect executes, avoiding an older render's empty selection after the new lease is published.

Initial native background cleanup also reset local account selection, causing the existing security review to disappear after foreground return. Background now revokes native sources and retained MDBX sessions while preserving the local selected ID; results, authentication and password reviews still clear. The original security UI test additionally checks that ID at the background callback.

The MDBX fixture needed to wait for the actual Refresh control after asynchronous process-state readiness. It uses the same bounded 15-second semantic-node wait and retains the enabled, original-write, local-record, recovery, leave/background and cold-read assertions. Timeout diagnostics contain only current/selection/count/busy flags, without credentials.

Twelve final captures cover both normal-light native sources and all five 1.5x dark account/login views. Both contact sheets were inspected after the final successful batch. Canvas JSON, full local URL and images stay only in ignored docs/design.

## Verification

| Run | Result | Build / runner | Frozen inputs |
| --- | --- | --- | --- |
| steam-native-source04 | 1/1 deterministic own-write UI regression | 184.163 s / 2.517 s | 1300 unchanged |
| steam-native-source06 | 20/20, 5 suites; native writes, source gates and actual UI | 121.306 s / 12.323 s | 1300 unchanged |
| steam-native-source08 | 12/12, 3 suites; source lifecycle and legacy background review | 323.929 s / 11.070 s | 1300 unchanged |
| steam-native-regression03 | 236/236, 39 suites; zero failures, errors or skips | 172.919 s / 70.379 s | 1300 unchanged |

The final filter is *Steam*; *KeePass*; *ProviderWorkspace*; *MdbxWorkspace*. Runs are serial, CPU 2, one worker, 2560 MiB main heap and 768 MiB test heap. Counts overlap and are not cumulative. All final source/input hashes still match the successful run. Audit verifies 200 pinned Android native source paths, two binary fixtures, resource values, ignored designs and original failed sources. The original 64 MiB MDBX positive capacity failure remains unresolved.

Failures remain visible: source01 was 16/17 after a footer-scroll fixture error; source02 was 15/17 with the duplicate Japanese resource and UI timeout; source03 failed the deterministic own-write race; source05 compiled production but failed the new test's package reference; source07 was 5/6 with the legacy review absent after the first race fix. The first broad batch was 233/236; the second was 235/236 and exposed asynchronous MDBX control readiness. Logs, XML, receipts, frozen inputs and old sources remain under D:/MonicaEvidence/20261119-kmp-complete-pc/raw and the epic's tasks/steam directory. The initial audit assumption that zh-CN defines rather than inherits login title was corrected only in the audit.

Machine-readable evidence is tasks/steam/native-source-evidence.json in the active epic. No owned Gradle/test process remains; unrelated Java processes were preserved. Three leftover synthetic MDBX fixtures from asynchronous handle retirement were removed after test completion using verified paths under the dedicated task temp directory; scoped cleanup reports zero remaining native-source fixture directories.

## Remaining scope

This is bounded synthetic Windows acceptance with real KDBX3/4 and the Windows native MDBX engine. Genuine Steam server transactions and physical-device behavior are unverified. Bitwarden Steam sources, binding a native account with a missing Steam ID, complete native Guard CODE views, token replacement and full-PC integration remain open. Android/F-Droid production files, devices, real accounts and user vaults were not operated on. No commit, push, release, installer packaging or delivery was performed.
