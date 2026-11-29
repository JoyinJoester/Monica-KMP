package com.monicapass.kmp.passkey.hardware

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HardwareKeyControllerTest {
    private class Peer(val wait: CompletableDeferred<Unit>? = null) : FidoTransport {
        val closed = AtomicBoolean(false)
        val started = CompletableDeferred<Unit>()
        override val transportType = TransportType.USB
        override val isConnected get() = !closed.get()
        override fun reclaimConnection() = Unit
        override suspend fun sendCtapCommand(command: ByteArray): ByteArray {
            started.complete(Unit)
            wait?.await()
            return byteArrayOf(0) + cbor { map {
                1 to listOf("FIDO_2_1"); 3 to bytes(ByteArray(16))
                4 to map { "rk" to true; "clientPin" to true }; 6 to listOf(1, 2)
            } }
        }
        override fun close() { closed.set(true) }
    }
    private suspend fun await(block: () -> Boolean) = withTimeout(5000) { while (!block()) delay(10) }

    @Test fun disconnectClearsPinAndNeverPublishesLateDeviceInformation() = runBlocking {
        val peer = Peer(CompletableDeferred())
        val controller = HardwareKeyController(this, { true })
        try {
            controller.pin("synthetic-pin")
            controller.connect { peer }
            peer.started.await()
            controller.disconnect()
            peer.wait!!.complete(Unit)
            delay(50)
            assertTrue(peer.closed.get())
            assertNull(controller.state.value.info)
            assertEquals("", controller.state.value.pin)
            assertFalse(controller.state.value.busy)
        } finally { controller.close() }
    }

    @Test fun lockRevokesConnectionAndClearsSensitiveFormFields() = runBlocking {
        val current = AtomicBoolean(true)
        val peer = Peer()
        val controller = HardwareKeyController(this, current::get)
        try {
            controller.connect { peer }
            await { controller.state.value.info != null }
            controller.pin("test-pin")
            controller.pinDialog(true); controller.pinFields("old", "new", "new")
            current.set(false); controller.refresh()
            assertTrue(peer.closed.get())
            val state = controller.state.value
            assertNull(state.info); assertNull(state.credentials)
            assertEquals("", state.pin); assertEquals("", state.currentPin); assertEquals("", state.newPin)
            var opened = false
            controller.connect { opened = true; Peer() }
            delay(50); assertFalse(opened)
        } finally { controller.close() }
    }
}
