package com.monicapass.kmp.browser

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.awt.ComposePanel
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.passkey.*
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.vault.SecureVaultService
import java.awt.EventQueue
import java.awt.Window
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.JDialog
import javax.swing.WindowConstants
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

/** One owned confirmation at a time. Network threads never touch Swing or application UI state. */
internal class DesktopBrowserCredentials(
    private val owner: Window, private val vault: SecureVaultService,
    private val state: () -> VaultAppState?, private val openMain: () -> Unit,
    private val localDevelopment: Boolean = false,
) : AutoCloseable {
    private class Request(val peer: BrowserNativePeer, val id: String, val document: BrowserDocumentIdentity,
        val lease: BrowserDocumentLease, val generation: Long) {
        val live = AtomicBoolean(true)
        var controller: AutoCloseable? = null
        var dialog: JDialog? = null
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val engine = PortablePasskeyEngine(vault)
    private val monitor = Any()
    private var pending: Request? = null
    private val seen = mutableMapOf<String, MutableSet<String>>()
    private val closed = AtomicBoolean(false)
    private val channel = BrowserNativeChannel(KmpBrowserExtensionIdentity.allowedOrigins, ::message, ::disconnected)
    fun start() { scope.launch { runCatching { channel.start() }.onFailure { close() } } }
    private fun document(value: JsonObject): BrowserDocumentIdentity {
        require(value.keys == setOf("tabId", "frameId", "documentId", "url", "origin"))
        fun number(key: String): Int = (value[key] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull ?: error("Invalid identity")
        return BrowserDocumentIdentity.fromAuthenticatedSender(number("tabId"), number("frameId"),
            BrowserNativeProtocol.string(value, "documentId"), BrowserNativeProtocol.string(value, "url"),
            BrowserNativeProtocol.string(value, "origin"), localDevelopment)
    }
    private fun message(peer: BrowserNativePeer, message: JsonObject) {
        when (BrowserNativeProtocol.string(message, "type")) {
            "cancel" -> {
                require(message.keys == setOf("type", "id"))
                val id = BrowserNativeProtocol.string(message, "id")
                synchronized(monitor) { pending?.takeIf { it.peer === peer && it.id == id } }?.let(::cancel)
            }
            "observe" -> {
                require(message.keys == setOf("type", "id", "context"))
                val id = BrowserNativeProtocol.string(message, "id")
                val observed = document(message.getValue("context").jsonObject)
                synchronized(monitor) { pending?.takeIf { it.peer === peer && it.id == id } }?.let {
                    if (!it.lease.observe(observed)) cancel(it)
                }
            }
            "request" -> {
                require(message.keys == setOf("type", "context", "request"))
                val context = document(message.getValue("context").jsonObject)
                val request = message.getValue("request").jsonObject
                require(request.keys == setOf("version", "id", "operation", "options") && BrowserNativeProtocol.version(request))
                val id = BrowserNativeProtocol.string(request, "id")
                require(id.matches(Regex("[A-Za-z0-9_-]{16,128}")))
                val operation = BrowserNativeProtocol.string(request, "operation")
                val decoded = if (operation == "fill_login") {
                    val options = request.getValue("options").jsonObject
                    require(options.keys == setOf("usernameId", "passwordId", "fields") &&
                        options["fields"] == JsonArray(listOf(JsonPrimitive("username"), JsonPrimitive("password"))))
                    for (key in listOf("usernameId", "passwordId")) require(BrowserNativeProtocol.string(options, key).matches(Regex("[A-Za-z0-9_-]{16,128}")))
                    null
                } else BrowserCredentialRequestDecoder.decode(request.toString().encodeToByteArray(), context, localDevelopment)
                val owned = synchronized(monitor) {
                    val history = seen.getOrPut(peer.id) { mutableSetOf() }
                    if (closed.get() || !peer.isCurrent() || pending != null || history.size >= 128 || !history.add(id)) null
                    else Request(peer, id, context, BrowserDocumentLease(context, decoded?.timeoutMillis ?: 120_000), vault.sessionGeneration).also { pending = it }
                }
                if (owned == null) { peer.send(result(id, error = "busy")); return }
                onEdt {
                    if (current(owned)) show(owned, decoded) else cancel(owned)
                }
            }
            else -> error("Unknown native operation")
        }
    }
    private fun current(request: Request) = !closed.get() && request.live.get() && request.peer.isCurrent() &&
        request.lease.isCurrent() && vault.sessionGeneration == request.generation
    private fun publish(request: Request, payload: JsonObject) {
        check(current(request) && vault.isUnlocked)
        check(request.peer.send(result(request.id, payload), { current(request) && vault.isUnlocked }, { complete(request) }))
    }
    private fun result(id: String, payload: JsonObject? = null, error: String = "cancelled") = buildJsonObject {
        put("type", "result"); put("id", id); put("ok", payload != null)
        if (payload == null) put("error", error) else put("result", payload)
    }
    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    private fun show(request: Request, decoded: BrowserPasskeyRequest?) {
        check(EventQueue.isDispatchThread())
        val dialog = JDialog(owner).apply {
            title = "Monica"; iconImages = DesktopMonicaIcon.sizes
            isModal = false; defaultCloseOperation = WindowConstants.DO_NOTHING_ON_CLOSE
        }
        request.dialog = dialog
        val abort = { cancel(request) }
        val passkey = decoded?.let {
            CredentialConfirmationController(engine, vault, scope, it.requestJson, it.kind,
                VerifiedPasskeyCaller("${request.peer.id}:${request.document.documentId}", request.document.origin) { current(request) },
                { response -> publish(request, BrowserNativeProtocol.json.parseToJsonElement(response.json).jsonObject) },
                { abort() }, allowLocalhostDevelopment = localDevelopment)
        }
        val fill = if (decoded == null) BrowserPasswordConfirmation(vault, scope, request.document,
            { current(request) }, { publish(request, it) }, abort, localDevelopment) else null
        request.controller = passkey ?: fill
        val panel = ComposePanel()
        panel.setContent {
            val app = state()
            MonicaResourceProvider(app?.language ?: VaultLanguage.SYSTEM) {
                val base = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(base.density * (app?.interfaceScalePercent ?: 100) / 100f, base.fontScale)) {
                    MonicaTheme(app?.themeMode ?: VaultThemeMode.SYSTEM, app?.colorScheme ?: VaultColorScheme.DEFAULT,
                        app?.customColorSeeds ?: com.monicapass.kmp.domain.CustomColorSeeds(), app?.oledPureBlackEnabled ?: false) {
                        val color = MaterialTheme.colorScheme.surface
                        val textColor = MaterialTheme.colorScheme.onSurface
                        SideEffect {
                            panel.background = java.awt.Color(color.toArgb(), true)
                            applyDesktopWindowAppearance(dialog, color.toArgb(), textColor.toArgb(), color.luminance() < 0.5f)
                            setPlatformScreenCaptureProtection(dialog, !vault.isUnlocked || (app?.screenshotProtectionEnabled ?: true))
                        }
                        if (passkey != null) CredentialConfirmation(passkey, abort) { cancel(request); openMain() }
                        else if (fill != null) {
                            val view by fill.view.collectAsState()
                            LaunchedEffect(fill) { fill.start(); while (isActive) { fill.refresh(); delay(250) } }
                            DisposableEffect(fill) { onDispose { fill.close() } }
                            CredentialConfirmationContent(view, fill::select, {}, fill::verify, abort, abort,
                                { cancel(request); openMain() }, forPasswordFill = true)
                        }
                    }
                }
            }
        }
        dialog.contentPane.add(panel)
        val bounds = owner.graphicsConfiguration.bounds
        val scale = (state()?.interfaceScalePercent ?: 100).coerceIn(75, 200) / 100.0
        dialog.setSize((540 * scale).toInt().coerceAtMost(bounds.width - 32), (700 * scale).toInt().coerceAtMost(bounds.height - 64))
        dialog.setLocationRelativeTo(owner)
        dialog.addWindowListener(object : WindowAdapter() { override fun windowClosing(event: WindowEvent) { cancel(request) } })
        dialog.addWindowFocusListener(object : WindowAdapter() { override fun windowLostFocus(event: WindowEvent) {
            if (event.oppositeWindow != owner && event.oppositeWindow?.owner != dialog) cancel(request)
        } })
        if (current(request)) { dialog.isVisible = true; dialog.requestFocus() } else complete(request)
        scope.launch { delay(decoded?.timeoutMillis ?: 120_000); cancel(request) }
    }
    private fun cancel(request: Request) {
        if (request.live.getAndSet(false)) request.peer.send(result(request.id))
        request.lease.cancel(); complete(request)
    }
    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    private fun complete(request: Request) {
        request.live.set(false)
        synchronized(monitor) { if (pending === request) pending = null }
        onEdt {
            request.controller?.let { request.controller = null; it.close() }
            request.dialog?.let { dialog ->
                request.dialog = null; dialog.isVisible = false
                dialog.contentPane.components.filterIsInstance<ComposePanel>().forEach { it.dispose() }
                dialog.dispose()
            }
        }
    }
    private fun disconnected(peer: BrowserNativePeer) {
        val request = synchronized(monitor) { seen.remove(peer.id); pending?.takeIf { it.peer === peer } }
        request?.let(::cancel)
    }
    fun revokeSession() {
        synchronized(monitor) { pending }?.let(::cancel)
        engine.cancelAll(); channel.disconnectAll()
    }
    override fun close() {
        if (!closed.getAndSet(true)) { revokeSession(); channel.close(); scope.cancel() }
    }
    private fun onEdt(action: () -> Unit) { if (EventQueue.isDispatchThread()) action() else EventQueue.invokeLater(action) }
}
