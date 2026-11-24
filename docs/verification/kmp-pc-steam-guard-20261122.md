# Native Steam Guard UI and MuMu comparison — 2026-11-22

Windows now displays Guard codes directly from selected KeePass and MDBX sources with Android-style account cards, a read-only detail, current and next codes grouped 2 + 3, and shared 30-second progress. Normal wide windows keep the list beside the detail; narrow windows and large text use one pane. The complete-PC epic remains 2/11 and Steam 7/9.

## Actual Android reference

Reused the already running MuMu instance 0, API 35/x86_64, serial 127.0.0.1:16384 and existing ADB 5037. Its installed Monica was 1.0.325-26110612-16/code12, older than the current Android source. This installed version supplies visual evidence; current source supplies implementation evidence. No APK was replaced or Android build run.

An owned user 14 imported a synthetic code-only account. The visible MuMu window showed list/detail panes, 2 + 3 grouping, Next, shared progress, missing-ID explanation and login completion entry. Android copy feedback was not observed. ADB screenshots were black and uiautomator sometimes exited 139 after writing fresh XML; those outputs are observation-only. The final visible reference came from the raised MuMu window. An initial capture contaminated by other windows was replaced and is not acceptance evidence. Android wallpaper-derived colors differ from the desktop fallback preset; this comparison does not prove identical palettes.

The independent local M3E Canvas project monica-kmp-guard-mumu-20261122 was previewed before UI changes. Editable JSON, full local URL and both wide/narrow previews remain in ignored docs/design/20261122-steam-guard-mumu. The MuMu window capture and native Compose captures also remain ignored, without image links in this report.

## Behavior and preservation

Native accounts remain process-only projections. Guard list/detail operations do not create local editable records or write the native source. Each code window validates the original source once; reveal, open and copy perform an additional source check. Lock, background, source switch, conflict and timeout revoke publication. A final clipboard predicate checks both the owning coroutine's active state and current source/code, including cancellation and a five-second deadline even when a provider ignores cancellation.

Hide-by-default masks both current and next codes. Successful Windows copying shows a check for two seconds. The progress indicator reuses existing smooth/style/unified preferences, with per-card progress when unified progress is disabled. The wide-pane threshold scales with font size. Back retains the source and list position. Only a real Steam ID is displayed; a local missing-ID placeholder is replaced by the missing-ID explanation. Native ID completion and its login button remain separate unfinished work.

Five enabled languages have a dedicated next-code label: Next, 下一组, 次のコード, Следующий код and Mã tiếp theo; the Chinese region alias is also populated. All 36 values across six Guard resource configurations match compiled resources. Thirteen final actual Compose captures were inspected individually: all five 1.5x dark list/detail pairs, normal-light KeePass/MDBX wide panes and the code-only narrow detail. These are real Compose screen tests with synthetic native workspaces, not a full packaged-app navigation or physical-device acceptance.

## Diagnosis and verification

Clickable cards merge child text semantics. An expected-failure probe confirmed current source/accounts/views with merged count 0 and unmerged count 1; only test text finders changed. The new per-card progress assertion needed the same unmerged-tree correction.

The MDBX detail-to-Steam test also exposed a real old render: global state was ready with one selected account while the source card still showed zero accounts/loading and disabled Reload; the unmerged tree lacked Refresh. A controlled 100-case real KeePass publication test passed while the original 16-case MDBX route failed again. Parent composition now reads source/current/accounts/selection/busy/failure and passes explicit values into the source card. Native validation, revisions, format and capacity gates are unchanged. The original 16 MDBX cases and controlled 100 KeePass publications pass after that UI change. The low-level Compose scheduling mechanism was not independently proven.

| Run | Result | Build / runner |
| --- | --- | --- |
| steam-guard-mumu01 | 18/18, 4 suites | 392.254 s / 23.261 s |
| steam-guard-mumu-regression01 | 252/254; progress finder and old source render failures | 427.537 s / 108.627 s |
| steam-guard-mumu-diagnostic01 | 2/3; original MDBX failure reproduced | 146.657 s / 41.484 s |
| steam-guard-mumu-fix01 | 24/24, 5 suites | 393.450 s / 44.220 s |
| steam-guard-mumu-regression02 | Interrupted; no completed XML or package receipt | Unavailable |
| steam-guard-mumu-regression03 | 255/255, 43 suites; no failures, errors or skips; Windows distributable | 410.612 s / 97.505 s |

Final filter: *Steam*; *KeePass*; *ProviderWorkspace*; *MdbxWorkspace*; *SensitiveClipboard*. All runs used CPU 2, worker 1, 2560 MiB main/768 MiB test heaps and unchanged 1311-file input snapshots. Counts overlap. Final current inputs match the successful run. The packaged application JAR's full SHA and all three Guard/source-screen class hashes equal the compiled JAR used for testing. Audits also verify 200 pinned Android native paths and two binary fixtures.

Earlier guard01 was 14/15; guard02 was an expected diagnostic failure; guard03 passed 15/15. The old broad batch was 250/251; subsequent diagnostic batches passed 5, 1 and 251 methods before the old source render recurred. These earlier successes did not establish a fix. All original failures, sources, logs, XML and snapshots remain in D:/MonicaEvidence/20261119-kmp-complete-pc/raw. Regression02 is explicitly interrupted with null exit/time/test counts, not a successful empty run. Machine-readable evidence is native-guard-evidence.json and guard-mumu-package-evidence.json under the epic's tasks/steam.

## Cleanup and remaining work

Restored MuMu user 0 and removed only owned user 14 after stopping it; an initial removal rejection and successful retry remain recorded. Original users 0/10/11/12, both preexisting MuMu instances, ADB 5037 and data disks were retained. After build/test processes finished, removed 55 owned synthetic fixture remnants under verified direct-child paths in the dedicated task temp directory; retained 32 older directories. No owned Java build/test process remains; unrelated Android Java processes were preserved.

Bitwarden native Steam sources, missing-ID binding, existing-token replacement, genuine Steam transactions and full-PC integration remain open. The original 64 MiB MDBX positive capacity failure is unchanged. No real account or user vault, Android/F-Droid production change, subagent, commit, push, release or installer delivery was involved. The Windows distributable was built for correspondence checking and was not copied to a delivery directory.

## Later identity-completion verification

The later original-entry KeePass/MDBX missing-ID workflow has now passed 265 final methods and Windows package correspondence; see [native identity completion](kmp-pc-steam-native-identity-20261122.md). It adds explicit source/account/ID review and a single-action completed result. The earlier unfinished-ID statements above describe the Guard checkpoint at its own validation time. Bitwarden source/token replacement/full acceptance remain open.
