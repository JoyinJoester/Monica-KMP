package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.platform.SensitiveClipboard
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.keepass.NativeKeePassField
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.platform.*
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class KeePassReferenceInteractionTest {
    private class Clipboard : SensitiveClipboard {
        val values = mutableListOf<String>()
        override suspend fun copySensitive(text: String, expiresAfterMillis: Long) { values += text }
        override fun clearOwned() {}
        override fun close() {}
    }
    private val field = NativeKeePassField("Password", "{REF:P@I:01234567890123456789012345678901}", true, "synthetic-resolved-secret")

    @Test fun fiveLanguagesLargeFontMouseRevealAndCopyUseResolvedValueAndKeepRawExpression() {
        for (language in listOf(VaultLanguage.ENGLISH, VaultLanguage.CHINESE, VaultLanguage.JAPANESE, VaultLanguage.RUSSIAN, VaultLanguage.VIETNAMESE)) {
            val clipboard = Clipboard()
            val resumed = mutableStateOf(true)
            runDesktopComposeUiTest(width = 440, height = 760) {
                setContent { CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f),
                    LocalAppResumed provides resumed.value, LocalSensitiveClipboard provides clipboard) {
                    MonicaResourceProvider(language) { MonicaTheme(VaultThemeMode.DARK) {
                        Column(Modifier.fillMaxSize().testTag("keepass-reference-test-host").verticalScroll(rememberScrollState()).padding(12.dp)) {
                            KeePassNativeFieldValue(field)
                        }
                    } }
                } }
                onNodeWithTag("kp-field-display-Password").assertDoesNotExist()
                onNodeWithTag("kp-field-raw-Password").assertDoesNotExist()
                onNodeWithTag("kp-field-reveal-Password").performMouseInput { rightClick() }
                onNodeWithTag("kp-field-display-Password").assertDoesNotExist()
                onNodeWithTag("kp-field-copy-Password").performMouseInput { rightClick() }
                assertTrue(clipboard.values.isEmpty())
                onNodeWithTag("kp-field-reveal-Password").performMouseInput { click() }
                onNodeWithTag("kp-field-display-Password").assertTextEquals(field.displayValue)
                onNodeWithTag("kp-field-raw-Password").assertTextContains(field.value, substring = true)
                onNodeWithTag("kp-field-copy-Password").performMouseInput { click() }
                waitUntil(timeoutMillis = 5_000) { clipboard.values.size == 1 }
                assertEquals(listOf(field.displayValue), clipboard.values)
                save(onNodeWithTag("keepass-reference-test-host").captureToImage(), "${language.name.lowercase()}-reference-large-dark")
                runOnIdle { resumed.value = false }
                onNodeWithTag("kp-field-display-Password").assertDoesNotExist()
                onNodeWithTag("kp-field-raw-Password").assertDoesNotExist()
                onNodeWithTag("kp-field-copy-Password").assertIsNotEnabled()
                onNodeWithTag("kp-field-reveal-Password").assertIsNotEnabled()
            }
        }
    }

    @Test fun focusLossAndChangedTargetRemaskTheFieldWithoutReusingRevealedState() {
        val selected = mutableStateOf(field)
        val focused = mutableStateOf(true)
        runDesktopComposeUiTest(width = 700, height = 600) {
            setContent {
                val original = LocalWindowInfo.current
                val window = remember(original) { object : WindowInfo by original { override val isWindowFocused get() = focused.value } }
                CompositionLocalProvider(LocalWindowInfo provides window) {
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) { KeePassNativeFieldValue(selected.value) } }
                }
            }
            onNodeWithTag("kp-field-reveal-Password").performClick()
            onNodeWithTag("kp-field-display-Password").assertExists()
            runOnIdle { focused.value = false }
            onNodeWithTag("kp-field-display-Password").assertDoesNotExist()
            runOnIdle { focused.value = true }
            onNodeWithTag("kp-field-reveal-Password").performClick()
            runOnIdle { selected.value = field.copy(displayValue = "new-target-secret") }
            onNodeWithTag("kp-field-display-Password").assertDoesNotExist()
            onNodeWithTag("kp-field-reveal-Password").performClick()
            onNodeWithTag("kp-field-display-Password").assertTextEquals("new-target-secret")
        }
    }

    @Test fun unresolvedAndOrdinaryFieldsAvoidMisleadingRawValueLabels() {
        val selected = mutableStateOf(NativeKeePassField("URL", "{REF:A@T:missing}", false))
        runDesktopComposeUiTest(width = 700, height = 600) {
            setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) { KeePassNativeFieldValue(selected.value) } } }
            onNodeWithTag("kp-field-display-URL").assertTextEquals(selected.value.value)
            onNodeWithTag("kp-field-raw-URL").assertDoesNotExist()
            onNodeWithTag("kp-field-reveal-URL").assertDoesNotExist()
            runOnIdle { selected.value = NativeKeePassField("URL", "{S:Site}", false, "https://example.invalid") }
            onNodeWithTag("kp-field-display-URL").assertTextEquals("https://example.invalid")
            onNodeWithTag("kp-field-raw-URL").assertTextEquals("Raw expression: {S:Site}")
        }
    }

    private fun save(bitmap: ImageBitmap, name: String) {
        val pixels = bitmap.toPixelMap()
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) image.setRGB(x, y, pixels[x, y].toArgb())
        val directory = File(System.getProperty("monica.kmp.uiEvidenceDir"), "keepass-references-20261123").apply { mkdirs() }
        ImageIO.write(image, "png", File(directory, "$name.png"))
    }
}
