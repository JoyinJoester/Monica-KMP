package com.monicapass.kmp.browser

import androidx.compose.material3.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.passkey.hardware.WindowsPhysicalPasskey
import com.sun.jna.Native
import com.sun.jna.platform.win32.WinDef.HWND
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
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

@Composable
internal fun browserLoginLabel(action: BrowserLoginAction, creating: Boolean): String = when (action) {
    is BrowserLoginAction.Save -> stringResource(if (creating) Res.string.autofill_save_password else Res.string.change_password_button)
    is BrowserLoginAction.Read -> when (action.mode) {
        BrowserLoginAction.Fill.LOGIN -> stringResource(Res.string.global_fill_login)
        BrowserLoginAction.Fill.OTP -> stringResource(Res.string.autofill_otp_notification_channel)
        BrowserLoginAction.Fill.USERNAME -> stringResource(Res.string.password_fill_mode_common) + " · " + stringResource(Res.string.username)
        BrowserLoginAction.Fill.PASSWORD -> stringResource(Res.string.password_fill_mode_common) + " · " + stringResource(Res.string.password)
    }
}

/** One owned confirmation at a time. Only the EDT creates and disposes the confirmation UI. */
internal class DesktopBrowserCredentials(
    private val owner: Window, private val vault: SecureVaultService,
    private val state: () -> VaultAppState?, private val openMain: () -> Unit,
    private val localDevelopment: Boolean = false,
    secrets: SecureSecretStore = desktopSecureSecretStore(),
) : AutoCloseable {
    private class Request(val peer: BrowserNativePeer, val id: String, val document: BrowserDocumentIdentity,
        val lease: BrowserDocumentLease, val generation: Long, val sourcesCurrent: () -> Boolean) {
        val live = AtomicBoolean(true)
        var controller: AutoCloseable? = null
        var dialog: JDialog? = null
        @Volatile var nativeCeremony = false
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val engine = PortablePasskeyEngine(vault)
    private val monitor = Any()
    private var pending: Request? = null
    private val seen = mutableMapOf<String, MutableSet<String>>()
    private val closed = AtomicBoolean(false)
    private val channel = BrowserNativeChannel(KmpBrowserExtensionIdentity.allowedOrigins, ::message, ::disconnected, secrets)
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
                val generation = vault.sessionGeneration
                require(message.keys == setOf("type", "context", "request"))
                val context = document(message.getValue("context").jsonObject)
                val request = message.getValue("request").jsonObject
                require(request.keys == setOf("version", "id", "operation", "options") && BrowserNativeProtocol.version(request))
                val id = BrowserNativeProtocol.string(request, "id")
                require(id.matches(Regex("[A-Za-z0-9_-]{16,128}")))
                val operation = BrowserNativeProtocol.string(request, "operation")
                val login = if (operation == "fill_login" || operation == "save_login") {
                    BrowserLoginAction.decode(operation, request.getValue("options").jsonObject)
                } else null
                val decoded = if (login == null) BrowserCredentialRequestDecoder.decode(
                    request.toString().encodeToByteArray(), context, localDevelopment) else null
                val app = state()
                val unlockedAtRequest = app?.isUnlocked == true && vault.isUnlocked
                val loginValidity = if (decoded == null) app?.providers?.browserLoginValidity() else null
                fun sourcesCurrent() = unlockedAtRequest && app === state() &&
                    app.isUnlocked && vault.isUnlocked && loginValidity?.invoke() != false
                val owned = synchronized(monitor) {
                    val history = seen.getOrPut(peer.id) { mutableSetOf() }
                    if (closed.get() || !peer.isCurrent() || pending != null || history.size >= 128 || !history.add(id)) null
                    else Request(peer, id, context, BrowserDocumentLease(context, decoded?.timeoutMillis ?: 120_000), generation, ::sourcesCurrent).also { pending = it }
                }
                if (owned == null) { peer.send(result(id, error = "busy")); return }
                onEdt {
                    if (current(owned)) show(owned, decoded, login) else cancel(owned)
                }
            }
            else -> error("Unknown native operation")
        }
    }
    private fun current(request: Request) = !closed.get() && request.live.get() && request.peer.isCurrent() &&
        request.lease.isCurrent() && vault.sessionGeneration == request.generation && request.sourcesCurrent()
    private fun publish(request: Request, payload: JsonObject) {
        check(current(request) && vault.isUnlocked)
        check(request.peer.send(result(request.id, payload), { current(request) && vault.isUnlocked }, { complete(request) }))
    }
    private fun result(id: String, payload: JsonObject? = null, error: String = "cancelled") = buildJsonObject {
        put("type", "result"); put("id", id); put("ok", payload != null)
        if (payload == null) put("error", error) else put("result", payload)
    }
    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    private fun show(request: Request, decoded: BrowserPasskeyRequest?, login: BrowserLoginAction?) {
        check(EventQueue.isDispatchThread())
        val dialog = JDialog(owner).apply {
            title = "Monica"; iconImages = DesktopMonicaIcon.sizes
            isModal = false; defaultCloseOperation = WindowConstants.DO_NOTHING_ON_CLOSE
        }
        request.dialog = dialog
        val abort = { cancel(request) }
        fun softwareController() = decoded?.let {
            CredentialConfirmationController(engine, vault, scope, it.requestJson, it.kind,
                VerifiedPasskeyCaller("${request.peer.id}:${request.document.documentId}", request.document.origin) { current(request) },
                { response -> publish(request, BrowserNativeProtocol.json.parseToJsonElement(response.json).jsonObject) },
                { abort() }, allowLocalhostDevelopment = localDevelopment)
        }
        val fill = if (login != null) {
            val sources = state()?.providers?.loginSources(includeBitwarden = false).orEmpty()
            BrowserPasswordConfirmation(vault, scope, request.document,
                { current(request) && sources.all { it.current() } }, { publish(request, it) }, abort, localDevelopment,
                nativeSources = { sources }, action = login,
                onSaved = { onEdt { state()?.browserLoginSaved(request.generation) } })
        } else null
        request.controller = fill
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
                        if (decoded != null) {
                            var choice by remember { mutableStateOf(0) }
                            var passkey by remember { mutableStateOf<CredentialConfirmationController?>(null) }
                            var failed by remember { mutableStateOf(false) }
                            val uiScope = rememberCoroutineScope()
                            val registration = remember(decoded) { if (decoded.kind == PasskeyOperationKind.CREATE)
                                PasskeyWebAuthn.parseRegistration(decoded.requestJson) else null }
                            when (choice) {
                                0 -> PasskeyTargetPicker(decoded.site, registration?.userName.orEmpty(), registration != null,
                                    softwareAllowed = registration?.authenticatorAttachment != "cross-platform",
                                    hardwareAllowed = WindowsPhysicalPasskey.available && registration?.authenticatorAttachment != "platform" &&
                                        (registration == null || -7 in registration.algorithms),
                                    onSoftware = {
                                        if (current(request) && vault.isUnlocked) {
                                            passkey = softwareController(); request.controller = passkey; choice = 1
                                        } else abort()
                                    }, onHardware = {
                                        if (!current(request) || !vault.isUnlocked) abort()
                                        else {
                                            choice = 2
                                            uiScope.launch {
                                                var ceremony: WindowsPhysicalPasskey? = null
                                                try {
                                                    val caller = VerifiedPasskeyCaller("${request.peer.id}:${request.document.documentId}",
                                                        request.document.origin) { current(request) && vault.isUnlocked }
                                                    ceremony = WindowsPhysicalPasskey(decoded.requestJson, decoded.kind, caller,
                                                        HWND(Native.getComponentPointer(dialog)), localDevelopment)
                                                    request.controller = ceremony
                                                    request.nativeCeremony = true
                                                    val response = withContext(Dispatchers.IO) { ceremony.execute() }
                                                    publish(request, BrowserNativeProtocol.json.parseToJsonElement(response).jsonObject)
                                                } catch (cancelled: CancellationException) { throw cancelled }
                                                catch (_: Exception) { failed = true }
                                                finally {
                                                    request.nativeCeremony = false
                                                    ceremony?.close()
                                                }
                                            }
                                        }
                                    }, onCancel = abort)
                                1 -> passkey?.let { CredentialConfirmation(it, abort) { cancel(request); openMain() } }
                                else -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                    Text(decoded.site.rpId, style = MaterialTheme.typography.headlineSmall)
                                    if (!failed) LinearProgressIndicator(Modifier.fillMaxWidth())
                                    Text(stringResource(if (failed) Res.string.hardware_key_failed else Res.string.hardware_key_wait))
                                    TextButton(onClick = abort) { Text(stringResource(Res.string.cancel)) }
                                }
                            }
                        }
                        else if (fill != null) {
                            val view by fill.view.collectAsState()
                            LaunchedEffect(fill) { fill.start(); while (isActive) { fill.refresh(); delay(250) } }
                            DisposableEffect(fill) { onDispose { fill.close() } }
                            CredentialConfirmationContent(view, fill::select, {}, fill::verify, abort, abort,
                                { cancel(request); openMain() }, forPasswordFill = true,
                                passwordAction = browserLoginLabel(checkNotNull(login), fill.creating))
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
            if (!request.nativeCeremony && event.oppositeWindow != owner && event.oppositeWindow?.owner != dialog) cancel(request)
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
