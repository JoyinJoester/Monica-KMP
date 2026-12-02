package com.monicapass.kmp.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import com.monicapass.kmp.platform.DesktopSensitiveClipboard
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import com.monicapass.kmp.ui.secondary.GeneratorVaultScreen
import com.monicapass.kmp.vault.VaultOpenResult
import java.awt.datatransfer.Clipboard
import java.awt.datatransfer.DataFlavor
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.*

/** The real Desktop clipboard adapter uses an isolated AWT clipboard, never the user's clipboard. */
@OptIn(ExperimentalTestApi::class)
class MigrationGeneratorInteractionTest {
    @Test fun newSliderAdjustsActualGeneratedLengthInTheDesktopPage() = MigrationInteractionFixture().use { fixture ->
        val clipboard = DesktopSensitiveClipboard(Clipboard("monica-generator-slider-style"))
        try {
            runDesktopComposeUiTest(width = 1180, height = 850) {
                generatorContent(fixture, clipboard) {}
                await(hasTestTag("generator_result"))
                val slider = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))[0]
                slider.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(48f) }
                onNodeWithContentDescription("Regenerate").performClick()
                waitUntil(timeoutMillis = 20_000) { displayedGeneratedValues(48).size == 1 }
                assertEquals(48, generatedText(48).length)
                val dir = System.getProperty("monica.kmp.uiEvidenceDir")?.let { java.io.File(it).apply { mkdirs() } }
                if (dir != null) {
                    val bitmap = onRoot().captureToImage()
                    val pixels = IntArray(bitmap.width * bitmap.height)
                    bitmap.readPixels(pixels)
                    val image = java.awt.image.BufferedImage(bitmap.width, bitmap.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
                    image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
                    check(javax.imageio.ImageIO.write(image, "png", java.io.File(dir, "generator-slider-page.png")))
                }
            }
        } finally { clipboard.close() }
    }

    @Test
    fun wordOptionsAreIndependentFromSymbolOptionsAndSurviveColdReopening() {
        MigrationInteractionFixture().use { fixture ->
            val clipboard = DesktopSensitiveClipboard(Clipboard("monica-migration-independent-word-options"))
            try {
                lateinit var state: VaultAppState
                runDesktopComposeUiTest(width = 620, height = 1100) {
                    generatorContent(fixture, clipboard) { state = it }
                    await(hasTestTag("generator_result"))
                    switchTo("Word")
                    waitUntil(timeoutMillis = 30_000) { state.generatorPreferences.mode == "WORD_PASSWORD" }
                    assertFalse(state.generatorPreferences.wordFirstLetterUppercase)
                    assertTrue(state.generatorPreferences.wordIncludeNumbers)
                    onNodeWithText("First Letter Uppercase").performScrollTo().performClick()
                    onNodeWithText("Include Numbers").performScrollTo().performClick()
                    waitUntil(timeoutMillis = 30_000) { state.generatorPreferences.wordFirstLetterUppercase && !state.generatorPreferences.wordIncludeNumbers }
                    assertTrue(state.generatorPreferences.uppercase)
                    assertTrue(state.generatorPreferences.digits)
                    switchTo("Symbol")
                    waitUntil(timeoutMillis = 30_000) { state.generatorPreferences.mode == "PASSWORD" }
                    onNodeWithText("Include Uppercase (A-Z)").performScrollTo().performClick()
                    waitUntil(timeoutMillis = 30_000) { !state.generatorPreferences.uppercase }
                    assertTrue(state.generatorPreferences.wordFirstLetterUppercase)
                    assertFalse(state.generatorPreferences.wordIncludeNumbers)
                    waitUntil(timeoutMillis = 30_000) {
                        runBlocking {
                            val options = fixture.service.getUiPreferences().generator
                            !options.uppercase && options.digits && options.wordFirstLetterUppercase && !options.wordIncludeNumbers
                        }
                    }
                }
                val cold = fixture.newService()
                try {
                    runBlocking {
                        assertIs<VaultOpenResult.Success>(cold.unlock(MASTER_PASSWORD))
                        val options = cold.getUiPreferences().generator
                        assertFalse(options.uppercase)
                        assertTrue(options.digits)
                        assertTrue(options.wordFirstLetterUppercase)
                        assertFalse(options.wordIncludeNumbers)
                    }
                } finally { cold.close() }
            } finally { clipboard.close() }
        }
    }

    @Test
    fun gpgIdentityErrorsAppearAfterGenerateAndCorrectIndependentlyWhileTyping() {
        MigrationInteractionFixture().use { fixture ->
            val clipboard = DesktopSensitiveClipboard(Clipboard("monica-migration-gpg-validation"))
            try {
                lateinit var state: VaultAppState
                runDesktopComposeUiTest(width = 620, height = 1100) {
                    generatorContent(fixture, clipboard) { state = it }
                    await(hasTestTag("generator_result"))
                    switchTo("GPG key")
                    await(hasTestTag("gpg_name"))
                    onNodeWithText(NAME_ERROR).assertDoesNotExist()
                    onNodeWithTag("gpg_name").performTextInput("Synthetic <invalid>")
                    onNodeWithTag("gpg_email").performTextInput("invalid-email")
                    onNodeWithContentDescription("Regenerate").performClick()
                    await(hasText(NAME_ERROR))
                    onNodeWithText(EMAIL_ERROR).assertIsDisplayed()
                    assertTrue(state.generatorHistory.none { it.mode == "GPG_KEY" })
                    onNodeWithTag("gpg_name").performTextReplacement("  Synthetic Valid Name  ")
                    onNodeWithText(NAME_ERROR).assertDoesNotExist()
                    onNodeWithText(EMAIL_ERROR).assertIsDisplayed()
                    onNodeWithTag("gpg_email").performTextReplacement("")
                    onNodeWithText(EMAIL_ERROR).assertDoesNotExist()
                    onNodeWithTag("gpg_name").performTextReplacement("")
                    onNodeWithContentDescription("Regenerate").performClick()
                    await(hasText(NAME_ERROR))
                    assertTrue(state.generatorHistory.none { it.mode == "GPG_KEY" })
                    onNodeWithText("Could not generate the key. Please retry.").assertDoesNotExist()
                }
            } finally { clipboard.close() }
        }
    }

    @Test
    fun displayedPasswordsSurviveRegenerationAndColdOpenWithoutCopyDuplicates() {
        MigrationInteractionFixture().use { fixture ->
            val awtClipboard = Clipboard("monica-migration-generator-test")
            val clipboard = DesktopSensitiveClipboard(awtClipboard)
            try {
                lateinit var state: VaultAppState
                var copied = ""
                var first = ""
                runDesktopComposeUiTest(width = 620, height = 1000) {
                    generatorContent(fixture, clipboard) { state = it }
                    await(hasTestTag("generator_result"))
                    first = generatedText(12)
                    assertEquals(12, first.length)
                    assertTrue(first.all { it.isLetterOrDigit() || it in "!@#\$%^&*()_+-=[]{}|;:,.<>?" })
                    waitUntil(timeoutMillis = 30_000) { state.generatorHistory.singleOrNull()?.value == first }
                    onNodeWithContentDescription("Regenerate").performClick()
                    waitUntil(timeoutMillis = 30_000) { generatedText(12) != first && state.generatorHistory.size == 2 }
                    assertEquals(first, state.generatorHistory.last().value)
                    copied = generatedText(12)
                    onNodeWithTag("generator_copy_result").performClick()
                    waitUntil(timeoutMillis = 30_000) { awtClipboard.getData(DataFlavor.stringFlavor) == copied }
                    assertEquals(2, state.generatorHistory.size)
                    val record = state.generatorHistory.first()
                    onNodeWithTag("generator_copy_result").performClick()
                    waitForIdle()
                    assertEquals(record, state.generatorHistory.first(), "Copy must not change history identity or time")
                    assertEquals("PASSWORD", record.mode)
                    assertEquals(copied, record.value)
                    waitUntil(timeoutMillis = 30_000) { runBlocking { fixture.service.getUiPreferences().generatorHistory.map { it.value } == listOf(copied, first) } }
                }
                val cold = fixture.newService()
                try {
                    runBlocking {
                        assertIs<VaultOpenResult.Success>(cold.unlock(MASTER_PASSWORD))
                        val stored = cold.getUiPreferences().generatorHistory
                        assertEquals(listOf(copied, first), stored.map { it.value })
                        assertTrue(stored.all { it.mode == "PASSWORD" })
                    }
                } finally { cold.close() }
                assertFalse(fixture.vaultFile.readText().contains(copied), "History must remain encrypted on disk")
            } finally { clipboard.close() }
        }
    }

    @Test
    fun switchingTypeGeneratesSelectedPolicyAndCopyKeepsEachHistoryMode() {
        MigrationInteractionFixture().use { fixture ->
            val awtClipboard = Clipboard("monica-migration-generator-modes")
            val clipboard = DesktopSensitiveClipboard(awtClipboard)
            try {
                lateinit var state: VaultAppState
                runDesktopComposeUiTest(width = 620, height = 1000) {
                    generatorContent(fixture, clipboard) { state = it }
                    await(hasTestTag("generator_result"))
                    switchTo("PIN")
                    waitUntil(timeoutMillis = 30_000) { state.generatorPreferences.mode == "PIN" }
                    await(hasTestTag("generator_result"))
                    waitUntil(timeoutMillis = 30_000) { displayedGeneratedValues(6, digitsOnly = true).size == 1 }
                    val pin = generatedText(6, digitsOnly = true)
                    waitUntil(timeoutMillis = 30_000) { state.generatorHistory.firstOrNull()?.value == pin }
                    onNodeWithTag("generator_copy_result").performClick()
                    waitUntil(timeoutMillis = 30_000) { awtClipboard.getData(DataFlavor.stringFlavor) == pin }
                    assertEquals(2, state.generatorHistory.size)
                    assertEquals(pin, awtClipboard.getData(DataFlavor.stringFlavor))
                    assertEquals("PIN", state.generatorHistory.first().mode)

                    switchTo("Phrase")
                    waitUntil(timeoutMillis = 30_000) { state.generatorPreferences.mode == "PASSPHRASE" }
                    await(hasText("Copy"))
                    waitUntil(timeoutMillis = 30_000) { state.generatorHistory.size == 3 && state.generatorHistory.first().mode == "PASSPHRASE" }
                    onNodeWithTag("generator_copy_result").performClick()
                    waitUntil(timeoutMillis = 30_000) { awtClipboard.getData(DataFlavor.stringFlavor) == state.generatorHistory.first().value }
                    val phrase = awtClipboard.getData(DataFlavor.stringFlavor) as String
                    onNodeWithText(phrase, useUnmergedTree = true).assertExists()
                    assertEquals(5, phrase.split('-').size)
                    assertEquals(listOf("PASSPHRASE", "PIN"), state.generatorHistory.take(2).map { it.mode })
                    assertEquals(listOf(phrase, pin), state.generatorHistory.take(2).map { it.value })

                    // GPG is explicit generation: merely opening its form must not produce a key.
                    switchTo("GPG key")
                    waitUntil(timeoutMillis = 30_000) { state.generatorPreferences.mode == "GPG_KEY" }
                    onNodeWithTag("generator_result").assertDoesNotExist()
                    assertEquals(3, state.generatorHistory.size)
                    waitUntil(timeoutMillis = 30_000) {
                        runBlocking {
                            val preferences = fixture.service.getUiPreferences()
                            preferences.generator.mode == "GPG_KEY" && preferences.generatorHistory.take(2).map { it.value } == listOf(phrase, pin)
                        }
                    }
                }
            } finally { clipboard.close() }
        }
    }

    @Test fun desktopHistoryCanOpenFilterAndCloseWithoutWaitingForASheetAnimation() = MigrationInteractionFixture().use { fixture ->
        val clipboard = DesktopSensitiveClipboard(Clipboard("monica-generator-history-panel"))
        try {
            runDesktopComposeUiTest(width = 900, height = 700) {
                generatorContent(fixture, clipboard) {}
                await(hasTestTag("generator_result"))
                onNodeWithContentDescription("History").performClick()
                onNodeWithTag("desktop-modal-panel").assertIsDisplayed()
                onNodeWithContentDescription("Filter History").performClick()
                await(hasText("Select History Types"))
                onNodeWithTag("desktop-modal-close").performClick()
                // Closing history filters deliberately returns to the history list.
                onNodeWithContentDescription("Filter History").assertIsDisplayed()
                onNodeWithTag("desktop-modal-close").performClick()
                onNodeWithTag("desktop-modal-panel").assertDoesNotExist()
                onNodeWithContentDescription("History").performClick()
                onNodeWithTag("desktop-modal-close").performClick()
                onNodeWithTag("desktop-modal-panel").assertDoesNotExist()
            }
        } finally { clipboard.close() }
    }

    private fun ComposeUiTest.generatorContent(fixture: MigrationInteractionFixture, clipboard: DesktopSensitiveClipboard, publish: (VaultAppState) -> Unit) {
        setContent {
            val state = fixture.rememberState()
            publish(state)
            LaunchedEffect(state.isInitialized) {
                if (state.isInitialized) {
                    if (state.vaultExists) state.unlock(MASTER_PASSWORD) else state.createVault(MASTER_PASSWORD, MASTER_PASSWORD)
                }
            }
            MaterialTheme {
                CompositionLocalProvider(LocalSensitiveClipboard provides clipboard) {
                    if (state.isUnlocked) GeneratorVaultScreen(state)
                }
            }
        }
    }

    private fun ComposeUiTest.switchTo(label: String) {
        onNodeWithContentDescription("Switch generator type").performClick()
        await(hasText(label))
        onNodeWithText(label).performClick()
    }

    private fun ComposeUiTest.generatedText(length: Int, digitsOnly: Boolean = false): String {
        val values = displayedGeneratedValues(length, digitsOnly)
        assertEquals(1, values.size, "Expected exactly one displayed generated value matching the selected policy")
        return values.single()
    }

    private fun ComposeUiTest.displayedGeneratedValues(length: Int, digitsOnly: Boolean = false): List<String> =
        onAllNodes(hasAnyAncestor(hasTestTag("generator_result")), useUnmergedTree = true)
            .fetchSemanticsNodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }
            .map { it.text }.filter { value -> value.length == length && value.none(Char::isWhitespace) && (!digitsOnly || value.all(Char::isDigit)) }
            .distinct()

    private fun ComposeUiTest.await(matcher: SemanticsMatcher) = waitUntil(timeoutMillis = 30_000) {
        onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    }

    private companion object {
        const val MASTER_PASSWORD = "Generator-Synthetic-Master-2026!"
        const val NAME_ERROR = "Enter a name (1–128 characters, without angle brackets or line breaks)."
        const val EMAIL_ERROR = "Enter a valid email address, or leave this field empty."
    }
}
