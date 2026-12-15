package com.monicapass.kmp.ui

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.text.AnnotatedString
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.domain.VaultOtpType
import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.generateVaultOtp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.secondary.AuthenticatorVaultScreen
import com.monicapass.kmp.vault.VaultCreateResult
import com.monicapass.kmp.vault.VaultOpenResult
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.*

/** Actual local editor, state commands, production crypto, and cold file reopening. */
@OptIn(ExperimentalTestApi::class)
class MigrationAuthenticatorEditorInteractionTest {
    @Test
    fun androidTypeMenuAndTenDigitCompatibilitySurviveColdReopen() = MigrationInteractionFixture().use { fixture ->
        seed(fixture)
        lateinit var state: VaultAppState
        runDesktopComposeUiTest(width = 860, height = 900) {
            content(fixture) { state = it }
            await(hasContentDescription("Add Authenticator"))
            onNodeWithContentDescription("Add Authenticator").performClick()
            await(hasTestTag("item_editor_title"))
            onNodeWithTag("item_editor_title").performTextInput("Compatibility fixture")
            onNodeWithTag("item_editor_secret").performTextInput(RFC_SECRET)
            onNode(isRoot() and hasAnyDescendant(hasTestTag("authenticator_editor_list"))).capturePageDesign("authenticator-editor")
            onNodeWithTag("item_editor_otp_settings").performClick()
            onNodeWithTag("editor_advanced_open").performClick()
            val editor = onNodeWithTag("authenticator_editor_list")
            for ((tag, value) in listOf("otp_period" to "30", "otp_digits" to "6", "otp_algorithm" to "SHA1")) {
                editor.performScrollToNode(hasTestTag(tag))
                onNodeWithTag(tag).assertTextContains(value)
            }
            editor.performScrollToNode(hasTestTag("otp_type_selector"))
            onNodeWithTag("otp_type_selector").performClick()
            VaultOtpType.entries.forEach { onNodeWithTag("otp_type_${it.name}").assertExists() }
            onNodeWithTag("otp_type_YANDEX").performClick()
            editor.performScrollToNode(hasTestTag("otp_digits"))
            onNodeWithTag("otp_digits").performTextReplacement("10")
            onNode(isRoot() and hasAnyDescendant(hasTestTag("authenticator_editor_list"))).capturePageDesign("authenticator-advanced")
            onNodeWithContentDescription("Save").performClick()
            waitUntil(timeoutMillis = 30_000) { state.secureItems.size == 1 && !state.isSecondaryEditorOpen }
        }
        val cold = fixture.newService()
        try { runBlocking {
            assertIs<VaultOpenResult.Success>(cold.unlock(PASSWORD))
            val data = requireNotNull(cold.getSecureItems().single().authenticator)
            assertEquals(VaultOtpType.YANDEX, data.otpType)
            assertTrue(data.yandexAndroidTotp)
            assertEquals(10, data.digits)
            assertEquals("1094287082", generateVaultOtp(data, 59))
        } } finally { cold.close() }
    }

    @Test
    fun manualNumericSecretAcceptedOnAndroidSavesWithoutChangingItsCode() = MigrationInteractionFixture().use { fixture ->
        seed(fixture)
        val secret = "1023408956"
        lateinit var state: VaultAppState
        runDesktopComposeUiTest(width = 860, height = 900) {
            content(fixture) { state = it }
            await(hasContentDescription("Add Authenticator"))
            onNodeWithContentDescription("Add Authenticator").performClick()
            await(hasTestTag("item_editor_title"))
            onNodeWithTag("item_editor_title").performTextInput("Numeric secret")
            onNodeWithTag("item_editor_secret").performTextInput(secret)
            onNodeWithTag("item_editor_secret").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
            onNodeWithTag("authenticator-toggle-secret").performClick()
            onNodeWithTag("item_editor_secret").assertTextContains(secret)
            onNodeWithTag("authenticator-toggle-secret").performClick()
            onNodeWithTag("item_editor_secret").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
            onNodeWithContentDescription("Save").assertIsEnabled().performClick()
            waitUntil(timeoutMillis = 30_000) { state.secureItems.size == 1 && !state.isSecondaryEditorOpen }
        }
        val cold = fixture.newService()
        try { runBlocking {
            assertIs<VaultOpenResult.Success>(cold.unlock(PASSWORD))
            val data = requireNotNull(cold.getSecureItems().single().authenticator)
            assertEquals(secret, data.secret)
            assertEquals("313546", generateVaultOtp(data, 59))
        } } finally { cold.close() }
    }

    @Test
    fun titleOnlyEditPreservesExistingFiveDigitTotpParametersAndCode() =
        checkFiveDigitTitleEdit(VaultOtpType.TOTP, expectedCode = "87082")

