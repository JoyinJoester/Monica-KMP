# Physical passkeys in Monica KMP

The independent Passkey Dock page now opens a physical security-key manager. Its grouped information, PIN and credential cards follow the Android page. Shared CTAP2 code supports PIN/UV protocols 1 and 2, setting or changing a PIN, and read-only discovery of resident credentials. There is no factory reset, credential deletion or private-key import operation. Hardware credentials and PINs are not saved in the vault.

On Windows, website registration and authentication start from the existing paired Monica browser extension. The confirmation first offers the software vault or physical key, respecting platform-only and cross-platform-only requests. The physical route calls the operating system WebAuthn API with a cross-platform authenticator attachment. Windows handles PIN/UV, touch and device selection. The existing authenticated native channel, exact-document identity, origin/RP validation, request timeout and vault generation remain authoritative. Cancellation rejects late native success, and no software fallback occurs after choosing hardware. Native request buffers remain reachable until the call returns, returned buffers are bounded and freed, and authenticator data must prove the requested RP, user presence and required UV.

Windows direct USB management uses FIDO HID usage-page filtering and bounded overlapped I/O. Some Windows versions reserve FIDO devices; the page explains this and opens the Windows security-key settings for PIN management. NFC management uses a PC/SC reader with a present key. Native Windows website ceremonies work independently of direct HID access. The shared manager also compiles for KMP Android with USB permission handling and NFC reader mode. The pre-existing Android CredentialProvider service remains disabled; this change does not claim to enable KMP Android system registration/login. The Android main repository was only read as reference.

All existing 19 app languages include the hardware strings, with indexed format arguments verified. The native modules include java.smartcardio. The MIT Authnkey notice is retained in source documentation and packaged resources; protocol code was adapted from Monica Android, whose Authnkey attribution is preserved. Windows bindings follow the public [Microsoft WebAuthn header](https://github.com/microsoft/webauthn/blob/master/webauthn.h).

## Validation boundaries

Only synthetic test accounts and keys were used. The Windows WebAuthn library loaded and a read-only FIDO HID enumeration found zero devices. No physical USB/NFC key, real website credential, Windows security dialog ceremony, or Android device was exercised. Protocol tests use a synthetic CTAP peer; native-flow tests use a fake Windows API. These checks do not establish firmware, reader, driver or OEM compatibility.

The real desktop Compose manager was opened through the Passkey Dock entry, returned to the same Dock, and visually inspected. Screenshots remain in ignored local design storage. User vaults and the running user app were not reset or replaced.

## Build history

Early checks retained in local task evidence: a missing smartcardio compiler module, test compilation during staged additions, three fake-ceremony tests with undersized challenges rejected by the existing strict parser, and a Kotlin collection expression in native buffer retention. Fixes did not relax origin, challenge, PIN, cancellation or proof assertions. Android Kotlin compilation completed in the fourth hardware run before the desktop-only collection-expression failure.

The final hardware run passed all 76 methods with zero failures, errors or skips and produced the Windows distributable in 360.96 seconds. This includes 12 synthetic CTAP protocol tests, 7 transport framing tests, 2 controller lifecycle tests, 4 Windows ceremony adapter tests, 3 ABI/proof/native availability tests, 2 target-picker interaction tests, 12 Dock interaction tests, and 34 existing confirmation/request/native transport regressions. The packaged runtime lists java.smartcardio and jdk.httpserver. Localization verification reports 5657 base keys with no missing language keys or formatter mismatches.

A subsequent navigation-only correction aligns the migrated full edit order with the visible Dock order, keeping the new Passkey item beside Authenticator when entering Dock editing. Its targeted final validation and package refresh are recorded in the accompanying result file. Hardware implementation files remain unchanged after the 76-method run.

Final navigation validation: 21 methods passed, Android Kotlin compilation passed, and the distributable was refreshed in 675.46 seconds. Across the final runs, 85 distinct methods passed. The packaged application JAR matches the final build JAR byte for byte; required native classes, JSON dependency, license and smartcardio module were checked.
