package com.monicapass.kmp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.NoOpSensitiveClipboard
import com.monicapass.kmp.platform.SensitiveClipboard
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.platform.LocalDesktopWorkspace
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import com.monicapass.kmp.ui.platform.DesktopLeaveConfirmation
import com.monicapass.kmp.ui.secondary.WalletVaultScreen
import com.monicapass.kmp.ui.secondary.WalletDetailFaceCustomizer
import com.monicapass.kmp.ui.secondary.legacyWalletBlur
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
    @Test fun olderAndroidBlurBlendsTheBackdropAndKeepsOverlayEdgesSharp() =
        runDesktopComposeUiTest(width = 120, height = 80) {
            setContent {
                Box(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxSize().legacyWalletBlur(12.dp)) {
                        Box(Modifier.weight(1f).fillMaxHeight().background(Color.Black))
                        Box(Modifier.weight(1f).fillMaxHeight().background(Color.White))
                    }
                    Box(Modifier.align(Alignment.Center).size(12.dp).background(Color.Red))
                }
            }
            val pixels = onRoot().captureToImage().toPixelMap()
            assertTrue(pixels[59, 20].red in .1f.. .49f)
            assertTrue(pixels[60, 20].red in .51f.. .9f)
            assertEquals(Color.Black.toArgb(), pixels[20, 20].toArgb())
            assertEquals(Color.White.toArgb(), pixels[100, 20].toArgb())
            assertEquals(Color.Red.toArgb(), pixels[54, 40].toArgb())
            assertTrue(pixels[53, 40].red < .5f)
        }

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

    @Test fun splitWalletShowsMatchedAndCustomFacesWithPrivateFieldsMasked() {
        val cards = listOf(
            VaultSecureItem("bank", VaultSecureItemType.BANK_CARD, "Travel rewards", isFavorite = true,
                bankCard = VaultBankCardData("4111111111111234", "ALEX MORGAN", "09", "2032", cvv = "742", bankName = "North Bank")),
            VaultSecureItem("pass", VaultSecureItemType.DOCUMENT, "Coastal Express",
                document = VaultDocumentData(VaultDocumentType.OTHER, "SYNTHETIC-2058", "Alex Morgan",
                    issuedBy = "Pacific Rail", walletTemplate = "TRAVEL", walletFields = mapOf("serviceNumber" to "G 218"))),
            VaultSecureItem("address", VaultSecureItemType.BILLING_ADDRESS, "Home",
                billingAddress = VaultBillingAddressData(fullName = "Alex Morgan", streetAddress = "42 Garden Lane",
                    city = "Seattle", country = "US", postalCode = "98101")),
            VaultSecureItem("private", VaultSecureItemType.BANK_CARD, "Private title",
                bankCard = VaultBankCardData("4111111111118855", "Private holder", "05", "2035",
                    cardFace = VaultCardFaceConfig("", layout = VaultCardFaceLayout.TICKET,
                        displayMode = VaultCardFaceDisplayMode.HIDDEN))),
        )
        withWallet(cards = cards) { state, _, _ ->
            val inList = hasAnyAncestor(hasTestTag("desktop_master_list"))
            for (item in cards) {
                val face = onNodeWithTag("wallet-list-face-" + item.id, useUnmergedTree = true)
                val bounds = face.assertIsDisplayed().getUnclippedBoundsInRoot()
                val faceWidth = bounds.right - bounds.left
                assertTrue(faceWidth > 300.dp)
                assertEquals(WALLET_CARD_ASPECT_RATIO, faceWidth / (bounds.bottom - bounds.top), .02f)
            }
            onNodeWithTag("wallet-tail-bank", useUnmergedTree = true).assertTextEquals("•••• 1234")
            onNodeWithText("Pacific Rail", useUnmergedTree = true).assertIsDisplayed()
            onNodeWithText("42 Garden Lane", useUnmergedTree = true).assertIsDisplayed()
            for (value in listOf("4111111111111234", "742", "SYNTHETIC-2058", "Private title", "Private holder", "8855")) {
                onNode(hasText(value, substring = true) and inList, useUnmergedTree = true).assertDoesNotExist()
            }
            onNode(hasText("Coastal Express") and inList).performMouseInput { click() }
            waitUntil(timeoutMillis = 15_000) { state.secondaryDetailItemId == "pass" }
            onNode(hasText("Coastal Express") and inList).assertIsSelected()
            saveScreenshot("wallet-mixed-list")
            onNode(hasText("Travel rewards") and inList).performMultiModalInput {
                key { keyDown(androidx.compose.ui.input.key.Key.CtrlLeft) }
                mouse { click() }
                key { keyUp(androidx.compose.ui.input.key.Key.CtrlLeft) }
            }
            onNodeWithTag("wallet_drag_bank", useUnmergedTree = true).assertIsDisplayed()
            onNode(hasText("Travel rewards") and inList).assertIsSelected()
            onNode(hasText("Coastal Express") and inList).assertIsNotSelected()
            saveScreenshot("wallet-mixed-selection")
        }
    }

    @Test fun detailPromotesCompletePassFieldsAndKeepsTheOtherValuesOnce() {
        val trip = VaultDocumentData(VaultDocumentType.OTHER, "REF-203", "Alex Morgan",
            expiryDate = "2001.2.3", walletTemplate = "TRAVEL",
            walletFields = mapOf("origin" to "Seattle", "destination" to "Portland", "gate" to "B12", "seat" to "16C"))
        val documents = mapOf(
            "train" to trip,
            "flight" to trip.copy(walletFields = trip.walletFields - "destination"),
            "rewards" to trip.copy(walletTemplate = "REWARDS", walletFields = mapOf("tier" to "Gold", "points" to "1800")),
            "member" to trip.copy(walletTemplate = "MEMBERSHIP", walletFields = mapOf("tier" to "Silver")),
            "future" to trip.copy(walletTemplate = "FUTURE", walletFields = mapOf("zone" to "North")),
            "id" to trip.copy(walletTemplate = "", issuedDate = "1999-12-01", expiryDate = "", walletFields = emptyMap()),
        )
        withWallet(viewport = 1560, cards = documents.map { (id, doc) ->
            VaultSecureItem(id, VaultSecureItemType.DOCUMENT, id.replaceFirstChar(Char::uppercase), document = doc)
        }) { state, _, _ ->
            val detail = hasAnyAncestor(hasTestTag("desktop_master_detail"))
            val value = hasTestTag("sensitive_field_value") and detail
            fun checkFields(id: String, vararg expected: String) {
                runOnIdle { state.openSecondaryDetail(id) }
                waitForIdle()
                expected.forEachIndexed { index, text ->
                    onAllNodes(value)[index + 1].assertTextEquals(text)
                    onAllNodes(value and hasText(text)).assertCountEquals(1)
                }
            }
            checkFields("train", "Seattle", "Portland", "Alex Morgan", "B12", "16C", "2001.2.3")
            onNode(detail and hasText("Expired")).assertExists()
            saveScreenshot("wallet-trip-fields")
            checkFields("flight", "B12", "16C", "Alex Morgan", "Seattle", "2001.2.3")
            checkFields("rewards", "1800", "2001.2.3", "Alex Morgan", "Gold")
            checkFields("member", "Silver", "2001.2.3", "Alex Morgan")
            checkFields("future", "2001.2.3", "Alex Morgan", "North")
            onNode(detail and hasText("zone")).assertExists()
            onAllNodes(value and hasText("REF-203")).assertCountEquals(0)
            checkFields("id", "Alex Morgan", "1999-12-01")
        }
    }

    @Test fun bankDetailsUseSavedOrderAndCombineValidFrom() {
        val card = VaultSecureItem("bank", VaultSecureItemType.BANK_CARD, "Travel rewards", notes = "Travel only",
            bankCard = VaultBankCardData("4111111111111234", "Alex Morgan", "09", "2032", cvv = "742",
                validFromMonth = "10", validFromYear = "2023", billingAddress = "Harbor Lane",
                editorSectionOrder = listOf("notes", "future", "notes", "extended", "billing")))
        withWallet(cards = listOf(card)) { state, _, _ ->
            runOnIdle { state.openSecondaryDetail(card.id) }
            waitForIdle()
            val fields = onAllNodes(hasTestTag("sensitive_field_value") and hasAnyAncestor(hasTestTag("desktop_master_detail")))
            fields.assertCountEquals(7)
            fields[1].assertTextEquals("09/2032")
            fields[3].assertTextEquals("Alex Morgan")
            fields[4].assertTextEquals("Travel only")
            fields[5].assertTextEquals("10/2023")
            fields[6].assertTextEquals("Harbor Lane")
            saveScreenshot("wallet-bank-fields")
            fields[6].performScrollTo().assertIsDisplayed()
        }
    }

    @Test fun detailCopiesOriginalNumbersAndFormattedAddressesWithoutRevealingProtectedFields() {
        val copied = mutableListOf<String>()
        val clipboard = object : SensitiveClipboard {
            override suspend fun copySensitive(text: String, expiresAfterMillis: Long) { copied.add(text) }
            override fun clearOwned() = Unit
            override fun close() = Unit
        }
        val raw = """{"streetAddress":"Harbor Lane","district":"West","city":"Town","extra":"opaque"}"""
        val bank = VaultSecureItem("bank", VaultSecureItemType.BANK_CARD, "Bank", notes = "Line one\nLine two",
            bankCard = VaultBankCardData("4111111111111234", "", "", "", billingAddress = raw,
                customFields = listOf(VaultSecureField("Code", "First"), VaultSecureField("Code", "Second", VaultSecureFieldType.HIDDEN))))
        val account = VaultSecureItem("payment", VaultSecureItemType.PAYMENT_ACCOUNT, "Account",
            paymentAccount = VaultPaymentAccountData(provider = "Example", accountId = "Synthetic", billingAddress = raw))
        withWallet(cards = listOf(bank, account), clipboard = clipboard) { state, _, _ ->
            val detail = hasAnyAncestor(hasTestTag("desktop_master_detail"))
            runOnIdle { state.openSecondaryDetail(bank.id) }
            waitForIdle()
            val actions = onAllNodes(detail and hasContentDescription("Copy"))
            actions.assertCountEquals(5)
            actions[4].performScrollTo().assertIsDisplayed()
            saveScreenshot("wallet-custom-fields")
            for (index in 0..4) {
                actions[index].performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            }
            onNode(detail and hasText("Second")).assertDoesNotExist()
            onNode(detail and hasText("4111 1111 1111 1234")).assertDoesNotExist()
            runOnIdle { state.openSecondaryDetail(account.id) }
            waitForIdle()
            onNode(detail and hasContentDescription("Copy Billing Address"))
                .performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
            runOnIdle {
                val address = "Harbor Lane\nWest, Town"
                assertEquals(listOf("4111111111111234", address, "First", "Second", bank.notes, address), copied)
            }
        }
    }

    @Test fun cardAndNumberShareTheFirstRowOnlyWhenThePaneIsWide() = withWallet(viewport = 1560) { state, _, width ->
        runOnIdle { state.openSecondaryDetail("alpha") }
        val face = onNodeWithTag("wallet-bank-face")
        val number = onAllNodes(hasTestTag("sensitive_field_value") and hasAnyAncestor(hasTestTag("desktop_master_detail")))[0]
        number.assertIsDisplayed()
        assertTrue(number.getUnclippedBoundsInRoot().left >= face.getUnclippedBoundsInRoot().right)
        assertTrue(number.getUnclippedBoundsInRoot().top < face.getUnclippedBoundsInRoot().bottom)
        onNodeWithText("4111 1111 1111 1111").assertDoesNotExist()
        saveScreenshot("wallet-wide-detail")
        runOnIdle { width.value = 980.dp }
        number.assertIsDisplayed()
        assertTrue(number.getUnclippedBoundsInRoot().top >= face.getUnclippedBoundsInRoot().bottom)
        onNodeWithText("4111 1111 1111 1111").assertDoesNotExist()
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

    @Test fun savingFaceKeepsOtherEditsOnlyInTheDraft() = withWallet { state, fixture, _ ->
        onNode(hasText("Split Alpha") and hasClickAction()).performMouseInput { doubleClick() }
        waitUntil(timeoutMillis = 15_000) { state.isSecondaryEditorOpen }
        field("Card Name").performTextReplacement("Pending name")
        onNodeWithTag("wallet_editor_card_face").assertIsDisplayed().performClick()
        onNodeWithTag("wallet_face_tab_info").performClick()
        onNodeWithContentDescription("Hide all card information").performScrollTo().performClick()
        onNode(hasText("Save") and hasAnyAncestor(isDialog())).performClick()
        waitUntil(timeoutMillis = 15_000) { !state.editorSaveBusy && state.secureItems.single { it.id == "alpha" }.bankCard?.cardFace != null }
        onNode(isDialog()).assertDoesNotExist()
        field("Card Name").assertTextContains("Pending name")
        val cold = fixture.newService()
        try { runBlocking {
            assertIs<VaultOpenResult.Success>(cold.unlock(MASTER))
            val card = cold.getSecureItems().single { it.id == "alpha" }
            assertEquals("Split Alpha", card.title)
            assertEquals(VaultCardFaceDisplayMode.HIDDEN, card.bankCard?.cardFace?.displayMode)
        } } finally { cold.close() }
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

    @Test fun narrowPosterAndStackPreviewRespectTheSelectedVisibility() {
        val item = VaultSecureItem("poster", VaultSecureItemType.BANK_CARD, "储蓄卡",
            bankCard = VaultBankCardData("4111111111116931", "陈小明", "09", "29", bankName = "示例银行"))
        MigrationInteractionFixture().use { fixture ->
            runDesktopComposeUiTest(width = 360, height = 800) {
                setContent {
                    val state = fixture.rememberState()
                    MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme(VaultThemeMode.DARK) {
                        WalletDetailFaceCustomizer(item, state, {})
                    } }
                }
                onNodeWithTag("wallet_template_2").performScrollTo().performClick()
                onNodeWithTag("wallet_template_2").assertIsSelected()
                onNodeWithText("自动匹配卡面").performScrollTo().performClick()
                onNodeWithText("自动匹配卡面").assertIsOn()
                onNodeWithTag("wallet_face_tab_info").performClick()
                onNodeWithText("数字海报").performScrollTo().performClick()
                val preview = hasAnyAncestor(hasTestTag("wallet_face_preview"))
                onNode(hasText("6931") and preview, useUnmergedTree = true).assertIsDisplayed()
                onNode(hasText("陈小明") and preview, useUnmergedTree = true).assertIsDisplayed()
                onNodeWithText("侧边栏").assertIsDisplayed()
                onNodeWithText("保存").assertIsDisplayed()
                onNode(isDialog()).capturePageDesign("wallet-poster-zh-narrow")
                onNodeWithText("仅卡号").performScrollTo().performClick()
                onNodeWithTag("wallet_face_stack_preview").performClick()
                onNode(hasText("6931", substring = true) and preview, useUnmergedTree = true).assertIsDisplayed()
                onNodeWithText("4111111111116931", substring = true, useUnmergedTree = true).assertDoesNotExist()
                onNodeWithText("陈小明", useUnmergedTree = true).assertDoesNotExist()
                onNodeWithText("示例银行", useUnmergedTree = true).assertDoesNotExist()
                onNodeWithText("储蓄卡", useUnmergedTree = true).assertDoesNotExist()
                onNodeWithTag("wallet_face_preview").capturePageDesign("wallet-stack-number-only")
            }
        }
    }

    @Test fun cardLayoutAndEffectsRoundTripAndHiddenPreviewRevealsNoFields() = withWallet { state, fixture, _ ->
        runOnIdle { state.openSecondaryDetail("alpha") }
        val inList = hasAnyAncestor(hasTestTag("desktop_master_list"))
        onNode(hasTestTag("wallet-tail-alpha") and inList, useUnmergedTree = true)
            .assertIsDisplayed().assertTextContains("1111", substring = true)
        onNode(hasText("4111111111111111", substring = true) and inList, useUnmergedTree = true).assertDoesNotExist()
        onRoot().capturePageDesign("wallet-list-detail")
        onNodeWithTag("wallet-bank-face").performClick()
        val preview = hasAnyAncestor(hasTestTag("wallet_face_preview"))
        onNodeWithTag("wallet_template_0").performScrollTo().performClick()
        onNodeWithText("Match card design automatically").performScrollTo().assertIsOff().performClick()
        onNodeWithTag("wallet_face_tab_info").performClick()
        for (layout in listOf("Bank card", "Brand", "Ticket", "Badge", "Sidebar", "Poster")) {
            onNodeWithText(layout).performScrollTo().performClick()
            onNode(hasText("Split Alpha") and preview, useUnmergedTree = true).assertIsDisplayed()
            if (layout == "Ticket") {
                onAllNodes(hasText("11") and preview, useUnmergedTree = true).assertCountEquals(2)
            } else {
                onNode(hasText("1111", substring = true) and preview, useUnmergedTree = true).assertIsDisplayed()
            }
            onNode(hasText("4111111111111111", substring = true) and preview, useUnmergedTree = true).assertDoesNotExist()
            if (layout == "Poster") {
                // Both pairs read 11. A shared font-cache entry makes their ink coverage identical.
                val pixels = onNode(hasText("1111") and preview, useUnmergedTree = true).captureToImage().toPixelMap()
                var thin = 0
                var heavy = 0
                for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
                    val pixel = pixels[x, y]
                    if (pixel.red > .9f && pixel.green > .85f) thin++
                    if (pixel.red > .9f && pixel.green < .75f && pixel.blue > .9f) heavy++
                }
                assertTrue(thin > 0 && heavy > thin * 1.5f, "Poster ink coverage: $thin / $heavy")
            }
            onNodeWithTag("wallet_face_preview").capturePageDesign("wallet-layout-" + layout.lowercase().replace(' ', '-'))
        }
        onNodeWithTag("wallet_face_tab_effects").performClick()
        onNode(isDialog()).capturePageDesign("wallet-background-effects")
        onNodeWithContentDescription("Brightness").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(85f) }
        onNodeWithContentDescription("Gaussian blur").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(40f) }
        onNodeWithTag("wallet_face_tab_info").performClick()
        onNodeWithContentDescription("Font weight").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(800f) }
        onNodeWithContentDescription("Character width").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(115f) }
        onNode(hasText("1111") and preview, useUnmergedTree = true).assertExists()
        onNode(isDialog()).capturePageDesign("wallet-poster-effects")
        onNodeWithText("Cardholder Name").performScrollTo().assertIsOn().performClick()
        onNode(hasText("SYNTHETIC") and preview, useUnmergedTree = true).assertDoesNotExist()
        onNodeWithContentDescription("Hide all card information").performScrollTo().performClick()
        onNode(hasText("Split Alpha") and preview, useUnmergedTree = true).assertDoesNotExist()
        onNode(hasText("1111", substring = true) and preview, useUnmergedTree = true).assertDoesNotExist()
        onNode(hasText("Save") and hasAnyAncestor(isDialog())).performClick()
        waitUntil(timeoutMillis = 15_000) { !state.editorSaveBusy && state.secureItems.single { it.id == "alpha" }.bankCard?.cardFace != null }
        onNode(isDialog()).assertDoesNotExist()
        val cold = fixture.newService()
        try { runBlocking {
            assertIs<VaultOpenResult.Success>(cold.unlock(MASTER))
            val item = cold.getSecureItems().single { it.id == "alpha" }
            val face = assertNotNull(item.bankCard?.cardFace)
            assertEquals(VaultCardFaceLayout.POSTER, face.layout)
            assertEquals(VaultCardFaceDisplayMode.HIDDEN, face.displayMode)
            assertEquals(85, face.brightness)
            assertEquals(40, face.blur)
            assertEquals(800, face.fontWeight)
            assertEquals(115, face.fontWidth)
            assertTrue(face.autoMatch)
            assertTrue(face.hideFooterStart)
            assertEquals("Transit", face.template)
            assertTrue(item.attachments.isEmpty())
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

    private fun withWallet(
        viewport: Int = 1100,
        cards: List<VaultSecureItem>? = null,
        clipboard: SensitiveClipboard = NoOpSensitiveClipboard,
        body: ComposeUiTest.(VaultAppState, MigrationInteractionFixture, MutableState<androidx.compose.ui.unit.Dp>) -> Unit,
    ) {
        MigrationInteractionFixture().use { fixture ->
            runBlocking {
                assertIs<VaultCreateResult.Success>(fixture.service.create(MASTER))
                val items = cards ?: listOf("alpha" to "Split Alpha", "beta" to "Split Beta").map { (id, title) ->
                    VaultSecureItem(id, VaultSecureItemType.BANK_CARD, title,
                        bankCard = VaultBankCardData("4111111111111111", "SYNTHETIC", "12", "2030"))
                }
                items.forEach { fixture.service.saveSecureItem(it, 1) }
                if (cards != null) fixture.service.saveUiPreferences(VaultUiPreferences(
                    defaultsVersion = 5, quickSetupCompleted = true, walletItemOrder = cards.map { it.id },
                ))
                fixture.service.lock()
            }
            runDesktopComposeUiTest(width = viewport, height = 1000) {
                lateinit var state: VaultAppState
                val width = mutableStateOf(viewport.dp)
                setContent {
                    state = fixture.rememberState()
                    state.desktopWorkspace.enabled = true
                    LaunchedEffect(state.isInitialized) { if (state.isInitialized) { state.unlock(MASTER); state.selectDestination(VaultDestination.WALLET) } }
                    CompositionLocalProvider(LocalDesktopWorkspace provides state.desktopWorkspace, LocalSensitiveClipboard provides clipboard) {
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
