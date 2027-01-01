package com.monicapass.kmp.platform

import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.Window
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import java.awt.event.WindowStateListener
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.AtomicMoveNotSupportedException
import java.util.Properties
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import com.monicapass.kmp.domain.CustomColorSeeds
import com.monicapass.kmp.domain.PaletteTuning
import com.monicapass.kmp.presentation.VaultAppearance
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.presentation.VaultColorScheme

data class DesktopWindowBounds(val x: Int, val y: Int, val width: Int, val height: Int, val maximized: Boolean = false)
enum class DesktopFillPlacement { FIXED, FLOATING }

/** Keep the entire restored window inside a monitor that is currently present. */
fun clampDesktopWindowBounds(bounds: DesktopWindowBounds, screens: List<Rectangle>): DesktopWindowBounds? {
    val available = screens.filter { it.width > 0 && it.height > 0 }
    if (available.isEmpty()) return null
    val requested = Rectangle(bounds.x, bounds.y, bounds.width.coerceAtLeast(1), bounds.height.coerceAtLeast(1))
    val screen = available.maxBy { candidate ->
        val intersection = candidate.intersection(requested)
        if (intersection.isEmpty) 0L else intersection.width.toLong() * intersection.height
    }
    val width = bounds.width.coerceAtLeast(640).coerceAtMost(screen.width)
    val height = bounds.height.coerceAtLeast(480).coerceAtMost(screen.height)
    return bounds.copy(
        x = bounds.x.coerceIn(screen.x, screen.x + screen.width - width),
        y = bounds.y.coerceIn(screen.y, screen.y + screen.height - height),
        width = width, height = height,
    )
}

fun desktopUsableScreens(): List<Rectangle> = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { device ->
    val configuration = device.defaultConfiguration
    val bounds = Rectangle(configuration.bounds)
    val insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration)
    Rectangle(bounds.x + insets.left, bounds.y + insets.top,
        bounds.width - insets.left - insets.right, bounds.height - insets.top - insets.bottom)
}

