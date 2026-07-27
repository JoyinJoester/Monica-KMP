package com.monicapass.kmp.ui

import com.monicapass.kmp.presentation.VaultLanguage
import kotlinx.coroutines.test.runTest
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.settings
import org.jetbrains.compose.resources.getString
import kotlin.test.Test
import kotlin.test.assertEquals

class MonicaLocalizationTest {
    @Test
    fun androidLanguageResourcesResolveForEverySupportedLocale() = runTest {
        try {
            val expected = listOf(
                VaultLanguage.ENGLISH to "Settings",
                VaultLanguage.CHINESE to "设置",
                VaultLanguage.VIETNAMESE to "Cài đặt",
                VaultLanguage.JAPANESE to "設定",
                VaultLanguage.RUSSIAN to "Настройки",
            )

            expected.forEach { (language, value) ->
                applyPlatformLanguage(language)
                assertEquals(value, getString(Res.string.settings))
            }
        } finally {
            applyPlatformLanguage(VaultLanguage.SYSTEM)
        }
    }
}
