package com.monicapass.kmp.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import com.monicapass.kmp.presentation.VaultLanguage
import kotlinx.coroutines.runBlocking
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import java.util.Locale
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class LocalizationCompletenessTest {
    @Test fun everySupportedLocaleLoadsAndFormatsEveryPackagedString() = runBlocking {
        val previous = Locale.getDefault()
        val format = Regex("%(\\d+)\\$[sdif]")
        try {
            for (language in VaultLanguage.entries.filter { it != VaultLanguage.SYSTEM }) {
                applyPlatformLanguage(language)
                for ((key, resource) in Res.allStringResources) {
                    val text = getString(resource)
                    assertFalse(text.contains(Regex("ZXPH\\d+XZ|\\[L\\d{3}\\]")), "$language/$key contains a translation marker")
                    assertFalse(Regex("%(?!\\d+\\$)[sdif]\\b").containsMatchIn(text), "$language/$key has an unindexed argument")
                    val count = format.findAll(text).map { it.groupValues[1].toInt() }.maxOrNull() ?: 0
                    if (count > 0) {
                        val rendered = getString(resource, *Array<Any>(count) { 37 })
                        assertFalse(format.containsMatchIn(rendered), "$language/$key did not format: $rendered")
                    }
                }
            }
        } finally { Locale.setDefault(previous) }
    }

    @Test fun protocolAndFormatNamesAreNotTranslatedAsOrdinaryWords() = runBlocking {
        val previous = Locale.getDefault()
        try {
            for (language in VaultLanguage.entries.filter { it != VaultLanguage.SYSTEM }) {
                applyPlatformLanguage(language)
                assertEquals("Markdown", getString(Res.string.note_mode_markdown))
                assertEquals("WebAuthn", getString(Res.string.kmp_send_provider_webauthn))
                assertEquals("ChaCha20", getString(Res.string.local_keepass_cipher_chacha20))
            }
        } finally { Locale.setDefault(previous) }
    }

    @Test fun choosingChineseImmediatelyReplacesEnglishQuickSetupCopy() = runDesktopComposeUiTest(width = 900, height = 650) {
        val language = mutableStateOf(VaultLanguage.ENGLISH)
        setContent {
            MonicaResourceProvider(language.value) { MaterialTheme {
                Text(stringResource(Res.string.qs_step_presets_title))
            } }
        }
        onNodeWithText("Start with a preset").assertIsDisplayed()
        runOnIdle { language.value = VaultLanguage.CHINESE }
        onNodeWithText("从一套方案开始").assertIsDisplayed()
        onNodeWithText("Start with a preset").assertDoesNotExist()
    }

    @Test fun quickSetupCoreCopyIsLocalizedInEveryNonEnglishLanguage() = runBlocking {
        val previous = Locale.getDefault()
        val resources = listOf(Res.string.qs_step_presets_title, Res.string.qs_step_customize_title,
            Res.string.qs_step_protect_title, Res.string.qs_ready_title, Res.string.qs_data_optional,
            Res.string.qs_use_preset, Res.string.qs_step_counter, Res.string.desktop_setup_title,
            Res.string.desktop_setup_open, Res.string.desktop_setup_intro, Res.string.desktop_setup_import)
        try {
            applyPlatformLanguage(VaultLanguage.ENGLISH)
            val english = resources.map { getString(it) }
            for (language in VaultLanguage.entries.filter { it != VaultLanguage.SYSTEM && it != VaultLanguage.ENGLISH }) {
                applyPlatformLanguage(language)
                resources.forEachIndexed { index, resource ->
                    assertNotEquals(english[index], getString(resource), "$language has English quick setup copy")
                }
                val step = getString(Res.string.qs_step_counter, 3, 7)
                assertTrue(step.contains("3") && step.contains("7"), "$language step counter: $step")
            }
        } finally { Locale.setDefault(previous) }
    }

    @Test fun desktopStatusAndAgentCopyIsLocalizedInEveryNonEnglishLanguage() = runBlocking {
        val previous = Locale.getDefault()
        val resources = listOf(
            Res.string.workspace_status,
            Res.string.cs_title,
            Res.string.ca_title,
            Res.string.cli_center_desc,
            Res.string.desktop_reduce_motion_description,
            Res.string.unified_vault_scope,
            Res.string.authenticator_clipboard_failed,
        )
        try {
            applyPlatformLanguage(VaultLanguage.ENGLISH)
            val english = resources.map { getString(it) }
            for (language in VaultLanguage.entries.filter { it != VaultLanguage.SYSTEM && it != VaultLanguage.ENGLISH }) {
                applyPlatformLanguage(language)
                resources.forEachIndexed { index, resource ->
                    assertNotEquals(english[index], getString(resource), "$language still falls back to English for desktop resource #$index")
                }
                val reviewCount = getString(Res.string.workspace_review_count, 4)
                assertTrue(reviewCount.contains("4"), "$language workspace_review_count: $reviewCount")
                val calls = getString(Res.string.px_calls, 12, 100)
                assertTrue(calls.contains("12") && calls.contains("100"), "$language px_calls: $calls")
                val renew = getString(Res.string.cs_renew, 3)
                assertTrue(renew.contains("3"), "$language cs_renew: $renew")
            }
        } finally { Locale.setDefault(previous) }
    }
}
