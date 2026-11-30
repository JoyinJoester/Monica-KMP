# Notes and authenticator drag interactions

On Windows, drag anywhere on a note with the left mouse button to reorder it in
either list or tile view. No selection mode or handle is required. A click
still opens the note. Authenticator tiles use the whole browsing area; clicking
a tile copies its code. In a wide window only the editor opens a second pane.
Back or a successful save returns the space to the grid. Narrow windows use a
single editor page.

## Verification

- On the previous revision, a two-note fixture with no selection could be
  reordered in tile view, but the same drag in list view left the order
  unchanged. The regression test starts on the title, body and bottom corner,
  releases over the other note without pausing there and reopens the fixture
  vault to check the stored order.
- Five Windows Compose suites exercise note and authenticator gestures, mouse
  and keyboard navigation, note workspace behavior, and returning to a
  filtered or scrolled list. The first pass found two tests looking for
  `Back` instead of the note workspace's actual `Back to notes` control.
  The corrected tests retain their category and scroll-position assertions.
- The authenticator test checks a full-width grid even with a saved list
  preference, click-to-copy, a right-click edit, and return to the grid via
  both Back and Save. Other cases cover reorder persistence after release and
  dropping stale drag previews on cancellation or a change of filter.
- Android uses a separate touch gesture: a swipe scrolls; holding and moving
  reorders; holding and lifting in place selects. The device test uses a
  freshly created secondary user with two synthetic notes, unlocks the app,
  and injects touchscreen events into its actual activity.

MuMu (Android 15 / API 35, x86_64) passed the final device case in 20.068 s:
dragging from the lower part of a note swapped the two tiles and wrote their
order; a stationary hold showed the selection toolbar; after leaving selection,
a tap opened the detail page. The first run did not reach the notes because
the locator missed the short navigation label. The second reached drag
persistence but failed to show the selection toolbar after a stationary hold.
The final build lets the touch drag detector consume that release before the
click handler. The device was restored to its original user.

The final Windows run passed all 54 cases (15 mouse/layout, 6 tile interaction,
8 authenticator gesture, 17 note workspace, 8 local usability), with none
skipped. All six tile interaction cases also passed when run against the
packaged Windows runtime and application JAR, whose SHA-256 matched the
build output. The full-grid and edit-split renders were checked visually.

All fixtures are synthetic. No personal vault, live cloud account or physical
Android device was used. UI images stay in the local design directory.
