package com.monicapass.kmp.platform

import androidx.compose.runtime.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.ui.platform.testTag
import com.monicapass.kmp.providers.keepass.NativeKeePassEntryDetail
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeDialog
import androidx.compose.ui.awt.ComposePanel
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.extensions.DesktopExtensions
import com.monicapass.kmp.extensions.WheelContent
import com.monicapass.kmp.domain.generateVaultOtp
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.platform.globalfill.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultAppearance
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import java.awt.*
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.*
import java.nio.file.AtomicMoveNotSupportedException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.swing.JDialog
import javax.swing.WindowConstants
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.ui.unit.dp
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

@Composable
internal fun ObserveDesktopGlobalFillSession(state: VaultAppState?, update: (Boolean, Long) -> Unit) {
    val unlocked = state?.isUnlocked == true
    val version = state?.desktopSessionVersion ?: Long.MIN_VALUE
    SideEffect { update(unlocked, version) }
}

internal class DesktopGlobalFillSessionGate {
    private data class Session(val unlocked: Boolean, val version: Long, val epoch: Long)
    private val current = AtomicReference(Session(false, Long.MIN_VALUE, 0))
    fun update(unlocked: Boolean, version: Long): Boolean {
        while (true) {
            val previous = current.get()
            if (previous.unlocked == unlocked && previous.version == version) return false
            if (current.compareAndSet(previous, Session(unlocked, version, previous.epoch + 1))) return true
        }
    }
    fun authorization(): () -> Boolean {
        val expected = current.get()
        return { expected.unlocked && current.get() == expected }
    }
    val unlocked: Boolean get() = current.get().unlocked
}

/** A passive capture is authorized for one idle interval, never across a popup or fill. */
internal class DesktopGlobalFillActivityGate {
    private data class Activity(val capture: Long? = null, val popup: Boolean = false, val fills: Int = 0) {
        val idle get() = capture == null && !popup && fills == 0
    }
    private val current = AtomicReference(Activity())
    private fun update(transform: (Activity) -> Activity) {
        while (true) {
            val previous = current.get()
            val next = transform(previous)
            if (next == previous || current.compareAndSet(previous, next)) return
        }
    }
    fun beginCapture(revision: Long) = update { it.copy(capture = revision) }
    fun endCapture(revision: Long) = update { if (it.capture == revision) it.copy(capture = null) else it }
    fun popupOpened() = update { it.copy(popup = true) }
    fun popupClosed() = update { it.copy(popup = false) }
    fun beginFill() = update { it.copy(fills = it.fills + 1) }
    fun endFill() = update { it.copy(fills = (it.fills - 1).coerceAtLeast(0)) }
    val filling: Boolean get() = current.get().fills > 0
    fun passiveAuthorization(): () -> Boolean {
        val expected = current.get()
        return { expected.idle && current.get() === expected }
    }
    val idle get() = current.get().idle
}

/** No target/account data is retained when a native result cannot be confirmed. */
internal class DesktopGlobalFillOutcomeReminder {
    private val pending = AtomicBoolean(false)
    val hasPendingOutcome get() = pending.get()
    fun interrupted() { pending.set(true) }
    fun observe(result: WindowsFillStatus) {
        if (result in setOf(WindowsFillStatus.PARTIAL, WindowsFillStatus.TIMEOUT, WindowsFillStatus.FAILED,
                WindowsFillStatus.CANCELLED, WindowsFillStatus.SESSION_REVOKED)) interrupted()
    }
    fun consume(): Boolean = pending.getAndSet(false)
}

