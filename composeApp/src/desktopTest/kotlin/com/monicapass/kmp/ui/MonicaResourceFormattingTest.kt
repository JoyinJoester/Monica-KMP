package com.monicapass.kmp.ui

import com.monicapass.kmp.presentation.VaultLanguage
import kotlinx.coroutines.test.runTest
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MonicaResourceFormattingTest {
    @Test
    fun localCountUsesTheRealComposeFormatterInEverySupportedLocale() = runTest {
        val expected = listOf(
            VaultLanguage.ENGLISH to "37 items",
            VaultLanguage.CHINESE to "37 个项目",
            VaultLanguage.JAPANESE to "37 件",
            VaultLanguage.RUSSIAN to "Элементов: 37",
            VaultLanguage.VIETNAMESE to "37 mục",
        )
        try {
            expected.forEach { (language, text) ->
                applyPlatformLanguage(language)
                assertEquals(text, getString(Res.string.local_item_count, 37))
                assertTrue(getString(Res.string.length, 17).contains("17"))
                assertTrue(getString(Res.string.biometric_error, "sample-error").endsWith("sample-error"))
                val attempts = getString(Res.string.verification_attempts, 2, 7)
                assertTrue(attempts.contains("2") && attempts.contains("7"))
                assertFalse(attempts.contains('%'))
                assertTrue(getString(Res.string.breached_times, 12000).contains("12000"))
            }
        } finally {
            applyPlatformLanguage(VaultLanguage.SYSTEM)
        }
    }
}
