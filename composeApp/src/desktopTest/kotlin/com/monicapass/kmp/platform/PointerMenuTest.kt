package com.monicapass.kmp.platform

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.awt.ComposeDialog
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.extensions.*
import com.monicapass.kmp.platform.globalfill.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.capturePageDesign
import com.monicapass.kmp.vault.*
import java.awt.EventQueue
import java.awt.Frame
import java.awt.Point
import java.awt.Rectangle
import java.util.Locale
import kotlin.test.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalTestApi::class)
class PointerMenuTest {
    private lateinit var previousLocale: Locale
    @Before fun preserveProcessLocale() { previousLocale = Locale.getDefault() }
    @After fun restoreProcessLocale() { Locale.setDefault(previousLocale) }

    @get:Rule val temp = TemporaryFolder()
    private val item = LocalExtension(ExtensionManifest("example.lines", "整理文本行", "1", "lua54",
        entry = "main.lua", wheel = WheelStyle("整理行", "list", "tertiary")), "return input")

    @Test fun nativeWheelTogglesAndSessionRevocationDisposesIt() {
        org.junit.Assume.assumeTrue(com.sun.jna.Platform.isWindows())
        val backend = object : WindowsAccessibilityBackend {
            override suspend fun execute(request: JsonObject, secrets: (() -> ByteArray?)?, isCurrent: () -> Boolean): JsonObject {
                assertNull(secrets)
                return buildJsonObject { put("status", "unsupported") }
            }
            override fun cancel() = Unit
            override fun close() = Unit
        }
        val frame = Frame("Synthetic wheel")
        val preferences = DesktopWorkspacePreferences(temp.root.resolve("ui.properties"))
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        lateinit var app: VaultAppState
        var opened = false
        val controller = DesktopGlobalFillController(frame, preferences, temp.root, { app }, { opened = true }, {},
            engine = WindowsAccessibilityFill(backend))
        try {
            runBlocking { vault.create("synthetic-wheel"); vault.lock() }
            runDesktopComposeUiTest(width = 880, height = 680) {
                setContent {
                    val scope = rememberCoroutineScope()
                    app = remember { VaultAppState(vault, scope, System::currentTimeMillis) }
                    ObserveDesktopGlobalFillSession(app, controller::updateSession)
                }
                waitForIdle()
                EventQueue.invokeAndWait { controller.showPointerMenu() }
                assertTrue(opened)
                runOnIdle { app.unlock("synthetic-wheel") }
                waitUntil(timeoutMillis = 15_000) { app.isUnlocked && !app.isBusy }
                waitForIdle()
                repeat(2) { index ->
                    EventQueue.invokeAndWait { controller.showPointerMenu() }
                    waitUntil(timeoutMillis = 10_000) { frame.ownedWindows.any { it.isVisible && it.shape != null } }
                    EventQueue.invokeAndWait {
                        val popup = frame.ownedWindows.single { it.isVisible }
                        assertTrue(assertIs<ComposeDialog>(popup).isTransparent)
                        assertEquals(popup.width, popup.height)
                        assertFalse(popup.shape.contains(0.0, 0.0))
                        if (index == 0) controller.showPointerMenu() else controller.updateSession(false, Long.MIN_VALUE)
                        assertFalse(popup.isDisplayable)
                    }
                }
            }
        } finally {
            controller.close()
            preferences.close()
            EventQueue.invokeAndWait { frame.dispose() }
            vault.close()
        }
    }

    @Test fun geometryTracksAnimatedSectorsAndScreenEdges() {
        val work = Rectangle(-1600, 0, 1600, 860)
        val displays = listOf(DesktopPopupDisplay(Rectangle(-1600, 0, 1600, 900), work))
        assertEquals(Rectangle(-1024, 176, 448, 448), pointerMenuBounds(Point(-800, 400), 448, displays, Rectangle()))
        assertTrue(work.contains(pointerMenuBounds(Point(-10, 889), 448, displays, Rectangle())))
        assertTrue(work.contains(pointerMenuBounds(Point(-1599, 0), 896, displays, Rectangle())))
        assertFalse(pointerMenuShape(448, null).contains(224.0, 35.0))
        assertTrue(pointerMenuShape(448, childFan(0, 3)).contains(224.0, 35.0))
        val single = pointerMenuShape(448, childFan(4, 1))
        assertTrue(single.contains(224.0, 413.0))
        assertFalse(single.contains(320.0, 390.0))
        for (index in 0..7) {
            val arcs = wheelArcs(List(8) { if (it == index) 1f else 0f })
            val children = childArcs(childFan(index, 3), 3)
            assertNull(wheelHit(Offset.Zero, arcs, index, children))
            assertNull(wheelHit(polar(161f, wheelAngle(index)), arcs, index, children))
            arcs.forEachIndexed { i, arc ->
                assertEquals(WheelSelection(i), wheelHit(polar(110f, arc.middle), arcs, index, children))
            }
            children.forEachIndexed { i, arc ->
                assertEquals(WheelSelection(index, i), wheelHit(polar(188f, arc.middle), arcs, index, children))
            }
        }
    }