/** Only UI preferences, selected directories and the MCP opt-in are stored; never credential or draft content. */
class DesktopWorkspacePreferences(private val file: File) : AutoCloseable {
    private val lock = Any()
    private val ioLock = Any()
    private val values = Properties()
    private val writer = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "monica-desktop-ui-preferences").apply { isDaemon = true }
    }
    private var pending: ScheduledFuture<*>? = null
    private var closed = false
    private var revision = 0L
    private var flushedRevision = 0L

    init {
        runCatching {
            if (Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) && file.length() <= MAX_FILE_BYTES) {
                val loaded = Properties()
                file.reader(Charsets.UTF_8).use(loaded::load)
                ALLOWED_KEYS.forEach { key -> loaded.getProperty(key)?.takeIf { it.length <= MAX_PATH_CHARS }?.let { values.setProperty(key, it) } }
            }
        }
    }

    fun directory(save: Boolean): File? = synchronized(lock) {
        values.getProperty(directoryKey(save))?.takeIf { it.length <= MAX_PATH_CHARS }?.let(::File)
            ?.takeIf { it.isAbsolute && Files.isDirectory(it.toPath(), NOFOLLOW_LINKS) }
    }

    fun rememberDirectory(save: Boolean, directory: File) {
        val absolute = directory.absoluteFile.normalize()
        if (!Files.isDirectory(absolute.toPath(), NOFOLLOW_LINKS) || absolute.path.length > MAX_PATH_CHARS) return
        update(mapOf(directoryKey(save) to absolute.path))
    }

    fun appearance(): VaultAppearance = synchronized(lock) {
        val defaults = CustomColorSeeds()
        fun seed(name: String, fallback: Long) = values.getProperty("appearance.seed.$name")
            ?.toLongOrNull()?.takeIf { it in 0..0xFFFFFFFFL } ?: fallback
        VaultAppearance(
            themeMode = runCatching { VaultThemeMode.valueOf(values.getProperty("appearance.mode", "SYSTEM")) }
                .getOrDefault(VaultThemeMode.SYSTEM),
            colorScheme = runCatching { VaultColorScheme.valueOf(values.getProperty("appearance.palette", "DEFAULT")) }
                .getOrDefault(VaultColorScheme.DEFAULT),
            customColorSeeds = CustomColorSeeds(seed("primary", defaults.primary), seed("secondary", defaults.secondary),
                seed("tertiary", defaults.tertiary), seed("neutral", defaults.neutral),
                seed("neutralVariant", defaults.neutralVariant)).normalized(),
            oledPureBlackEnabled = values.getProperty("appearance.oled") == "true",
            tuning = PaletteTuning.decode(values.getProperty("appearance.tuning")),
        )
    }

    fun rememberAppearance(appearance: VaultAppearance) {
        val seeds = appearance.customColorSeeds.normalized()
        update(mapOf("appearance.mode" to appearance.themeMode.name, "appearance.palette" to appearance.colorScheme.name,
            "appearance.oled" to appearance.oledPureBlackEnabled.toString(),
            "appearance.tuning" to appearance.tuning.encode(),
            "appearance.seed.primary" to seeds.primary.toString(), "appearance.seed.secondary" to seeds.secondary.toString(),
            "appearance.seed.tertiary" to seeds.tertiary.toString(), "appearance.seed.neutral" to seeds.neutral.toString(),
            "appearance.seed.neutralVariant" to seeds.neutralVariant.toString()))
    }

    fun windowBounds(screens: List<Rectangle>): DesktopWindowBounds? = synchronized(lock) {
        val x = values.getProperty("window.x")?.toIntOrNull() ?: return@synchronized null
        val y = values.getProperty("window.y")?.toIntOrNull() ?: return@synchronized null
        val width = values.getProperty("window.width")?.toIntOrNull()?.takeIf { it in 1..100_000 } ?: return@synchronized null
        val height = values.getProperty("window.height")?.toIntOrNull()?.takeIf { it in 1..100_000 } ?: return@synchronized null
        clampDesktopWindowBounds(DesktopWindowBounds(x, y, width, height, values.getProperty("window.maximized") == "true"), screens)
    }

    fun rememberWindow(bounds: DesktopWindowBounds) {
        if (bounds.width <= 0 || bounds.height <= 0) return
        update(mapOf("window.x" to bounds.x.toString(), "window.y" to bounds.y.toString(),
            "window.width" to bounds.width.toString(), "window.height" to bounds.height.toString(),
            "window.maximized" to bounds.maximized.toString()))
    }

    fun agentRequestsEnabled() = synchronized(lock) { values.getProperty("mcp.requests") == "true" }
    fun rememberAgentRequests(enabled: Boolean) = update(mapOf("mcp.requests" to enabled.toString()))

    fun fillHintsEnabled() = synchronized(lock) { values.getProperty("fill.hints") == "true" }
    fun rememberFillHints(enabled: Boolean) = update(mapOf("fill.hints" to enabled.toString()))

    fun fillPlacement(): DesktopFillPlacement = synchronized(lock) {
        runCatching { DesktopFillPlacement.valueOf(values.getProperty("fill.placement", "FIXED")) }.getOrDefault(DesktopFillPlacement.FIXED)
    }

    fun fillPosition(): java.awt.Point? = synchronized(lock) {
        val x = values.getProperty("fill.x")?.toIntOrNull() ?: return@synchronized null
        val y = values.getProperty("fill.y")?.toIntOrNull() ?: return@synchronized null
        java.awt.Point(x, y)
    }

    fun rememberFillPlacement(value: DesktopFillPlacement) = update(mapOf("fill.placement" to value.name))
    fun rememberFillPosition(value: java.awt.Point) = update(mapOf("fill.x" to value.x.toString(), "fill.y" to value.y.toString()))

    private fun update(changes: Map<String, String>) = synchronized(lock) {
        if (closed || changes.all { (key, value) -> values.getProperty(key) == value }) return@synchronized
        changes.forEach { (key, value) -> values.setProperty(key, value) }
        revision++
        pending?.cancel(false)
        pending = writer.schedule({ runCatching { flush() } }, 250, TimeUnit.MILLISECONDS)
    }

    fun flush(): Unit = synchronized(ioLock) {
        val snapshot = synchronized(lock) {
            if (revision == flushedRevision) return@synchronized null
            val copy = Properties()
            values.stringPropertyNames().forEach { key -> copy.setProperty(key, values.getProperty(key)) }
            copy to revision
        } ?: return
        val parent = requireNotNull(file.absoluteFile.parentFile)
        if (!parent.exists() && !parent.mkdirs()) return
        // UI preferences never follow an existing symlink into an unrelated location.
        if (Files.exists(file.toPath(), NOFOLLOW_LINKS) && !Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS)) return
        val temporary = Files.createTempFile(parent.toPath(), ".desktop-ui-", ".tmp")
        try {
            Files.newBufferedWriter(temporary, Charsets.UTF_8).use { snapshot.first.store(it, null) }
            try { Files.move(temporary, file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING) }
            catch (_: AtomicMoveNotSupportedException) { Files.move(temporary, file.toPath(), REPLACE_EXISTING) }
            synchronized(lock) {
                if (snapshot.second > flushedRevision) flushedRevision = snapshot.second
            }
        } finally { Files.deleteIfExists(temporary) }
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            pending?.cancel(false)
            pending = null
        }
        runCatching { flush() }
        writer.shutdown()
    }

    private fun directoryKey(save: Boolean) = if (save) "directory.save" else "directory.open"
    private companion object {
        const val MAX_FILE_BYTES = 32 * 1024L
        const val MAX_PATH_CHARS = 4096
        val ALLOWED_KEYS = setOf("mcp.requests", "directory.open", "directory.save", "window.x", "window.y", "window.width", "window.height", "window.maximized",
            "appearance.mode", "appearance.palette", "appearance.oled", "appearance.tuning", "appearance.seed.primary", "appearance.seed.secondary",
            "appearance.seed.tertiary", "appearance.seed.neutral", "appearance.seed.neutralVariant", "fill.hints", "fill.placement", "fill.x", "fill.y")
    }
}

