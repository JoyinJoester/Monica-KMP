# Desktop modal boundary and inline interface scale

Desktop interface scaling previously opened an overlay over the selected settings page. It now uses the regular settings detail page, including search, page history and narrow-window navigation. The controls stay at system density, apply the selected percentage on release, support slider keyboard input and reset to 100%, and persist through the existing encrypted UI preferences. The desktop value card is compact and neutral. A new regression also exposed settings navigation being recreated when the shell moved between wide and compact layouts. Non-sensitive page, history, query and scroll state now live above that boundary, are retained during window/scale changes, and are cleared when leaving settings or locking. Editor form content and credentials are not placed in this holder.

AdaptiveModalPanel now has separate Android and desktop implementations. Only androidMain invokes ModalBottomSheet. Desktop always creates a bounded centered dialog with a close button; Android shape, drag-handle and sheet-state options cannot change its presentation. Existing nested blur ownership and busy-dismiss callbacks are retained. The username generator keeps its desktop anchored popup. Android retains the scale sheet and existing sheet behavior.

The repository-wide source audit found 21 sheet-related call sites: 19 use centered desktop dialogs, one uses the anchored username popup, and interface scaling now uses a settings page. The script scripts/check-desktop-modal-boundary.py checks commonMain, desktopMain, jvmMain and nativeJvmMain for direct bottom-sheet API usage. Do not add raw sheet API calls to those source sets. Choose an inline page for persistent settings, an anchored popup for a small field tool, or AdaptiveModalPanel for a modal selection/editor. Bottom-positioned selection toolbars, snackbars and decorative card gradients are not bottom sheets and are outside this presentation change.

## Audited call sites

| Entry | Desktop presentation | Shared source |
| --- | --- | --- |
| GeneratorHistorySheet | bounded centered dialog via desktop actual | generator/GeneratorHistory.kt |
| GeneratorHistoryFilter | bounded centered dialog via desktop actual | generator/GeneratorHistory.kt |
| EntryIconPicker | bounded centered dialog via desktop actual | icons/EntryIconPicker.kt |
| BrandIconPicker | bounded centered dialog via desktop actual | icons/EntryIconPicker.kt |
| IndependentCredentialPicker | bounded centered dialog via desktop actual | password/IndependentCredentialPicker.kt |
| PasswordContentMenu | bounded centered dialog via desktop actual | password/PasswordContentEditor.kt |
| PasswordCommonAccountPicker | bounded centered dialog via desktop actual | password/PasswordEditorPickers.kt |
| PasswordSsoReferencePicker | bounded centered dialog via desktop actual | password/PasswordEditorPickers.kt |
| PasswordUsernameActions | anchored username popup; this wrapper is mobile-only | password/PasswordEditorRowActions.kt |
| PasswordEmbeddedSourcePicker | bounded centered dialog via desktop actual | password/PasswordEmbeddedCopy.kt |
| PasswordDisplayOptionsSheet | bounded centered dialog via desktop actual | password/PasswordListActions.kt |
| PasswordCollectionSheet | bounded centered dialog via desktop actual | password/PasswordListActions.kt |
| PasswordBoundNoteSection | bounded centered dialog via desktop actual | password/PasswordProjectDetail.kt |
| PasswordContentBlockDetail | bounded centered dialog via desktop actual | password/PasswordProjectDetail.kt |
| AuthenticatorAddContentSheet | bounded centered dialog via desktop actual | secondary/AuthenticatorEditorComponents.kt |
| LocalSteamBindingDialog | bounded centered dialog via desktop actual | secondary/LocalSteamBindingDialog.kt |
| LocalSteamMoveSheet | bounded centered dialog via desktop actual | secondary/LocalSteamListControls.kt |
| WalletCommonNameSheet | bounded centered dialog via desktop actual | secondary/WalletCommonNameSheet.kt |
| MigratedWalletDraftEditor | bounded centered dialog via desktop actual | secondary/WalletMigrationEditor.kt |
| CommonAccountTemplatesScreen | bounded centered dialog via desktop actual | settings/CommonAccountTemplatesScreen.kt |
| SettingsInterfaceScaleSheet | inline settings page; this wrapper is mobile-only | settings/MigrationSettingsControls.kt |

## Validation

All 55 desktop tests passed in the final test-03 run, including inline scale routing, keyboard changes, persistence, reset, search navigation, narrow layout, lock disposal, nested modal blur, busy dismissal, username popup, generator history, icons, password content, wallet name selection, and Steam actions. The source-boundary script, desktop packaging and Android compilation passed. The packaged JAR matches the compiled JAR and contains the desktop actual without the Android implementation. Actual wide/light, compact/Chinese/dark and narrow-dialog screenshots were inspected. Actual Compose rendering uses synthetic vaults; no user vault was modified. Android validation is compilation only. Windows tests do not establish macOS/Linux native-window behavior. Design screenshots stay local and are not committed.

Recent build, source, logs, test results and recovery material remain protected. Existing D-drive checkout and dependency caches are reused. No APK or R8 mapping is produced by this task; storage checks and retained locations are recorded locally. The pre-existing December 2 process is preserved and does not contain this update.

The first broad run passed 51/52 tests. Its new narrow-scale navigation regression failed; an unchanged-production focused diagnosis reproduced the reset on width change alone, before changing language or theme. Those logs and XML are retained. The diagnosis overview screenshot was inspected; the final successful run reused its screenshot output path. The fix hoists settings navigation above the shell layout boundary; the final run repeats the full set.

The second run stopped during test compilation because the native-catalog test fixture had not supplied the new settings-navigation owner. The fixture was updated, and all three native-catalog tests were added to the final regression run.
