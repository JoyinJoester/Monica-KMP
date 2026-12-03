# Restore the desktop lock screen — 2026-12-03

The desktop locked state again uses the earlier centered, full-page password form. The floating bordered card and shield tile are removed; the Monica heading uses the theme accent, and desktop actions use the original standard button treatments. The password field, reveal control, busy/error behavior, Windows Hello, and recovery flow remain available. Android keeps its existing icon, spacing, filled-tonal biometric action, and pill buttons.

## Validation

- `VaultAccessAppearanceInteractionTest`: 8 passed, zero failures/errors/skips. This covers light/dark password presentation, submit/IME behavior, busy gating, setup, recovery action, and biometric interaction.
- Final Compose screenshots for light and dark desktop themes were rendered and inspected. They show the full-width centered form without the recent card treatment. The image files remain local under the ignored design directory and are not referenced here.
- `:composeApp:createDistributable` passed; the packaged `VaultAccessScreenKt` class matches the compiled class.
- `:androidApp:assembleDebug` passed. This is build validation only; this visual-only change was not device-instrumented.
- All 4,402 captured build-input hashes match the final sources. Build and package hashes are in the adjacent JSON.

The first invocation exited before compilation because it requested a nonexistent Gradle task `:androidApp:compileDebugKotlinAndroid`. The corrected invocation used `:androidApp:assembleDebug`. A later test compile found a missing `dp` import in a temporary width assertion; that assertion was removed, leaving the focused existing interaction suite, which passed.

Recent task packages, intermediate logs, and failure diagnostics remain protected. Shared Gradle/JDK/native caches and the existing build directory were reused. No confirmed duplicate APK or mapping was eligible for cleanup. Storage details are in `.codex-tasks/20261203-kmp-lock-page/storage.json`.
