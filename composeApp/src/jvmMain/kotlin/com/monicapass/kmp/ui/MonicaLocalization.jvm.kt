package com.monicapass.kmp.ui

import com.monicapass.kmp.presentation.VaultLanguage
import java.util.Locale

private val processLocale: Locale = Locale.getDefault()

internal actual fun applyPlatformLanguage(language: VaultLanguage) {
    val locale = when (language) {
        VaultLanguage.SYSTEM -> processLocale
        else -> Locale.Builder()
            .setLanguage(language.languageCode)
            .setRegion(language.regionCode)
            .build()
    }
    Locale.setDefault(locale)
}
