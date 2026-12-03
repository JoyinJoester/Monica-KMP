# Desktop motion — 2026-12-03

Desktop navigation now uses a short 6dp current-content translation; adaptive desktop panels enter with a 1.5% scale and 6dp translation. No outgoing page is retained and closing/locking does not wait for an exit transition. Destination changes, detail selection and Settings subpages reuse the existing content ownership and draft lifecycle. The first page and ordinary recompositions do not replay navigation motion.

Dock icons use hover/press feedback inside their fixed targets. Row hover markers fade while focus/press remain immediately visible. Split handles softly highlight within the unchanged 10dp hit area; resizing remains direct. App Reduce Animations and the Compose motion-duration scale disable the new transitions; changing the preference mid-flight settles immediately.

The aggregate list keys its entrance to the selected navigation destination, so opening a detail of another type leaves the master list still. Sidebar and status bar stay outside page transforms. Existing modal blur, font, slider and desktop panel behavior are retained.

All 82 selected Windows Compose methods passed in test-03 (241.518s including incremental test compilation). After strengthening the aggregate-toolbar assertion, all 27 WorkspaceStatus methods passed again in test-04 (116.405s). Final production files are unchanged across these two successful runs. Windows desktop packaging and Android compilation passed together in 353.465s. Packaged JAR SHA256 matches the verified desktop JAR; all ten task source/test hashes match the validated files. Windows Compose synthetic fixtures only. macOS/Linux runtime and signed DMG packaging are not verified on this Windows host. The implementation uses common Compose animations and the existing JVM desktop dialog/input APIs.

Diagnostics retained: first run production compiled but test compilation failed on DpRect.width; second run 80/82 passed with two new measurement assertions reading untransformed layout bounds. Corrected tests inspect modal pixels and a child within the page layer; no production change between second and third runs. Screenshots stay local; no user vaults modified.

The seven suites cover rendered page/modal intermediate frames, no outgoing content on rapid replacement or lock, mid-flight Reduce Animations, immediate keyboard focus, row hover, splitter hover/drag, actual App navigation and aggregate list stability, dock actions, status geometry (including 115% scale and large fonts), editor ownership, privacy shield/lock, draft attachments, keyboard shortcuts, modal blur and nested dismissal.

Storage: existing D-drive checkout and shared caches reused, no clean build or repository copy. No APK or mapping generated; no eligible duplicate to reclaim. Recent source/build/test/recovery evidence and the final package remain protected. Earlier failure logs/XML and representative screenshots are retained locally.
