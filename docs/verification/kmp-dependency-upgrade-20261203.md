# Stable dependency upgrade verification — 2026-12-03

Base commit: `34b124946e7dabafdad55883227e3a5db28c7c41`. The unreleased KMP application now uses Kotlin 2.5.0, Compose Multiplatform and Material3 1.13.0, AGP 9.5.3, Gradle 9.9.3, and a maintained Temurin 25.0.5.1+2 runtime. Coroutines 1.11.0, serialization 1.13.0, Kotpass 0.13.0, OkHttp 5.5.1, Okio 3.18.2, JNA 5.19.1, Bouncy Castle 1.87, AndroidX and the console lockfile were updated against official stable metadata. See [dependency policy](../dependency-policy.md) for intentional compatibility pins.

## Result and implementation

- AGP's Android KMP library plugin owns `composeApp`; the new `androidApp` module packages the application. Application ID, version and minimum API 26 are preserved. Compile SDK is 37.1 and target SDK is 37. All 20 instrumented source/manifest files moved to `androidDeviceTest` without behavioral changes. Isolated library test APKs set both test namespace and application ID so the existing package/user safety guards remain effective.
- MaterialExpressiveTheme uses the existing Monica colors, typography and shapes. Slider state, typed menu anchors, bitmap conversion, clipboard opt-in and Kotpass's unsigned history field were adapted. Cloud rows explicitly receive desktop keyboard focus after selection.
- Compose 1.13's default dialog exit animation retains a rendered snapshot after content removal. The isolated desktop policy disables that upstream animation while preserving Monica's own entrance motion. A frozen-clock whole-scene pixel regression checks 16 frames after owner revocation.
- Full regression exposed existing persistence and integration drift: observed commits are compared with the exact snapshot including generated backup revision; failed proxy startup waits for its child to retire; protected Steam acquisition remains busy until source publication; MDBX attachment batches use the documented command limit. Existing session, byte-observation, unknown-state and attachment limits remain enforced.
- The console adapts rand, HMAC, RMCP and reqwest APIs. All HTTP clients explicitly share rustls/ring initialization. Pending segment SHA-256 verification streams 64 KiB chunks and checks exact length/digest before changing the cursor. Its regression covers a 150001-byte payload, late-chunk corruption and length mismatch.
- Kotpass 0.13.0 bundles XML-builder and Commons classes. The redundant standalone XML-builder dependency was removed; the final desktop class audit and Android duplicate-class check pass. Merged third-party license notices are retained.

## Final validation

| Check | Result |
| --- | --- |
| Full desktop suite | 2084 total, 2083 passed, 1 existing Linux-only skip, 0 failures/errors |
| Native JVM suite | 46 passed in focused02, 0 failures/errors; final invocation reused the unchanged successful Gradle output |
| Rust CLI all targets | 383 passed, 0 failed, 3 existing independent Android fixture skips; 1426.469 seconds |
| Final desktop/package/Android Gradle invocation | Exit 0, 2201.988 seconds |
| MuMu API 35 x86_64 | Five real native MDBX tests passed in background fixture user 10; 19.393 seconds |
| Windows distribution | JDK 25.0.5.1+2, 5447 compiled application classes match packaged JAR, 41540 unique classes with no duplicates |
| Packaged console/browser | All three CLI aliases and manifest hashes match; invalid browser origin rejected, locked host returns unavailable with empty stdout |
| Packaged Windows launcher | Real DPAPI round trip passed with an isolated synthetic secret, then removed it; Windows Hello availability returned unavailable on this host, so interactive authentication was not verified |
| Android artifacts | Main and isolated device APKs built; package identity, API 26/37 and arm64-v8a/x86_64 MDBX libraries verified |
| Static boundary | No direct bottom-sheet rendering outside Android; Git whitespace check passes |

The MuMu methods cover Android private-path identity, journal preflight, installation identity persistence and corrupt-input refusal, retrying parent-directory fsync before native dispatch, and the installed JNI gateway with attachment writes and complete cold restore. They use synthetic data in a dedicated background Android user, without changing the foreground user or an existing application database. The emulator remains running after fixture cleanup.

Desktop UI checks exercise real Compose rendering and input in the raster harness. Representative light/dark filtering, narrow dialogs, blur and large-font/RTL slider images were inspected locally. Raster Escape tests install NavigationEvent 1.1.1 and invoke the same back dispatcher; they do not verify the AWT key-to-back translation. Detached semantics nodes now refuse click callbacks inside Foundation: tests accept only that exact framework failure and retain no-write/no-export/owner assertions; application authorization is covered by state/service tests. Named Google Sans Flex optical-size families are accepted while variable axes, glyph coverage and license checks remain exact.

The sole desktop skip is the isolated Linux Secret Service round trip, unavailable on Windows. The three Rust skips require a separately generated Android fixture. This Windows/MuMu run does not establish macOS/Linux native packaging, OEM/physical-device behavior, real cloud account behavior, R8 release behavior or API 37 device behavior. Kotlin's published fully tested Gradle/AGP range ends below this latest toolchain; these results verify this checkout, not an upstream compatibility guarantee.

## Earlier diagnostic runs retained

| Run | Outcome before repair |
| --- | --- |
| compile01 / compile02 | Kotlin/Compose/Kotpass API failures; then Android duplicate license packaging |
| cargo-check01–03 / cargo-test01 / cli-ready01 | Dependency API changes and missing explicit TLS-provider initialization; final cargo-test02 passed all targets |
| verify01 | 2083 desktop tests: 49 failures, one skip; native fixture compile error; Android duplicate bundled XML/Commons classes. 4538.605 seconds. Later edits were absent from its compiled desktop output, so that package was diagnostic only |
| focused01 | New desktop test helper missing dependency/import, no desktop execution; native 45/46, child JVM warning polluted exact BUSY output. Added native-access flag; stale desktop XML explicitly excluded |
| focused02 | Desktop 179/182 passed; native 46/46; Android device APK built. Remaining issues were optical font family name, expanded navigation fixture index and cloud keyboard focus |
| focused03 | Desktop 10/11 passed; Windows and Android main package built; cloud keyboard case still failed |
| focused04 | Cloud interaction class passed both methods after explicit row focus; isolated Android test package rebuilt |

No assertions were removed to conceal failures. Test expectations for desktop translation, expanded navigation defaults, the folded legacy CLI section, optical font naming and delayed click/dialog setup were aligned with implemented behavior; earlier raw failures remain available for comparison.

## Evidence and storage

Full local evidence is in `D:/MonicaEvidence/20261203-kmp-dependency-upgrade`; scripts and storage decisions are in `.codex-tasks/20261203-kmp-dependency-upgrade`. No screenshot is committed. The validation summary records final artifact hashes and source consistency; 94 Rust inputs still match the complete passing Rust run. One existing D-drive checkout and shared Gradle/Cargo/MDBX targets were reused. Recent source/build/log/recovery files remain protected; no shared cache was deleted and no extra repository was copied. No user vault migration, tag, release or installer delivery was performed.
