# MDBX recovery-family performance — 2026-11-29

Automatic pre-write recovery now shares authenticated immutable ciphertext within a source-independent family and bounds acknowledged database copies. KDF, history, database format, journal and durability barriers are unchanged. This is a storage/copy optimization; the measurements below do not promise faster saves for every workload.

## Current Windows comparison

The frozen durable-full-copy integration is compared with the new family implementation, using the same harness and business journal/ACK path. Each group has 30 warm saves except three 64 MiB replacements, plus three fresh-JVM cold opens. Scenario order alternates baseline/final; no task-owned build or device test overlaps this comparison. Both modes measure save through acknowledgment, with list refresh measured separately.

| Scenario | Full-copy p50 / p95 ms | Family p50 / p95 ms | Added unique MiB, old / new | Retained points added, old / new |
| --- | ---: | ---: | ---: | ---: |
| small | 123.953 / 150.377 | 144.074 / 344.838 | 24.02 / 12.92 | 30 / 12 |
| dense | 791.281 / 914.830 | 786.089 / 1442.052 | 1409.17 / 568.29 | 30 / 12 |
| history | 188.446 / 223.715 | 204.070 / 445.280 | 144.89 / 61.65 | 30 / 12 |
| large | 1111.975 / 1277.758 | 488.789 / 3617.438 | 99.61 / 83.31 | 30 / 12 |
| attachment | 5106.001 / 6330.898 | 3674.932 / 4383.920 | 395.40 / 395.98 | 3 / 3 |
| batch | 243.662 / 351.919 | 247.435 / 506.684 | 213.45 / 136.80 | 30 / 12 |

Scenarios are 10 entries, 10,000 summaries, 500 history changes, small edits with a 64 MiB attachment, 64 MiB replacement, and 100-entry business batches. More than sixteen acknowledged points triggers retention to eight, so retained point count is not the number created or business commits. Pending points are protected separately. For the 64 MiB small-edit workload, median save is 488.789 ms versus 1111.975 ms, while p95 is 3617.438 versus 1277.758 ms: periodic authenticated retirement remains a slower tail. Raw sample arrays, p99, process write counters, peak working set, cold opens and prepare/recovery/journal/native/ACK/refresh segments are in the results JSON. Unique allocation accounts for NTFS file identity; write counters are not physical NAND writes. Historical desktop full-copy backups already reused immutable blobs by hard link.

## Android API32 x86_64, Owner, SELinux Enforcing

Five small-field saves with the same 64 MiB attachment now add 71.855 MiB versus 335.320 MiB for the earlier independent-copy checkpoint (78.6% less retained allocation). Median is 350.076 ms versus 2392.409 ms (85.4% reduction in these bounded samples); maximum is 1978.639 ms. Actual process write bytes are 74,657,792; post-save PSS spans 299,366–305,905 KiB, not a continuously measured peak. Five distinct commits retain five recovery points; no-op adds zero points in 21.587 ms.

A second 1 MiB fixture makes 24 acknowledged saves and retains 15 additional points while protecting an earlier unacknowledged operation. Both tests move the original database and blobs out of their source paths and independently open two retained checkpoints, checking title and every attachment byte. These four source-loss recoveries prove pre-write contents in these fixtures, not preservation of the latest post-write state after destructive source loss.

## Reproducibility and limits

The Windows baseline JAR is `e38411558340cb3f1348044f8128d857794f0569733898076b6b5a0b4fd8f109`; final JAR is `7d9e8c473cee3163a655a3f25a255d33d3877a8a6df39da46f41c48d9aa17d8b`. Harness and runtime hashes accompany every run. Existing OS caches were not flushed and unrelated shared-host activity was not stopped. Android's earlier baseline was recorded before this final serial run. Three/five-sample tail percentiles are observed maxima, not stable estimates; direct session timings are not complete Compose interaction latency. Full database copying, authenticated scans, KDF and bounded ByteArray writes remain costs. No KDBX/network/device-hardware benchmark is claimed.

The first family matrix stopped after six completed groups when its allocation probe used direct JNA `CreateFileW` without the extended-path prefix. A Java diagnostic reproduced error3 for 256 pool files at path length276; all succeeded with the prefix. Only the measurement harness changed, then the entire twelve-group comparison was rerun. That second matrix exposed redundant historical-inventory scanning during every ACK: large-attachment median ACK was about 1917 ms. The final native change skips maintenance reads only when entry counts cannot reach retention and no retirement is interrupted; full validation remains mandatory before any deletion. The third full matrix reported above measures that final implementation; the second matrix is retained in `recoveryFamilyBeforeAckOptimization`. An intermediate diagnostic compile missed a qualified JNA class name and was corrected before execution. Failed logs and source remain. The measurement-only repair left production binaries unchanged; the later native ACK optimization was rebuilt and revalidated on all three platforms.

The initial pre-integration versus journal/no-op measurements remain in the top-level fields of the results JSON; `recoveryFamilyComparison` contains this final comparison. Earlier compiler/fixture failures remain local. The implementation contract and current platform verification are in [recovery families](kmp-mdbx-recovery-family-20261129.md).
