# Independent passkey Dock page

Passkeys now have their own default Dock destination and selected state, independent of authenticator codes. The page uses the existing Android-style RP grouping, detail view, category filter and batch management. The authenticator shortcut and passkey-to-authenticator back routing were removed.

Preferences before defaults version 3 gain the new page once. Later explicit hiding is retained across encrypted preference saves and cold reopen. Existing custom order and other visible items remain supported; settings stays reachable.

Validation: 8 navigation policy tests and 11 real desktop Compose Dock interaction tests passed; Android Kotlin compilation passed. Coverage includes selecting the real passkey page, independent selected state, hide/cold reopen, drag/cancel/lock, last-visible-tab guard and large fonts. Initial runs had 2 then 1 outdated fixture expectations concerning the extra tab and normalization of pre-migration preferences; the final full 19-method run passed in a 354.74-second combined Gradle invocation. Cancellation still asserts unchanged encrypted file bytes. No user vault or physical key was used.

Existing unrelated working-tree changes were preserved. No release, APK delivery or user-instance restart. Physical security-key support is a separate subsequent stage.
