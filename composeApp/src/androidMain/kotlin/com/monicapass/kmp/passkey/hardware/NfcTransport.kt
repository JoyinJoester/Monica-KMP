package com.monicapass.kmp.passkey.hardware

import android.nfc.Tag
import android.nfc.tech.IsoDep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException

class NfcTransport private constructor(private val isoDep: IsoDep) : FidoTransport {
    private val mutex = Mutex()
    private val apdu = NfcApdu(isoDep.maxTransceiveLength, isoDep::transceive)
    override val transportType = TransportType.NFC
    override val isConnected get() = runCatching { isoDep.isConnected }.getOrDefault(false)
    override fun reclaimConnection() { check(isConnected) { "NFC disconnected" } }
    override suspend fun sendCtapCommand(command: ByteArray) = withContext(Dispatchers.IO) {
        mutex.withLock { try { apdu.command(command) } catch (e: Exception) { close(); throw e } }
    }
    override fun close() { runCatching { isoDep.close() } }
    companion object {
        suspend fun connect(tag: Tag): NfcTransport {
            var opened: NfcTransport? = null
            return try { withContext(Dispatchers.IO) { open(tag).also { opened = it } } }
            catch (e: Exception) { opened?.close(); throw e }
        }
        private fun open(tag: Tag): NfcTransport {
            val dep = IsoDep.get(tag) ?: throw IOException("Not a FIDO NFC key")
            try {
                dep.connect(); dep.timeout = 3000
                val response = dep.transceive(byteArrayOf(0, 0xa4.toByte(), 4, 0, 8, 0xa0.toByte(), 0, 0, 6, 0x47, 0x2f, 0, 1, 0))
                require(response.size >= 2 && response.takeLast(2) == listOf(0x90.toByte(), 0.toByte())) { "FIDO applet unavailable" }
                return NfcTransport(dep)
            } catch (e: Exception) { dep.close(); throw e }
        }
    }
}
