package com.monicapass.kmp.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsProperties
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.BrandIconPicker
import com.monicapass.kmp.ui.password.PasswordIconPicker
import com.monicapass.kmp.ui.screens.PasswordVaultScreen
import com.monicapass.kmp.ui.secondary.AuthenticatorVaultScreen
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.*

/** Production editor actions and encrypted cold reopening, with synthetic local data only. */
@OptIn(ExperimentalTestApi::class)
class MigrationOfflineIconInteractionTest {
    @Test fun independentCredentialSheetMatchesOriginalSelectionAndAddActions() = MigrationInteractionFixture().use { fixture ->
        seed(fixture)
        runDesktopComposeUiTest(width = 440, height = 900) {
            content(fixture, false) {}
            startPassword("Independent layout")
            onNodeWithTag("password_independent_add").performClick()
            await(hasTestTag("independent_picker"))
            waitUntil(timeoutMillis = 15_000) { onAllNodes((hasText("Username") and hasSetTextAction()) and isFocused()).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("independent_picker").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2/2"))
            onNodeWithTag("independent_picker").assertContentDescriptionEquals("Credential 2")
            onNodeWithText("Content added here belongs only to this account.").assertDoesNotExist()
            onNodeWithText("Common Account Info").assertDoesNotExist()
            onNodeWithTag("independent_picker").performClick()
            await(hasTestTag("password_credential_sheet"))
            onNodeWithText("Common Info").assertIsDisplayed()
            onNodeWithTag("independent_choose_1").assertIsSelected()
            onNodeWithTag("independent_remove_0").assertDoesNotExist()
            onNodeWithTag("independent_remove_1").assertExists()
            onNodeWithTag("independent_picker_add").assertTextContains("Add credential").performClick()
            waitUntil(timeoutMillis = 15_000) { onAllNodes(hasTestTag("password_credential_sheet")).fetchSemanticsNodes().isEmpty() }
            onNodeWithTag("independent_picker").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "3/3"))
            onNodeWithTag("independent_picker").performClick()
            await(hasTestTag("independent_choose_common"))
            onNodeWithTag("independent_choose_common").performClick()
            waitUntil(timeoutMillis = 15_000) { onAllNodes(hasTestTag("password_credential_sheet")).fetchSemanticsNodes().isEmpty() }
            onNodeWithTag("independent_picker").assertContentDescriptionEquals("Common Info")
        }
    }

    @Test fun passwordBrandSelectionClearAndAutomaticArtworkSurviveColdReopen() = MigrationInteractionFixture().use { fixture ->
        seed(fixture)
        lateinit var state: VaultAppState
        runDesktopComposeUiTest(width = 1180, height = 800) {
            content(fixture, false) { state = it }
            startPassword("Brand selection")
            onNodeWithTag("url_row_0").performTextInput("https://github.com")
            await(hasTestTag("entry_icon_brand_github"), useUnmergedTree = true)
            chooseBrand("password_editor_icon", "google")
            await(hasTestTag("entry_icon_brand_google"), useUnmergedTree = true)
            onNodeWithTag("password_editor_save").performClick()
            waitUntil(timeoutMillis = 30_000) { !state.isAddDialogOpen && state.entries.size == 1 }
            val selected = coldPassword(fixture)
            assertEquals("SIMPLE_ICON", selected.customIconType); assertEquals("google", selected.customIconValue)
            assertTrue(selected.customIconUpdatedAt > 0)
            await(hasContentDescription("Edit"))
            onNodeWithContentDescription("Edit").performClick()
            onNodeWithTag("password_editor_icon").performClick()
            onNodeWithTag("entry_icon_clear").performClick()
            await(hasTestTag("entry_icon_brand_github"), useUnmergedTree = true)
            onNodeWithTag("password_editor_save").performClick()
            waitUntil(timeoutMillis = 30_000) { !state.isAddDialogOpen && state.entries.single().customIconType == "NONE" }
            val cleared = coldPassword(fixture)
            assertEquals("NONE", cleared.customIconType); assertNull(cleared.customIconValue)
            assertEquals(selected.id, cleared.id)
            assertTrue(cleared.customIconUpdatedAt >= selected.customIconUpdatedAt)
            await(hasTestTag("entry_icon_brand_github"), useUnmergedTree = true)
        }
    }

    @Test fun passwordEmojiRejectsMultipleGlyphsAndParentCancellationKeepsExactVaultBytes() = MigrationInteractionFixture().use { fixture ->
        seed(fixture)
        lateinit var state: VaultAppState
        runDesktopComposeUiTest(width = 1180, height = 800) {
            content(fixture, false) { state = it }
            await(hasContentDescription("Add Password"))
            val before = fixture.vaultFile.readBytes()
            startPassword("Discard Emoji")
            openEmoji()
            onNodeWithTag("emoji_icon_input").performTextInput("🔑🔐")
            onNodeWithTag("emoji_icon_confirm").assertIsNotEnabled()
            onNodeWithTag("emoji_icon_input").performTextReplacement("👨‍👩‍👧")
            onNodeWithTag("emoji_icon_confirm").assertIsEnabled().performClick()
            onNodeWithTag("entry_icon_emoji", useUnmergedTree = true).assertIsDisplayed()
            onNodeWithContentDescription("Back").performClick()
            await(hasContentDescription("Add Password"))
            assertContentEquals(before, fixture.vaultFile.readBytes())
            assertTrue(state.entries.isEmpty())
            startPassword("Keep Emoji")
            openEmoji()
            onNodeWithTag("emoji_icon_input").performTextInput("🧑🏽‍💻")
            onNodeWithTag("emoji_icon_confirm").performClick()
            onNodeWithTag("password_editor_save").performClick()
            waitUntil(timeoutMillis = 30_000) { !state.isAddDialogOpen && state.entries.size == 1 }
            val saved = coldPassword(fixture)
            assertEquals("EMOJI", saved.customIconType); assertEquals("🧑🏽‍💻", saved.customIconValue)
            await(hasTestTag("entry_icon_emoji"), useUnmergedTree = true)
        }
    }

    @Test fun unknownPasswordSlugSurvivesPickerCancellationAndUnrelatedEdit() = MigrationInteractionFixture().use { fixture ->
        seed(fixture, VaultEntry("future", "Future brand", "", "", customIconType = "SIMPLE_ICON", customIconValue = "future-provider-icon", customIconUpdatedAt = 77))
        lateinit var state: VaultAppState
        runDesktopComposeUiTest(width = 1180, height = 800) {
            content(fixture, false) { state = it }
            await(hasContentDescription("Edit"))
            onNodeWithContentDescription("Edit").performClick()
            onNodeWithTag("password_editor_icon").performClick()
            onNodeWithTag("entry_icon_library").performClick()
            onNodeWithTag("brand_icon_search").performTextInput("zz-not-a-brand")
            onNodeWithText("No matching icons found").assertIsDisplayed()
            onNodeWithTag("brand_icon_close").performClick()
            onNode(hasText("Title *") and hasSetTextAction()).performTextReplacement("Renamed future brand")
            onNodeWithTag("password_editor_save").performClick()
            waitUntil(timeoutMillis = 30_000) { !state.isAddDialogOpen && state.entries.single().title == "Renamed future brand" }
            val saved = coldPassword(fixture)
            assertEquals("SIMPLE_ICON", saved.customIconType)
            assertEquals("future-provider-icon", saved.customIconValue)
            assertEquals(77L, saved.customIconUpdatedAt)
        }
    }

    @Test fun authenticatorLibraryAndClearPersistWithoutOfferingEmojiOrInstalledIcons() = MigrationInteractionFixture().use { fixture ->
        seed(fixture)
        lateinit var state: VaultAppState
        runDesktopComposeUiTest(width = 440, height = 900) {
            content(fixture, true) { state = it }
            await(hasContentDescription("Add Authenticator"))
            onNodeWithContentDescription("Add Authenticator").performClick()
            onNodeWithTag("item_editor_title").performTextInput("GitHub")
            onNodeWithTag("item_editor_secret").performTextInput("JBSWY3DPEHPK3PXP")
            await(hasTestTag("entry_icon_brand_github"), useUnmergedTree = true)
            onNodeWithTag("item_editor_icon").performClick()
            onNodeWithTag("entry_icon_emoji_action").assertDoesNotExist()
            onNodeWithTag("entry_icon_favicon").assertDoesNotExist()
            onNodeWithText("Installed apps").assertDoesNotExist()
            onNodeWithTag("entry_icon_library").performClick()
            onNodeWithTag("brand_icon_search").performTextInput("google")
            onNodeWithTag("brand_icon_option_google").performClick()
            await(hasTestTag("entry_icon_brand_google"), useUnmergedTree = true)
            onNodeWithContentDescription("Save").performClick()
            waitUntil(timeoutMillis = 30_000) { !state.isSecondaryEditorOpen && state.secureItems.size == 1 }
            val selected = coldAuthenticator(fixture)
            assertEquals("google", selected.authenticator!!.customIconValue)
            await(hasTestTag("entry_icon_brand_google"), useUnmergedTree = true)
            onNodeWithTag("authenticator_item_actions_${selected.id}").performClick()
            onNodeWithText("Edit").performClick()
            onNodeWithTag("item_editor_icon").performClick()
            onNodeWithTag("entry_icon_clear").performClick()
            await(hasTestTag("entry_icon_brand_github"), useUnmergedTree = true)
            onNodeWithContentDescription("Save").performClick()
            waitUntil(timeoutMillis = 30_000) { !state.isSecondaryEditorOpen && state.secureItems.single().authenticator?.customIconType == "NONE" }
            val cleared = coldAuthenticator(fixture)
            assertEquals(selected.id, cleared.id)
            assertNull(cleared.authenticator!!.customIconValue)
            assertEquals("NONE", cleared.authenticator!!.customIconType)
        }
    }

    @Test fun darkLibrarySearchShowsSelectedArtworkAndDismissDoesNotChooseAnything() {
        var selected: String? = null
        var dismissed = false
        runDesktopComposeUiTest(width = 440, height = 900) {
            setContent { MaterialTheme(colorScheme = darkColorScheme()) { BrandIconPicker("github", { dismissed = true }, { selected = it }) } }
            onNodeWithTag("brand_icon_search").performTextInput("github")
            onNodeWithTag("brand_icon_option_github").assertIsSelected()
            await(hasTestTag("entry_icon_brand_github"), useUnmergedTree = true)
            onNodeWithTag("entry_icon_brand_github", useUnmergedTree = true).assertIsDisplayed().captureToImage()
            onNodeWithTag("brand_icon_close").performClick()
            assertTrue(dismissed); assertNull(selected)
        }
    }

    @Test fun existingManualWebsiteIconActionKeepsItsOriginalCallback() {
        var requested = false
        var selected = false
        runDesktopComposeUiTest(width = 440, height = 900) {
            setContent { MaterialTheme { PasswordIconPicker("NONE", null, true, { requested = true }, {}, { _, _ -> selected = true }) } }
            onNodeWithTag("entry_icon_favicon").performClick()
            assertTrue(requested); assertFalse(selected)
        }
    }

    private fun seed(fixture: MigrationInteractionFixture, entry: VaultEntry? = null) = runBlocking {
        assertIs<VaultCreateResult.Success>(fixture.service.create(MASTER))
        fixture.service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 2, quickSetupCompleted = true, language = "en"))
        if (entry != null) fixture.service.saveEntry(entry, 100)
        fixture.service.lock()
    }

    private fun ComposeUiTest.content(fixture: MigrationInteractionFixture, authenticator: Boolean, publish: (VaultAppState) -> Unit) {
        setContent {
            val state = fixture.rememberState()
            publish(state)
            LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(MASTER) }
            MaterialTheme { if (state.isUnlocked) { if (authenticator) AuthenticatorVaultScreen(state) else PasswordVaultScreen(state) } }
        }
    }

    private fun ComposeUiTest.startPassword(title: String) {
        await(hasContentDescription("Add Password"))
        onNodeWithContentDescription("Add Password").performClick()
        await(hasText("Title *") and hasSetTextAction())
        onNode(hasText("Title *") and hasSetTextAction()).performTextInput(title)
    }

    private fun ComposeUiTest.openEmoji() {
        onNodeWithTag("password_editor_icon").performClick()
        onNodeWithTag("entry_icon_emoji_action").performClick()
    }

    private fun ComposeUiTest.chooseBrand(button: String, slug: String) {
        onNodeWithTag(button).performClick()
        onNodeWithTag("entry_icon_library").performClick()
        onNodeWithTag("brand_icon_search").performTextInput(slug)
        onNodeWithTag("brand_icon_option_$slug").performClick()
    }

    private fun ComposeUiTest.await(matcher: SemanticsMatcher, useUnmergedTree: Boolean = false) =
        waitUntil(timeoutMillis = 30_000) { onAllNodes(matcher, useUnmergedTree = useUnmergedTree).fetchSemanticsNodes().isNotEmpty() }
    private fun coldPassword(fixture: MigrationInteractionFixture): VaultEntry = cold(fixture) { getAll().single() }
    private fun coldAuthenticator(fixture: MigrationInteractionFixture): VaultSecureItem = cold(fixture) { getSecureItems().single() }
    private fun <T> cold(fixture: MigrationInteractionFixture, block: suspend SecureVaultService.() -> T): T = runBlocking {
        val service = fixture.newService()
        try { assertIs<VaultOpenResult.Success>(service.unlock(MASTER)); service.block() } finally { service.close() }
    }

    private companion object {
        const val MASTER = "Offline-Icon-Synthetic-Master-2026!"
    }
}