/** One owned popup. Fields are resolved on the EDT only after an explicit selection. */
class DesktopGlobalFillController internal constructor(
    private val owner: Window,
    private val preferences: DesktopWorkspacePreferences,
    dataDirectory: File,
    private val stateProvider: () -> VaultAppState?,
    private val onOpenMain: () -> Unit,
    private val onExit: () -> Unit,
    private val onLock: () -> Unit = { stateProvider()?.lock() },
    private val extensions: DesktopExtensions? = null,
    private val engine: WindowsAccessibilityFill = WindowsAccessibilityFill(),
) : AutoCloseable {
    internal companion object {
        val DEFAULT_WHEEL_SHORTCUT = checkNotNull(GlobalFillShortcut.parse("Ctrl+Alt+M"))
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val session = DesktopGlobalFillSessionGate()
    private val activation = AtomicLong()
    private val nativeRead = AtomicLong()
    private val activity = DesktopGlobalFillActivityGate()
    private val outcomeReminder = DesktopGlobalFillOutcomeReminder()
    private val closed = AtomicBoolean(false)
    private val started = AtomicBoolean(false)
    private val shortcutMutex = Mutex()
    private val shortcutStore = DesktopGlobalFillPreferences(File(dataDirectory, "global-fill-shortcut.txt"))
    private val hotkey = WindowsGlobalHotkey(::showFill)
    private val wheelHotkey = WindowsGlobalHotkey(::showPointerMenu)
    private val wheelStore = DesktopGlobalFillPreferences(File(dataDirectory, "pointer-menu-shortcut.txt"))
    internal var wheelShortcut by mutableStateOf<String?>(null)
        private set
    internal var wheelBusy by mutableStateOf(false)
        private set
    internal var wheelStatus by mutableStateOf(GlobalFillMessage.NONE)
        private set
    private var wheelActivation: Long? = null
    private var wheelRequest by mutableStateOf<WheelAction?>(null)
    private var menuTimeout: Job? = null
    private val searchHotkey = WindowsGlobalHotkey(::showQuickSearch)
    private val searchStore = DesktopGlobalFillPreferences(File(dataDirectory, "quick-search-shortcut.txt"))
    private var searchRequested by mutableStateOf(false)
    private var searchShortcut by mutableStateOf<String?>(null)
    private var searchShortcutBusy by mutableStateOf(false)
    private var searchStatus by mutableStateOf(GlobalFillMessage.NONE)
    private val tray = DesktopFillTray(onShowFill = ::showFill, onOpenMonica = { onEdt { dismiss(); onOpenMain() } },
        onLock = { onEdt { dismiss(); onLock() } }, onExit = { onEdt { dismiss(); onExit() } },
        onInteractionStart = { captureTrayTarget() }, onShowMenu = if (com.sun.jna.Platform.isWindows()) null else ::showTrayMenu,
        onSearch = ::showQuickSearch, fillSupported = com.sun.jna.Platform.isWindows())
    private var popup: JDialog? = null
    private var popupFocus: WindowAdapter? = null
    private var uiUnlocked by mutableStateOf(false)
    private var shortcutLabel by mutableStateOf(GlobalFillShortcut.DEFAULT.canonicalLabel)
    var registeredShortcut by mutableStateOf<String?>(null)
        private set
    private var shortcutBusy by mutableStateOf(false)
    private var status by mutableStateOf(GlobalFillMessage.NONE)
    private var uncertaintyVisible by mutableStateOf(false)
    private var language: VaultLanguage? = null
    private var fillPlacement by mutableStateOf(preferences.fillPlacement())
    internal var fillHintsEnabled by mutableStateOf(preferences.fillHintsEnabled())
        private set
    private val fillHint = WindowsPasswordHint(owner, { tray.currentLabels.showFill }, {
        !closed.get() && session.unlocked && stateProvider()?.isUnlocked == true && activity.idle && !searchRequested
    }) { target -> captureForPopup(PopupKind.FILL, pointerPosition(), target) }

    internal fun changeFillHints(enabled: Boolean) {
        fillHintsEnabled = enabled
        preferences.rememberFillHints(enabled)
        updateFillHint()
    }

    private fun updateFillHint() {
        fillHint.setActive(com.sun.jna.Platform.isWindows() && started.get() && !closed.get() && fillHintsEnabled && session.unlocked)
    }
    internal fun notifyAgentApproval(message: String) = tray.notifyApproval(message)
    val isTrayAvailable: Boolean get() = tray.isStarted && !closed.get()
    val hotkeyTermination: CompletableFuture<Unit> get() = hotkey.termination

    internal fun lockedTraySettings(): LockedTraySettings? {
        if (!isTrayAvailable || session.unlocked || shortcutMutex.isLocked || shortcutBusy || searchShortcutBusy || wheelBusy ||
            searchRequested || !activity.idle || outcomeReminder.hasPendingOutcome || owner.ownedWindows.any { it.isVisible }) return null
        return LockedTraySettings(tray.currentLabels, hotkey.currentShortcut, searchHotkey.currentShortcut)
    }

    fun start() {
        if (!started.compareAndSet(false, true) || closed.get()) return
        onEdt { if (!closed.get()) { tray.start(); updateFillHint() } }
        if (!com.sun.jna.Platform.isWindows()) return
        scope.launch {
            shortcutMutex.withLock {
                val requested = withContext(Dispatchers.IO) { shortcutStore.read() } ?: GlobalFillShortcut.DEFAULT
                var result = hotkey.update(requested).await()
                if (result.status != GlobalHotkeyUpdateStatus.SUCCESS && requested != GlobalFillShortcut.DEFAULT) {
                    result = hotkey.update(GlobalFillShortcut.DEFAULT).await()
                }
                onEdt {
                    if (!closed.get()) {
                        registeredShortcut = result.shortcut?.canonicalLabel
                        shortcutLabel = registeredShortcut ?: GlobalFillShortcut.DEFAULT.canonicalLabel
                        status = shortcutStatus(result.status)
                        refreshTrayLabels()
                    }
                }
                // Register fill first so an existing custom binding always wins.
                val search = withContext(Dispatchers.IO) { searchStore.read() } ?: checkNotNull(GlobalFillShortcut.parse("Ctrl+Alt+K"))
                val registration = searchHotkey.update(search).await()
                val wheel = withContext(Dispatchers.IO) { wheelStore.read() } ?: DEFAULT_WHEEL_SHORTCUT
                val menuRegistration = wheelHotkey.update(wheel).await()
                onEdt {
                    if (!closed.get()) {
                        wheelShortcut = menuRegistration.shortcut?.canonicalLabel
                        wheelStatus = shortcutStatus(menuRegistration.status)
                        searchShortcut = registration.shortcut?.canonicalLabel
                        searchStatus = shortcutStatus(registration.status)
                        refreshTrayLabels()
                    }
                }
            }
        }
    }

    /** Main calls this after every unlocked-session change; a lock revokes running native writes. */
    fun updateSession(unlocked: Boolean, sessionVersion: Long) {
        if (closed.get()) return
        if (session.update(unlocked, sessionVersion)) {
            if (activity.filling) outcomeReminder.interrupted()
            activation.incrementAndGet()
            engine.cancel()
            onEdt {
                uiUnlocked = unlocked
                fillHint.setActive(false)
                updateFillHint()
                wheelRequest = null
                closePopup()
                status = GlobalFillMessage.NONE
            }
        }
        onEdt {
            val currentLanguage = stateProvider()?.language
            if (currentLanguage != language) { language = currentLanguage; refreshTrayLabels() }
        }
    }

    /** Called from either the WM_HOTKEY worker or AWT tray; native capture completes before showing UI. */
    fun showFill() = captureForPopup(PopupKind.FILL, pointerPosition())

    private fun showTrayMenu(clickPosition: Point) = captureForPopup(PopupKind.TRAY, Point(clickPosition))

    internal fun showPointerMenu() {
        val anchor = pointerPosition()
        onEdt {
            if (closed.get()) return@onEdt
            if (wheelActivation == activation.get()) dismiss()
            else if (!session.unlocked || stateProvider()?.isUnlocked != true) onOpenMain()
            else captureForPopup(PopupKind.WHEEL, anchor)
        }
    }

    private enum class PopupKind { FILL, TRAY, WHEEL }

    private fun captureForPopup(kind: PopupKind, anchor: Point?, hinted: NativePasswordField? = null) {
        if (closed.get()) return
        if (activity.filling) outcomeReminder.interrupted()
        val expected = activation.incrementAndGet()
        if (kind == PopupKind.WHEEL) wheelActivation = expected
        activity.beginCapture(expected)
        onEdt { fillHint.hide(); closePopup() }
        scope.launch {
            // Capture before showing any UI. The original target and its expiry travel to the picker.
            val content = if (kind == PopupKind.WHEEL) async { extensions?.wheelContent() ?: WheelContent() } else null
            val target = try { withContext(Dispatchers.IO) {
                engine.capture { !closed.get() && activation.get() == expected }
            } }
                catch (_: CancellationException) { activity.endCapture(expected); return@launch }
                catch (_: Exception) { null }
            val wheel = content?.await()
            onEdt {
                try {
                    if (closed.get() || activation.get() != expected) return@onEdt
                    if (hinted != null && (!fillHintsEnabled || !session.unlocked || !hinted.matches(target) ||
                            hinted != focusedPasswordField())) return@onEdt
                    if (kind == PopupKind.FILL) showPicker(target, anchor = anchor)
                    else showMenu(target, expected, anchor, wheel)
                } finally { activity.endCapture(expected) }
            }
        }
    }

    private fun showMenu(target: WindowsFillTarget?, expected: Long, anchor: Point?, wheel: WheelContent?) {
        check(EventQueue.isDispatchThread())
        if (closed.get() || activation.get() != expected) return
        closePopup()
        val dialog = if (wheel == null) JDialog(owner) else ComposeDialog(owner, Dialog.ModalityType.MODELESS)
        dialog.apply {
            iconImages = DesktopMonicaIcon.sizes
            title = "Monica"
            isUndecorated = true
            isModal = false
            isAlwaysOnTop = true
            defaultCloseOperation = WindowConstants.DO_NOTHING_ON_CLOSE
            type = Window.Type.POPUP
        }
        // The wheel needs a transparent Skia surface as well as a transparent native window.
        val panel = if (dialog is ComposeDialog) {
            dialog.isResizable = false
            dialog.isTransparent = true
            null
        } else ComposePanel()
        fun current() = !closed.get() && activation.get() == expected && popup === dialog
        fun action(callback: () -> Unit) { if (current()) { dismiss(); callback() } }
        fun choose(item: WheelAction) {
            if (!current() || !session.unlocked || stateProvider()?.isUnlocked != true) return
            when (item) {
                is WheelAction.Fill -> {
                    wheelActivation = null
                    closePopup()
                    showPicker(target, anchor = anchor, field = item.field)
                }
                WheelAction.Lock -> action(onLock)
                WheelAction.Search -> showQuickSearch()
                else -> action {
                    onOpenMain()
                    searchRequested = false
                    if (owner.ownedWindows.none { it is Dialog && it.isVisible }) wheelRequest = item
                }
            }
        }
        val menuContent: @Composable () -> Unit = {
            val state = stateProvider()
            MonicaResourceProvider(state?.language ?: VaultLanguage.SYSTEM) {
                val base = LocalDensity.current
                val density = Density(base.density * (state?.interfaceScalePercent ?: 100) / 100f, base.fontScale)
                CompositionLocalProvider(LocalDensity provides density) {
                    MonicaTheme(state?.appearance ?: VaultAppearance(), reduceAnimations = state?.reduceAnimations == true) {
                        val popupColor = MaterialTheme.colorScheme.surfaceContainer
                        val popupText = MaterialTheme.colorScheme.onSurface
                        SideEffect {
                            if (panel != null) {
                                panel.background = java.awt.Color(popupColor.toArgb(), true)
                                applyDesktopWindowAppearance(dialog, popupColor.toArgb(), popupText.toArgb(), popupColor.luminance() < 0.5f)
                            }
                            setPlatformScreenCaptureProtection(dialog, state?.isUnlocked != true || state.screenshotProtectionEnabled)
                        }
                        if (wheel != null) {
                            if (state?.isUnlocked == true && uiUnlocked) {
                                PointerMenu(wheel.tools, ::choose, theme = wheel.theme, onDismiss = { if (current()) dismiss() }, onFan = { fan ->
                                    if (current()) dialog.applyPointerMenuShape(fan)
                                })
                            }
                        } else DesktopTrayMenu(onShowFill = {
                            // Keep the pre-menu descriptor and its original expiry. Recapturing
                            // here would target our own popup, and dismiss() would revoke it.
                            if (current()) { closePopup(); showPicker(target, anchor = anchor) }
                        }, onSearch = { action(::showQuickSearch) }, onOpenMonica = { action(onOpenMain) }, onLock = { action(onLock) },
                            onExit = { action(onExit) }, onDismiss = { if (current()) dismiss() },
                            modifier = Modifier.background(popupColor), fillSupported = com.sun.jna.Platform.isWindows())
                    }
                }
            }
        }
        if (dialog is ComposeDialog) {
            dialog.setContent { menuContent() }
        } else {
            requireNotNull(panel).setContent { menuContent() }
            dialog.contentPane.add(panel)
        }
        val scale = (stateProvider()?.interfaceScalePercent ?: 100).coerceIn(75, 200) / 100.0
        if (wheel != null) {
            dialog.bounds = pointerMenuBounds(anchor, (WHEEL_SIZE * scale).roundToInt(),
                runCatching { desktopPopupDisplays() }.getOrDefault(emptyList()), owner.bounds)
            dialog.applyPointerMenuShape(null)
        } else {
            dialog.bounds = popupBounds(anchor, Dimension(
                (com.monicapass.kmp.ui.desktop.DesktopMenuDefaults.trayWidth.value * scale).toInt(),
                (com.monicapass.kmp.ui.desktop.DesktopMenuDefaults.trayHeight.value * scale).toInt()))
            roundDesktopPopup(dialog, com.monicapass.kmp.ui.desktop.DesktopMenuDefaults.radius.value * scale)
        }
        val focus = object : WindowAdapter() {
            override fun windowLostFocus(event: WindowEvent) { if (current()) dismiss() }
            override fun windowClosing(event: WindowEvent) { if (current()) dismiss() }
        }
        dialog.addWindowFocusListener(focus)
        dialog.addWindowListener(focus)
        popup = dialog; popupFocus = focus
        activity.popupOpened()
        dialog.isVisible = true
        setPlatformScreenCaptureProtection(dialog, stateProvider()?.let { !it.isUnlocked || it.screenshotProtectionEnabled } ?: true)
        dialog.toFront(); dialog.requestFocus()
        menuTimeout = scope.launch {
            val remainingMillis = target?.let { (60_000L - (System.nanoTime() - it.capturedAtNanos) / 1_000_000L).coerceIn(0, 60_000) } ?: 60_000L
            delay(remainingMillis)
            onEdt { if (current()) dismiss() }
        }
    }

    private fun captureTrayTarget() {
        if (closed.get()) return
        val expected = activation.get()
        val passive = activity.passiveAuthorization()
        val allowed = { !closed.get() && activation.get() == expected && passive() }
        if (!allowed()) return
        // Capture never reads target values. A taskbar/self window only reuses a recently verified
        // external descriptor; the engine rechecks it before any write, or refuses the operation.
        scope.launch { runCatching { withContext(Dispatchers.IO) { engine.capture(allowed) } } }
    }
    fun rememberExternalTarget() { captureTrayTarget() }

    private fun showPicker(target: WindowsFillTarget?, initialMessage: GlobalFillMessage = GlobalFillMessage.NONE,
        anchor: Point? = pointerPosition(), field: GlobalFillField? = null) {
        check(EventQueue.isDispatchThread())
        if (closed.get()) return
        closePopup()
        uiUnlocked = session.unlocked
        val popupAuthorization = session.authorization()
        val popupActivation = activation.get()
        uncertaintyVisible = outcomeReminder.consume()
        if (initialMessage != GlobalFillMessage.NONE) status = initialMessage
        else if (uncertaintyVisible) status = GlobalFillMessage.PARTIAL
        else if (status in setOf(GlobalFillMessage.NO_TARGET, GlobalFillMessage.UNSUPPORTED,
                GlobalFillMessage.STALE_TARGET, GlobalFillMessage.SESSION_REVOKED, GlobalFillMessage.PARTIAL,
                GlobalFillMessage.FAILED, GlobalFillMessage.TIMEOUT)) status = GlobalFillMessage.NONE
        val dialog = JDialog(owner).apply {
            iconImages = DesktopMonicaIcon.sizes
            title = "Monica"
            isUndecorated = true
            isModal = false
            isAlwaysOnTop = true
            defaultCloseOperation = WindowConstants.DO_NOTHING_ON_CLOSE
            type = Window.Type.POPUP
        }
        val panel = ComposePanel()
        panel.setContent {
            val state = stateProvider()
            val currentLanguage = state?.language ?: VaultLanguage.SYSTEM
            MonicaResourceProvider(currentLanguage) {
                val base = LocalDensity.current
                val density = Density(base.density * (state?.interfaceScalePercent ?: 100) / 100f, base.fontScale)
                CompositionLocalProvider(LocalDensity provides density) {
                    MonicaTheme(state?.appearance ?: VaultAppearance(), reduceAnimations = state?.reduceAnimations == true) {
                        val popupColor = MaterialTheme.colorScheme.surfaceContainer
                        val popupText = MaterialTheme.colorScheme.onSurface
                        SideEffect {
                            panel.background = java.awt.Color(popupColor.toArgb(), true)
                            applyDesktopWindowAppearance(dialog, popupColor.toArgb(), popupText.toArgb(), popupColor.luminance() < 0.5f)
                        }
                        val available = uiUnlocked && state?.isUnlocked == true
                        val external = if (available && state != null) desktopNativeFillRows(state.providers) else emptyList()
                        val selected = state?.providers?.keepassDetail
                        val workspace = state?.providers?.keepassWorkspace
                        val plan = remember(available, selected, workspace, target) {
                            if (available && selected != null && workspace != null && target != null) {
                                autoTypePlan(workspace, selected, target.windowTitle)?.takeIf { it.supports(target) }
                            } else null
                        }
                        GlobalFillPicker(unlocked = available, requestedField = field,
                            autoType = {
                                if (state != null && plan != null && target != null && selected != null &&
                                    !state.providers.busy && !state.providers.writeFrozen) {
                                    Column(Modifier.fillMaxWidth()) {
                                        Text(target.windowTitle, style = MaterialTheme.typography.titleSmall)
                                        Text(plan.sequence, style = MaterialTheme.typography.bodySmall)
                                        FilledTonalButton(onClick = {
                                            if (popupActivation == activation.get()) submitAutoType(state, target, selected, plan, popupAuthorization)
                                        }, modifier = Modifier.fillMaxWidth().testTag("kp-auto-type")) {
                                            Text(stringResource(Res.string.kp_auto_run) + " · " + selected.entry.title.take(64))
                                        }
                                    }
                                }
                            },
                            accounts = if (available && state != null) globalFillAccounts(state.entries, state.secureItems).map { it.copy(id = "local:" + it.id) } +
                                external.map { it.account } else emptyList(),
                            matchingIds = { text, keys ->
                                if (available && state != null && state.isUnlocked) {
                                    matchingFillIds(state.entries, external, text, keys)
                                } else emptySet()
                            },
                            targetName = target?.processName,
                            supportsFocusedValue = target?.supportsFocusedValueFill == true,
                            supportsKeyboard = target?.supportsKeyboardFill == true,
                            supportsLogin = target?.supportsLoginFill == true,
                            currentShortcut = shortcutLabel,
                            message = if (uncertaintyVisible && status !in setOf(GlobalFillMessage.PARTIAL,
                                GlobalFillMessage.FAILED, GlobalFillMessage.TIMEOUT)) GlobalFillMessage.PARTIAL else status,
                            shortcutBusy = shortcutBusy,
                            onFill = { id, field, allowKeyboard -> if (target != null && popupActivation == activation.get()) {
                                if (id.startsWith("local:")) submit(target, id.removePrefix("local:"), field, allowKeyboard, popupAuthorization)
                                else external.singleOrNull { it.account.id == id }?.let { submitNative(target, it, field, allowKeyboard, popupAuthorization) }
                            } },
                            onUnlock = { dismiss(); onOpenMain() }, onShortcut = ::changeShortcut, onDismiss = ::dismiss,
                            modifier = Modifier.background(popupColor), placement = fillPlacement,
                            onPlacementChange = { value ->
                                fillPlacement = value; preferences.rememberFillPlacement(value)
                                dialog.bounds = fillPickerBounds(anchor, dialog.size)
                            },
                            onDrag = { amount ->
                                if (popup === dialog && fillPlacement == DesktopFillPlacement.FLOATING) {
                                    val position = Point(dialog.x + (amount.x / base.density).roundToInt(), dialog.y + (amount.y / base.density).roundToInt())
                                    val displays = runCatching { desktopPopupDisplays() }.getOrDefault(emptyList())
                                    dialog.bounds = desktopFillPickerBounds(DesktopFillPlacement.FLOATING, position, dialog.size, displays, position)
                                    preferences.rememberFillPosition(dialog.location)
                                }
                            })
                        SideEffect { setPlatformScreenCaptureProtection(dialog, !available || (state?.screenshotProtectionEnabled ?: true)) }
                    }
                }
            }
        }
        dialog.contentPane.add(panel)
        val scale = (stateProvider()?.interfaceScalePercent ?: 100).coerceIn(75, 200) / 100.0
        dialog.bounds = fillPickerBounds(anchor, Dimension((440 * scale).toInt(), (720 * scale).toInt()))
        roundDesktopPopup(dialog, 28.0 * scale)
        val focus = object : WindowAdapter() {
            override fun windowLostFocus(event: WindowEvent) { if (popup === dialog && fillPlacement == DesktopFillPlacement.FIXED) dismiss() }
            override fun windowClosing(event: WindowEvent) { if (popup === dialog) dismiss() }
        }
        dialog.addWindowFocusListener(focus)
        dialog.addWindowListener(focus)
        popup = dialog; popupFocus = focus
        activity.popupOpened()
        dialog.isVisible = true
        setPlatformScreenCaptureProtection(dialog, !uiUnlocked || (stateProvider()?.screenshotProtectionEnabled ?: true))
        dialog.toFront(); dialog.requestFocus()
        if (target != null) scope.launch {
            val remainingMillis = (60_000L - (System.nanoTime() - target.capturedAtNanos) / 1_000_000L).coerceIn(0, 60_000)
            delay(remainingMillis)
            onEdt { if (popup === dialog && activation.get() == popupActivation) dismiss() }
        }
    }

    private fun pointerPosition(): Point? = runCatching { MouseInfo.getPointerInfo()?.location }.getOrNull()

    private fun fillPickerBounds(anchor: Point?, size: Dimension): Rectangle = desktopFillPickerBounds(
        fillPlacement, anchor, size, runCatching { desktopPopupDisplays() }.getOrDefault(emptyList()), preferences.fillPosition())

    private fun popupBounds(anchor: Point?, size: Dimension): Rectangle {
        val screens = runCatching { desktopPopupDisplays() }.getOrDefault(emptyList())
        val saved = preferences.windowBounds(screens.map { it.workArea })
        val fallback = saved?.let { Rectangle(it.x, it.y, it.width, it.height) } ?: owner.bounds
        return desktopAnchoredPopupBounds(anchor, size, screens, fallback)
    }

    private fun submit(target: WindowsFillTarget, accountId: String, field: GlobalFillField, allowKeyboard: Boolean, authorization: () -> Boolean) {
        check(EventQueue.isDispatchThread())
        val state = stateProvider()
        if (closed.get() || !authorization() || state?.isUnlocked != true) { dismiss(); return }
        nativeRead.incrementAndGet()
        val entry = state.entries.singleOrNull { it.id == accountId && !it.isDeleted && !it.isArchived && it.loginType == VaultEntry.LOGIN_TYPE_PASSWORD }
            ?: run { status = GlobalFillMessage.UNSUPPORTED; return }
        val value = when (field) {
            GlobalFillField.USERNAME -> entry.username
            GlobalFillField.PASSWORD, GlobalFillField.LOGIN -> entry.password
            GlobalFillField.OTP -> globalFillOtpData(entry, state.secureItems)?.let {
                generateVaultOtp(it, System.currentTimeMillis() / 1000 + state.totpTimeOffsetSeconds)
            }.orEmpty()
        }
        if (value.isEmpty() || value.length > 4096 || '\u0000' in value ||
            field == GlobalFillField.LOGIN && (entry.username.isEmpty() || entry.username.length > 4096 || '\u0000' in entry.username)) {
            status = GlobalFillMessage.UNSUPPORTED; return
        }
        sendResolved(target, field, allowKeyboard, authorization, value.toCharArray(),
            if (field == GlobalFillField.LOGIN) entry.username.toCharArray() else null)
    }

    private fun submitNative(target: WindowsFillTarget, row: DesktopNativeFillRow, field: GlobalFillField,
        keyboard: Boolean, authorization: () -> Boolean) {
        if (field == GlobalFillField.OTP || !authorization() || !row.source.current()) { status = GlobalFillMessage.UNSUPPORTED; return }
        val requested = activation.get(); val readId = nativeRead.incrementAndGet()
        val current = { !closed.get() && activation.get() == requested && nativeRead.get() == readId && authorization() && row.source.current() }
        scope.launch {
            try {
                if (!current()) return@launch
                val login = row.source.resolve(row.entryId)
                onEdt {
                    if (!current()) return@onEdt
                    if (login == null || !login.usable() || field != GlobalFillField.PASSWORD && login.username.isEmpty()) {
                        status = GlobalFillMessage.UNSUPPORTED; return@onEdt
                    }
                    sendResolved(target, field, keyboard, current,
                        (if (field == GlobalFillField.USERNAME) login.username else login.password).toCharArray(),
                        if (field == GlobalFillField.LOGIN) login.username.toCharArray() else null)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { onEdt { if (activation.get() == requested) status = GlobalFillMessage.UNSUPPORTED } }
        }
    }

    private fun submitAutoType(state: VaultAppState, target: WindowsFillTarget, selected: NativeKeePassEntryDetail,
        plan: KeePassAutoTypePlan, authorization: () -> Boolean) {
        val expected = activation.get()
        val request = nativeRead.incrementAndGet()
        val provider = state.providers
        val workspace = provider.keepassWorkspace ?: return
        val source = provider.loginSources().singleOrNull { it.kind == com.monicapass.kmp.providers.ProviderSearchKind.KEEPASS } ?: return
        val current = { !closed.get() && expected == activation.get() && request == nativeRead.get() &&
            authorization() && source.current() && provider.keepassDetail === selected && provider.keepassWorkspace === workspace }
        scope.launch {
            try {
                if (!current()) return@launch
                val detail = provider.checkedAutoTypeEntry(selected)
                check(autoTypePlan(workspace, detail, target.windowTitle)?.sequence == plan.sequence)
                fun field(name: String): String = detail.fields.single { it.name == name }.let {
                    check(it.value == it.displayValue && !it.value.contains("{REF:", true))
                    it.value
                }
                val username = if (plan.needsUsername) field("UserName") else null
                val password = if (plan.needsPassword) field("Password") else null
                onEdt {
                    if (current()) sendResolved(target, GlobalFillField.LOGIN, false, current,
                        password.orEmpty().toCharArray(), username?.toCharArray(), plan)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { onEdt { if (current()) status = GlobalFillMessage.UNSUPPORTED } }
        }
    }

    private fun sendResolved(target: WindowsFillTarget, field: GlobalFillField, allowKeyboard: Boolean,
        authorization: () -> Boolean, text: CharArray, username: CharArray?, plan: KeePassAutoTypePlan? = null) {
        val expected = activation.get()
        activity.beginFill()
        // UNDISPATCHED installs finally before dispatch: a cancellation before the worker starts
        // must still wipe the short-lived arrays, with no clipboard/argument/file transport.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val result = try {
                closePopup()
                withContext(Dispatchers.IO) {
                    val isCurrent = { !closed.get() && activation.get() == expected && authorization() }
                    if (plan != null) engine.autoType(target, plan, username, text.takeIf { plan.needsPassword }, isCurrent)
                    else if (field == GlobalFillField.LOGIN) engine.fillLogin(target, checkNotNull(username), text, isCurrent)
                    else engine.fillFocused(target, text, isCurrent, allowKeyboard)
                }
            } catch (_: CancellationException) { outcomeReminder.interrupted(); return@launch }
              catch (_: Exception) { FillResult(WindowsFillStatus.FAILED) }
              finally { text.fill('\u0000'); username?.fill('\u0000'); activity.endFill() }
            outcomeReminder.observe(result.status)
            if (!result.succeeded && result.status != WindowsFillStatus.CANCELLED && result.status != WindowsFillStatus.SESSION_REVOKED) {
                onEdt {
                    if (!closed.get() && activation.get() == expected && authorization()) {
                        engine.cancel()
                        showPicker(null, fillMessage(result.status))
                    }
                }
            }
        }
    }

    internal fun showQuickSearch() = onEdt {
        if (closed.get()) return@onEdt
        dismiss()
        onOpenMain()
        if (owner.ownedWindows.none { it is Dialog && it.isVisible }) searchRequested = true
    }

    internal fun revokeQuickSearch() {
        searchRequested = false
        wheelRequest = null
        stateProvider()?.providers?.revokeQuickSearch()
    }

    @Composable
    internal fun QuickSearchHost(app: VaultAppState) {
        val providers = app.providers
        val depth = com.monicapass.kmp.ui.LocalModalDepth.current
        var tool by remember(app.desktopSessionVersion) { mutableStateOf<WheelAction.Tool?>(null) }
        LaunchedEffect(searchRequested, wheelRequest, app.isBusy) {
            val request = wheelRequest
            if ((!searchRequested && request == null) || app.isBusy) return@LaunchedEffect
            // Restored editors and modal owners register during the first frame.
            withFrameNanos { }
            if (request != wheelRequest || (!searchRequested && request == null)) return@LaunchedEffect
            searchRequested = false
            wheelRequest = null
            if ((depth?.intValue ?: 0) == 0 && app.canReceiveDesktopDrop && !app.isQuickSetupVisible &&
                !app.desktopWorkspace.hasUnsavedChanges && !app.desktopWorkspace.leaveConfirmationVisible &&
                !app.desktopCloseBlocked && !app.desktopSecurityTool.isOpenFor(app.isUnlocked, app.desktopSessionVersion) &&
                !providers.searchVisible && !providers.mdbx.busy && !providers.cloud.busy &&
                owner.ownedWindows.none { it is Dialog && it.isVisible }) {
                when (request) {
                    is WheelAction.Tool -> tool = request
                    is WheelAction.Navigate -> app.selectDestination(request.destination)
                    null -> providers.searchConnectedVaults(quick = true)
                    else -> Unit
                }
            }
        }
        tool?.let { selected ->
            if (selected.item != null) extensions?.WheelTool(app, selected.item) { tool = null }
            else extensions?.Toolbox(app, onManage = {
                tool = null
                app.desktopWorkspace.requestLeave { app.openSettingsPage("EXTENSIONS") }
            }, onClose = { tool = null })
        }
        if (providers.quickSearchVisible) DesktopQuickSearchDialog(
            results = providers.searchResults, sources = providers.searchSources, busy = providers.searchBusy,
            failed = !providers.searchBusy && !providers.searchComplete,
            shortcut = searchShortcut, shortcutBusy = searchShortcutBusy, shortcutMessage = searchStatus,
            onShortcut = if (com.sun.jna.Platform.isWindows()) ::changeSearchShortcut else null,
            onOpen = { result -> providers.openSearchResult(result, { app.openLocalSearchResult(result) }, {}) },
            onDismiss = providers::clearSearch,
        )
    }

    internal fun changeWheelShortcut(text: String) {
        if (wheelBusy) return
        val shortcut = GlobalFillShortcut.parse(text) ?: run { wheelStatus = GlobalFillMessage.SHORTCUT_INVALID; return }
        updateShortcut(shortcut, wheelHotkey, wheelStore, { wheelBusy = it }) { label, message ->
            wheelShortcut = label
            wheelStatus = message
        }
    }

    private fun changeSearchShortcut(text: String) {
        if (searchShortcutBusy) return
        val shortcut = GlobalFillShortcut.parse(text) ?: run { searchStatus = GlobalFillMessage.SHORTCUT_INVALID; return }
        updateShortcut(shortcut, searchHotkey, searchStore, { searchShortcutBusy = it }) { label, message ->
            searchShortcut = label
            searchStatus = message
            refreshTrayLabels()
        }
    }

    private fun changeShortcut(text: String) {
        if (shortcutBusy) return
        val shortcut = GlobalFillShortcut.parse(text) ?: run { status = GlobalFillMessage.SHORTCUT_INVALID; return }
        updateShortcut(shortcut, hotkey, shortcutStore, { shortcutBusy = it }) { label, message ->
            registeredShortcut = label
            if (label != null) shortcutLabel = label
            status = message
            refreshTrayLabels()
        }
    }

    private fun updateShortcut(
        shortcut: GlobalFillShortcut,
        binding: WindowsGlobalHotkey,
        store: DesktopGlobalFillPreferences,
        setBusy: (Boolean) -> Unit,
        onResult: (String?, GlobalFillMessage) -> Unit,
    ) {
        if (closed.get()) return
        setBusy(true)
        scope.launch {
            try {
                shortcutMutex.withLock {
                    val result = binding.update(shortcut).await()
                    val message = when {
                        result.status != GlobalHotkeyUpdateStatus.SUCCESS -> shortcutStatus(result.status)
                        withContext(Dispatchers.IO) { store.write(shortcut) } -> GlobalFillMessage.NONE
                        else -> GlobalFillMessage.SHORTCUT_SAVE_FAILED
                    }
                    onEdt { if (!closed.get()) onResult(result.shortcut?.canonicalLabel, message) }
                }
            } finally {
                onEdt { setBusy(false) }
            }
        }
    }

    private fun refreshTrayLabels() {
        scope.launch {
            val labels = runCatching { DesktopFillTrayLabels(tooltip = "Monica · $shortcutLabel",
                showFill = getString(Res.string.global_fill_title), openMonica = getString(Res.string.global_fill_open_monica),
                search = getString(Res.string.providers_search_all) + searchShortcut?.let { "  ($it)" }.orEmpty(),
                lock = getString(Res.string.global_fill_lock), exit = getString(Res.string.global_fill_exit)) }.getOrDefault(DesktopFillTrayLabels())
            onEdt { if (!closed.get()) tray.updateLabels(labels) }
        }
    }

    fun dismiss() {
        if (activity.filling) outcomeReminder.interrupted()
        activation.incrementAndGet()
        engine.cancel()
        onEdt {
            wheelRequest = null
            closePopup()
        }
    }
    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    private fun closePopup() {
        val previous = popup ?: return
        popup = null
        menuTimeout?.cancel()
        menuTimeout = null
        activity.popupClosed()
        popupFocus?.let { previous.removeWindowFocusListener(it); previous.removeWindowListener(it) }
        popupFocus = null
        previous.isVisible = false
        previous.contentPane.components.filterIsInstance<ComposePanel>().forEach { it.dispose() }
        previous.dispose()
    }
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        activation.incrementAndGet(); session.update(false, Long.MIN_VALUE)
        engine.cancel(); hotkey.close(); searchHotkey.close(); wheelHotkey.close(); tray.close(); scope.cancel()
        onEdt { fillHint.setActive(false); closePopup() }
        Thread({ engine.close() }, "Monica-global-fill-cleanup").apply { isDaemon = true; start() }
    }
    private fun onEdt(action: () -> Unit) { if (EventQueue.isDispatchThread()) action() else EventQueue.invokeLater(action) }
    private suspend fun <T> CompletableFuture<T>.await(): T = suspendCancellableCoroutine { continuation ->
        whenComplete { value, failure ->
            if (continuation.isActive) { if (failure == null) continuation.resume(value) else continuation.resumeWithException(failure) }
        }
    }
    private fun shortcutStatus(status: GlobalHotkeyUpdateStatus) = when (status) {
        GlobalHotkeyUpdateStatus.SUCCESS -> GlobalFillMessage.NONE
        GlobalHotkeyUpdateStatus.CONFLICT -> GlobalFillMessage.SHORTCUT_CONFLICT
        GlobalHotkeyUpdateStatus.UNAVAILABLE, GlobalHotkeyUpdateStatus.CLOSED -> GlobalFillMessage.SHORTCUT_UNAVAILABLE
    }
    private fun fillMessage(status: WindowsFillStatus) = when (status) {
        WindowsFillStatus.FILLED -> GlobalFillMessage.NONE
        WindowsFillStatus.PARTIAL -> GlobalFillMessage.PARTIAL
        WindowsFillStatus.STALE_TARGET -> GlobalFillMessage.STALE_TARGET
        WindowsFillStatus.SESSION_REVOKED -> GlobalFillMessage.SESSION_REVOKED
        WindowsFillStatus.UNSUPPORTED -> GlobalFillMessage.UNSUPPORTED
        WindowsFillStatus.TIMEOUT -> GlobalFillMessage.TIMEOUT
        else -> GlobalFillMessage.FAILED
    }
}

/** Only a validated shortcut label is persisted. Unknown/corrupt/oversized files are ignored. */
internal class DesktopGlobalFillPreferences(private val file: File) {
    fun read(): GlobalFillShortcut? = runCatching {
        if (!Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) || file.length() > 256) null
        else GlobalFillShortcut.parse(file.readText(Charsets.UTF_8).trim())
    }.getOrNull()
    fun write(shortcut: GlobalFillShortcut): Boolean = runCatching {
        val parent = checkNotNull(file.absoluteFile.parentFile)
        check(parent.isDirectory || parent.mkdirs())
        check(!Files.exists(file.toPath(), NOFOLLOW_LINKS) || Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS))
        val temporary = Files.createTempFile(parent.toPath(), ".global-fill-shortcut-", ".tmp")
        try {
            Files.writeString(temporary, shortcut.canonicalLabel, Charsets.UTF_8)
            try { Files.move(temporary, file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING) }
            catch (_: AtomicMoveNotSupportedException) { Files.move(temporary, file.toPath(), REPLACE_EXISTING) }
        } finally { Files.deleteIfExists(temporary) }
        true
    }.getOrDefault(false)
}

internal fun matchingFillIds(
    entries: List<VaultEntry>, external: List<DesktopNativeFillRow>, text: String, keys: Map<String, String>,
): Set<String> {
    val search = com.monicapass.kmp.presentation.VaultSearchQuery(text)
    return buildSet {
        for (entry in entries) {
            if (entry.isDeleted || entry.isArchived || entry.loginType != VaultEntry.LOGIN_TYPE_PASSWORD) continue
            if (search.matches(entry.title, "Monica", entry.username, entry.allWebsites + entry.appName,
                    keys[entry.title.take(160)])) add("local:" + entry.id)
        }
        for (row in external) if (row.matches(search, keys[row.account.title])) add(row.account.id)
    }
}
