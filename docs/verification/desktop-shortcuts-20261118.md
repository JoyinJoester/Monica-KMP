# Desktop keyboard shortcuts

The desktop app extends its existing command router with the following actions. Commands operate on the current page and reuse its busy, read-only, session and unsaved-draft checks.

| Shortcut | Action |
|---|---|
| Ctrl+K / Ctrl+Shift+P / F1 | Open searchable quick actions and keyboard help |
| Ctrl+1–9 | Select a visible navigation item by its current order; hidden and missing items are unavailable |
| Ctrl+Tab / Ctrl+Shift+Tab | Next / previous visible navigation item, wrapping at the ends |
| Ctrl+, | Settings |
| Ctrl+Shift+D | Databases and connections |
| Ctrl+F | Search the current page, including settings overview and native provider lists |
| Ctrl+N | New password, note, wallet, authenticator or native provider entry where supported |
| Ctrl+S | Save the current editor using its current values and existing validation |
| F2 | Edit the focused row/list item, or the selected detail when focus is outside the list |
| Alt+Left / Esc | Return via the current screen’s existing back handler; focused menus/dialogs retain Escape precedence |
| F5 | Reload the current KeePass connection, WebDAV directory or Bitwarden vault |
| Ctrl+Shift+N | Open the current provider’s new group/folder dialog |
| Ctrl+R | Regenerate in the generator |
| Ctrl+H | Generator history or the selected KeePass entry’s saved history |
| Ctrl+L | Lock |

F2 on a wallet stack opens the stack before editing individual members. Steam rows retain their existing read-only behavior. Reloading KeePass requests its existing unlock dialog; the shortcut does not retain a database password or bypass authentication. Folder shortcuts open an input dialog and do not perform a write until the normal confirmation action.

Password, note and wallet list F2 actions use the existing context menu's single-item eligibility. If the focused item belongs to an active batch selection, the batch cannot be edited as a single item. A focused item outside that batch retains its own single-item scope, matching the right-click menu. The actual three-note fixture verifies both cases.

Navigation icons show their current Ctrl+number tooltip. Settings overview includes a quick-actions button. The palette lists action names, shortcuts and unavailable states, supports search, arrows and Enter, and closes before dispatching the selected action back to the active window. It holds a command identity rather than an editor callback. No record values appear in the help dialog.

Text selection, clipboard, undo/redo, multiline Enter, AltGr and operating-system shortcuts remain native. List navigation and selection retain their focus boundary. Navigation and editor changes preserve the existing discard/cancel confirmation. Locked, background or shielded app content must not execute commands.

Local editable M3E Canvas and design images are kept under ignored docs/design/20261118-shortcuts. Eleven new string resources are supplied for English, Chinese, Japanese, Russian and Vietnamese.

Validation: shortcuts-target04 passed 43/43 in 7 suites; shortcuts-full02 passed 1061/1061 in 187 suites, with zero failures, errors or skipped methods. Windows distribution and shared Android compilation passed in 4m 4s. All 1897 source/config files were identical before and after each run and between targeted/final runs. SHA256 recorded for 218 distribution files; packaged Windows helpers match source. Two accepted palette renders cover light English and dark large Chinese. Tests use synthetic data and offscreen Compose input only. No global keyboard/mouse injection, foreground takeover, real accounts, user databases, AVD, commit, push, release or installer delivery. Real OS/IME/DPI/native desktop acceptance remains partial as recorded in the parent desktop task.

## Validation history

The original failed attempts, logs, XML where tests executed, and source/config snapshots remain in the local task evidence. `shortcuts-target01` failed test compilation after production compilation succeeded: a missing `dp` import and four positional `waitUntil` arguments were corrected. `shortcuts-target02` passed 40/42; the two failures were new fixture contracts for the create result type and scrolling to an uncomposed lazy-list item. The original success, visibility, draft and byte-preservation assertions were retained.

`shortcuts-target03` passed 42/42 and `shortcuts-full01` passed 1060/1060 with Windows distribution and shared Android compilation. These results describe the earlier source state. Final review then found the list F2 selection-scope discrepancy; password, note and wallet callbacks now query the existing context action eligibility. A real production-shell selection test was added. `shortcuts-target04` passed 43/43 in seven suites, zero failure/error/skip, with all 1897 source/config paths unchanged; its combined build took 3m 5s. The final full run validates this refinement rather than treating the earlier full run as final acceptance.
