package com.monicapass.kmp.ui

import com.monicapass.kmp.presentation.VaultLanguage
import java.util.Locale

private val processLocale: Locale = Locale.getDefault()

internal actual fun applyPlatformLanguage(language: VaultLanguage) {
    val locale = when (language) {
        VaultLanguage.SYSTEM -> resolvedSystemLocale()
        else -> Locale.Builder()
            .setLanguage(language.languageCode)
            .setRegion(language.regionCode)
            .build()
    }
    Locale.setDefault(locale)
}

/** Compose resources select language and region, so normalize script-only system locales. */
internal fun resolvedSystemLocale(locale: Locale = processLocale): Locale {
    val language = VaultLanguage.fromPreference(locale.toLanguageTag())
    return if (language == VaultLanguage.SYSTEM) locale else Locale.Builder()
        .setLanguage(language.languageCode).setRegion(language.regionCode).build()
}

internal actual fun platformLanguageIsRtl(language: VaultLanguage): Boolean =
    (if (language == VaultLanguage.SYSTEM) processLocale.language else language.languageCode) in setOf("ar", "fa", "he", "iw", "ur")
