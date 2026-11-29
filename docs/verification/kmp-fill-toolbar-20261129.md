# Global-fill placement in the popup toolbar

The Windows global-fill popup now exposes floating/fixed placement directly in its title toolbar. The checked icon indicates floating placement; clicking it calls the existing placement callback. The shortcut settings no longer contain the two placement radio options. Settings and close use compact accessible icons beside the placement control.

The control reuses the existing translated floating/fixed labels and shows the destination mode in its tooltip. All five existing global-fill resource configurations contain these labels. Existing position persistence, title dragging, target capture, session checks and explicit fill selection remain in place.

## Validation

- Windows desktop compilation, tests and `createDistributable`: successful, 367.3 seconds.
- 29 tests passed, with zero failures, errors or skipped tests: 14 picker interactions, 5 floating-window drag checks, 9 workspace preference checks and 1 session invalidation interaction.
- The existing placement regression now toggles from the toolbar while account search is visible, checks both toggle states, verifies that the settings radio rows are absent, and confirms that placement changes never send a field.
- All 20 packaged picker class files match the compiled classes. Application JAR SHA256: `0ae2cd8bc7c6b569dfe13b388fbe3112e0d52b07a6ab461c194862911fa63255`.
- An actual native popup using the packaged application classes and an empty synthetic memory vault was visually inspected in dark mode. The toolbar toggle is visible and highlighted in floating mode. No desktop pointer input or real account filling was performed.
- The local M3E Canvas design and native preview remain under ignored `docs/design/20261129-fill-toolbar`; no screenshots are committed.

The build used the existing working tree, including earlier pending tray/drag changes. This commit contains only the toolbar relocation and its existing regression update; those earlier changes remain pending. No Android-main changes, release or APK delivery were performed.

An initial package assertion searched only the outer Kotlin class for the test tag. Compose generated the string in a lambda class; the corrected check compares the complete 20-class picker family and verifies the tag there. The main application is capture protected, so its screenshot was not treated as visual acceptance of password setup.