/** Stores normal bounds separately so maximizing and minimizing do not replace the restore size. */
class DesktopWindowPreferencesObserver(
    private val window: Window,
    private val preferences: DesktopWorkspacePreferences,
    initialNormalBounds: DesktopWindowBounds? = null,
) : AutoCloseable {
    // A restored maximized window already has monitor-sized AWT bounds when this
    // observer is created. Keep its saved normal geometry for the next restore.
    private var normalBounds = initialNormalBounds?.let { Rectangle(it.x, it.y, it.width, it.height) }
        ?: Rectangle(window.bounds)
    private var attached = false
    private val listener = object : ComponentAdapter() {
        override fun componentMoved(event: ComponentEvent) = remember()
        override fun componentResized(event: ComponentEvent) = remember()
    }
    private val stateListener = WindowStateListener { remember() }
    fun attach() {
        check(!attached)
        attached = true
        window.addComponentListener(listener)
        (window as? Frame)?.addWindowStateListener(stateListener)
    }
    private fun remember() {
        val frame = window as? Frame
        if (frame != null && frame.extendedState and Frame.ICONIFIED != 0) return
        val maximized = frame != null && frame.extendedState and Frame.MAXIMIZED_BOTH != 0
        if (!maximized && window.width > 0 && window.height > 0) normalBounds = Rectangle(window.bounds)
        preferences.rememberWindow(DesktopWindowBounds(normalBounds.x, normalBounds.y, normalBounds.width, normalBounds.height, maximized))
    }
    override fun close() {
        if (!attached) return
        window.removeComponentListener(listener)
        (window as? Frame)?.removeWindowStateListener(stateListener)
        attached = false
        remember()
    }
}