    @Test
    fun titleOnlyEditPreservesExistingFiveDigitHotpParametersAndCode() =
        checkFiveDigitTitleEdit(VaultOtpType.HOTP, expectedCode = "20489")

    private fun checkFiveDigitTitleEdit(type: VaultOtpType, expectedCode: String) {
        MigrationInteractionFixture().use { fixture ->
            val data = VaultAuthenticatorData(secret = RFC_SECRET, otpType = type, digits = 5,
                period = 30, algorithm = "SHA1", counter = if (type == VaultOtpType.HOTP) 9 else 0)
            val original = VaultSecureItem(id = "existing-five-digit-${type.name}", itemType = VaultSecureItemType.AUTHENTICATOR,
                title = "Existing five-digit ${type.name}", authenticator = data)
            runBlocking {
                assertIs<VaultCreateResult.Success>(fixture.service.create(PASSWORD))
                fixture.service.saveSecureItem(original, 1_000)
                fixture.service.lock()
            }
            assertEquals(expectedCode, generateVaultOtp(data, 59), "RFC vector reduced to five digits")
            lateinit var state: VaultAppState
            runDesktopComposeUiTest(width = 440, height = 900) {
                content(fixture) { state = it }
                await(hasTestTag("authenticator_item_actions_${original.id}"))
                onNodeWithTag("authenticator_item_actions_${original.id}").performClick()
                onNodeWithText("Edit").performClick()
                await(hasTestTag("item_editor_title"))
                onNodeWithTag("item_editor_title").performTextReplacement("Renamed five-digit ${type.name}")
                onNodeWithTag("authenticator_editor_list").performScrollToNode(hasTestTag("otp_digits"))
                onNodeWithTag("otp_digits").assertTextContains("5")
                onNodeWithContentDescription("Save").performClick()
                waitUntil(timeoutMillis = 30_000) { !state.isSecondaryEditorOpen && state.secureItems.single().title.startsWith("Renamed") }
                assertEquals(data, state.secureItems.single().authenticator)
            }
            val cold = fixture.newService()
            try {
                runBlocking {
                    assertIs<VaultOpenResult.Success>(cold.unlock(PASSWORD))
                    val saved = cold.getSecureItems().single()
                    assertEquals(original.id, saved.id)
                    assertEquals("Renamed five-digit ${type.name}", saved.title)
                    assertEquals(data, saved.authenticator)
                    assertEquals(expectedCode, generateVaultOtp(requireNotNull(saved.authenticator), 59))
                }
            } finally { cold.close() }
        }
    }

    @Test
    fun advancedHotpAndCategorySaveReopenAndKeepTheSameRecord() {
        MigrationInteractionFixture().use { fixture ->
            seed(fixture)
            lateinit var state: VaultAppState
            runDesktopComposeUiTest(width = 440, height = 900) {
                content(fixture) { state = it }
                await(hasContentDescription("Add Authenticator"))
                onNodeWithContentDescription("Add Authenticator").performClick()
                await(hasTestTag("item_editor_title"))
                onNodeWithTag("item_editor_title").performTextInput(TITLE)
                onNodeWithTag("item_editor_secret").performTextInput(SECRET)
                onNodeWithTag("item_editor_secret").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
                onNodeWithTag("item_editor_storage").performClick()
                onNodeWithText("Work").performClick()
                onNodeWithText("Monica · Work").assertIsDisplayed()
                onNodeWithTag("item_editor_otp_settings").performClick()
                onNodeWithTag("editor_advanced_open").performClick()
                onNodeWithTag("authenticator_editor_list").performScrollToNode(hasTestTag("otp_type_selector"))
                onNodeWithTag("otp_type_selector").performClick()
                onNodeWithTag("otp_type_HOTP").performClick()
                onNodeWithTag("otp_counter").performScrollTo().performTextReplacement("9")
                onNodeWithContentDescription("Save").performClick()
                waitUntil(timeoutMillis = 30_000) { state.secureItems.size == 1 && !state.isSecondaryEditorOpen }
                val originalId = state.secureItems.single().id
                assertEquals("work", state.secureItems.single().categoryId)
                assertEquals(VaultOtpType.HOTP, state.secureItems.single().authenticator?.otpType)
                assertEquals(9L, state.secureItems.single().authenticator?.counter)

                onNodeWithTag("authenticator_item_actions_$originalId").performClick()
                onNodeWithText("Edit").performClick()
                await(hasTestTag("item_editor_title"))
                onNodeWithTag("item_editor_title").assertTextContains(TITLE)
                onNodeWithTag("authenticator_editor_list").performScrollToNode(hasTestTag("otp_counter"))
                onNodeWithTag("otp_counter").assertTextContains("9")
                onNodeWithTag("otp_counter").performTextReplacement("10")
                onNodeWithContentDescription("Save").performClick()
                waitUntil(timeoutMillis = 30_000) { !state.isSecondaryEditorOpen && state.secureItems.single().authenticator?.counter == 10L }
                assertEquals(originalId, state.secureItems.single().id)
            }
            val cold = fixture.newService()
            try {
                runBlocking {
                    assertIs<VaultOpenResult.Success>(cold.unlock(PASSWORD))
                    val saved = cold.getSecureItems().single()
                    assertEquals(TITLE, saved.title)
                    assertEquals("work", saved.categoryId)
                    assertEquals(VaultOtpType.HOTP, saved.authenticator?.otpType)
                    assertEquals(10L, saved.authenticator?.counter)
                    assertEquals(SECRET, saved.authenticator?.secret)
                }
            } finally { cold.close() }
            assertFalse(fixture.vaultFile.readText().contains(SECRET))
        }
    }

