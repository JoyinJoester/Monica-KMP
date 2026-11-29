# KMP native MDBX integration checkpoint — 2026-11-29

This report covers Monica-KMP only, at version 1.0.0/code1 with MDBX-2/schema17 and the existing KDF unchanged. Durable operations and the bounded Android native entry are implemented and pushed. Complete-backup/platform verification is recorded below. Ordinary-save performance work remains open: measurement and no-op improvements are not overall performance acceptance. There is no release, version bump, cloud-sync product or APK delivery.

## Implemented behavior

Native writes and snapshots bind random operation identities to the exact vault/source/frontier and keyed native proofs. An authenticated encrypted journal precedes dispatch and contains no draft credentials or attachment bytes. Recovery checks exact receipts without automatically replaying a business action. Unknown results retain their records; reviewed, one-use consent can authorize a genuinely new duplicate-risk action. Exact terminal acknowledgment is repeatable after cleanup or a lost response. Arbitrary absent records are not proof of nonexecution.

A committed save closes its editor before fallible acknowledgment/list refresh. Maintenance status retains the distinction between saved content and incomplete refresh. Lock, ordinary background and cancellation revoke late results. An outstanding but canceled Android picker slot does not grant permission to keep a vault unlocked.

Journal file/namespace synchronization and checked ancestor retries are platform-specific. Windows requires local NTFS write-through publication. Linux/Android verify and synchronize the ancestry, including retries after interrupted initialization. Process termination and injected barriers do not certify physical power-loss recovery.

Complete ZIP transport contains the database, manifest and encrypted blobs, including retained history/snapshot references. Expansion is bounded to 512 MiB/10,000 files and traversal is rejected. Desktop import authenticates and validates a complete package before publishing a new destination. Android SAF imports create an authoritative private native working vault; the source is read-only and exports create a new complete version. Local saves remain available after source removal. Connection paths in a local backup alone are not complete MDBX backups.

Android preserves optional provider MIME, performs MIME/read RPCs on IO, and validates bounded image content before native card attachment writes. Business errors retain the draft and show a controlled error. Standard Owner/SELinux restrictions required no-clobber staging publication without mandatory hard links. Android retains independent ciphertext copies; the unsupported-syscall fallback may fail closed. The backup publication is not an atomic multi-file directory transaction and final directory-entry physical durability has not been established.

## Accepted evidence and retained failures

| Scope | Actual result |
| --- | --- |
| Windows durable/native checkpoint | repair-final01: exit 0, 733.344 s, frozen inputs unchanged; 10 native methods including 18 child-process scenarios, 5 desktop methods |
| Windows complete import/selection | picker-package01: 9 methods, including independent complete import, wrong-password refusal/source preservation and Steam regression; a nonmatching snapshot glob gets no test credit |
| Windows image editor | wallet-final12: corrected observable test fixture exercises invalid-image error/zeroing, cancel and valid crop/confirmation; 1 method passes |
| Linux native x86_64 | linux-native02: actual same-source library build 251.895 s; binding generation 0.903 s; 13 JUnit methods, including 18 separate-process scenarios; driver 578.268 s, exit 0, unchanged inputs/classes |
| Windows distribution contents | windows-package25: 49.426 s, exit 0; windows-package03 uses bundled Java and production JARs, 2 complete-restore methods pass in 11.818 s; 7,731 compose and 812 native classes match compiled output |
| Android x86_64 | 56 expected calls across recorded runs: 41 normal JUnit results and 15 intentional process deaths; not one wholly successful batch |
| Android build | android-selinux15: 454.665 s, exit 0, unchanged inputs; arm64-v8a and x86_64 packaged, 217 prepared-source hashes verified; arm64 execution untested |

Android details, per-run hashes and the remaining limits are in [Android acceptance](kmp-mdbx-android-native-20261129.md) and its results JSON. Final standard API32 Owner/Enforcing coverage includes create, edit+attachment and snapshot at five interruption boundaries; exact restart/receipt/content/no-duplicate assertions; native post-preflight output collision; actual MIME provider; native image cold reopen; true MainActivity Home/onStop; actual SAF cancellation/export/independent reopen; and all five picker slot categories.

The C-stage test APK SHA `be9b14f1ed13e3eaf97bf63e549a92488cab8217bfe8d9c885b4e2117e551214` identifies the slots20 checkpoint. It was subsequently replaced in place by the performance test APK `78a87f9d44b4eabf04ad88764562e3000b9c08fcd1ac9439761c05baac3f945f`. No duplicate old APK is retained. The main APK stayed `150e7653c3c916122a86492b78d817e1fa008a5eff697b06a632d3ae435c90b1` throughout those final runs.

Earlier receipt/frontier, memory/compiler, JUnit-return-type and fixture failures remain in local evidence. Stale XML copied by old drivers is explicitly excluded. Card UI failures before its observable fixture rendered were not counted as image behavior coverage. ActivityScenario cleanup timeouts, root-only DocumentsUI observation failures and unsupported document cleanup are retained; the final tests preserve the behavior assertions and correct fixture observation/cleanup. The new performance fixture's first compilation failure is retained. No failed batch is relabeled wholly green by a later focused retry.

