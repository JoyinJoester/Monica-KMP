package com.monicapass.kmp.platform.globalfill

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.ui.capturePageDesign
import org.junit.Test
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class GlobalFillPickerInteractionTest {
    private val account = GlobalFillAccount("synthetic", "Synthetic account", "example.invalid", true, true, true)

    @Test fun sourceAndPinyinDisambiguateMatchingNamesAndLockClearsResults() = runDesktopComposeUiTest(width = 480, height = 780) {
        var unlocked by mutableStateOf(true)
        val personal = account.copy(title = "中国银行")
        val team = personal.copy(id = "team", sourceName = "Team Vault")
        setContent { MaterialTheme {
            GlobalFillPicker(unlocked, listOf(personal, team), null, false, true, true, "Ctrl+Alt+Space",
                onFill = { _, _, _ -> fail("Search must not fill") }, onUnlock = {}, onShortcut = {}, onDismiss = {})
        } }
        onNodeWithText("Team Vault").assertIsDisplayed()
        onNodeWithTag("global_fill_search").performTextReplacement("=vault:“Team Vault” =title:银行 zg")
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("global_fill_account_team").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("global_fill_account_synthetic").assertDoesNotExist()
        onNodeWithTag("global_fill_account_team").performClick().assertIsSelected()
        onRoot().capturePageDesign("quick-fill-vault-search")
        runOnIdle { unlocked = false }
        onNodeWithText("Team Vault").assertDoesNotExist()
        onNodeWithTag("global_fill_account_team").assertDoesNotExist()
        runOnIdle { unlocked = true }
        onNodeWithTag("global_fill_account_synthetic").assertIsDisplayed()
        onNodeWithTag("global_fill_account_team").assertIsNotSelected()
    }

    @Test fun filteringAndArrowNavigationNeverCarryConsentOrSendFields() = runDesktopComposeUiTest(width = 500, height = 820) {
        var fills = 0
        val other = account.copy(id = "other", title = "Team calendar", website = "work.invalid")
        setContent { MaterialTheme {
            GlobalFillPicker(true, listOf(account, other), "Synthetic target", false, true, true, "Ctrl+Alt+Space",
                onFill = { _, _, _ -> fills++ }, onUnlock = {}, onShortcut = {}, onDismiss = {})
        } }
        val search = onNodeWithTag("global_fill_search").assertIsFocused()
        search.performKeyInput { pressKey(Key.DirectionDown) }
        onNodeWithTag("global_fill_account_synthetic").assertIsSelected()
        onNodeWithTag("global_fill_allow_keyboard").performClick().assertIsOn()
        search.performClick().performKeyInput { pressKey(Key.DirectionDown) }
        onNodeWithTag("global_fill_account_other").assertIsSelected()
        onNodeWithTag("global_fill_allow_keyboard").assertIsOff()
        onNodeWithTag("global_fill_password").assertIsNotEnabled()
        onRoot().capturePageDesign("quick-fill-selected")
        search.performTextReplacement("  Synthetic  example ")
        onNodeWithTag("global_fill_account_synthetic").assertIsDisplayed()
        onNodeWithTag("global_fill_account_other").assertDoesNotExist()
        onNodeWithTag("global_fill_login").assertDoesNotExist()
        search.performTextReplacement("no-match")
        onNodeWithTag("global_fill_empty").assertIsDisplayed()
        onNodeWithContentDescription("Clear search").performClick()
        onNodeWithTag("global_fill_account_other").assertIsNotSelected()
        onNodeWithTag("global_fill_password").assertDoesNotExist()
        assertEquals(0, fills)
    }

    @Test fun placementSwitchesEnableOnlyFloatingTitleDraggingWithoutSendingAField() = runDesktopComposeUiTest(width = 440, height = 720) {
        var placement by androidx.compose.runtime.mutableStateOf(com.monicapass.kmp.platform.DesktopFillPlacement.FIXED)
        var drag = androidx.compose.ui.geometry.Offset.Zero
        var fills = 0
        setContent { MaterialTheme {
            GlobalFillPicker(true, listOf(account), null, false, false, false, "Ctrl+Alt+Space",
                onFill = { _, _, _ -> fills++ }, onUnlock = {}, onShortcut = {}, onDismiss = {},
                placement = placement, onPlacementChange = { placement = it }, onDrag = { drag += it })
        } }
        fun dragTitle() = onNodeWithTag("global_fill_drag_handle").performMouseInput {
            moveTo(center); press(); moveBy(androidx.compose.ui.geometry.Offset(50f, 30f)); release()
        }
        dragTitle()
        assertEquals(androidx.compose.ui.geometry.Offset.Zero, drag)
        onNodeWithTag("global_fill_shortcut_input").assertDoesNotExist()
        onNodeWithTag("global_fill_placement_toggle").assertIsDisplayed().assertIsOff().performClick()
        onNodeWithTag("global_fill_placement_toggle").assertIsOn()
        onNodeWithTag("global_fill_search").assertIsDisplayed()
        assertEquals(com.monicapass.kmp.platform.DesktopFillPlacement.FLOATING, placement)
        dragTitle()
        assertTrue(drag.x > 0 && drag.y > 0)
        onNodeWithTag("global_fill_placement_toggle").performClick()
        onNodeWithTag("global_fill_placement_toggle").assertIsOff()
        onNodeWithTag("global_fill_settings").performClick()
        onNodeWithTag("global_fill_shortcut_input").assertIsDisplayed()
        onNodeWithTag("global_fill_placement_FLOATING").assertDoesNotExist()
        onNodeWithTag("global_fill_placement_FIXED").assertDoesNotExist()
        val before = drag
        dragTitle()
        assertEquals(before, drag)
        assertEquals(0, fills)
    }

    @Test fun constrainedHeightWithScaledContentKeepsConsentAndEveryFieldReachable() = runDesktopComposeUiTest(width = 528, height = 600) {
        val fills = mutableListOf<Pair<GlobalFillField, Boolean>>()
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1.2f, 1.3f)) { MaterialTheme {
                GlobalFillPicker(true, listOf(account), "Synthetic target", false, true, true, "Ctrl+Alt+Space",
                    message = GlobalFillMessage.PARTIAL,
                    onFill = { _, field, keyboard -> fills += field to keyboard },
                    onUnlock = {}, onShortcut = {}, onDismiss = {})
            } }
        }
        onNodeWithTag("global_fill_account_synthetic").assertIsDisplayed().performClick()
        assertTrue(fills.isEmpty())
        onNodeWithTag("global_fill_allow_keyboard").performScrollTo().assertIsDisplayed().performClick()
        onNodeWithTag("global_fill_password").performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        onNodeWithTag("global_fill_otp").performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        assertEquals(listOf(GlobalFillField.PASSWORD to true, GlobalFillField.OTP to true), fills)
        onNodeWithTag("global_fill_search").performScrollTo().assertIsDisplayed()
    }

    @Test fun escapeFromTheFocusedSearchClosesThePickerOnceWithoutSendingAnyField() = runComposeUiTest {
        val visible = mutableStateOf(true)
        var dismissals = 0
        var fills = 0
        setContent { MaterialTheme {
            if (visible.value) GlobalFillPicker(true, listOf(account), "Synthetic target", true, false, true, "Ctrl+Alt+Space",
                onFill = { _, _, _ -> fills++ }, onUnlock = {}, onShortcut = {},
                onDismiss = { dismissals++; visible.value = false })
        } }
        onNodeWithTag("global_fill_account_synthetic").performClick()
        onNodeWithTag("global_fill_password").assertIsEnabled()
        onNodeWithTag("global_fill_search").performClick().performKeyInput {
            keyDown(Key.Escape); keyUp(Key.Escape)
        }
        onNodeWithTag("global_fill_picker").assertDoesNotExist()
        assertEquals(1, dismissals)
        assertEquals(0, fills)
    }

    @Test fun lockedPickerShowsNormalUnlockAndNoAccountOrCredentialSelection() = runComposeUiTest {
        var unlocks = 0
        var fills = 0
        setContent { MaterialTheme {
            GlobalFillPicker(false, listOf(account), "Synthetic target", true, true, true, "Ctrl+Alt+Space",
                onFill = { _, _, _ -> fills++ }, onUnlock = { unlocks++ }, onShortcut = {}, onDismiss = {})
        } }
        onNodeWithText("Synthetic account").assertDoesNotExist()
        onNodeWithTag("global_fill_password").assertDoesNotExist()
        onNodeWithTag("global_fill_unlock").performClick()
        assertEquals(1, unlocks)
        assertEquals(0, fills)
    }

    @Test fun choosingAnAccountDoesNotSendAnythingAndKeyboardInputRequiresExplicitConsent() = runComposeUiTest {
        val fills = mutableListOf<Pair<GlobalFillField, Boolean>>()
        setContent { MaterialTheme {
            GlobalFillPicker(true, listOf(account), "Synthetic target", false, true, true, "Ctrl+Alt+Space",
                onFill = { id, field, keyboard -> assertEquals(account.id, id); fills += field to keyboard },
                onUnlock = {}, onShortcut = {}, onDismiss = {})
        } }
        onNodeWithTag("global_fill_account_synthetic").performClick()
        assertTrue(fills.isEmpty())
        onNodeWithTag("global_fill_password").assertIsNotEnabled()
        onNodeWithTag("global_fill_username").assertIsNotEnabled()
        onNodeWithTag("global_fill_allow_keyboard").performClick()
        onNodeWithTag("global_fill_password").assertIsEnabled().performClick()
        onNodeWithTag("global_fill_login").performClick()
        assertEquals(listOf(GlobalFillField.PASSWORD to true, GlobalFillField.LOGIN to false), fills)
    }

    @Test fun lockingAnOpenPickerRemovesFieldActionsAndNeverRunsASelectedOperation() = runComposeUiTest {
        val unlocked = mutableStateOf(true)
        var fills = 0
        setContent { MaterialTheme {
            GlobalFillPicker(unlocked.value, listOf(account), "Synthetic target", true, true, true, "Ctrl+Alt+Space",
                onFill = { _, _, _ -> fills++ }, onUnlock = {}, onShortcut = {}, onDismiss = {})
        } }
        onNodeWithTag("global_fill_account_synthetic").performClick()
        onNodeWithTag("global_fill_password").assertIsEnabled()
        runOnIdle { unlocked.value = false }
        onNodeWithTag("global_fill_account_synthetic").assertDoesNotExist()
        onNodeWithTag("global_fill_password").assertDoesNotExist()
        onNodeWithTag("global_fill_unlock").assertExists()
        assertEquals(0, fills)
    }

    @Test fun unavailableTargetKeepsEveryFieldDisabledEvenAfterKeyboardConsent() = runComposeUiTest {
        var fills = 0
        setContent { MaterialTheme {
            GlobalFillPicker(true, listOf(account), null, false, true, false, "Ctrl+Alt+Space",
                onFill = { _, _, _ -> fills++ }, onUnlock = {}, onShortcut = {}, onDismiss = {})
        } }
        onNodeWithTag("global_fill_account_synthetic").performClick()
        onNodeWithTag("global_fill_allow_keyboard").performClick()
        listOf("login", "username", "password", "otp").forEach { onNodeWithTag("global_fill_$it").assertIsNotEnabled() }
        assertEquals(0, fills)
    }

    @Test fun invalidOrReservedShortcutNeverReachesRegistrationAndValidInputIsCanonicalized() = runComposeUiTest {
        val submitted = mutableListOf<String>()
        setContent { MaterialTheme {
            GlobalFillPicker(false, emptyList(), null, false, false, false, "Ctrl+Alt+Space",
                onFill = { _, _, _ -> }, onUnlock = {}, onShortcut = submitted::add, onDismiss = {})
        } }
        onNodeWithTag("global_fill_settings").performClick()
        onNodeWithTag("global_fill_shortcut_input").performTextReplacement("Alt+F4")
        onNodeWithTag("global_fill_shortcut_apply").performClick()
        assertTrue(submitted.isEmpty())
        onNodeWithText("This shortcut is invalid or reserved by Windows.").assertExists()
        onNodeWithTag("global_fill_shortcut_input").performTextReplacement("shift + ctrl + f11")
        onNodeWithTag("global_fill_shortcut_apply").performClick()
        assertEquals(listOf("Ctrl+Shift+F11"), submitted)
    }

    @Test fun largeAccountCollectionIsVirtualizedAndScrollsToTheRequestedMetadataOnly() = runDesktopComposeUiTest(width = 440, height = 720) {
        val accounts = (0..599).map { GlobalFillAccount("$it", "Synthetic record $it", "example.invalid", true, true, false) }
        var fills = 0
        setContent { MaterialTheme {
            GlobalFillPicker(true, accounts, "Synthetic target", true, false, true, "Ctrl+Alt+Space",
                onFill = { _, _, _ -> fills++ }, onUnlock = {}, onShortcut = {}, onDismiss = {})
        } }
        assertTrue(onAllNodes(hasText("Synthetic record", substring = true)).fetchSemanticsNodes().size < 40)
        onNodeWithTag("global_fill_accounts").performScrollToIndex(450)
        onNodeWithTag("global_fill_account_450").assertIsDisplayed().performClick()
        assertEquals(0, fills)
        onNodeWithTag("global_fill_password").assertIsEnabled()
    }

    @Test fun searchCanFindAndSelectAnAccountBeyondTenThousandWithoutAutomaticallyFilling() = runDesktopComposeUiTest(width = 440, height = 720) {
        val entries = (0..10_005).map { VaultEntry("$it", "Synthetic record $it", "synthetic", "synthetic") }
        var fills = 0
        setContent { MaterialTheme {
            GlobalFillPicker(true, globalFillAccounts(entries, emptyList()), "Synthetic target", true, false, false, "Ctrl+Alt+Space",
                onFill = { _, _, _ -> fills++ }, onUnlock = {}, onShortcut = {}, onDismiss = {})
        } }
        onNodeWithTag("global_fill_search").performTextReplacement("Synthetic record 10005")
        onNodeWithTag("global_fill_account_10005").assertIsDisplayed().performClick()
        onNodeWithTag("global_fill_password").assertIsEnabled()
        assertEquals(0, fills)
    }

    @Test fun uncertainPreviousOperationShowsWhileLockedAndAfterUnlockWithoutSendingAnotherField() = runDesktopComposeUiTest(width = 440, height = 720) {
        val unlocked = mutableStateOf(false)
        var fills = 0
        setContent { MaterialTheme {
            GlobalFillPicker(unlocked.value, listOf(account), null, false, false, false, "Ctrl+Alt+Space",
                message = GlobalFillMessage.PARTIAL,
                onFill = { _, _, _ -> fills++ }, onUnlock = {}, onShortcut = {}, onDismiss = {})
        } }
        onNodeWithText("The selected fields may have changed, and completion was not confirmed. Check the target before trying again.").assertIsDisplayed()
        onNodeWithTag("global_fill_account_synthetic").assertDoesNotExist()
        runOnIdle { unlocked.value = true }
        onNodeWithTag("global_fill_status").assertIsDisplayed()
        onNodeWithTag("global_fill_account_synthetic").performClick()
        onNodeWithTag("global_fill_password").assertIsNotEnabled()
        assertEquals(0, fills)
    }
}
