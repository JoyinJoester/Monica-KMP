# Desktop filter workflow

Password and unified-vault filters now open a compact desktop panel beside the toolbar. Wide windows show a left section rail and right option list. Database and folder sections have a search field; large text or narrow windows use horizontal section navigation. Short lists shrink to their content, long lists scroll with a desktop scrollbar, and footer actions remain outside the scrolling area.

Database, folder and unified-vault kind choices use radio controls. Independent conditions and password credential types use checkboxes. Desktop folder radio selection is idempotent; All categories and Clear filters explicitly reset it. Hover and keyboard focus use a subtle background without a heavy outline. Existing toolbar shortcuts retain their toggle behavior.

Search ignores case and surrounding whitespace, includes full folder paths and native source names, and never changes active conditions by itself. Clearing the query retains the chosen source, folder and quick conditions. Section changes reset only the transient query. Descendant folder membership is calculated from the full source list, not the searched subset.

Ctrl+F focuses a section search field. Section navigation supports arrows, list rows support Up/Down and normal Enter activation, and Escape closes the panel. Existing category creation, rename, move, recycle and layout ordering are retained. Android keeps the existing chip presentation and actions; it does not receive the desktop section rail or search field.

Validation: all 31 desktop interaction tests passed in the final run, including case-insensitive searches, query reset, empty states, retained selections, keyboard focus/activation/Escape, source and page independence, real synthetic KeePass folder operations, layout preference persistence, lock disposal, and a true 390×520 window at 1.5 font scale. Windows packaging and Android shared-source compilation passed. The packaged application JAR matches the compiled JAR and includes the existing Google Sans Flex resource.

Actual Compose screenshots were inspected for Chinese dark mode, searched folders, no results, compact database lists and a small window with large text and scrolling. Screenshots stay in the local ignored design directory. Test data is synthetic; no user database was changed. Windows rendering and Android compilation do not establish macOS/Linux native-window behavior or Android device behavior.

The first test compilation failure and the two second-run assertion failures are preserved with their logs and XML. The final run repeats all three suites. Recent source, build, test and recovery artifacts remain protected. Existing D-drive checkout and dependency caches were reused; no APK or R8 mapping was produced and no eligible duplicate was identified for cleanup. The pre-existing December 2 application process remains running; use the new distribution to see these changes.
