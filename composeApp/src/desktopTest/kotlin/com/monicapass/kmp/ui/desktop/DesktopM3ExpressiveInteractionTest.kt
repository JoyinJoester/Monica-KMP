package com.monicapass.kmp.ui.desktop

import com.monicapass.kmp.ui.settings.SecurityAnalysisScreen
import com.monicapass.kmp.ui.password.PasswordDetailPane
import com.monicapass.kmp.ui.generator.GeneratorMigratedResultCard
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.SensitiveClipboard
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.ReferenceModalBottomSheet
import com.monicapass.kmp.ui.components.ExpressiveEmblem
import com.monicapass.kmp.ui.components.ExpressiveEmptyState
import com.monicapass.kmp.ui.components.ExpressiveShapeTokens
import com.monicapass.kmp.ui.components.MonicaExpressiveLoader
import com.monicapass.kmp.ui.components.SensitiveDetailField
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.password.PasswordDisplayOptionsSheet
import com.monicapass.kmp.ui.password.PasswordEntryCard
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import org.junit.Test
import kotlin.test.*

@OptIn(ExperimentalTestApi::class, ExperimentalMaterial3Api::class)
class DesktopM3ExpressiveInteractionTest {
    @Test fun expressiveShapesLoaderAndEmptyStateRenderInAnimatedAndReducedMotionModes() = runDesktopComposeUiTest(width = 640, height = 420) {
        val reduced = mutableStateOf(false)
        setContent {
            MonicaResourceProvider(VaultLanguage.ENGLISH) {
                MonicaTheme(themeMode = VaultThemeMode.LIGHT, reduceAnimations = reduced.value) {
                    Surface(Modifier.fillMaxSize()) {
                        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            MonicaExpressiveLoader(modifier = Modifier.testTag("expressive_loader"), contained = true, size = 56.dp)
                            ExpressiveEmblem(
                                polygon = ExpressiveShapeTokens.Squircle,
                                activePolygon = ExpressiveShapeTokens.Cookie9,
                                active = !reduced.value,
                                size = 48.dp,
                                modifier = Modifier.testTag("expressive_emblem"),
                            ) { Icon(MonicaIcons.Field.security, null) }
                            ExpressiveEmptyState(
                                icon = MonicaIcons.Field.key,
                                title = "Empty vault preview",
                                description = "Organic polygon graphic",
                                polygon = ExpressiveShapeTokens.SoftBurst,
                            )
                        }
                    }
                }
            }
        }
        waitForIdle()
        val loaderBitmap = onNodeWithTag("expressive_loader").captureToImage()
        val loaderColors = loaderBitmap.toPixelMap().let { pm ->
            buildSet { for (y in 0 until pm.height step 2) for (x in 0 until pm.width step 2) add(pm[x, y]) }
        }
        assertTrue(loaderColors.size >= 2, "Expressive loader should render distinct polygon and container pixels")
        onNodeWithTag("expressive_emblem").assertIsDisplayed()
        onNodeWithText("Empty vault preview").assertIsDisplayed()

