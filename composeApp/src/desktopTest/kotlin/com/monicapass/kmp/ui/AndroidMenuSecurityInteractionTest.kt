package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.components.*
import com.monicapass.kmp.ui.desktop.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.settings.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class, ExperimentalMaterial3Api::class)
class AndroidMenuSecurityInteractionTest {
    @Test fun menuMarkersAndSettingsFocusStayAtTheLeadingEdge() = runDesktopComposeUiTest(width = 500, height = 400) {
        var rtl by mutableStateOf(false)
        var checked by mutableStateOf(false)
        setContent {
            MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.DARK) {
                CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    Column(Modifier.width(360.dp).testTag("feedback-panel")) {
                        SettingsControlRow(MonicaIcons.Field.security, "Screenshot protection", "", checked = checked,
                            onCheckedChange = { checked = it }, modifier = Modifier.testTag("setting"))
                        MonicaDropdownMenuItem(text = { Text("Copy link") }, selected = true, onClick = {},
                            modifier = Modifier.testTag("option"))
                        MonicaDropdownMenuItem(text = { Text("Unavailable") }, enabled = false, onClick = { error("disabled") },
                            modifier = Modifier.testTag("disabled-option"))
                        TextButton(onClick = {}, modifier = Modifier.testTag("park")) { Text("Done") }
                    }
                }
            } }
        }
        val park = onNodeWithTag("park")
        fun pixels(image: ImageBitmap) = IntArray(image.width * image.height).also { image.readPixels(it) }
        for (rightToLeft in listOf(false, true)) {
            runOnIdle { rtl = rightToLeft }
            for (tag in listOf("setting", "option", "disabled-option")) {
                val row = onNodeWithTag(tag)
                park.performMouseInput { moveTo(center) }
                park.performSemanticsAction(SemanticsActions.RequestFocus)
                val idle = row.captureToImage()
                val baseline = pixels(idle)
                fun verifyEdge(indices: List<Int>) {
                    assertTrue(indices.isNotEmpty())
                    assertTrue(indices.all { val x = it % idle.width
                        if (rightToLeft) x >= idle.width * 0.94 else x < idle.width * 0.06 },
                        "$tag marker extends past the leading edge (rtl=$rightToLeft, changed=${indices.size})")
                }
                row.performMouseInput { moveTo(center) }
                mainClock.advanceTimeBy(400)
                waitForIdle()
                val hoveredPixels = pixels(row.captureToImage())
                val hovered = baseline.indices.filter { baseline[it] != hoveredPixels[it] }
                if (tag == "disabled-option") {
                    assertTrue(hovered.isEmpty())
                } else {
                    assertTrue(hovered.isNotEmpty())
                    row.performSemanticsAction(SemanticsActions.RequestFocus)
                    mainClock.advanceTimeBy(400)
                    waitForIdle()
                    row.assertIsFocused()
                    val focusedPixels = pixels(row.captureToImage())
                    val focusOnly = baseline.indices.filter { hoveredPixels[it] != focusedPixels[it] }
                    verifyEdge(focusOnly)
                    save(onNodeWithTag("feedback-panel").captureToImage(), "row-focus-$tag-$rightToLeft")
                }
            }
        }
        onNodeWithTag("setting").performSemanticsAction(SemanticsActions.RequestFocus)
        onNodeWithTag("setting").performKeyInput { pressKey(Key.Spacebar) }
        onNodeWithTag("setting").assertIsOn()
        onNodeWithTag("option").assertIsSelected()
    }

    @Test fun desktopActionMenuFitsItsContentAndOnlyDispatchesTheChosenCallback() = menuFixture(false) { events ->
        onNodeWithText("Open menu").performClick()
        val menu = onNodeWithTag("shared_menu").assertIsDisplayed().assertWidthIsAtLeast(160.dp)
        assertTrue(menu.fetchSemanticsNode().boundsInRoot.width <= with(density) { 300.dp.toPx() })
        onNodeWithText("Copy synthetic value").assertIsDisplayed().assertHeightIsAtLeast(32.dp)
        save(onNodeWithTag("shared_menu").captureToImage(), "action-menu-light")
        onNodeWithText("Copy synthetic value").performClick()
        onNodeWithTag("shared_menu").assertDoesNotExist()
        assertEquals(listOf("copy"), events)
    }

    @Test fun darkChoiceMenuRetainsDisabledBehaviorAndSelectedSemantics() = menuFixture(true) { events ->
        onNodeWithText("Open menu").performClick()
        onNodeWithText("Selected choice").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        onNodeWithText("Unavailable action").assertIsNotEnabled().performMouseInput { click() }
        assertTrue(events.isEmpty())
        save(onNodeWithTag("shared_menu").captureToImage(), "choice-menu-dark")
        onNodeWithText("Selected choice").performClick()
        assertEquals(listOf("selected"), events)
    }

    @Test fun longEditorMenuAtLargeTextScrollsToLastActionAndEscapeDismissesWithoutDispatch() = runDesktopComposeUiTest(width = 600, height = 420) {
        val open = mutableStateOf(true); val events = mutableListOf<Int>()
        val desktopBack = DesktopBackTestInput()
        setContent { CompositionLocalProvider(LocalDensity provides Density(1f, 1.7f)) {
            desktopBack.Install()
            MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme(VaultThemeMode.LIGHT) {
                Box { MonicaDropdownMenu(open.value, { open.value = false }, Modifier.testTag("long_menu"), style = MonicaMenuStyle.EDITOR) {
                    repeat(18) { index -> MonicaDropdownMenuItem(text = { Text("操作 $index · 较长的辅助说明") },
                        onClick = { events += index; open.value = false }, modifier = Modifier.testTag("long_action_$index")) }
                } }
            } }
        } }
        onNodeWithTag("long_action_17").performScrollTo().assertIsDisplayed()
        save(onNodeWithTag("long_menu").captureToImage(), "editor-menu-large-text")
        desktopBack.pressEscape(this)
        onNodeWithTag("long_menu").assertDoesNotExist()
        assertTrue(events.isEmpty())
        runOnIdle { open.value = true }
        onNodeWithTag("long_action_17").performScrollTo().performClick()
        assertEquals(listOf(17), events)
    }

    @Test fun exposedChoiceUsesItsFieldWidthAndDispatchesOnlySelectedValue() = runDesktopComposeUiTest(width = 600, height = 500) {
        val open = mutableStateOf(false); val selected = mutableStateOf("First"); val changes = mutableListOf<String>()
        setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
            ExposedDropdownMenuBox(open.value, { open.value = it }, Modifier.width(360.dp)) {
                OutlinedTextField(selected.value, {}, readOnly = true, modifier = Modifier.menuAnchor(androidx.compose.material3.ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth().testTag("choice_anchor"))
                MonicaExposedDropdownMenu(open.value, { open.value = false }, Modifier.testTag("exposed_choice")) {
                    listOf("First","Second").forEach { value -> MonicaDropdownMenuItem(text = { Text(value) }, selected = selected.value == value,
                        modifier = Modifier.testTag("choice_$value"), onClick = { changes += value; selected.value = value; open.value = false }) }
                }
            }
        } } }
        onNodeWithTag("choice_anchor").performClick()
        val anchorWidth = onNodeWithTag("choice_anchor").fetchSemanticsNode().boundsInRoot.width
        val menuWidth = onNodeWithTag("exposed_choice").fetchSemanticsNode().boundsInRoot.width
        assertTrue(kotlin.math.abs(anchorWidth - menuWidth) < 2f)
        onNodeWithTag("choice_First").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        onNodeWithTag("choice_Second").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, false)).performClick()
        onNodeWithTag("exposed_choice").assertDoesNotExist()
        onNodeWithTag("choice_anchor").assertTextContains("Second")
        assertEquals(listOf("Second"),changes)
    }

    @Test fun rightClickMenuKeepsPointerAnchorAndSupportsArrowHomeEndEnterAndEscape() = runDesktopComposeUiTest(width = 800, height = 600) {
        val events = mutableListOf<String>()
        setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.DARK) {
            Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomEnd) {
                DesktopItemContextMenu(listOf(
                    DesktopMenuAction("Edit", MonicaIcons.Action.edit) { events += "edit" },
                    DesktopMenuAction("Copy", MonicaIcons.Action.copy) { events += "copy" },
                    DesktopMenuAction("Delete", MonicaIcons.Action.delete, true) { events += "delete" },
                )) { Text("Context target", Modifier.padding(12.dp).testTag("context_target")) }
            }
        } } }
        onNodeWithTag("context_target").performMouseInput { click(button = MouseButton.Secondary) }
        onNodeWithText("Edit").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        onNodeWithText("Copy").assertIsFocused().performKeyInput { pressKey(Key.MoveEnd) }
        onNodeWithText("Delete").assertIsFocused().performKeyInput { pressKey(Key.MoveHome) }
        onNodeWithText("Edit").assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        assertEquals(listOf("edit"), events)
        onNodeWithTag("desktop_item_context_menu").assertDoesNotExist()
        onNodeWithTag("context_target").performMouseInput { click(button = MouseButton.Secondary) }
        onNodeWithText("Edit").performKeyInput { pressKey(Key.Escape) }
        onNodeWithTag("desktop_item_context_menu").assertDoesNotExist()
        assertEquals(listOf("edit"), events)
    }

    @Test fun fourRiskCategoriesFilterExactRecordsAndBackReturnsToOverview() = analysisFixture { opens, backs, _ ->
        onNodeWithTag("security_analysis_score").assertTextEquals("25")
        val expected = mapOf(PasswordSecurityIssue.WEAK to listOf("weak", "weak2"), PasswordSecurityIssue.REUSED to listOf("weak", "weak2"),
            PasswordSecurityIssue.STALE to listOf("old"), PasswordSecurityIssue.INSECURE_WEBSITE to listOf("old"))
        expected.forEach { (issue, ids) ->
            onNodeWithTag("security_issue_${issue.name}").performScrollTo().performClick()
            if (issue == PasswordSecurityIssue.REUSED) {
                onNodeWithTag("security_reuse_group_1").performScrollTo().assertIsDisplayed()
                save(onRoot().captureToImage(), "security-reuse-groups")
            }
            ids.forEach { onNodeWithTag("security_entry_$it").performScrollTo().assertIsDisplayed() }
            (listOf("weak","weak2","old","good") - ids.toSet()).forEach { onNodeWithTag("security_entry_$it").assertDoesNotExist() }
            onNodeWithTag("security_entry_${ids.first()}").performClick()
            onNodeWithTag("security_analysis_back").performClick()
        }
        assertEquals(listOf("weak","weak","old","old"), opens)
        assertEquals(0, backs.value)
        onNodeWithTag("security_analysis_back").performClick()
        assertEquals(1, backs.value)
    }

    @Test fun matchingAReusedTitleKeepsItsWholeGroupAndClearsWhenChangingCategory() = analysisFixture { _, _, _ ->
        onNodeWithTag("security_issue_REUSED").performScrollTo().performClick()
        onNodeWithTag("security_search").performTextReplacement(" REUSED ")
        onNodeWithTag("security_entry_weak2").assertIsDisplayed()
        onNodeWithTag("security_entry_weak").assertIsDisplayed()
        onNodeWithTag("security_search").performTextReplacement("absent")
        onNodeWithTag("security_reuse_group_1").assertDoesNotExist()
        onNodeWithText("No results found").assertIsDisplayed()
        onNodeWithTag("security_analysis_back").performClick()
        onNodeWithTag("security_issue_WEAK").performScrollTo().performClick()
        onNodeWithTag("security_entry_weak").assertIsDisplayed()
        onNodeWithTag("security_search").performTextReplacement("reused")
        onNodeWithTag("security_entry_weak").assertDoesNotExist()
        onNodeWithTag("security_entry_weak2").assertIsDisplayed()
    }

    @Test fun categoryTracksChangedReportAndZeroCategoryRemainsReachable() = analysisFixture { _, _, report ->
        onNodeWithTag("security_issue_WEAK").performScrollTo().performClick()
        runOnIdle { report.value = analyzePasswordSecurity(listOf(records().last()), NOW) }
        onNodeWithTag("security_entry_weak").assertDoesNotExist()
        onNodeWithText("No accounts have this risk.").assertIsDisplayed()
        onNodeWithTag("security_analysis_back").performClick()
        onNodeWithTag("security_analysis_score").assertTextEquals("100")
        onNodeWithTag("security_issue_REUSED").performScrollTo().performClick()
        onNodeWithText("No accounts have this risk.").assertIsDisplayed()
    }

    @Test fun emptyVaultShowsNoAnalyzablePasswordsAndNoFalsePerfectScore() = analysisFixture(emptyList()) { _, _, _ ->
        onNodeWithTag("security_analysis_score").assertTextEquals("—")
        onNodeWithText("No passwords to analyze").assertIsDisplayed()
    }

    @Test fun lightWideOverviewUsesAndroidCardsAndRendersAllFourRealChecks() = analysisFixture(width = 1000) { _,_,_ ->
        PasswordSecurityIssue.entries.forEach { onNodeWithTag("security_issue_${it.name}").assertIsDisplayed() }
        save(onRoot().captureToImage(), "security-light-wide")
    }

    @Test fun darkNarrowChineseLargeTextKeepsEveryCategoryAndDetailReachable() = analysisFixture(width = 420, height = 900, dark = true, large = true) { _,_,_ ->
        save(onRoot().captureToImage(), "security-dark-large-text")
        PasswordSecurityIssue.entries.forEach {
            onNodeWithTag("security_issue_${it.name}").performScrollTo().assertIsDisplayed().performClick()
            onNodeWithTag("security_analysis_back").assertIsDisplayed().performClick()
        }
    }

    @Test fun overviewScrollReturnsToItsOriginalPositionWhileNewDetailsStartAtTheTop() = analysisFixture(width = 420, height = 650, dark = true, large = true) { _,_,_ ->
        onNodeWithTag("security_issue_INSECURE_WEBSITE").performScrollTo()
        val before = onNodeWithTag("security_issue_INSECURE_WEBSITE").fetchSemanticsNode().boundsInRoot.top
        onNodeWithTag("security_issue_INSECURE_WEBSITE").performClick()
        onNodeWithTag("security_entry_old").assertIsDisplayed()
        onNodeWithTag("security_analysis_back").performClick()
        val after = onNodeWithTag("security_issue_INSECURE_WEBSITE").fetchSemanticsNode().boundsInRoot.top
        assertTrue(kotlin.math.abs(before-after) < 2f)
        save(onNode(isRoot() and hasAnyDescendant(hasTestTag("security_issue_INSECURE_WEBSITE"))).captureToImage(), "security-dark-large-scrolled")
    }

    @Test fun settingsAnalysisReturnsToOriginalPageAndOpensExactPasswordWithoutChangingVaultBytes() {
        MigrationInteractionFixture().use { fixture ->
            runBlocking { fixture.service.create(MASTER); records().forEach { fixture.service.upsert(it) }; fixture.service.lock() }
            runDesktopComposeUiTest(width = 900, height = 1000) {
                lateinit var state: VaultAppState
                setContent {
                    state = fixture.rememberState()
                    LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(MASTER) }
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                        if (state.isUnlocked) SettingsScreen(state)
                    } }
                }
                waitUntil(timeoutMillis = 15_000) { state.isUnlocked }
                val bytes = fixture.vaultFile.readBytes()
                onNode(hasText("Master Password & Locking") and hasClickAction()).performScrollTo().performClick()
                onNode(hasContentDescription("Security Analysis") and hasAnyAncestor(hasTestTag("desktop_master_list"))).performClick()
                onNodeWithTag("security_issue_WEAK").performScrollTo().performClick()
                onNodeWithTag("security_analysis_back").performClick()
                onNodeWithTag("security_analysis_back").performClick()
                onNodeWithText("Reset Master Password").assertExists()
                onNode(hasContentDescription("Security Analysis") and hasAnyAncestor(hasTestTag("desktop_master_list"))).performClick()
                onNodeWithTag("security_issue_WEAK").performScrollTo().performClick()
                onNodeWithTag("security_entry_weak").performClick()
                assertEquals("weak", state.selectedEntry?.id)
                assertEquals(VaultDestination.PASSWORDS, state.currentDestination)
                assertContentEquals(bytes, fixture.vaultFile.readBytes())
            }
        }
    }

    private fun menuFixture(dark: Boolean, block: ComposeUiTest.(MutableList<String>) -> Unit) = runDesktopComposeUiTest(width = 600, height = 600) {
        val events = mutableListOf<String>(); val open = mutableStateOf(false)
        setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(if (dark) VaultThemeMode.DARK else VaultThemeMode.LIGHT) {
            Box { Button({ open.value = true }) { Text("Open menu") }
                MonicaDropdownMenu(open.value, { open.value = false }, Modifier.testTag("shared_menu"), style = if (dark) MonicaMenuStyle.CHOICE else MonicaMenuStyle.ACTION) {
                    MonicaDropdownMenuItem(text = { Column { Text("Copy synthetic value"); Text("Supporting description", style = MaterialTheme.typography.bodySmall) } },
                        leadingIcon = { Icon(MonicaIcons.Action.copy, null) }, onClick = { events += "copy"; open.value = false })
                    MonicaDropdownMenuItem(text = { Text("Unavailable action") }, enabled = false, onClick = { events += "unavailable" })
                    MonicaDropdownMenuItem(text = { Text("Selected choice") }, selected = true, onClick = { events += "selected"; open.value = false })
                    MonicaDropdownMenuItem(text = { Text("Delete") }, leadingIcon = { Icon(MonicaIcons.Action.delete, null) }, destructive = true, onClick = { events += "delete" })
                }
            }
        } } }
        block(events)
    }

    private fun analysisFixture(entries: List<VaultEntry> = records(), width: Int = 800, height: Int = 1100, dark: Boolean = false,
        large: Boolean = false, block: ComposeUiTest.(MutableList<String>, MutableState<Int>, MutableState<PasswordSecurityReport>) -> Unit) = runDesktopComposeUiTest(width = width, height = height) {
        val report = mutableStateOf(analyzePasswordSecurity(entries, NOW)); val opens = mutableListOf<String>(); val backs = mutableStateOf(0)
        setContent { CompositionLocalProvider(LocalDensity provides Density(1f, if (large) 1.6f else 1f)) {
            MonicaResourceProvider(if (large) VaultLanguage.CHINESE else VaultLanguage.ENGLISH) { MonicaTheme(if (dark) VaultThemeMode.DARK else VaultThemeMode.LIGHT) {
                SecurityAnalysisScreen(report.value, { backs.value++ }, { opens += it })
            } }
        } }
        block(opens,backs,report)
    }

    private fun save(image: ImageBitmap, name: String) {
        val pixels = image.toPixelMap(); val output = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until image.height) for (x in 0 until image.width) output.setRGB(x,y,pixels[x,y].toArgb())
        val directory = File(System.getProperty("monica.kmp.uiEvidenceDir"), "menus-security-20261117").apply { mkdirs() }
        ImageIO.write(output,"png",File(directory,"$name.png"))
    }

    companion object {
        private const val NOW = 1_900_000_000_000L
        private const val MASTER = "Menus-Security-Synthetic-Master!"
        private fun records() = listOf(VaultEntry("weak","Synthetic weak account","user","short",updatedAtEpochMillis = NOW),
            VaultEntry("weak2","Synthetic reused account","user","short",updatedAtEpochMillis = NOW),
            VaultEntry("old","Synthetic old HTTP account","user","Q7!n4@rP9#kL2%sT",website = "http://example.invalid",updatedAtEpochMillis = 1),
            VaultEntry("good","Synthetic unique account","user","Z8!m5@tK9#pN2%vR",updatedAtEpochMillis = NOW))
    }
}
