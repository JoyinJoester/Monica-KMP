# Dependency baseline

The application uses Kotlin 2.5.0, Compose Multiplatform/Material3 1.13.0,
AGP 9.5.3 and Gradle 9.9.3. Build and package with a maintained JDK 25 LTS.
The shared theme uses MaterialExpressiveTheme with the existing Monica colors
and Google Sans Flex typography, upstream shape defaults and MotionScheme.expressive().
Sliders and generator split buttons use official Material3 drawing and interaction
implementations; reduced motion supplies a snap MotionScheme. Spacious loading
states use LoadingIndicator with a static official shape when motion is reduced.
The desktop theme disables Compose 1.13's
new default dialog animation: its exit path retains a graphics snapshot of the
removed content, which is unsuitable for password/QR dialogs. Existing Monica
modal entrances remain enabled. The temporary upstream flag is isolated in
PlatformDialogPolicy.desktop.kt and must be revisited on the next Compose upgrade.
The application JVM bytecode remains Java 17 compatible; the packaged desktop
and browser host runtime is selected from the Java 25 toolchain.

Android packaging lives in `androidApp`. The `composeApp` module uses the
Android KMP library plugin; its platform code, resources and device tests stay
with the shared library. Use `:androidApp:assembleDebug` for the APK.
Device tests use the `androidDeviceTest` source set. The application ID and
minimum Android version (API 26) are unchanged; compile SDK is 37.1 and target SDK is 37.

Versions shared by JVM, Android and tests belong in `gradle/libs.versions.toml`.
The desktop console has a separate committed `desktopGateway/Cargo.lock`.
Use locked Cargo builds and validate the real resolved/package versions.

## Deliberate compatibility constraints

- Kotpass 0.13.0 bundles XML-builder and Commons classes in its JAR. Do not
  reintroduce the standalone XML-builder dependency without checking for
  duplicate classes in both Android and desktop distributions.
- Raster desktop tests use NavigationEvent 1.1.1, matching the Compose desktop
  runtime, to exercise the back dispatcher used by native Escape. The helper
  does not verify AWT key translation itself.

- Compose Material icons remain at their latest published version, 1.7.3;
  their release number does not track the Compose runtime.
- Stable ssh-key 0.6.7 exposes rsa 0.9 types. The console retains rsa 0.9.10
  for its key conversion API instead of mixing incompatible Rust types.
- The vendored MDBX source and UniFFI 0.31.1 generator are verified by source
  manifests. Its rusqlite 0.31 dependency links SQLite natively; the console
  must use that same native link version. Updating this boundary requires
  a coordinated MDBX source/ABI and cross-client format validation.
- The network client explicitly selects rustls with the ring provider, as
  used by the local TLS tests. Do not enable a second default crypto provider.

A version update must pass desktop storage/cryptography/network/UI tests,
console tests, Android compilation/packaging and desktop packaging. Inspect
runtime versions and preserve older-vault read/write compatibility. OS-specific
behavior still needs validation on the target operating system before release.
