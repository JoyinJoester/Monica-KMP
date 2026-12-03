# Official Material3 Expressive verification — 2026-12-03

Base commit: `bb4080b824add56a086f03ea50cbb2cac8506367`. This UI change adopts the
official Material3 1.13.0 components already available after the dependency upgrade.
It does not update database formats, cryptography, CLI commands or dependency versions.

## Implementation

- The theme now uses upstream shape defaults and `MotionScheme.expressive()` with
  Monica colors and Google Sans Flex. The reduced-motion preference supplies snap
  motion specs to Material components.
- Sliders use official track, handle, semantics and keyboard/drag behavior. The
  old hand-drawn rotating petal implementation is removed. A 48 dp thumb slot centers
  the stock 44 dp handle and gives desktop mouse input a real 48 dp height.
- The generator uses `SplitButtonLayout` and the official tonal leading/trailing
  buttons. Primary generation and type selection remain separate actions.
- Filter chips use Material defaults, while the desktop filter panel retains its
  compact options. Detail primary buttons use `ButtonDefaults.shapes()`; the empty
  detail emblem uses `MaterialShapes.Cookie9Sided`.
- Full-size loading uses the official polygon-morph `LoadingIndicator`. Reduced
  motion shows a stationary official shape and retains indeterminate accessibility
  semantics. Compact progress indicators stay on the normal Material component.
- Desktop entrances, hover feedback and search expansion use Material motion specs.
  Existing immediate disposal of sensitive pages and the disabled upstream dialog
  snapshot exit policy are preserved. Application-specific stack/mobile-navigation
  transitions are outside this replacement.

See [component mapping](../official-expressive-components.md) for the exact APIs.

## Final validation

| Check | Result |
| --- | --- |
| Complete desktop UI package suite | 741 tests, 740 passed, one draft cold-read timeout, 0 errors, 0 skips; 2039.338 seconds |
| Unchanged focused note retest and final package/Android invocation | 30 passed, zero failures/errors; exit 0, 167.948 seconds; includes the full 17-method note workspace class and two draft process-restart tests |
| Slider focused regression | 8 passed, including both vertical edge clicks, bidirectional drag, keyboard, accessibility, RTL and exact-value editing |
| Official Expressive regression | Loading morph frames/static reduced motion, split action/dropdown/toggle semantics and button morph/callback behavior passed |
| Windows package | 5448 application classes match the built JAR; 41541 unique classes, no duplicates; legacy slider shape absent |
| Packaged integration smoke | Three CLI aliases/manifest hashes match; Windows DPAPI round trip passed; browser invalid-origin/locked host rejection passed |
| Android | Shared UI and Debug application assembled successfully; APK hashes in adjacent JSON |
| Static boundary | Desktop/shared sources contain no direct bottom-sheet API; Git whitespace checks passed |

The final build inputs were checked again: 4079 source/build/resource inputs
have unchanged hashes. Representative actual Compose screenshots were inspected
locally. Images contain synthetic fixtures and remain in the ignored design directory.

## Failed attempts and scope

The initial production compilation/Android build passed. The first 22-test focused
run had 20 passes and two slider visible-height failures. Measuring the touch bounds
in a second run still produced two failures out of seven: the real input surface was
44 dp. This was repaired by centering the official handle in a 48 dp thumb slot;
the third focused run passed all eight tests, including new clicks at both edges.
Original failure logs/XML remain local. Desktop spring-settling tests allow 1000 ms
for official springs while retaining intermediate-frame and immediate-disposal checks.

The complete UI run had one 20-second timeout in
`lockClearsTheSingleNoteAndColdStorageRetainsOnlyItsEncryptedDraft`: UI removal,
retained-value clearing and absence of plaintext bytes had passed; waiting for the
cold reader to observe the draft timed out. The entire note workspace class and
related checkpoint/editor/process-restart tests then passed with identical production
and test source hashes, timeouts and assertions. Every one of the 741 UI methods has
a passing result across these runs; the first full run was not all green. The initial
timing/storage failure's root cause is not established and is not claimed fixed.

The first two snapshot files also copied 46 native JVM results from the prior
dependency task. Those are stale baseline evidence, not native tests executed here;
subsequent snapshots include only current test invocations. The full native/Rust/backend
and Android device suites were not repeated; two existing draft process-restart tests
were included in the focused note retest. Desktop tests use real Compose
raster rendering/input with synthetic data, not a macOS/Linux native-window run.
No macOS installer or physical-device visual acceptance is claimed.

## Storage

The existing D-drive checkout, Gradle/Cargo caches, native targets and JDK were reused.
The Windows package and build/test evidence stay on D. No full repository or build
directory was copied. Disk checks found no verified unnecessary duplicate APK or R8
mapping eligible for removal; current packages, failures and recent recovery evidence
remain protected. Task metadata and final storage measurements are recorded locally.
