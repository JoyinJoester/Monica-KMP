# KMP Android native MDBX acceptance

Monica-KMP 1.0.0/code1 now uses its native MDBX workspace on Android. MDBX-2/schema17, encryption and KDF remain unchanged. This report concerns the KMP application only.

## Behavior

Android packages verified arm64-v8a and x86_64 libraries from the same pinned native tree as the JVM bindings. Runtime loading checks the installed library hash and ABI/format/capability manifest. The native working vault lives in app-private storage. SAF input is read-only; complete ZIP imports authenticate and restore into a separate private working copy. Losing the input URI does not discard confirmed local saves. Export creates a new complete ZIP containing the database, manifest and encrypted blob references. It does not overwrite the original source or implement cloud merge.

The persistent journal uses the unlocked local vault for encryption. Its random installation identity has a separate, narrowly scoped AndroidKeyStore metadata key; missing keys or corrupt values fail without replacing existing identity ciphertext. The framework's Owner data-directory alias is resolved at the app boundary, while child symlinks remain rejected.

SELinux Enforcing rejected the earlier hard-link publication of recovery copies. Android now uses tempfile 3.27's no-clobber publication (renameat2 NOREPLACE, with hard-link fallback only on unsupported syscall/flags), retaining failure on policies that reject the fallback. Only disposable staging files enter publication. Android independently copies and verifies recovery ciphertext instead of using the desktop hard-link cache. Database publication is last; ordinary failure cleans only this attempt's companion files. This is not a single atomic directory transaction or physical power-loss guarantee.

Picker result reservation and active permission are separate. Cancellation retains the reserved result slot until consumption, blocks a second launch, and discards the obsolete result. Returning from an owned picker retains the authorized edit; real Home/onStop revokes the workspace. MIME metadata is optional and read on IO; image bytes still pass bounded container/dimension checks. Invalid images retain the card draft with a controlled error.

## Evidence

- `android-selinux15`: 454.665 s, exit 0, frozen inputs unchanged; both ABI builds, main/test APKs and six Windows external-recovery regressions pass. Final test-only build `android-slots20`: 40.942 s, exit 0, unchanged frozen inputs. The main APK remains SHA256 `150e7653c3c916122a86492b78d817e1fa008a5eff697b06a632d3ae435c90b1`; final test APK is `be9b14f1ed13e3eaf97bf63e549a92488cab8217bfe8d9c885b4e2117e551214`. No APK is delivered.
- Standard API32/x86_64 Owner, SELinux Enforcing, isolated `com.monicapass.kmp.recoverytest`: `avd-selinux15` has 49 expected outcomes. Four foundational methods plus 15 independent create/edit-with-attachment/snapshot scenarios each seed, kill the actual process at one of five boundaries, and recover in a different process. Fifteen execute calls deliberately die; they are not normal JUnit passes. Recovery checks pending receipts, exact content, attachments/snapshots and no replay commits.
- Seven additional methods pass across `avd-publication16`, `avd-lease17`, `avd-screen19`, `avd-slots20`: installed native publication conflicts, delayed/failed provider MIME, card image native cold reopen, canceled picker followed by real Home, MainActivity SAF import after source deletion, actual page plus system picker/export/independent read/Home, and five picker slot categories. Total: 56 expected calls, 41 normal JUnit calls and 15 expected process deaths.
- Publication collision testing calls the native API directly. A FileObserver inserts database and manifest sentinels after native staging-directory creation, which follows the initial absent checks. Injection must succeed, publication must fail, sentinels must remain byte-identical, attempt companions must be absent, and source content/2 MiB attachment must cold-reopen unchanged.
- Complete functional recovery retains an exact large numeric payload, 2 MiB attachment, history, trash/restore and retained snapshot. The separate MainActivity test deletes only its own source URI before saving/reopening the private copy.
- Packaging verifies 217 build source hashes, native assets/installed ABI contents, JNA dispatch libraries, and that the synthetic provider exists only in the test APK.

The exact source and log hashes are in `kmp-mdbx-android-native-20261129-results.json`. Raw logs remain locally at `D:/MonicaEvidence/20261129-kmp-mdbx-integration/raw`.

## Retained failures and limits

Earlier MuMu success did not cover standard Owner path aliases or SELinux. Those failures and the later passing Enforcing matrix remain separately recorded. MuMu was initially occupied by another task, so the existing public AVD with already-owned isolated packages was reused; original users/apps and both virtual machines are preserved.

Earlier card-image fixtures failed before behavior; one separate test-APK Kotlin provider could not load the target's stdlib and was replaced with a Java fixture. ActivityScenario cleanup after reordered tasks masked a passing Home/onStop body; the final lifecycle fixture drives the real Activity directly and requires DESTROYED at cleanup. Root-only accessibility queries missed displayed DocumentsUI; interactive-window retrieval fixed observation. SAF cleanup used unsupported resolver deletion before being corrected to DocumentsContract. First failures are not counted as passes, and these results do not describe one all-green batch.

No ARM64 device, release/R8, physical TEE/OEM, real user vault, real cloud account, transaction-internal arbitrary kill or physical power-loss acceptance. Complete-copy namespace fsync is not established by this test. Android's full ciphertext copy cost remains a performance limitation. Desktop package/performance completion and final review are separate stages. Android system Passkey-provider and cloud conflict merging remain unavailable.