## Performance remains an implementation item

The [performance report](kmp-mdbx-performance-20261129.md) records 12 Windows baseline/current runs and bounded Android measurements. Windows has 30 warm saves per scenario except three 64 MiB replacements, and three fresh-JVM cold opens per group. These runs included some background work; they are not quiet-machine proof of general speedup or regression.

No-op changes are effective: all six current groups create zero backups; the 10k-item no-op falls from 627.275 to 6.293 ms. Ordinary writes still pay for durable journal/ACK and independent database/reference work. Small and historical Windows saves are slower in these samples. Android five small-field saves in a 64 MiB attachment vault have median 2392.409 ms, maximum 3539.256 ms, five backups and 335.320 MiB additional allocation. PSS is sampled after each save, not a true memory peak.

The structural cost and bounded recovery retention remain unfinished work, not an external environment blocker. A shared ciphertext/checkpoint scheme must first prove independence from a lost/corrupt source, exact authenticated restore and safe retention across pending/unknown operations. Current copying is retained. Attachment writes remain bounded ByteArray operations, not end-to-end streaming; no KDF, history or durability guarantee was reduced to improve figures. Stage B is IN_PROGRESS after the completed measurement/no-op checkpoint.

## Platform and source provenance

Windows DLL SHA: `17aaa5c085448e1c51136c709dd73fa1da7723ba844c8bf4fab4cf5130e94e3e`. Linux native SHA: `299e3d517241bc2f8f0af171dc3ac638899d6979801d97c37d3bc52042bc24cc`. Android x86_64 SHA: `6b84a9beff792fe2fee9b79354ada4dee37f29227d50db4fdaca4a40618fde16`; arm64 SHA: `81890772b81f0de4df8e854949afa126dda31229297df1a1f7bae46821409b38`.

Windows distribution size is 206,329,939 bytes. Large components include runtime modules (42,340,292), material icons (37,768,805), application JAR (28,423,311), Skiko DLL (12,657,152), JVM DLL (11,976,000), ICU data (10,468,208) and native module JAR (5,626,937). A shared SDK does not mean one ABI library or uniformly smaller packages.

Builds include the preserved pre-existing dirty tray/provider/UI baseline; these are not clean-HEAD artifacts. Forty-four unrelated original paths remain byte-identical and excluded from this task's commits. The source inventory, prepared-source checks, class matches and package hashes establish the tested inputs. They do not imply all unrelated dirty features were accepted by this task.

Linux package validation is complete in the declared scope. `linux-package03` passes all 10 selected desktop methods and creates the distributable in 306.883 s with unchanged frozen inputs. `linux-package-probe01` uses the bundled Java/production JARs and passes two complete-restore methods in 15.402 s. The package matches 7,731 compose and 812 native classes and occupies 229,138,766 bytes. This does not establish full desktop UI/browser acceptance. The first package run passed all 10 selected desktop methods but failed a build-output guard hardcoded to project-local `composeApp/build`. The packaging script now checks the configured build directory, exact child name and a non-symlink output. The first repair failed script compilation because the Gradle `java` property shadowed `java.nio`; an explicit import corrected that error. These failed logs and the failed intermediate script remain available. No Linux result is inferred from Windows JAR execution. macOS/iOS, ARM64 hardware execution, release/R8, OEM behavior, user vaults, real cloud providers and physical power loss remain outside verified scope. Android system Passkey-provider and cloud merge are not implemented here. [Future sync notes](kmp-mdbx-future-sync-boundary-20261129.md) describe design boundaries only, not SDK 4.0 implementation.

## Commits and evidence retention

Native operations: `4d257a186003182b29665a0088f2b6c79ea668a4`; shared desktop workspace: `065e0652803c1ea54e5f3151971223fc89c87c0d`; Android entry: `87b6e360af1b90b6fef9f435fac83dd712b2778a`; performance measurement/no-op checkpoint: `cbb6c8fe66e44cad9779e5d15556907354b25804`. Each was pushed and the exact remote main SHA verified at that stage.

Raw logs, failed diagnostics, frozen comparison artifacts and synthetic recovery materials remain local under `D:/MonicaEvidence/20261129-kmp-mdbx-integration`; task records are under `.codex-tasks/20261129-kmp-mdbx-integration`. Recent materials are protected by the seven-day rule. No screenshot/design image or synthetic database/key material is committed. Existing local review feedback was read directly; the user's latest request stops further repeated messages to the review chat. The Android main-version chat/repository is outside this task.

At this checkpoint, both emulators remain running. Owned synthetic recovery fixtures are retained for unfinished performance/regression work. The task restored its MuMu foreground from user19 to Owner0; a later user23 belonged to other work and was left untouched. No original user/app/data was removed. The storage audit found no eligible obsolete APK/mapping copies; protected recent recovery/build/failure evidence remains recorded in storage.json. Stage D platform evidence is ready; the overall task is not marked complete while B remains open.
