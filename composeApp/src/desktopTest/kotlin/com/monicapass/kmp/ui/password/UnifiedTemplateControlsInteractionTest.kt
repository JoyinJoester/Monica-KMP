package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalAppResumed
import com.monicapass.kmp.ui.settings.SettingsControlGroup
import com.monicapass.kmp.ui.settings.SettingsControlRow
import kotlinx.serialization.json.*
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

/** Test shared native controls through actual mouse actions; screenshots use synthetic content. */
@OptIn(ExperimentalTestApi::class)
class UnifiedTemplateControlsInteractionTest {
    @Test fun standaloneAndEmbeddedSshHaveTheSameOrderChoicesAndSecretBehavior() {
        for (embedded in listOf(false, true)) runDesktopComposeUiTest(width = 640, height = 1050) {
            val resumed = mutableStateOf(true)
            val block = mutableStateOf(PasswordContentBlocks.create(PasswordContentBlocks.Kind.SSH_KEY).edited("SSH", mapOf(
                "algorithm" to "ED25519", "keySize" to "256", "format" to "OPENSSH", "privateKeyOpenSsh" to "synthetic-private")))
            val draft = mutableStateOf(PasswordEntryDraft(loginType = VaultEntry.LOGIN_TYPE_SSH_KEY,
                sshKeyData = """{"algorithm":"ED25519","keySize":256,"format":"OPENSSH","privateKeyOpenSsh":"synthetic-private"}"""))
            setContent { CompositionLocalProvider(LocalAppResumed provides resumed.value) {
                MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.DARK) {
                    Surface(Modifier.fillMaxSize().testTag("unified_root")) {
                        Column(Modifier.padding(24.dp).verticalScroll(rememberScrollState())) {
                            if (embedded) PasswordContentBlockEditorFields(PasswordContentBlocks.Stored(PasswordContentBlocks.token(block.value.id), block.value), { block.value = it })
                            else PasswordStructuredTemplateFields(draft.value, { draft.value = it })
                        }
                    }
                } }
            } }
            val prefix = if (embedded) "block_field_" else "template_field_"
            val keys = listOf("algorithm", "keySize", "format", "publicKeyOpenSsh", "privateKeyOpenSsh", "fingerprintSha256", "comment")
            val tops = keys.map { onNodeWithTag(prefix + it).fetchSemanticsNode().boundsInRoot.top }
            assertTrue(tops.zipWithNext().all { (first, second) -> first < second })
            onNodeWithTag(prefix + "algorithm").performMouseInput { click() }
            onNode(hasText("RSA") and hasClickAction()).performClick()
            fun value(key: String): String = if (embedded) block.value.value(key)
                else Json.parseToJsonElement(draft.value.sshKeyData).jsonObject.getValue(key).jsonPrimitive.content
            assertEquals("RSA", value("algorithm")); assertEquals("3072", value("keySize"))
            onNodeWithTag(prefix + "keySize").performMouseInput { click() }
            onNode(hasText("4096") and hasClickAction()).performClick()
            assertEquals("4096", value("keySize"))
            onNodeWithTag(prefix + "comment").performTextReplacement("mouse@example.invalid")
            assertEquals("mouse@example.invalid", value("comment"))
            onNodeWithContentDescription("Show").performClick()
            onNodeWithContentDescription("Hide").assertExists()
            runOnIdle { resumed.value = false }
            waitForIdle()
            onNodeWithContentDescription("Hide").assertDoesNotExist()
            onNodeWithContentDescription("Show").assertExists()
            runOnIdle { resumed.value = true }
            capture(if (embedded) "embedded-ssh" else "standalone-ssh")
        }
    }

    @Test fun apiTokenProviderMenuAndSecretsSurviveEditingWithoutDroppingExtensions() = runDesktopComposeUiTest(width = 560, height = 850) {
        val extension = Json.parseToJsonElement("""{"flags":[true,null],"integer":9007199254740993}""")
        val original = PasswordContentBlocks.create(PasswordContentBlocks.Kind.API_TOKEN).edited("Token", mapOf("provider" to "github", "token" to "synthetic-token"))
        val block = mutableStateOf(original.copy(raw = JsonObject(original.raw + ("data" to JsonObject(original.data + ("vendor" to extension))))))
        setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
            Surface(Modifier.fillMaxSize().testTag("unified_root")) { Column(Modifier.padding(24.dp)) {
                PasswordContentBlockEditorFields(PasswordContentBlocks.Stored(PasswordContentBlocks.token(block.value.id), block.value), { block.value = it })
            } }
        } } }
        onNodeWithTag("block_field_provider").performMouseInput { click() }
        onNode(hasText("gitlab") and hasClickAction()).performClick()
        assertEquals("gitlab", block.value.value("provider"))
        onNodeWithTag("block_field_api_base").performTextReplacement("https://gitlab.example.invalid/api/v4")
        onNodeWithTag("block_field_token").performTextReplacement("updated-synthetic-token")
        assertEquals(extension, block.value.data["vendor"])
        assertEquals("updated-synthetic-token", block.value.value("token"))
        onNodeWithContentDescription("Show").assertExists()
        onNodeWithContentDescription("Hide").assertDoesNotExist()
        capture("token-light")
    }

    @Test fun settingsWholeRowHasOneToggleAndStacksAtLargeFont() {
        for (scale in listOf(1f, 1.5f)) runDesktopComposeUiTest(width = 360, height = 800) {
            val checked = mutableStateOf(false)
            val selected = mutableStateOf(false)
            var toggles = 0
            var selections = 0
            setContent { CompositionLocalProvider(LocalDensity provides Density(1f, scale)) {
                MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.DARK) {
                    Surface(Modifier.fillMaxSize().testTag("unified_root")) { Column(Modifier.padding(12.dp)) {
                        SettingsControlGroup({ SettingsControlRow(MonicaIcons.Field.security, "Screenshot protection", "Synthetic setting with a long description for large text.",
                            checked = checked.value, onCheckedChange = { checked.value = it; toggles++ }, modifier = Modifier.testTag("toggle")) },
                            { SettingsControlRow(MonicaIcons.Navigation.settings, "Dark theme", "Follow the selected theme", selected = selected.value,
                                onClick = { selected.value = true; selections++ }, modifier = Modifier.testTag("choice")) },
                            { SettingsControlRow(MonicaIcons.Field.security, "Unavailable", "Disabled setting", enabled = false, checked = false,
                                onCheckedChange = { error("Disabled row invoked") }, modifier = Modifier.testTag("disabled")) })
                    } }
                } }
            } }
            onNodeWithTag("toggle").assertIsOff().performMouseInput { click(Offset(30f, 30f)) }
            onNodeWithTag("toggle").assertIsOn()
            assertEquals(1, toggles)
            onNodeWithTag("toggle").performMouseInput { click(Offset(width - 24f, height - 24f)) }
            onNodeWithTag("toggle").assertIsOff()
            assertEquals(2, toggles)
            onNodeWithTag("choice").performMouseInput { click() }
            onNodeWithTag("choice").assertIsSelected()
            assertEquals(1, selections)
            onNodeWithTag("disabled").assertIsNotEnabled().performMouseInput { click() }
            val row = onNodeWithTag("toggle").fetchSemanticsNode().boundsInRoot
            onNodeWithText("Screenshot protection").assertIsDisplayed()
            val description = onNodeWithText("Synthetic setting with a long description for large text.", useUnmergedTree = true)
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val spaceBelowText = row.bottom - description.bottom
            if (scale > 1f) assertTrue(spaceBelowText >= 40f, "Stacked switch needs its own row below the text")
            else assertTrue(spaceBelowText < 40f, "Normal text should keep the switch inline")
            capture("settings-$scale")
        }
    }

    private fun ComposeUiTest.capture(name: String) {
        val bitmap = onNodeWithTag("unified_root").captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height); bitmap.readPixels(pixels)
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        val dir = File(System.getProperty("monica.kmp.uiEvidenceDir"), "unified-controls-20261123").apply { mkdirs() }
        ImageIO.write(image, "png", File(dir, "$name.png"))
    }
}
