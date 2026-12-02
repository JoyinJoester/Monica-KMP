# Shared Android-style sliders in KMP

The generator and other KMP sliders still used Material's thin split track and vertical thumb. They now use Monica for Android's filled, rounded 38dp track and 26dp rolling flower-shaped thumb. All seven call sites in five screens use one shared component: generator integer controls, password editor generation, interface scale, photo quality, and the three HSV color controls.

Material3 retains ownership of drag/tap input, keyboard focus and step adjustment, accessibility range actions, disabled state and completion callbacks. Generator numeric entry and value ranges are unchanged; interface scale remains a draft until release and reset still persists 100%. Dense visual ticks are capped without changing accessible detents. Rotation follows distance and RTL direction, interpolates between discrete values, and stays still with reduced motion. The app's animation preference is provided to the component; the framework duration-scale setting is also respected when supplied.

The wheel path and drawing were adapted from Monica for Android's ImageToolbox-based implementation. Common Compose path transforms replace Android graphics APIs. The copyright notices and complete Apache-2.0 license are retained in source and bundled resources; the package verification checks their exact bytes. No Android-specific vibration subsystem was added.

## Validation

- Final desktop run: 31 tests passed, no failures/errors/skips: 7 slider interactions, 6 generator workflows, 9 Settings ownership cases and 9 photo-import flows.
- Mouse drags work in both directions and invoke completion only on release. Keyboard arrows and Home/End retain focus, steps and endpoints. Disabled controls and external updates cause no value/commit callback. Accessible progress actions retain exact ranges and all dense detents.
- Pixel-frame checks observe at least three distinct wheel frames in both directions with animation enabled and one static frame with reduced motion. RTL input and large text pass using the Arabic resource environment.
- The real generator page produces a 48-character result after changing its slider. Its direct integer editor still accepts exact values. Actual Settings mouse dragging keeps the persisted scale unchanged until release; reset works. Existing photo crop/quality/cancel/lock workflows pass.
- Actual Compose screenshots of the generator, light/dark controls, disabled/focused controls, RTL large text and interface scale were inspected; images stay local and are not committed.
- Windows distributable and Android Kotlin compatibility compilation passed. The packaged desktop JAR matches the tested build; bundled ImageToolbox notice/license bytes were verified.

The first run passed 30/31 tests. Its RTL case accidentally placed an RTL override outside the English resource provider, which reset the layout to LTR. Selecting the Arabic resource environment fixed the test setup; no production adjustment was needed. The complete second run passed. Initial XML, logs and screenshots are preserved.

## Scope and storage

These are Windows Compose tests with synthetic data. Android was compiled, not subjected to new device or vibration testing. No new macOS/Linux runtime validation or user-vault operations were performed. The existing older desktop process was not replaced or terminated; launch the new package after normally exiting it to see the updated controls.

Builds reuse the existing D-drive checkout and shared dependency caches. C/D capacity was checked at task start, before builds and after verification. No task APK or duplicate R8 mapping was created or eligible for removal; recent source, build, test and recovery artifacts remain protected. Detailed artifact locations, retained-history reasons and final disk measurements are recorded in the local task storage record.
