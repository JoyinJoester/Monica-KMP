# Menu and settings row focus

Menu items and settings rows show a small marker at the leading edge on hover. Keyboard focus uses a taller marker in the theme's primary color. The marker moves to the right in right-to-left layouts. Disclosure rows highlight the arrow and can still be activated anywhere on the row.

The desktop pixel test exercised a selected menu item, a disabled item and a settings switch in both layout directions. It checked the changed pixel positions, the size of the focus marker, the switch's Space key action and the selected item's state. The Chinese filter header and representative dark menu and settings renders were inspected with synthetic data.

All 82 tests in the following desktop suites passed with no skips.

- AndroidMenuSecurityInteractionTest: 13
- PasswordFilterMenuInteractionTest: 8
- SettingsOwnershipInteractionTest: 6
- DesktopMouseAndLayoutInteractionTest: 15
- DesktopTrayMenuInteractionTest: 5
- MigrationGeneratorInteractionTest: 4
- MigrationGoogleAuthenticatorInteractionTest: 5
- SendDesktopInteractionTest: 3
- GlobalFillPickerInteractionTest: 11
- DesktopSelectionRenderingTest: 4
- NativeSteamDesktopMouseInteractionTest: 4
- SteamOnlineDesktopMouseInteractionTest: 4

The first validation run was interrupted. The next run passed 80 of 82 tests. Two test fixtures were updated to follow the current security analysis entry point and Steam's localized actions and layout direction. The final desktop run produced all 12 passing XML reports and a Windows distribution. The packaged application JAR matched the build output (SHA-256 `0cc9c9c41c1b47ecdb9730fce3195a4c30900f410de1fb8447051f71b6de5596`).

Later in that same Gradle invocation, the JVM failed to allocate native memory while compiling Android. A standalone retry with a 2900 MiB heap spent several minutes in repeated full garbage collection and was stopped. The Android debug Kotlin compilation then passed on the same sources with a 5120 MiB heap. Android verification covered compilation only.