    @Test fun onlyEnabledAndApprovedScriptStylesAppear() = runBlocking {
        val store = ExtensionStore(temp.root)
        val host = DesktopExtensions(temp.root, UnavailableExchangeFileGateway, testRunner())
        listOf(WheelStyle(" "), WheelStyle("tool", "lock"), WheelStyle("tool", tone = "custom"),
            WheelStyle("a".repeat(17))).forEach { style ->
            assertFails { item.copy(manifest = item.manifest.copy(wheel = style)).validate() }
        }
        val other = item.copy(manifest = item.manifest.copy(id = "other", runtime = "luau", entry = "main.luau",
            permissions = listOf("entry.preview")))
        store.update(null, item)
        store.update(null, other)
        assertEquals(listOf(item), host.wheelContent().tools)
        store.update(item, item.copy(enabled = false))
        assertTrue(host.wheelContent().tools.isEmpty())
        val approved = other.copy(allowEntryPicker = true)
        store.update(other, approved)
        assertEquals(listOf(approved), host.wheelContent().tools)
        store.update(approved, null)
        assertTrue(host.wheelContent().tools.isEmpty())
        val tools = (1..4).map { item.copy(manifest = item.manifest.copy(id = "tool.$it")) }
        tools.forEach { store.update(null, it) }
        assertEquals(tools.take(3), host.wheelContent().tools)
        store.update(tools.first(), null)
        assertEquals(tools.drop(1), host.wheelContent().tools)
    }

    @Test fun hoverPreviewsAndOnlyPrimaryReleaseChoosesAField() = runDesktopComposeUiTest(width = 448, height = 448) {
        val actions = mutableListOf<WheelAction>()
        var cancellations = 0
        setContent { MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme(VaultThemeMode.LIGHT) {
            PointerMenu(listOf(item), { actions += it }, { cancellations++ })
        } } }
        val menu = onNodeWithTag("pointer_menu").assertIsFocused()
        menu.capturePageDesign("pointer-idle")
        val idle = menu.captureToImage().toPixelMap()
        assertEquals(0f, idle[224, 146].alpha)
        assertEquals(0f, idle[269, 115].alpha)
        assertEquals(1f, idle[224, 128].alpha)
        menu.performMouseInput { moveTo(center); press(); moveTo(center + Offset(0f, -110f)) }
        waitForIdle()
        menu.performMouseInput { moveTo(center + Offset(0f, -187f)) }
        waitForIdle()
        menu.capturePageDesign("pointer-fill")
        assertEquals(0f, menu.captureToImage().toPixelMap()[224, 63].alpha)
        assertTrue(actions.isEmpty())
        menu.performMouseInput { release() }
        assertEquals(listOf<WheelAction>(WheelAction.Fill(GlobalFillField.PASSWORD)), actions)
        menu.performMouseInput { moveTo(center + Offset(0f, 112f)) }
        waitForIdle()
        menu.performMouseInput { moveTo(center + Offset(0f, 187f)) }
        waitForIdle()
        menu.capturePageDesign("pointer-tool")
        menu.performMouseInput { click(center + Offset(0f, 187f)) }
        assertEquals(WheelAction.Tool(item), actions.last())
        menu.performMouseInput { click(center) }
        assertEquals(1, cancellations)
        assertEquals(2, actions.size)
    }

    @Test fun customThemeKeepsTheSameTargetsWithMotionDisabled() = runDesktopComposeUiTest(width = 448, height = 448) {
        val theme = requireNotNull(parseExtension(lagoon.encodeToByteArray()).manifest.wheelTheme)
        val actions = mutableListOf<WheelAction>()
        setContent { MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme(VaultThemeMode.LIGHT, reduceAnimations = true) {
            PointerMenu(listOf(item), { actions += it }, {}, theme)
        } } }
        val menu = onNodeWithTag("pointer_menu")
        menu.capturePageDesign("pointer-lagoon")
        menu.performMouseInput { moveTo(center + Offset(0f, -110f)) }
        waitForIdle()
        menu.performMouseInput { click(center + Offset(0f, -187f)) }
        assertEquals(listOf<WheelAction>(WheelAction.Fill(GlobalFillField.PASSWORD)), actions)
    }

    @Test fun arrowsChooseOuterActionAndEscapeCancels() = runDesktopComposeUiTest(width = 672, height = 672) {
        val actions = mutableListOf<WheelAction>()
        var cancelled = false
        setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.DARK) {
            PointerMenu(emptyList(), { actions += it }, { cancelled = true })
        } } }
        val menu = onNodeWithTag("pointer_menu")
        menu.performKeyInput { pressKey(Key.DirectionRight) }
        menu.performKeyInput { pressKey(Key.DirectionUp) }
        menu.performKeyInput { pressKey(Key.DirectionLeft) }
        menu.capturePageDesign("pointer-dark")
        menu.performKeyInput { pressKey(Key.Enter); pressKey(Key.Escape) }
        assertTrue(cancelled)
        assertEquals(listOf<WheelAction>(WheelAction.Fill(GlobalFillField.OTP)), actions)
    }

    @Test fun fieldShortcutStillRequiresAccountAndConfirmation() = runDesktopComposeUiTest(width = 480, height = 780) {
        val account = GlobalFillAccount("one", "Synthetic", "example.invalid", true, true, true)
        val actions = mutableListOf<GlobalFillField>()
        setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
            GlobalFillPicker(true, listOf(account, account.copy(id = "two", hasOtp = false)), "Synthetic",
                true, false, true, "Ctrl+Alt+Space", onFill = { _, field, _ -> actions += field },
                onUnlock = {}, onShortcut = {}, onDismiss = {}, requestedField = GlobalFillField.OTP)
        } } }
        onNodeWithTag("global_fill_account_two").assertDoesNotExist()
        onNodeWithTag("global_fill_requested").assertDoesNotExist()
        onNodeWithTag("global_fill_account_one").performClick()
        onNodeWithTag("global_fill_login").assertDoesNotExist()
        assertTrue(actions.isEmpty())
        onNodeWithTag("global_fill_requested").performClick()
        assertEquals(listOf(GlobalFillField.OTP), actions)
    }
}
