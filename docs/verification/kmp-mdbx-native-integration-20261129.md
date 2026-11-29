# KMP MDBX native integration — completed 2026-11-29

Stages A/B/C/D are complete within the agreed Android/Windows/Linux scope. Version 1.0.0/code1, MDBX-2/schema17, KDF and complete user-export format remain unchanged. No release, SDK 4.0 migration, cloud-sync product or APK delivery is included.

## Resulting behavior

Native writes and snapshots use stable random operation identities, exact vault/source/revision proofs and an authenticated encrypted journal before dispatch. Recovery queries exact receipts without automatically replaying a save. Unknown outcomes retain materials; exact terminal ACK is repeatable. Committed saves remain saved even if later refresh fails. Lock/background/cancel revoke late results.

Automatic pre-write recovery now owns complete per-operation databases plus an authenticated shared ciphertext pool independent of the source. Repeated unchanged attachment data is copied once and subsequently verified. More than sixteen acknowledged points are collected to eight; pending/unknown, materialized, legacy and user backups remain. Recovery opening and collection share a cross-process lease. Interrupted retirement is authenticated and resumable. ACK skips historical inventory scans only below the threshold with no interrupted retirement; entry names merely decide whether full validation is needed and never authorize deletion. Keep an unopened checkpoint with its whole family; opening validates and materializes an independent complete copy. This is pre-write recovery, not a promise to preserve the newest post-write state after destruction of the live source.

KMP Android uses the real native ABI and authoritative private native workspace. SAF imports/exports preserve complete DB+manifest+blobs packages; external sources remain read-only and exports create a new version. Local save is separate from external publication/sync. Provider IO is off the main thread, image content is bounded/validated, and canceled picker leases cannot keep a vault unlocked. Complete desktop imports validate source/password before publishing a new destination.

## Current validation

| Platform | Verified result |
| --- | --- |
| Windows native | 14 Rust methods, 36 JVM methods including 18 subprocess scenarios |
| Windows desktop/package | 10 desktop methods; bundled runtime/production JARs pass 2 complete-restore methods |
| Linux x86_64 | 15 Rust, 20 JVM, 10 desktop methods; actual Linux SO and 2 bundled-package restore methods |
| Android API32 x86_64 | 58 expected calls: 43 normal JUnit results and 15 intentional process deaths; includes seven provider/SAF/lifecycle methods and two performance/retention methods |
| Compatibility | Newly written native history/content opens in the frozen old reader; incremental sync and new-ID write pass |

Final production/test inputs stayed frozen through their builds and acceptance runs. Earlier fixture repairs and the measured ACK-scan optimization retain separate source/package hashes and failed logs. The final builds include the corrected API32 assertion and threshold maintenance optimization. Eight native child exits cover checkpoint publication/materialization/retirement boundaries; additional tests cover corruption/missing blobs, wrong passwords, cross-family paths, pending retention, source loss and foreign-file preservation. Android repeats create/edit+attachment/snapshot across five interruption boundaries. These are synthetic process/fault tests, not power-loss certification. Earlier failed runs remain recorded in the linked reports and raw evidence; later passes do not rewrite them as initially green.

Android five small edits with a 64 MiB attachment add 71.855 MiB instead of 335.320 MiB (78.6% less), with median 350.076 ms versus 2392.409 ms. A 24-save retention fixture protects its pending point and bounds confirmed copies. [Performance](kmp-mdbx-performance-20261129.md) records six matched Windows workloads and all limits; no universal latency speedup is claimed. Windows 64 MiB small-edit median is 488.789 versus 1111.975 ms, but periodic retirement increases its p95. Full DB snapshots/scans and bounded ByteArray attachment inputs remain.

## Provenance, boundaries and retention

Windows DLL `ba53c06b820a0f01975948127ec9e671aac6159c7dc6d9dbb63d52ffd2696d85`; Linux SO `32d8bfc32316a8f1e108dfd087bcb534a28466ad938ad92c6fbfb651f0345573`. Android ABI/package hashes and source manifests are in [recovery-family results](kmp-mdbx-recovery-family-20261129-results.json). The package sizes are 206,394,858 bytes Windows and 229,229,066 Linux; runtime/material icons/Compose/Skiko remain major components. 212 normalized native files and 219 prepared Android inputs are verified. A shared SDK does not imply a common binary across ABIs.

Builds include preserved pre-existing dirty tray/provider/UI work. All 44 unrelated original paths are byte-identical and excluded from this task's commits; this task does not accept all those features. ARM64 execution, macOS/iOS, R8/release, OEM/hardware, real cloud/user vaults and physical power loss are outside verified scope. Android system Passkey-provider and product cloud merge remain gated. [Future sync notes](kmp-mdbx-future-sync-boundary-20261129.md) are design boundaries, not implemented SDK 4.0.

Earlier pushed stages: native `4d257a1`, shared workspace `065e065`, Android `87b6e36`, measurement/no-op `cbb6c8f`, platform packaging `7664f6c`. Final recovery-family code and evidence are committed together. Raw evidence, failures and recent recovery materials remain at `D:/MonicaEvidence/20261129-kmp-mdbx-integration`; task/storage records are in `.codex-tasks/20261129-kmp-mdbx-integration`. No test vault, key, screenshot or binary is committed. Both emulators remain running, and unrelated users/apps and the Android main-version repository/chat remain untouched. No further review-chat messages were sent.

See [recovery contract and failure history](kmp-mdbx-recovery-family-20261129.md), [Android](kmp-mdbx-android-native-20261129.md) and the companion results JSON for individual runs and hashes.