    @Test
    fun addContentShowsSelectedSectionsAndParentBackDiscardsTheEntireUnsavedDraft() {
        MigrationInteractionFixture().use { fixture ->
            seed(fixture)
            lateinit var state: VaultAppState
            runDesktopComposeUiTest(width = 440, height = 900) {
                content(fixture) { state = it }
                await(hasContentDescription("Add Authenticator"))
                val before = fixture.vaultFile.readBytes()
                onNodeWithContentDescription("Add Authenticator").performClick()
                await(hasTestTag("item_editor_title"))
                onNodeWithTag("item_editor_title").performTextInput("Discard this synthetic OTP")
                onNodeWithTag("item_editor_secret").performTextInput(SECRET)
                onNodeWithTag("authenticator_editor_list").performScrollToNode(hasTestTag("item_editor_add_content"))
                onNodeWithTag("item_editor_add_content").performClick()
                await(hasTestTag("item_editor_choose_notes"))
                onNodeWithTag("item_editor_choose_notes").performClick()
                onNodeWithTag("authenticator_editor_list").performScrollToNode(hasText("Notes") and hasSetTextAction())
                onNode(hasText("Notes") and hasSetTextAction()).performTextInput("Temporary note")
                onNodeWithTag("authenticator_editor_list").performScrollToNode(hasTestTag("item_editor_add_content"))
                onNodeWithTag("item_editor_add_content").performClick()
                await(hasTestTag("item_editor_choose_notes"))
                onNode(hasContentDescription("Selected") and hasAnyAncestor(hasTestTag("item_editor_choose_notes")),
                    useUnmergedTree = true).assertExists()
                onNodeWithTag("item_editor_choose_advanced").performClick()
                onNodeWithTag("authenticator_editor_list").performScrollToNode(hasTestTag("otp_type_selector"))
                onNodeWithTag("otp_type_selector").performClick()
                onNodeWithTag("otp_type_HOTP").performClick()
                onNodeWithTag("otp_counter").performScrollTo().performTextReplacement("25")
                onNodeWithContentDescription("Back").performClick()
                waitUntil(timeoutMillis = 30_000) { !state.isSecondaryEditorOpen }
                assertTrue(state.secureItems.isEmpty())
                assertTrue(runBlocking { fixture.service.getSecureItems() }.isEmpty())
                assertContentEquals(before, fixture.vaultFile.readBytes(), "Cancelling the parent editor must not write the vault")
                onNodeWithContentDescription("Add Authenticator").performClick()
                await(hasTestTag("item_editor_title"))
                onNodeWithTag("item_editor_title").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
                onNodeWithTag("item_editor_secret").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
                onNodeWithTag("otp_counter").assertDoesNotExist()
                onNode(hasText("Notes") and hasSetTextAction()).assertDoesNotExist()
                assertContentEquals(before, fixture.vaultFile.readBytes(), "Opening a new empty editor must not write the vault")
            }
        }
    }

    private fun seed(fixture: MigrationInteractionFixture) = runBlocking {
        assertIs<VaultCreateResult.Success>(fixture.service.create(PASSWORD))
        fixture.service.upsertCategory(VaultCategory("work", "Work"))
        fixture.service.lock()
    }

    private fun ComposeUiTest.content(fixture: MigrationInteractionFixture, publish: (VaultAppState) -> Unit) {
        setContent {
            val state = fixture.rememberState()
            publish(state)
            LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(PASSWORD) }
            MonicaTheme(com.monicapass.kmp.presentation.VaultThemeMode.LIGHT) {
                if (state.isUnlocked) AuthenticatorVaultScreen(state)
            }
        }
    }

    private fun ComposeUiTest.await(matcher: SemanticsMatcher) = waitUntil(timeoutMillis = 30_000) {
        onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    }

    private companion object {
        const val PASSWORD = "Authenticator-Synthetic-Master-2026!"
        const val TITLE = "Synthetic HOTP"
        const val SECRET = "JBSWY3DPEHPK3PXP"
        const val RFC_SECRET = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
    }
}
