package com.monicapass.kmp.send.receiver

import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.exchange.DesktopExportFileWriter
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

class DesktopSendReceiverFactory internal constructor(private val files: DesktopExchangeFileGateway, private val staging: File,
    private val transport: () -> BitwardenSendReceiverTransport) : SendReceiverFactory {
    constructor(files: DesktopExchangeFileGateway, staging: File) : this(files, staging, { BitwardenSendReceiverApi() })
    override val available = true
    override fun inspect(raw: String): SendReceiverReview = BitwardenSendReceiverLink.parse(raw).use {
        SendReceiverReview(it.webBase.toString(), it.suggestedApiBase.toString(), it.suggestedIdentityBase.toString(), it.requiresTargetReview)
    }
    override fun create(raw: String, api: String, identity: String, reviewed: Boolean, requireCurrent: () -> Unit): SendReceiverHandle {
        val session = BitwardenSendReceiverLink.parse(raw).use { link ->
            BitwardenSendReceiverSession(link, link.target(api, identity, reviewed), transport(), requireCurrent = requireCurrent)
        }
        return Handle(session, requireCurrent)
    }

    private inner class Handle(private val session: BitwardenSendReceiverSession, private val requireCurrent: () -> Unit) : SendReceiverHandle {
        private val view = MutableStateFlow<BitwardenSendReceiverState>(BitwardenSendReceiverState.Idle)
        override val state = view.asStateFlow()
        @Volatile private var closed = false
        private fun checkCurrent() { check(!closed); requireCurrent() }
        private suspend fun run(operation: suspend () -> BitwardenSendReceiverState) {
            checkCurrent(); view.value = BitwardenSendReceiverState.Working
            val result = operation()
            currentCoroutineContext().ensureActive(); checkCurrent(); view.value = result
        }
        override suspend fun open() = run { session.open() }
        override suspend fun password(value: CharArray) = try { run { session.submitPassword(value) } } finally { value.fill('\u0000') }
        override suspend fun requestEmailCode(value: String) = run { session.requestEmailCode(value) }
        override suspend fun emailCode(value: CharArray) = try { run { session.submitEmailCode(value) } } finally { value.fill('\u0000') }
        override suspend fun saveFile(): Boolean {
            val ready = view.value as? BitwardenSendReceiverState.FileReady ?: return false
            checkCurrent()
            // Only the leaf is suggested; received names cannot select a path or overwrite files.
            val name = ready.fileName.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("[<>:\"|?*\\x00-\\x1f]"), "_").trimEnd('.', ' ').take(180).ifBlank { "send-file" }
            val selected = files.chooseFile(true, name, emptyList(), getString(Res.string.kmp_export_file_exists)) ?: return false
            checkCurrent(); view.value = BitwardenSendReceiverState.Working
            return try {
                val saved = DesktopExportFileWriter().writeVerified(selected.toPath(), ::checkCurrent) { output ->
                    session.saveFile(staging, output)
                }
                currentCoroutineContext().ensureActive(); checkCurrent()
                view.value = if (saved) BitwardenSendReceiverState.Saved else session.state.value
                saved
            } catch (cancelled: CancellationException) { close(); throw cancelled }
            catch (_: Exception) {
                if (!closed) view.value = BitwardenSendReceiverState.Failure(BitwardenSendReceiverFailure.IO, true)
                false
            }
        }
        override fun close() { closed = true; session.close(); view.value = BitwardenSendReceiverState.Closed }
    }
}
