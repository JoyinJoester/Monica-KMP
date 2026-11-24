# Generator, Send and settings desktop layout — 2026-11-23

The three utility pages now use desktop panes at 900 dp or wider. The existing Android controls, generator algorithms and Send service validation remain in use.

- Generator: options on the left and results on the right, with a draggable divider and independent scrolling. At compact desktop widths, results appear above the options. Both control trees stay mounted across the breakpoint, preserving GPG inputs and focus. Android keeps its existing lazy list and sticky result behavior.
- Send: compact list on the left; details, create and edit forms on the right. Single click opens details, double click edits, and the context menu provides details/edit/delete. Switching away from a changed draft requires explicit discard; busy operations prevent switching. The existing editor and create logic are reused, and selected synthetic file bytes survive resizing.
- Settings: persistent directory on the left with selected-page highlighting; existing pages and nested return history on the right. Password and recovery forms disable directory switching until their own return action. At compact widths, navigation is sequential.

## Validation

Final run `utility-layout-green03`: 36 tests, zero failures/errors/skips; desktop build and `createDistributable` succeeded in 156.950 seconds. The six suites were:

| Suite | Tests | Seconds |
| --- | ---: | ---: |
| DesktopUtilityPagesInteractionTest | 7 | 12.358 |
| MigrationGeneratorInteractionTest | 4 | 4.419 |
| SendDesktopInteractionTest | 3 | 1.407 |
| MigrationNavigationInteractionTest | 2 | 2.080 |
| WalletDesktopSplitInteractionTest | 5 | 4.537 |
| DesktopMouseAndLayoutInteractionTest | 15 | 11.331 |

The new cases cover pane geometry, drag resizing, GPG draft preservation, settings selection and nested return, disconnected Send without login, text/create draft preservation, explicit discard, synthetic file-byte preservation and zeroing after discard, and right-click editing of the same Send after resizing. The edit test verifies exactly one service write, the original ID/body and an unchanged sibling. Send tests use a fake service and a nine-byte synthetic file, without real network requests.

Before/after validation snapshots matched all 1,448 input hashes. The built application jar and packaged application jar both have SHA-256 `BCED393F12070DE8BCDDCBA226AB83B992804AD8E2114CDCFCD4730856BF93E2`. Relevant tracked changes passed `git diff --check`. New strings cover the five currently supported resource configurations.

Eight final Compose component screenshots were produced with a Surface host matching the application: normal generator, disconnected Send, Send creation/file form and appearance settings, plus Chinese 1.5 font-scale screenshots for all three pages. Representative screenshots were visually checked. Images remain in the ignored local design directory and are not referenced as repository images.

The local M3E Canvas project `monica-kmp-utility-layout-20261123` contains five editable frames. Generator, Send and settings previews were checked; Send → edit → unsaved confirmation → cancel navigation was exercised. The Canvas was completed during final review after the native implementation, so it is not claimed as a pre-implementation design checkpoint. JSON, URL and screenshots remain in `docs/design/20261123-utility-layout/` locally.

## Retained failures

- `utility-layout-red01` (56.567 s): test compilation failed on a positional waitUntil argument; fixed to the named timeout parameter.
- `utility-layout-red02` (100.866 s): all four original-layout cases failed because pane nodes were absent, demonstrating the reported gap.
- `utility-layout-green01` (362.274 s): 10/13 passed. Generator movable content failed across the breakpoint; replaced with stable Layout measurement. Two test locators were corrected to Appearance and dialog-scoped Cancel.
- `utility-layout-green02` (424.408 s): 35/36 passed. The fake Send deletion date was in 2033, exceeding the existing 31-day edit limit. Corrected the synthetic date to seven days ahead; production validation was preserved.

Every run's raw log, result JSON and available XML remain under `D:/MonicaEvidence/20261119-kmp-complete-pc/raw/utility-layout-*`. Earlier screenshots may have been overwritten by the final component capture, and are not claimed as separate frozen visual evidence.

## Preview and scope

The separately packaged production application was opened with an independent copy of the prior synthetic preview's vault, appearance cache and manifest. All three source hashes remained stable and matched the copies before launch; the old preview process/window was preserved. The new process is 93452, with a nonzero window handle and Responding=true. Launch evidence is `D:/MonicaEvidence/20261123-kmp-utility-layout/preview-launch.json`; the preview data and distribution remain in that same directory.

Native keyboard/mouse interaction in the packaged window was not automated: the previous native Computer Use attempt had been rejected for javaw. This run confirms component interaction and a responsive launched window, not a complete native application walkthrough. No MuMu/AVD, Android build, real cloud account, user database, commit, push or release was used. This report does not assert that every Android feature has been fully reproduced.
