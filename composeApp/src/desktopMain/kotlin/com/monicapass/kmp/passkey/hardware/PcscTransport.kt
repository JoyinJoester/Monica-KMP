package com.monicapass.kmp.passkey.hardware

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.smartcardio.*

/** USB NFC readers exposed through the OS smart-card service. No PIN or credentials are persisted. */
internal class PcscTransport private constructor(private val terminal: CardTerminal, private val card: Card) : FidoTransport {
    private val mutex = Mutex()
    @Volatile private var closed = false
    private val apdu = NfcApdu(261) { card.basicChannel.transmit(CommandAPDU(it)).bytes }
    override val transportType = TransportType.NFC
    override val isConnected get() = !closed && runCatching { terminal.isCardPresent }.getOrDefault(false)
    override fun reclaimConnection() { check(isConnected) }
    override suspend fun sendCtapCommand(command: ByteArray) = withContext(Dispatchers.IO) {
        mutex.withLock { try { apdu.command(command) } catch (e: Exception) { close(); throw e } }
    }
    override fun close() { closed = true; runCatching { card.disconnect(false) } }
    companion object {
        suspend fun open(): PcscTransport = withContext(Dispatchers.IO) {
            val terminals = TerminalFactory.getDefault().terminals().list(CardTerminals.State.CARD_PRESENT)
            if (terminals.isEmpty()) throw NoSecurityKey()
            if (terminals.size != 1) throw MultipleSecurityKeys()
            val terminal = terminals.single()
            val card = terminal.connect("*")
            val result = PcscTransport(terminal, card)
            try {
                val response = card.basicChannel.transmit(CommandAPDU("00a4040008a0000006472f000100".hexToByteArray()))
                require(response.sw == 0x9000) { "FIDO applet unavailable" }
                result
            } catch (e: Exception) { result.close(); throw e }
        }
    }
}
