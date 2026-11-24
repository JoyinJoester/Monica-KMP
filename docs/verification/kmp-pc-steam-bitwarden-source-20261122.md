# Bitwarden original Steam source — 2026-11-22

Windows can open an explicitly marked Steam authenticator directly from a Bitwarden workspace or its native detail page. The original encrypted attachment supplies Guard codes and existing online Steam actions. The source is read-only: session login, refresh, identity completion and attachment replacement are still unavailable. The Steam child remains 7/9 and the complete PC epic remains 2/11.

## Source and lifetime

The adapter follows the current Android `SteamStorageSource`, `SteamExternalMaFileContract` and `SteamBitwardenAccountStore` contract. Three reference hashes are recorded in `bitwarden-reference-origin.json`; Android and F-Droid files were read only. The ready marker is `Monica.Type=steam_mafile_v1`. Pending, unmarked, ambiguous, deleted, reprompt-protected and unsupported entries are excluded. A single named maFile takes precedence over unrelated attachments; legacy filenames require one content-valid payload. Ambiguous candidates, malformed or duplicate JSON, invalid UTF-8 and missing required secrets cannot produce an account.

The process-only lease binds the complete provider environment/account identity, original user key, device identifier, workspace session, navigation revision and full encrypted sync document. Initial reads synchronize and save the existing encrypted provider cache. The encrypted document is checked again before account publication, each Guard window, and after the targeted attachment reread used by reveal/copy or online actions. Changed native properties invalidate the lease even if the displayed projection is unchanged. Returning to the same account creates a new navigation revision and cannot authorize an earlier download. Lock, background and source change revoke projections; canceled or late attachment results are wiped and not published. No editable local Steam record is created by the source.

Native attachment metadata, key and authenticated ciphertext are checked by the existing Bitwarden service. Plaintext is capped at 1 MiB per maFile, with bounded enumeration and accumulated payloads. The caller's encrypted response bound is enforced during both declared-length and chunked HTTPS reads, followed by the plaintext padding-boundary check. Temporary download byte arrays are wiped after parsing or failure; parsed credentials stay within the existing process-only source lifetime.

## Cache concurrency and UI

Encrypted cache publication acquires the provider busy barrier with a session/navigation owner. Other provider mutations cannot begin while storage is saving the cache. Guard reload preserves this source during its own save. Cleanup compares owner identity and session so a late completion cannot clear a newer operation's busy state. The blocking real `VaultStorage.write` test proves zero competing mutation callbacks, unchanged source identity, and successful Guard/source use after release. This is serialized local publication, not a remote transaction guarantee.

Source cards and Guard cards retain the Android grouping, rounded surfaces, 2+3 code formatting, next code, shared progress and copy controls, with desktop width adaptation. Five currently enabled languages show the readable scope and unavailable writeback. The stale source warning appears once in the source card alongside the reload control; the revoked code card and redundant body warning are absent. The preimplementation local Canvas and all final source/Guard/stale captures were inspected. Fifteen captures use 1.5x font scale and dark theme. The actual provider-detail entry and source menu also pass light-theme interaction tests, without a captured light visual acceptance claim.

The prior MuMu 325 Guard window remains the general Android visual reference. This slice did not exercise a Bitwarden account on MuMu. All Canvas data, full local URLs and screenshots remain in ignored `docs/design`; this report references them only in prose.

## Verification

| Run | Tests / suites | Build / runner | Frozen inputs |
| --- | --- | --- | --- |
| steam-bitwarden-source03 | 23/23, 5 suites | 961.470 s / 20.747 s | 1325 unchanged |
| steam-bitwarden-regression01 | 383/383, 63 suites | 1138.587 s / 264.493 s | 1325 unchanged |
| steam-bitwarden-regression02 | 383/383, 63 suites | 1348.459 s / 317.311 s | 1325 unchanged |

The final affected filter is `*Steam*;*KeePass*;*ProviderWorkspace*;*MdbxWorkspace*;*SensitiveClipboard*;*Bitwarden*`, followed by `:composeApp:createDistributable`. All runs use one worker, two CPUs, a 2560 MiB main heap and a 768 MiB test heap. Counts overlap and are not cumulative. Machine evidence verifies unchanged inputs during each successful run, current production bytes, the complete Windows application JAR and eight affected classes, 12 compiled locale values including Chinese region inheritance, 200 pinned native Android paths and two binary fixtures. The final 15 image timestamps and hashes correspond to the final successful run.

The real native Bitwarden codec, crypto and service are exercised against synthetic encrypted documents, attachment metadata and keys with injected HTTPS responses. Separate TLS loopback tests exercise streamed length limits and cancellation. State tests cover encrypted cache publication, reopen, late sync/attachment, source conflict, unknown writes and preserved independent local records. Compose tests cover five-locale source/Guard/revocation and the actual provider-detail/source-menu path. Genuine Bitwarden or Steam account/server acceptance is not inferred from these tests.

Earlier failures are retained. Source01 compiled production but failed test compilation at three positional Compose timeout arguments; no tests or package acceptance. Source02 reported 7/14: a non-Unit JUnit method return, sync query fixture routing, HTTP/2 chunk framing and an incorrect independent-local-account expectation caused failures. Repairs changed those fixtures without relaxing production bounds. Workspace revision/device binding, named parser failure handling and cache publication protection were then added and separately covered. The first audit failed because it assumed a nested `files` property in the direct binary path/hash manifest; the audit was corrected and rerun. Regression01 passed before the final stale-message UI correction; its sources, receipt and 15 original captures remain preserved. The report helper first failed before publication because Windows default GBK could not decode UTF-8 evidence; explicit UTF-8 reads repaired it. Both helper failures remain in bitwarden-audit-failures.json and did not change production or test inputs.

After the final run, the exclusive run lock and process checks confirmed no owned wrapper, daemon or test process remained. Cleanup removed only 3 newly created fixture directories under resolved direct-child paths in the dedicated task temp root, rejecting links. All 261 baseline directories were retained. Raw failures and original source/image snapshots remain intact. Final source/evidence hashes and ignored design files were checked again; unrelated Java processes and Android devices were not touched.

## Remaining scope

Protected-source authorization and durable original-attachment session writeback are not implemented by this read source. Attachment replacement requires explicit review, preservation of the original cipher/fields/URIs/other attachments and recoverable encrypted material, plus durable tracking of each remote step. An uncertain upload must neither delete the original attachment nor replay automatically. A final GET cannot remove a later server or cross-client race. Existing-token replacement, complete Steam integration, other PC epic children and the known 64 MiB MDBX capacity failure remain open.

No real account, user vault, Android build or device operation, subagent, commit, push, release or installer delivery was performed in this continuation.