        runOnIdle { reduced.value = true }
        waitForIdle()
        onNodeWithTag("expressive_loader").assertIsDisplayed()
        onNodeWithTag("expressive_emblem").assertIsDisplayed()
    }

    @Test fun desktopSplitHandleDragsToResizeAndDoubleClicksToResetWidth() = runDesktopComposeUiTest(width = 1100, height = 500) {
        var width by mutableStateOf(420.dp)
        var resets = 0
        setContent {
            MonicaTheme(VaultThemeMode.LIGHT) {
                Surface(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxSize()) {
                        Box(Modifier.width(width).fillMaxHeight().testTag("split_left"))
                        DesktopSplitHandle(
                            width = width,
                            availableWidth = 1100.dp,
                            onWidthChange = { width = it },
                            onResetWidth = { resets++; width = 420.dp },
                        )
                        Box(Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithTag("desktop_split_handle").performMouseInput {
            moveTo(center); press(); moveBy(Offset(140f, 0f), delayMillis = 150); release()
        }
        waitForIdle()
        assertTrue(width > 480.dp, "Expected split drag to widen pane, was $width")

        onNodeWithTag("desktop_split_handle").performMouseInput { moveTo(center); doubleClick(center) }
        waitForIdle()
        assertEquals(1, resets)
        assertEquals(420.dp, width)
    }

    @Test fun horizontalWheelScrollMapsVerticalWheelToHorizontalChipStrip() = runDesktopComposeUiTest(width = 320, height = 120) {
        lateinit var scroll: ScrollState
        setContent {
            scroll = rememberScrollState()
            MonicaTheme(VaultThemeMode.LIGHT) {
                Row(
                    Modifier.fillMaxWidth().testTag("wheel_strip").desktopHorizontalWheelScroll(scroll).horizontalScroll(scroll).padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    repeat(12) { index ->
                        FilterChip(selected = index == 0, onClick = {}, label = { Text("Category $index") })
                    }
                }
            }
        }
        waitForIdle()
        assertEquals(0, scroll.value)
        assertTrue(scroll.maxValue > 0)
        onNodeWithTag("wheel_strip").performMouseInput { moveTo(center); scroll(2f, ScrollWheel.Vertical) }
        waitForIdle()
        assertTrue(scroll.value > 0, "Vertical mouse wheel should scroll horizontal chip row, value=${scroll.value}")
    }

    @Test fun passwordEntryCardRevealsHoverQuickCopyAndRespectsClipboardOutcome() = runDesktopComposeUiTest(width = 640, height = 220) {
        val copied = mutableListOf<String>()
        var failClipboard = false
        var cardClicks = 0
        var favorites = 0
        val clipboard = object : SensitiveClipboard {
            override suspend fun copySensitive(text: String, expiresAfterMillis: Long) {
                if (failClipboard) error("blocked"); copied += text
            }
            override suspend fun copySensitiveIfCurrent(text: String, expiresAfterMillis: Long, current: () -> Boolean): Boolean {
                if (failClipboard || !current()) return false; copied += text; return true
            }
            override fun clearOwned() = Unit
            override fun close() = Unit
        }
        val entry = VaultEntry(
            id = "hover-1", title = "GitHub Synthetic", username = "monica-user",
            password = "Synthetic-Password-123!", website = "https://github.com",
        )
        setContent {
            CompositionLocalProvider(LocalSensitiveClipboard provides clipboard) {
                MonicaResourceProvider(VaultLanguage.ENGLISH) {
                    MonicaTheme(VaultThemeMode.LIGHT) {
                        Surface(Modifier.fillMaxSize().padding(16.dp)) {
                            PasswordEntryCard(
                                entry = entry, selected = false, onClick = { cardClicks++ },
                                onToggleFavorite = { favorites++ }, modifier = Modifier.testTag("hover_card"),
                            )
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithTag("password_card_copy_username_hover-1").assertDoesNotExist()
        onNodeWithTag("password_card_copy_password_hover-1").assertDoesNotExist()

        onNodeWithTag("hover_card").performMouseInput { moveTo(center) }
        waitForIdle()
        onNodeWithTag("password_card_copy_username_hover-1").assertIsDisplayed().performClick()
        waitForIdle()
        assertEquals(listOf("monica-user"), copied)
        assertEquals(0, cardClicks, "Quick-copy button should not trigger card selection click")

        onNodeWithTag("password_card_copy_password_hover-1").assertIsDisplayed().performClick()
        waitForIdle()
        assertEquals(listOf("monica-user", "Synthetic-Password-123!"), copied)

        failClipboard = true
        onNodeWithTag("password_card_copy_username_hover-1").performClick()
        waitForIdle()
        assertEquals(2, copied.size)

        onNodeWithContentDescription("Add to Favorites").performClick()
        waitForIdle()
        assertEquals(1, favorites)
    }

    @Test fun passwordDisplayOptionsAndReferenceSheetRenderAsDesktopDialogsWithSegmentedControls() = runDesktopComposeUiTest(width = 960, height = 760) {
        var prefs by mutableStateOf(UiCustomizationPreferences())
        var showOptions by mutableStateOf(true)
        var showRefSheet by mutableStateOf(false)
        setContent {
            MonicaResourceProvider(VaultLanguage.ENGLISH) {
                MonicaTheme(VaultThemeMode.LIGHT) {
                    Surface(Modifier.fillMaxSize()) {
                        if (showOptions) {
                            PasswordDisplayOptionsSheet(prefs, { prefs = it }, { showOptions = false })
                        }
                        if (showRefSheet) {
                            ReferenceModalBottomSheet(onDismissRequest = { showRefSheet = false }) {
                                Text("Desktop modal content", Modifier.padding(16.dp).testTag("ref_sheet_body"))
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNode(isDialog()).assertIsDisplayed()
        onNodeWithText("Always expand").performClick()
        waitForIdle()
        assertEquals(UiCustomizationPreferences.STACK_CARD_ALWAYS_EXPANDED, prefs.stackCardMode)
        assertFalse(showOptions)

        runOnIdle { showOptions = true }
        waitForIdle()
        onNodeWithText("Compact").performClick()
        waitForIdle()
        assertEquals(UiCustomizationPreferences.PASSWORD_CARD_TITLE_USERNAME, prefs.passwordCardDisplayMode)

        runOnIdle { showOptions = true }
        waitForIdle()
        onNodeWithText("Stack by title").performClick()
        waitForIdle()
        assertEquals(UiCustomizationPreferences.PASSWORD_GROUP_TITLE, prefs.passwordGroupMode)

        runOnIdle { showOptions = false; showRefSheet = true }
        waitForIdle()
        onNode(isDialog()).assertIsDisplayed()
        onNodeWithTag("ref_sheet_body").assertIsDisplayed()
    }

    @Test fun sensitiveDetailFieldTogglesRevealAndCopiesWithFeedback() = runDesktopComposeUiTest(width = 640, height = 240) {
        val copied = mutableListOf<String>()
        val clipboard = object : SensitiveClipboard {
            override suspend fun copySensitive(text: String, expiresAfterMillis: Long) { copied += text }
            override fun clearOwned() = Unit
            override fun close() = Unit
        }
        setContent {
            CompositionLocalProvider(LocalSensitiveClipboard provides clipboard) {
                MonicaResourceProvider(VaultLanguage.ENGLISH) {
                    MonicaTheme(VaultThemeMode.LIGHT) {
                        Surface(Modifier.fillMaxSize().padding(16.dp)) {
                            SensitiveDetailField(label = "Password", value = "SuperSecret!99", hidden = true)
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithTag("sensitive_field_value").assertTextContains("••••••••")
        onNodeWithContentDescription("Show").performClick()
        waitForIdle()
        onNodeWithTag("sensitive_field_value").assertTextContains("SuperSecret!99")
        onNodeWithContentDescription("Copy").performClick()
        waitForIdle()
        assertEquals(listOf("SuperSecret!99"), copied)
    }

    @Test fun lazyRowHorizontalWheelScrollAdvancesListWithVerticalMouseWheel() = runDesktopComposeUiTest(width = 320, height = 120) {
        lateinit var listState: LazyListState
        setContent {
            listState = rememberLazyListState()
            MonicaTheme(VaultThemeMode.LIGHT) {
                LazyRow(
                    state = listState,
                    modifier = Modifier.fillMaxWidth().testTag("wheel_lazy_row").desktopHorizontalWheelScroll(listState).padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(16) { index ->
                        FilterChip(selected = index == 0, onClick = {}, label = { Text("Source $index") })
                    }
                }
            }
        }
        waitForIdle()
        assertEquals(0, listState.firstVisibleItemIndex)
        assertEquals(0, listState.firstVisibleItemScrollOffset)
        assertTrue(listState.canScrollForward)
        onNodeWithTag("wheel_lazy_row").performMouseInput { moveTo(center); scroll(3f, ScrollWheel.Vertical) }
        waitForIdle()
        assertTrue(
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0,
            "Vertical wheel must scroll horizontal LazyRow",
        )
    }

    @Test fun referenceModalBottomSheetForwardsModifierTagOntoDesktopDialog() = runDesktopComposeUiTest(width = 800, height = 600) {
        setContent {
            MonicaTheme(VaultThemeMode.LIGHT) {
                Surface(Modifier.fillMaxSize()) {
                    ReferenceModalBottomSheet(onDismissRequest = {}, modifier = Modifier.testTag("tagged_desktop_sheet")) {
                        Text("Tagged content", Modifier.padding(16.dp))
                    }
                }
            }
        }
        waitForIdle()
        onNode(isDialog()).assertIsDisplayed()
        onNodeWithTag("tagged_desktop_sheet").assertIsDisplayed()
    }

    @Test fun passwordDetailHeroPillsSecurityAnalysisAndGeneratorResultRenderExpressively() = runDesktopComposeUiTest(width = 960, height = 720) {
        val entry = VaultEntry(
            id = "detail-1", title = "Monica Cloud", username = "alice@example.com",
            password = "Strong-Password-2026!", website = "https://monica.example.com",
            category = "Work", authenticatorKey = "JBSWY3DPEHPK3PXP", hasAuthenticator = true, isFavorite = true,
        )
        var copiedGen = ""
        setContent {
            MonicaResourceProvider(VaultLanguage.ENGLISH) {
                MonicaTheme(VaultThemeMode.LIGHT) {
                    Surface(Modifier.fillMaxSize()) {
                        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            GeneratorMigratedResultCard(
                                result = "Ax9!kL2#mP7@qR",
                                onCopy = { copiedGen = it },
                            )
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                PasswordDetailPane(
                                    entry = entry, onBack = null, onToggleFavorite = {},
                                    onEdit = {}, onToggleArchive = {}, onDelete = {},
                                )
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithTag("generator_copy_result").performClick()
        waitForIdle()
        assertEquals("Ax9!kL2#mP7@qR", copiedGen)
        onNodeWithText("Work").assertIsDisplayed()
        onNodeWithText("2FA").assertIsDisplayed()
    }

    @Test fun securityAnalysisScreenShowsOrganicScoreAndEmptyFindingsState() = runDesktopComposeUiTest(width = 1040, height = 720) {
        val report = PasswordSecurityReport(totalPasswords = 4, weakCount = 0, reusedCount = 0, staleCount = 0, insecureWebsiteCount = 0, score = 100, findings = emptyList())
        setContent {
            MonicaResourceProvider(VaultLanguage.ENGLISH) {
                MonicaTheme(VaultThemeMode.LIGHT) {
                    SecurityAnalysisScreen(report = report, onBack = {}, onOpenEntry = {}, desktopLayout = true)
                }
            }
        }
        waitForIdle()
        onNodeWithTag("security_analysis_score").assertTextEquals("100")
        onNodeWithTag("security_issue_WEAK").performMouseInput { moveTo(center); click() }
        waitForIdle()
        onNodeWithTag("security_analysis_list").assertIsDisplayed()
    }
}
