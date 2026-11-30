package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.settings.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class CustomizationLocalizationInteractionTest {
    @Test fun setupCustomizationSectionsRenderInEveryLanguageWithoutChineseFallback() {
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        try {
            runBlocking { service.create("Synthetic-language-sections!") }
            runDesktopComposeUiTest(width = 1100, height = 850) {
                val language = mutableStateOf(VaultLanguage.ENGLISH)
                val page = mutableIntStateOf(0)
                setContent {
                    val scope = rememberCoroutineScope()
                    val state = remember { VaultAppState(service, scope, { 1_000L }) }
                    CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                        MonicaResourceProvider(language.value) { MaterialTheme {
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                when (page.intValue) {
                                    0 -> PasswordListCustomizationContent(state)
                                    1 -> PasswordCardCustomizationContent(state)
                                    2 -> AuthenticatorCardCustomizationContent(state)
                                    3 -> PasswordFieldCustomizationContent(state)
                                    else -> IconSettingsContent(state)
                                }
                            }
                        } }
                    }
                }
                val han = Regex("[\\u4e00-\\u9fff]")
                for (locale in VaultLanguage.entries.filter { it != VaultLanguage.SYSTEM }) {
                    runOnIdle { language.value = locale }
                    for (section in 0..4) {
                        runOnIdle { page.intValue = section }
                        waitForIdle()
                        val copy = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
                            .fetchSemanticsNodes().flatMap { it.config[SemanticsProperties.Text] }.map { it.text }
                        assertTrue(copy.size > 3, "$locale/$section did not render")
                        if (section == 0 && locale == VaultLanguage.CHINESE) {
                            assertTrue(copy.any { "快捷筛选" in it })
                            assertFalse(copy.any { "聚合" in it || "添加菜单顺序" in it })
                        }
                        if (locale.languageCode !in setOf("zh", "lzh", "ja"))
                            assertTrue(copy.none(han::containsMatchIn), "$locale/$section contains untranslated Chinese: ${copy.filter(han::containsMatchIn)}")
                    }
                }
            }
        } finally { service.close() }
    }
}
