# Desktop Steam — implementation and verification, 2026-11-20

Desktop retains its local Guard import/export, bindings, ordering and remark workflows and now connects the existing online destination to native JVM Steam community/authentication services. Confirmation and market batches use explicit review; partial successes are retained and the first unknown outcome stops further submissions. Each mutation has an encrypted intent and a fresh master-password gate. Unknown results survive reopening and are not automatically replayed. Account QR approval, pending logins, device revocation and authenticator removal recheck the reviewed identity and session.

New-account credential/QR login has a separate activation workflow. Activation recovery material is persisted encrypted before activation, and the record is published only after a confirmed response. Failed local saves can retry the received result without another remote mutation. Foreground loss cancels operations and removes input dialogs. The optional account remark is retained through cold activation recovery. Login can explicitly select an active local password; selection shows only title/account/site, preserves password whitespace and does not submit automatically. Archived/deleted/non-password records are excluded. Native external-source password selection remains separate work.

The login dialog now follows Android SteamLoginImportDialog: password selector, account/password/optional remark fields, 10dp gaps, 28dp alert shape and standard cancel/login actions. Windows bounds the dialog width. Online cards use the Android source's 12/16dp grouped surfaces and list density. Local Canvas was updated and previewed; actual Windows Compose images were inspected. Android source presets and typography are reused; MuMu's wallpaper dynamic palette differs from the static default fallback and is not a reason to replace all desktop colors.

## Evidence

| Run | Result | Scope |
| --- | --- | --- |
| steam-online01 | 19 suites / 105 passing | Routing, mutation journal and community operations |
| steam-security01 | 20 / 113 passing | Native security protocol and reviewed actions |
| steam-android-style01 | 20 / 115 passing | Android grouped surface style and device revocation |
| steam-batch01 | 119/120 passing | One UI selector matched dialog and background; failure retained |
| steam-batch-ui02 | 4 passing | Scoped dialog assertions; five locales, light/dark-large |
| steam-inventory01 | 21 / 128 passing | Pricing, per-asset progress and session refresh |
| steam-final01 | 21 / 130 passing | Bounded image load, selection and refresh interactions |
| steam-enrollment01 | Test compile failure | Fixture called initialize instead of create; preserved |
| steam-enrollment02 and 03 | 134/140 passing each | Five state failures and one UI failure: enrollment refresh omitted. First fix landed in similar cold-load block; both failures retained |
| steam-enrollment04 | 7/7 passing | Correct refreshAll patch; persistence/cancel/unknown results and actual login→activation UI |
| steam-login-parity01 | 22 suites / 129 tests; 0 failures/errors/skips | All *Steam* / *LocalSteam* suites, password selection, exact whitespace, remark cold reopen and five-language activation UI; 270.505 seconds; 1007 input hashes unchanged |

The final filter differs from earlier broad batches; counts are not cumulative. Leading-decimal prices such as .5, ,5 and $.50 are rejected instead of incorrectly interpreted as 5 or 50. Earlier compile, locale and selector failures remain in original evidence.

MuMu0/API35 was already running and reused only in task-owned user14. Reference package was existing takagi.ru.monica version 1.0.325-26110612-16/code12, not a newly built latest Android package. Captured settings, Steam empty/add/login and a synthetic key-only local token. No real Steam login or remote account action. uiautomator often exited135/139 after writing fresh XML; those are observation failures, not passing device tests. Screenshot images were independently inspected. Narrow Android master/detail clipped at existing density280, so that layout is not a PC target. Source comparison uses current Android files separately from the installed reference version.

Restored original user0; first immediate user14 removal failed, a subsequent removal succeeded after stopped state was observed. Users0/10/11/12, existing running MuMu and ADB5037 preserved. Only task XML/user14 removed. No Android build, shared Java termination, global input, commits, pushes or release/package delivery.

## Remaining work

2026-11-21 continuation: explicit local↔MDBX Steam copies and local↔KeePass Steam copies are implemented. The latter's final related regression passed 211/211 in 32 suites with 1286 unchanged inputs; see kmp-pc-keepass-steam-20261121.md. KeePass fields and maFile now save together, with verified source reads, local import CAS and cancellation. This does not close direct online native-source integration.

This is not full Steam parity or complete-PC acceptance. Direct MDBX/KeePass account source selection and source-bound online updates, full Android feature audit follow-through, actual Steam server behavior, existing-token replacement and complete-PC integration remain open. No genuine Steam enrollment, trading, wallet purchase, real device revocation or destructive remote action was performed. All automated service interactions use synthetic fixtures. Native images and Canvas remain only in ignored docs/design/20261119-complete-pc. Logs, XML and frozen hashes: D:/MonicaEvidence/20261119-kmp-complete-pc/raw. Epic truth: .codex-tasks/20261119-kmp-complete-pc/SUBTASKS.csv.
