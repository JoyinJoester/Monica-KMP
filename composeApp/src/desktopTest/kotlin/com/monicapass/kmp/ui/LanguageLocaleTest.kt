package com.monicapass.kmp.ui

import com.monicapass.kmp.presentation.VaultLanguage
import java.util.Locale
import kotlin.test.*

class LanguageLocaleTest {
    @Test fun preferenceValuesAndLegacyEnumNamesRoundTrip() {
        assertEquals(20,VaultLanguage.entries.size)
        for (language in VaultLanguage.entries) {
            assertEquals(language,VaultLanguage.fromPreference(language.preferenceValue))
            assertEquals(language,VaultLanguage.fromPreference(language.name))
        }
        assertEquals(VaultLanguage.SYSTEM,VaultLanguage.fromPreference("unknown"))
    }

    @Test fun scriptRegionsAndLegacyIndonesianResolvePredictably() {
        val expected=mapOf("zh-Hant" to VaultLanguage.TRADITIONAL_CHINESE,
            "zh-Hant-TW" to VaultLanguage.TRADITIONAL_CHINESE_TAIWAN,
            "zh_Hans_CN" to VaultLanguage.CHINESE,"zh-MO" to VaultLanguage.TRADITIONAL_CHINESE,
            "pt-AO" to VaultLanguage.PORTUGUESE_PORTUGAL,"pt_BR" to VaultLanguage.PORTUGUESE_BRAZIL,
            "in-ID" to VaultLanguage.INDONESIAN,"lzh" to VaultLanguage.CLASSICAL_CHINESE)
        expected.forEach { (tag,language)->
            assertEquals(language,VaultLanguage.fromPreference(tag))
            val locale=resolvedSystemLocale(Locale.forLanguageTag(tag.replace('_','-')))
            assertEquals(language.languageCode,locale.language)
            assertEquals(language.regionCode,locale.country)
        }
    }
}
