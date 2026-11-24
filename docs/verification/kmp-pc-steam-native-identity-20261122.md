# Native Steam identity completion — 2026-11-22

Windows can complete a missing Steam ID in the selected original KeePass or MDBX entry. The Android-style Guard detail now explains the missing identity and offers a full-width login action. Authentication opens a review of the original source, entry, authenticated account and Steam ID; only Confirm writes the original entry. This does not create an editable local mirror. The complete-PC epic remains 2/11 and Steam 7/9.

## Interaction and preservation

Completion is available only for an empty ID or the recognized local missing-ID placeholder in a writable native source. Existing real identities cannot use this workflow. Login passwords retain their spaces. When the review appears, password/challenge controls and the password picker are removed and their transient input state is cleared. Cancel before confirmation, background, lock, source switch, changed source and late login results invalidate the memory-only review. An old review cannot be submitted again.

The authenticated account is shown for explicit user review. Login alone does not cryptographically prove that the retained shared/confirmation secrets belong to that account. A maFile without a confirmation secret remains code-only after completing its ID/session; both the entry explanation and successful result state this limitation. Successful dialogs now contain only OK: closing the result keeps the completed write. Login and write-review dialogs retain their cancellation actions.

The source checks the original revision, entry and maFile bytes/attachment hash before conditional writing. KeePass replaces only the reviewed maFile attachment using its native mutation/recovery mechanism. MDBX changes only the reviewed entry and synchronizes equivalent embedded wrappers and declared outer identity. Unknown JSON/vendor metadata, shared/identity secrets, device/session IDs, revocation code, native fields and other attachments remain preserved. An omitted refresh token retains the old value. Ambiguous JSON, conflicting wrappers, invalid identity/results and size overflow are rejected. A failed/conflicting write is not automatically replayed. A cancellation observed after a committed native save does not undo that save.

## Visual evidence

The earlier MuMu0/API35 reference used installed Monica 325-26110612-16/code12, older than current Android source. Its visible missing-ID explanation/login entry supplies the visual reference; the current Android source supplies the implementation reference. That device session was cleaned up in the preceding Guard task. This continuation ran no Android build or device action and does not claim a real Steam login on MuMu.

The independent local M3E Canvas identity design was reviewed before implementation. A separate completion design was adopted and checked in full preview before removing the misleading post-save Cancel button. An initial completion document lacked required icon/variant properties and loaded the default page; it was corrected before preview acceptance. Editable JSON, full local URLs and preview screenshots remain in ignored docs/design.

All 20 final actual Compose captures were inspected individually: prompt, login, review and completed result for English, Chinese, Japanese, Russian and Vietnamese at 1.5x text in dark theme. The full-width entry, password selector, readable authenticated-ID review, removed password controls and single-action completed result were checked. The UI tests traverse Cancel → login again → Confirm → OK, check original bytes before confirmation and unchanged saved bytes/write count on OK. These are synthetic real Compose screens at 1280×1000, not complete packaged-app navigation, all contrast/width configurations or a physical-device acceptance. All 60 existing identity resource values across six configurations match compiled values, including the Chinese region inheritance.

## Verification

| Run | Result | Build / runner |
| --- | --- | --- |
| steam-native-identity01 | 35/41; six fixture setup failures | 350.926 s / 46.084 s |
| steam-native-identity02 | 41/41, 10 suites | 143.076 s / 47.746 s |
| steam-native-identity-regression01 | 265/265, 46 suites | 124.032 s / 99.373 s |
| steam-native-identity-regression02 | 265/265, 46 suites | 1795.988 s / 100.700 s |

The first six failures occurred in LocalSteamImportPolicy.resolve during synthetic fixture setup before login. The fixture lacked its explicit local code-only marker. The original three new test sources/logs/XML were preserved and only the fixture marker was corrected; production import gates were not relaxed. Initial codec and real KDBX3/4 preservation cases already passed. Later regression01 passed before the final successful-dialog UX change; regression02 validates the final source. Counts overlap and are not added together.

Final scope: *Steam*; *KeePass*; *ProviderWorkspace*; *MdbxWorkspace*; *SensitiveClipboard*. All final 265 methods in 46 suites have no failures/errors/skips. This includes three identity codecs, five identity state methods, real KDBX3/4 original fields/attachments/history/recovery checks, MDBX cold reopen, existing native-source render/Guard/network/clipboard regressions and the five-language UI path. Runs used CPU 2, worker 1, main 2560 MiB/test 768 MiB heaps. Each run's 1315 input hashes stayed unchanged. Final current inputs match the tested snapshot.

Windows createDistributable passed. The full packaged application JAR SHA-256 and four identity/update/review/Steam-screen class hashes equal the compiled JAR used for testing. Full JAR SHA-256: b4c33a4fa302ca16babff7d907ddcffb95fc1b937f50f1efe2595308a20abd4f. The native audit also confirms 200 pinned Android source paths and two binary fixtures. Machine evidence is native-identity-evidence.json and identity-visual-review.json under the epic's tasks/steam; original logs, XML and input snapshots remain in D:/MonicaEvidence/20261119-kmp-complete-pc/raw.

## Cleanup and open scope

After the owned build/test ended, removed 69 owned fixture remnants from resolved direct children of the dedicated task temp root, with no links allowed. All 32 baseline directories were retained. The exclusive task build lock and owned Java process check passed; unrelated processes and preexisting MuMu/ADB/user data were retained. Cleanup evidence is identity-temp-cleanup.json.

Bitwarden native Steam sources, existing-token replacement, genuine Steam transactions, full-PC integration and the original 64 MiB MDBX positive capacity failure remain open. No real account/user vault, Android/F-Droid production change, subagent, commit, push, release or installer delivery was involved. The Windows distributable was built for verification and was not copied into a delivery directory.
