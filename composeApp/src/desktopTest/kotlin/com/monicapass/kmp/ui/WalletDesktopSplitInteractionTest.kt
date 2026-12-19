package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.platform.LocalDesktopWorkspace
import com.monicapass.kmp.ui.platform.DesktopLeaveConfirmation
import com.monicapass.kmp.ui.secondary.WalletVaultScreen
import com.monicapass.kmp.vault.VaultCreateResult
import com.monicapass.kmp.vault.VaultOpenResult
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class WalletDesktopSplitInteractionTest {
    @Test fun wideUnselectedWalletReservesDetailPane() = withWallet { state, fixture, width ->
        onNodeWithTag("desktop_master_list").assertIsDisplayed()
        onNodeWithTag("desktop_master_detail").assertIsDisplayed()
        onNodeWithTag("desktop_split_handle").assertIsDisplayed()
        assertTrue(onNodeWithTag("desktop_master_list").fetchSemanticsNode().boundsInRoot.width <= 520f)
        saveScreenshot("wallet-wide-unselected")
        val before = fixture.vaultFile.readBytes()
        runOnIdle { width.value = 700.dp }
        onNodeWithTag("desktop_master_detail").assertDoesNotExist()
        onNodeWithTag("desktop_split_handle").assertDoesNotExist()
        onNodeWithText("Split Alpha").assertIsDisplayed()
        assertContentEquals(before, fixture.vaultFile.readBytes())
    }

    @Test fun pointerEditKeepsListAndResizeKeepsDraft() = withWallet { state, fixture, width ->
        onNode(hasText("Split Alpha") and hasClickAction()).performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 15_000) { state.isSecondaryEditorOpen }
        onNodeWithTag("desktop_master_list").assertIsDisplayed()
        onNodeWithTag("desktop_master_detail").assertIsDisplayed()
        field("Card Name").performTextReplacement("Unsaved split card")
        val bar = onNodeWithTag("wallet-toolbar").getUnclippedBoundsInRoot()
        val search = onNodeWithTag("topbar-search-input").getUnclippedBoundsInRoot()
        val detail = onNodeWithTag("desktop_master_detail").getUnclippedBoundsInRoot()
        val header = onNodeWithTag("desktop-detail-toolbar").getUnclippedBoundsInRoot()
        assertTrue(bar.right <= detail.left && header.left == detail.left && header.right == detail.right)
        assertTrue(bar.top == header.top && bar.bottom == header.bottom)
        saveScreenshot("wallet-wide-editor")
        val before = fixture.vaultFile.readBytes()
        onNodeWithTag("desktop_split_handle").performMouseInput {
            moveTo(center); press(); moveBy(Offset(80f, 0f), delayMillis = 120); release()
        }
        val resizedSearch = onNodeWithTag("topbar-search-input").getUnclippedBoundsInRoot()
        assertTrue(resizedSearch.right > search.right && resizedSearch.top == search.top)
        assertTrue(resizedSearch.right <= onNodeWithTag("desktop_master_list").getUnclippedBoundsInRoot().right)
        field("Card Name").assertTextContains("Unsaved split card")
        runOnIdle { width.value = 700.dp }
        onNodeWithTag("desktop_master_list").assertDoesNotExist()
        field("Card Name").assertTextContains("Unsaved split card")
        runOnIdle { width.value = 1100.dp }
        onNodeWithTag("desktop_master_list").assertIsDisplayed()
        field("Card Name").assertTextContains("Unsaved split card")
        assertContentEquals(before, fixture.vaultFile.readBytes())
    }

    @Test fun switchingFromDirtyEditorRequiresCancelOrDiscard() = withWallet { state, fixture, _ ->
        onNode(hasText("Split Alpha") and hasClickAction()).performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 15_000) { state.isSecondaryEditorOpen }
        field("Card Name").performTextReplacement("Unsaved split card")
        val before = fixture.vaultFile.readBytes()
        onNode(hasText("Split Beta") and hasClickAction()).performMouseInput { click() }
        waitUntil(timeoutMillis = 15_000) { state.desktopWorkspace.leaveConfirmationVisible }
        onNodeWithText("Discard unsaved changes?").assertIsDisplayed()
        onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        field("Card Name").assertTextContains("Unsaved split card")
        assertEquals("alpha", state.secondaryEditorItemId)
        onNode(hasText("Split Beta") and hasClickAction()).performMouseInput { click() }
        waitUntil(timeoutMillis = 15_000) { state.desktopWorkspace.leaveConfirmationVisible }
        onNodeWithText("Discard and continue").performClick()
        waitUntil(timeoutMillis = 15_000) { state.secondaryDetailItemId == "beta" }
        assertFalse(state.isSecondaryEditorOpen)
        onNodeWithTag("desktop_master_list").assertIsDisplayed()
        assertContentEquals(before, fixture.vaultFile.readBytes())
    }

    @Test fun savingInRightPanePersistsCardAndKeepsList() = withWallet { state, fixture, _ ->
        onNode(hasText("Split Alpha") and hasClickAction()).performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 15_000) { state.isSecondaryEditorOpen }
        field("Card Name").performTextReplacement("Saved split card")
        onNodeWithContentDescription("Save").performClick()
        waitUntil(timeoutMillis = 15_000) { !state.isSecondaryEditorOpen && !state.editorSaveBusy }
        onNodeWithTag("desktop_master_list").assertIsDisplayed()
        onNodeWithTag("desktop_master_detail").assertIsDisplayed()
        val cold = fixture.newService()
        try { runBlocking {
            assertIs<VaultOpenResult.Success>(cold.unlock(MASTER))
            assertEquals("Saved split card", cold.getSecureItems().single { it.id == "alpha" }.title)
        } } finally { cold.close() }
    }

    @Test fun rightClickFavoriteCannotOverwriteDirtyEditor() = withWallet { state, fixture, _ ->
        onNode(hasText("Split Alpha") and hasClickAction()).performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 15_000) { state.isSecondaryEditorOpen }
        field("Card Name").performTextReplacement("Unsaved split card")
        val before = fixture.vaultFile.readBytes()
        fun favorite() {
            onNode(hasText("Split Alpha") and hasClickAction()).performMouseInput { rightClick() }
            onNode(hasText("Favorite") and hasAnyAncestor(isPopup())).performClick()
        }
        favorite()
        onNodeWithText("Discard unsaved changes?").assertIsDisplayed()
        onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        field("Card Name").assertTextContains("Unsaved split card")
        assertContentEquals(before, fixture.vaultFile.readBytes())
        favorite()
        onNodeWithText("Discard and continue").performClick()
        waitUntil(timeoutMillis = 15_000) { !state.isSecondaryEditorOpen && state.secureItems.single { it.id == "alpha" }.isFavorite }
        val cold = fixture.newService()
        try { runBlocking {
            assertIs<VaultOpenResult.Success>(cold.unlock(MASTER))
            val card = cold.getSecureItems().single { it.id == "alpha" }
            assertTrue(card.isFavorite)
            assertEquals("Split Alpha", card.title)
        } } finally { cold.close() }
    }

    private fun ComposeUiTest.field(label: String) = onNode(hasText(label) and hasSetTextAction())

    private fun ComposeUiTest.saveScreenshot(name: String) {
        val bitmap = onRoot().captureToImage()
        val pixels = bitmap.toPixelMap()
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) image.setRGB(x, y, pixels[x,y].toArgb())
        val directory = File(System.getProperty("monica.kmp.uiEvidenceDir"), "wallet-split-20261123").apply { mkdirs() }
        ImageIO.write(image, "png", File(directory, "$name.png"))
    }

    private fun withWallet(body: ComposeUiTest.(VaultAppState, MigrationInteractionFixture, MutableState<androidx.compose.ui.unit.Dp>) -> Unit) {
        MigrationInteractionFixture().use { fixture ->
            runBlocking {
                assertIs<VaultCreateResult.Success>(fixture.service.create(MASTER))
                listOf("alpha" to "Split Alpha", "beta" to "Split Beta").forEach { (id, title) ->
                    fixture.service.saveSecureItem(VaultSecureItem(id, VaultSecureItemType.BANK_CARD, title,
                        bankCard = VaultBankCardData("4111111111111111", "SYNTHETIC", "12", "2030")), 1)
                }
                fixture.service.lock()
            }
            runDesktopComposeUiTest(width = 1100, height = 1000) {
                lateinit var state: VaultAppState
                val width = mutableStateOf(1100.dp)
                setContent {
                    state = fixture.rememberState()
                    state.desktopWorkspace.enabled = true
                    LaunchedEffect(state.isInitialized) { if (state.isInitialized) { state.unlock(MASTER); state.selectDestination(VaultDestination.WALLET) } }
                    CompositionLocalProvider(LocalDesktopWorkspace provides state.desktopWorkspace) {
                        MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                            Box(Modifier.width(width.value).fillMaxHeight()) { if (state.isUnlocked) WalletVaultScreen(state) }
                            if (state.desktopWorkspace.leaveConfirmationVisible) DesktopLeaveConfirmation(state.desktopWorkspace)
                        } }
                    }
                }
                waitUntil(timeoutMillis = 15_000) { state.isUnlocked && !state.isBusy }
                waitForIdle()
                body(state, fixture, width)
            }
        }
    }

    companion object { private const val MASTER = "Synthetic-Wallet-Split-Master!" }
}
