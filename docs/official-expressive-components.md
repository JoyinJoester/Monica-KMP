# Official Material3 Expressive components

The shared UI uses Material3 1.13.0's implementations rather than reproducing
their shape tokens and transitions. Dependency versions remain in the version catalog.

| UI | Current implementation |
| --- | --- |
| Theme | `MaterialExpressiveTheme`, upstream `Shapes()` defaults and `MotionScheme.expressive()`; Monica colors and Google Sans Flex remain customized |
| Sliders | Official `Slider`, `SliderDefaults.Thumb` and `SliderDefaults.Track`; the wrapper binds controlled values/ranges and centers the unmodified 44 dp handle in a 48 dp slot so mouse input also reaches the edges |
| Generator split action | `SplitButtonLayout` and `SplitButtonDefaults.TonalLeadingButton` / `TonalTrailingButton`; official pressed/checked morphs and toggle semantics |
| Filter chips and desktop panel | Official `FilterChip` outside the panel; a window-centered desktop panel uses connected `ToggleButton` shapes for its top sections and `FilledTonalToggleButton` selection tiles, with an adaptive two-column quick-filter grid |
| Empty detail illustration | `MaterialShapes.Cookie9Sided.toShape()` |
| Detail primary action | Official `ButtonDefaults.shapes()` pressed morph |
| Spacious loading states | Official `LoadingIndicator`, including its polygon morph sequence; compact button progress circles remain Material3 progress indicators |
| Desktop entrances, hover and search expansion | Spatial/effects specs from `MaterialTheme.motionScheme`, replacing locally named M3E Bézier curves |

The app's reduced-motion preference supplies a snap `MotionScheme` to Material
components. The loading wrapper uses the official determinate shape at a fixed
position with indeterminate accessibility semantics, because a stationary
loading shape must not imply zero-percent progress. Framework duration-scale
zero also chooses that stationary presentation.

Desktop-specific layout and behavior remain application responsibilities:
resizable split panes, centered filter layout, scroll-wheel navigation, keyboard
focus markers, exact-value editing and immediate sensitive-page disposal.
Other application-specific transitions (for example stack expansion and the
mobile navigation sequence) remain separate from this replacement of the
shared Expressive component approximations.
Desktop transitions transform only the current page and never keep an outgoing
page alive. The upstream dialog snapshot exit animation remains disabled for
the sensitive-content reason documented in the dependency policy. This is
independent of adopting Material3's component shapes and motion specs.

The former ImageToolbox slider path implementation was removed. Its bundled
notice and license remain as historical provenance; they do not describe the
new slider implementation. Historical verification reports describe the version
tested at that time.
