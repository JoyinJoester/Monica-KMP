package com.monicapass.kmp.passkey.hardware

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource

/** UI-thread owner of one connection. Closing revokes publication before cancelling I/O. */
internal class HardwareKeyController(
    parentScope: CoroutineScope,
    private val current: () -> Boolean,
    private val request: HardwareWebAuthn? = null,
    private val onResponse: (String) -> Unit = {},
) : AutoCloseable {
    private val scope = CoroutineScope(parentScope.coroutineContext + SupervisorJob(parentScope.coroutineContext[Job]))
    @Volatile private var epoch = 0L
    private var job: Job? = null
    private var transport: FidoTransport? = null
    @Volatile private var closed = false
    private val mutableState = MutableStateFlow(HardwareKeyUiState(request = request, providerMode = request != null))
    val state = mutableState.asStateFlow()
    private var ui: HardwareKeyUiState
        get() = mutableState.value
        set(value) { mutableState.value = value }

    fun pin(value: String) { if (!ui.busy) ui = ui.copy(pin = value.take(128)) }
    fun pinDialog(show: Boolean) { if (!ui.busy) ui = ui.copy(pinDialog = show, currentPin = "", newPin = "", confirmPin = "", error = null) }
    fun pinFields(old: String, new: String, confirm: String) {
        if (!ui.busy) ui = ui.copy(currentPin = old.take(128), newPin = new.take(128), confirmPin = confirm.take(128))
    }
    fun error(message: StringResource) { if (!closed && current()) ui = ui.copy(error = message) }
    fun refresh() { if (!current()) disconnect() }

    fun connect(open: suspend () -> FidoTransport) {
        if (closed || !current() || ui.busy) return
        disconnect()
        val generation = epoch
        ui = ui.copy(busy = true)
        job = scope.launch {
            var opened: FidoTransport? = null
            try {
                val active = withContext(Dispatchers.IO) {
                    open().also { opened = it }
                }
                if (!valid(generation)) { active.close(); return@launch }
                transport = active
                val info = withContext(Dispatchers.IO) {
                    CTAP.parseGetInfoStructured(active.sendCtapCommand(byteArrayOf(4))).getOrThrow()
                }
                if (valid(generation)) ui = ui.copy(info = info, transport = active.transportType.value, busy = false)
            } catch (e: CancellationException) { opened?.close(); throw e }
            catch (e: Exception) {
                opened?.close()
                if (valid(generation)) { disconnect(); error(errorString(e)) }
            }
        }
    }

    private fun valid(generation: Long) = !closed && epoch == generation && current()
    private fun <T> operation(run: suspend (FidoTransport, DeviceInfo, String) -> T, publish: (T) -> Unit) {
        if (closed || !current() || ui.busy) return
        val active = transport ?: return
        val info = ui.info ?: return
        val pin = ui.pin
        val generation = epoch
        ui = ui.copy(busy = true, error = null, status = null, pin = "", assertions = emptyList())
        job = scope.launch {
            try {
                val guarded = object : FidoTransport by active {
                    override suspend fun sendCtapCommand(command: ByteArray): ByteArray {
                        check(valid(generation))
                        return active.sendCtapCommand(command).also { check(valid(generation)) }
                    }
                }
                val result = withContext(Dispatchers.IO) { run(guarded, info, pin) }
                if (valid(generation)) publish(result)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (valid(generation)) {
                    if (!active.isConnected) disconnect()
                    error(errorString(e))
                }
            } finally { if (valid(generation)) ui = ui.copy(busy = false) }
        }
    }

    fun savePin() {
        val new = ui.newPin
        val old = if (ui.info?.clientPinSet == true) ui.currentPin else null
        if (new != ui.confirmPin) return
        try { HardwarePin.validatePin(new, ui.info?.minPinLength ?: 4) }
        catch (_: Exception) { error(Res.string.hardware_key_pin_invalid); return }
        ui = ui.copy(currentPin = "", newPin = "", confirmPin = "", pinDialog = false)
        operation({ active, info, _ ->
            HardwarePin(active, HardwarePin.select(info)).agreement().use { it.setOrChange(new, old, info.minPinLength ?: 4) }
            CTAP.parseGetInfoStructured(active.sendCtapCommand(byteArrayOf(4))).getOrThrow()
        }) { ui = ui.copy(info = it, status = Res.string.hardware_key_pin_saved) }
    }
    fun readCredentials() = operation({ active, info, pin -> HardwareCredentials.read(active, info, pin) }) {
        ui = ui.copy(credentials = it)
    }
    fun perform() {
        val request = request ?: return
        if (request.create) operation({ active, info, pin -> request.register(active, info, pin) }) { onResponse(it); disconnect() }
        else operation({ active, info, pin -> request.assertions(active, info, pin) }) { ui = ui.copy(assertions = it) }
    }
    fun choose(assertion: FidoCommands.GetAssertionResponse) {
        if (closed || !current() || ui.busy || ui.assertions.none { it === assertion }) return
        onResponse(checkNotNull(request).assertionResponse(assertion)); disconnect()
    }
    fun disconnect() {
        epoch++
        job?.cancel(); job = null
        transport?.close(); transport = null
        ui = HardwareKeyUiState(request = request, providerMode = request != null)
    }
    override fun close() { closed = true; disconnect(); scope.cancel() }

    companion object {
        fun errorString(e: Exception): StringResource = when (e) {
            is NoSecurityKey -> Res.string.hardware_key_no_usb
            is MultipleSecurityKeys -> Res.string.hardware_key_multiple_usb
            is SecurityKeyAccessDenied -> Res.string.hardware_key_permission_denied
            else -> ctapError(e)
        }
        private fun ctapError(e: Exception): StringResource = when ((e as? CTAP.Exception)?.error) {
            CTAP.Error.PIN_INVALID -> Res.string.hardware_key_pin_wrong
            CTAP.Error.PIN_BLOCKED, CTAP.Error.PIN_AUTH_BLOCKED -> Res.string.hardware_key_pin_blocked
            CTAP.Error.CREDENTIAL_EXCLUDED -> Res.string.hardware_key_exists
            CTAP.Error.NO_CREDENTIALS -> Res.string.hardware_key_no_credentials
            CTAP.Error.KEY_STORE_FULL -> Res.string.hardware_key_full
            CTAP.Error.PIN_POLICY_VIOLATION -> Res.string.hardware_key_pin_invalid
            CTAP.Error.OPERATION_DENIED, CTAP.Error.KEEPALIVE_CANCEL, CTAP.Error.ACTION_TIMEOUT, CTAP.Error.USER_ACTION_TIMEOUT -> Res.string.hardware_key_cancelled
            else -> Res.string.hardware_key_failed
        }
    }
}
