# MDBX save cost: bounded before/after measurements

The durable operation integration improves no-op saves but does not establish a general save speedup. Small-library and history-library saves are slower with the additional journal/proof/ACK work. Full recovery database copies and ciphertext reference verification remain significant costs. No KDF, encryption, history, attachment or durability requirement was removed to improve timing.

## Windows NTFS x86_64

Same host and synthetic setup, frozen pre-integration JAR/DLL versus final JAR/DLL. Six scenarios, 30 hot saves each except three 64 MiB attachment replacements. Each scenario also opens three fresh JVMs, measures projection/list refresh, and separately measures recovery copies and direct native transactions. A no-op follows each save batch. Final timings include journal acknowledgment. These are direct session measurements, not end-to-end Compose responsiveness.

| Scenario | Baseline save p50/p95 ms | Final save p50/p95 ms | Final added unique MiB | Final backups |
|---|---:|---:|---:|---:|
| Small, 10 entries | 52.181 / 64.463 | 96.718 / 130.181 | 24.02 | 30 |
| 10,000 summaries | 717.983 / 861.721 | 686.359 / 783.834 | 1409.02 | 30 |
| 500 history changes | 81.995 / 98.697 | 167.770 / 184.060 | 144.81 | 30 |
| Small edit with 64 MiB attachment | 912.673 / 1057.008 | 858.312 / 1165.482 | 99.71 | 30 |
| Replace 64 MiB attachment, 3 saves | 3048.629 / 5255.623 | 4060.734 / 5152.435 | 395.39 | 3 |
| 100-entry business batch | 183.266 / 271.357 | 223.588 / 360.884 | 213.55 | 30 |

Final no-op saves create zero recovery copies in all six cases; the baseline creates one. The 10,000-entry no-op falls from 627.275 ms to 6.293 ms, and the large-attachment no-op from 1331.088 ms to 8.527 ms. Ordinary changed saves still create one independent recovery point per business commit. Desktop immutable-blob hard-link reuse predates this task, so its storage savings are not attributed to the new integration.

Full raw sample arrays, p99, cold process times, projection/refresh, standalone recovery/transaction timings, process write counts, peak process working set and hash provenance are in `kmp-mdbx-performance-20261129-results.json`. Unique allocation deduplicates NTFS file identities and reads actual allocated file size, avoiding hard-link double counting. OS write counters are not physical NAND writes. Peak working set includes fixture setup; the largest final replacement process reaches 591.66 MiB. Bytes remain ByteArray-based, not fully streaming.

## KMP Android API32 x86_64, SELinux Enforcing

The final installed native ABI saves one small field five times in a vault containing a 64 MiB encrypted attachment. Saves take 1682.670, 3539.256, 2612.718, 2392.409 and 2162.431 ms (median 2392.409 ms; observed maximum 3539.256 ms). Five business commits create five complete recovery copies: 335.320 MiB additional allocated storage and 330.652 MiB reported writes. Post-save PSS samples span 299695–304018 KiB; these are not continuous peak measurements. Cold read verifies the final title and all attachment bytes. A no-op takes 13.609 ms and creates no backup.

This demonstrates the Android independent-copy cost introduced to support SELinux policies that prohibit hard links. It remains unresolved. A recovery-equivalent checkpoint/incremental design is required before removing that copy work. Five samples, instead of 30, bound shared AVD storage consumption; there is no equivalent old Android adapter for a fair before/after comparison. The first measurement fixture failed compilation because it used the shared gateway ACK signature for the native session; `android-perf22` corrected only the fixture, built in 32.952 s and passed the actual device method in 27.300 s host time (24.494 s runner).

## Limits and reproducibility

`mdbxNative/benchmarks/PerformanceProbe.kt` is the Windows synthetic harness; `AndroidMdbxPerformanceDeviceTest` is the installed-ABI device probe. The local drivers and raw logs remain at `.codex-tasks/20261129-kmp-mdbx-integration/tasks/B` and `D:/MonicaEvidence/20261129-kmp-mdbx-integration/raw/performance-final01-*`. Artifact hashes identify the compared binaries and harness. The baseline runs first, OS disk caches are not flushed, and background compilation/device testing overlapped some samples. These timings are bounded engineering observations, not isolated hardware benchmarks. Three/five-sample tail percentiles are observed maxima, not stable estimates. No KDBX performance comparison, network, physical device or power-loss claim is made.
