# Desktop filter strip mouse wheel

Hover over the quick filters or folder chips on the Passwords or Vault page and use a regular mouse wheel to scroll that row horizontally. Scrolling preserves the selected filters and the list position.

Both pages apply the same desktop input handler to the existing scroll state. It maps an unmodified vertical wheel delta to 48 dp per unit and consumes the event when the row moves. At its boundary the event is available to a scrolling parent. Horizontal or diagonal input, modifier keys, touch swipes and clicks use the existing handlers.

## Verification

All 25 desktop UI tests passed. The tests sent wheel events to the four production strips, checked the horizontal offsets, reversed direction, and clicked a visible filter. Separate cases exercised repeated ticks, horizontal wheel input, Ctrl-wheel, touch swipes and vertical parent scrolling when a row fits. Four local Compose screenshots were inspected using synthetic data.

Windows packaging and Android shared-source compilation passed. The packaged desktop JAR matched the JAR from the test build. The accompanying JSON records the source and JAR hashes and the three test suites. The packaged Windows trial opened successfully. Android coverage was compilation only.
