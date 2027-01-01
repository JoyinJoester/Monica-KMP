package com.monicapass.kmp.platform

import java.awt.EventQueue
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.Point
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.image.BufferedImage
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicBoolean

data class DesktopFillTrayLabels(
    val tooltip: String = "Monica",
    val showFill: String = "Show fill",
    val openMonica: String = "Open Monica",
    val lock: String = "Lock",
    val exit: String = "Exit",
    val search: String = "Search connected vaults",
)

/** AWT tray callbacks carry no accounts or values; all authentication/target checks belong to the caller. */
class DesktopFillTray internal constructor(
    labels: DesktopFillTrayLabels,
    onShowFill: () -> Unit,
    onOpenMonica: () -> Unit,
    onLock: () -> Unit,
    onExit: () -> Unit,
    onInteractionStart: () -> Unit,
    private val backend: DesktopFillTrayBackend,
    onShowMenu: ((Point) -> Unit)? = null,
    private val menuAnchor: (Point) -> Point = ::desktopTrayClickPosition,
    private val fillSupported: Boolean = true,
    onSearch: (() -> Unit)? = null,
) : AutoCloseable {
    constructor(labels: DesktopFillTrayLabels = DesktopFillTrayLabels(), onShowFill: () -> Unit,
                onOpenMonica: () -> Unit, onLock: () -> Unit, onExit: () -> Unit,
                onInteractionStart: () -> Unit = {}, onShowMenu: ((Point) -> Unit)? = null, fillSupported: Boolean = true,
                onSearch: (() -> Unit)? = null) :
        this(labels, onShowFill, onOpenMonica, onLock, onExit, onInteractionStart, AwtDesktopFillTrayBackend, onShowMenu, fillSupported = fillSupported, onSearch = onSearch)

    private enum class Action { SHOW_FILL, OPEN, SEARCH, LOCK, EXIT }
    private data class Callbacks(val showFill: () -> Unit, val open: () -> Unit, val lock: () -> Unit,
                                 val exit: () -> Unit, val interactionStart: () -> Unit, val showMenu: ((Point) -> Unit)?, val search: (() -> Unit)?)
    private val closed = AtomicBoolean(false)
    private val started = AtomicBoolean(false)
    @Volatile private var callbacks: Callbacks? = Callbacks(onShowFill, onOpenMonica, onLock, onExit, onInteractionStart, onShowMenu, onSearch)
    private val customMenu = onShowMenu != null
    @Volatile private var labels = labels
    internal val currentLabels: DesktopFillTrayLabels get() = labels
    private var icon: TrayIcon? = null
    private val menuItems = mutableMapOf<Action, MenuItem>()
    val isStarted: Boolean get() = started.get() && !closed.get()

    fun start(): Boolean = onEdt {
        if (closed.get()) return@onEdt false
        if (started.get()) return@onEdt true
        if (!backend.isSupported()) return@onEdt false
        runCatching {
            val popup = if (customMenu) null else PopupMenu().apply {
                Action.entries.forEach { action ->
                    if (action == Action.SEARCH && callbacks?.search == null) return@forEach
                    if (action == Action.SHOW_FILL && !fillSupported) return@forEach
                    if (action == Action.LOCK) addSeparator()
                    val item = MenuItem(labelFor(action))
                    item.addActionListener { dispatch(action) }
                    menuItems[action] = item
                    add(item)
                }
            }
            val trayIcon = TrayIcon(createIcon(), labels.tooltip.take(128), popup).apply {
                isImageAutoSize = true
                addActionListener { dispatch(Action.OPEN) }
                addMouseListener(object : MouseAdapter() {
                    private var menuShownOnPress = false
                    override fun mousePressed(event: MouseEvent) {
                        menuShownOnPress = false
                        if (!closed.get() && started.get()) runCatching { callbacks?.interactionStart?.invoke() }
                        if (customMenu && (event.isPopupTrigger || event.button == MouseEvent.BUTTON3)) {
                            showMenu(event)
                            menuShownOnPress = true
                        }
                    }
                    override fun mouseReleased(event: MouseEvent) {
                        // Platforms may mark either press or release as the popup trigger.
                        if (customMenu && event.isPopupTrigger && !menuShownOnPress) showMenu(event)
                        menuShownOnPress = false
                    }
                    private fun showMenu(event: MouseEvent) {
                        if (!closed.get() && started.get()) runCatching {
                            callbacks?.showMenu?.invoke(menuAnchor(Point(event.xOnScreen, event.yOnScreen)))
                        }
                    }
                })
            }
            if (!backend.add(trayIcon)) { menuItems.clear(); return@runCatching false }
            if (closed.get()) { backend.remove(trayIcon); menuItems.clear(); return@runCatching false }
            icon = trayIcon
            started.set(true)
            true
        }.getOrElse { menuItems.clear(); false }
    }

    internal fun notifyApproval(message: String) = onEdt {
        if (isStarted) runCatching { icon?.displayMessage("Monica", message, TrayIcon.MessageType.INFO) }
        Unit
    }

    fun updateLabels(value: DesktopFillTrayLabels) {
        if (closed.get()) return
        labels = value
        onEdt {
            if (!closed.get()) {
                icon?.toolTip = value.tooltip.take(128)
                menuItems.forEach { (action, item) -> item.label = labelFor(action) }
            }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        callbacks = null
        onEdt {
            started.set(false)
            icon?.let { runCatching { backend.remove(it) } }
            icon = null
            menuItems.clear()
        }
    }

    private fun dispatch(action: Action) {
        if (closed.get() || !started.get()) return
        val current = callbacks ?: return
        runCatching {
            when (action) {
                Action.SHOW_FILL -> if (fillSupported) current.showFill() else current.open()
                Action.OPEN -> current.open()
                Action.SEARCH -> current.search?.invoke()
                Action.LOCK -> current.lock()
                Action.EXIT -> current.exit()
            }
        }
    }
    private fun labelFor(action: Action) = when (action) {
        Action.SHOW_FILL -> labels.showFill
        Action.OPEN -> labels.openMonica
        Action.SEARCH -> labels.search
        Action.LOCK -> labels.lock
        Action.EXIT -> labels.exit
    }
    private fun <T> onEdt(block: () -> T): T {
        if (EventQueue.isDispatchThread()) return block()
        val task = FutureTask(block)
        EventQueue.invokeAndWait(task)
        return task.get()
    }
    private fun createIcon(): BufferedImage = DesktopMonicaIcon.sizes.first { it.width == 32 }

}

internal interface DesktopFillTrayBackend {
    fun isSupported(): Boolean
    fun add(icon: TrayIcon): Boolean
    fun remove(icon: TrayIcon)
}
private object AwtDesktopFillTrayBackend : DesktopFillTrayBackend {
    override fun isSupported(): Boolean = SystemTray.isSupported()
    override fun add(icon: TrayIcon): Boolean = runCatching { SystemTray.getSystemTray().add(icon); true }.getOrDefault(false)
    override fun remove(icon: TrayIcon) { SystemTray.getSystemTray().remove(icon) }
}
