package com.monicapass.kmp.ui.password

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import java.net.URI
import java.net.URLDecoder
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class ApiKeyImportTest {
    private val address = "https://relay.example/api/v1"
    private val secret = "synthetic+&key=%25#?&enabled=true"

    private fun params(link: URI) = link.rawQuery.split('&').associate {
        it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8")
    }

    @Test fun providerLinksEncodeValuesAndExcludeUnrelatedFields() {
        val name = "示例 + Relay"
        val cc = apiImportUri(ApiKeyTarget.CC_SWITCH, ModelProtocol.RESPONSES, name, address, "", secret)
        assertEquals("ccswitch://v1/import", cc.toString().substringBefore('?'))
        assertEquals(mapOf("resource" to "provider", "app" to "codex", "endpoint" to address,
            "name" to name, "apiKey" to secret), params(cc))
        for (protocol in ModelProtocol.entries) {
            val link = apiImportUri(ApiKeyTarget.MAGPIE, protocol, name, address, "a,b", secret)
            assertEquals("magpie://import", link.toString().substringBefore('?'))
            assertEquals(mapOf("name" to name, protocol.magpieField to address, "key" to secret, "models" to "a,b"), params(link))
        }
        assertFailsWith<IllegalArgumentException> {
            apiImportUri(ApiKeyTarget.CC_SWITCH, ModelProtocol.CHAT, name, address, "", secret)
        }
    }

    @Test fun suggestTheTargetBaseWithoutGuessingAnotherHost() {
        val cc = ApiKeyTarget.CC_SWITCH
        val magpie = ApiKeyTarget.MAGPIE
        assertEquals(address, suggestedApiBase("$address/chat/completions", magpie, ModelProtocol.CHAT))
        assertEquals("https://relay.example/api", suggestedApiBase("$address/messages", cc, ModelProtocol.ANTHROPIC))
        assertEquals("https://relay.example/v1beta", suggestedApiBase("https://relay.example", magpie, ModelProtocol.GEMINI))
        assertEquals("https://relay.example", suggestedApiBase("https://relay.example/v1beta", cc, ModelProtocol.GEMINI))
        assertEquals(ModelProtocol.ANTHROPIC, suggestedProtocol(cc, "$address/messages", "Test"))
        val gemini = "https://generativelanguage.googleapis.com/v1beta"
        assertEquals(ModelProtocol.CHAT, suggestedProtocol(magpie, "$gemini/openai/chat/completions", "Gemini"))
        assertEquals(gemini, suggestedApiBase("$gemini/models/example:generateContent", magpie, ModelProtocol.GEMINI))
        assertTrue(validApiBase("http://127.0.0.1:8080/v1"))
        assertTrue(validApiBase("http://[::1]:3000"))
        for (bad in listOf("", "file:///path", "https://user@host", "http://localhost.example", "https://host:70000",
            "$address?key=value", "$address#fragment", "$address,https://elsewhere", "$address%2C", "$address\n")) {
            assertFalse(validApiBase(bad))
            assertFailsWith<IllegalArgumentException> { apiImportUri(cc, ModelProtocol.GEMINI, "Test", bad, "", secret) }
        }
    }

    @Test fun embeddedTokenNeedsAnAddressAndHandlesLaunchFailureWithoutPrintingTheLink() = runDesktopComposeUiTest(width = 580, height = 780) {
        val block = PasswordContentBlocks.create(PasswordContentBlocks.Kind.API_TOKEN).edited("Example token",
            mapOf("provider" to "Relay", "token" to secret, "notes" to "private note"))
        val calls = mutableListOf<URI>()
        val launcher: (URI) -> Boolean = { link ->
            calls.add(link)
            if (calls.size == 1) error(link.toString())
            true
        }
        setContent {
            CompositionLocalProvider(LocalApiKeyLauncher provides launcher) {
                MonicaResourceProvider(VaultLanguage.ENGLISH) {
                    MonicaTheme(VaultThemeMode.LIGHT) {
                        PasswordContentBlockDetail(PasswordContentBlocks.Stored(block.id, block),
                            VaultEntry("entry", "Login", "", "unrelated")) { true }
                    }
                }
            }
        }
        onNodeWithText("Example token").performClick()
        onNodeWithTag("api_import_CC_SWITCH").performClick()
        onNodeWithTag("api_import_confirm").assertIsNotEnabled()
        onNodeWithTag("api_import_base").performTextReplacement(address)
        onNodeWithTag("api_protocol_ANTHROPIC").performClick()
        onNodeWithTag("api_import_confirm").performClick()
        onNodeWithTag("api_import_error").assertExists()
        onNodeWithText("ccswitch://", substring = true).assertDoesNotExist()
        assertEquals(mapOf("name" to "Relay", "app" to "claude", "endpoint" to address,
            "resource" to "provider", "apiKey" to secret), params(calls.single()))
        onNodeWithTag("api_import_confirm").performClick()
        onNodeWithTag("api_import_confirm").assertDoesNotExist()
        assertEquals(2, calls.size)
    }
}
