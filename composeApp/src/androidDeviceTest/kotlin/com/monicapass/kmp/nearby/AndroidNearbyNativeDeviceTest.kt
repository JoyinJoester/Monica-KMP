package com.monicapass.kmp.nearby

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.monicapass.kmp.domain.*
import java.io.DataInputStream
import java.net.Socket
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.boolean
import org.junit.runner.RunWith
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

@RunWith(AndroidJUnit4::class)
class AndroidNearbyNativeDeviceTest {
    private interface NearbyNative : Library {
        fun monica_nearby_request(request: Pointer): Pointer?
        fun monica_nearby_free(response: Pointer?)
    }

    @Test
    fun bundledNativeDispatcherLoadsAndRoundTripsAcrossJnaAbi() {
        AndroidNearbyRuntime.initialize(InstrumentationRegistry.getInstrumentation().targetContext.applicationContext)
        assertNotNull(nearbySync())

        val native = Native.load("monica_lan_sync", NearbyNative::class.java)
        val bytes = "{\"operation\":\"unknown\"}".encodeToByteArray()
        val request = Memory((bytes.size + 1).toLong())
        try {
            request.write(0, bytes, 0, bytes.size)
            request.setByte(bytes.size.toLong(), 0)
            val response = checkNotNull(native.monica_nearby_request(request))
            try {
                val result = Json.parseToJsonElement(response.getString(0, Charsets.UTF_8.name())).jsonObject
                assertEquals(false, result.getValue("ok").jsonPrimitive.boolean)
            } finally {
                native.monica_nearby_free(response)
            }
        } finally {
            bytes.fill(0)
            request.clear(bytes.size + 1L)
            request.close()
        }
    }

    @Test
    fun exchangeWithDesktopHost() = runBlocking<Unit> {
        val port = InstrumentationRegistry.getArguments().getString("nearbyHostPort")?.toIntOrNull()
        assumeTrue(port != null)
        AndroidNearbyRuntime.initialize(InstrumentationRegistry.getInstrumentation().targetContext)
        val sync = assertNotNull(nearbySync())
        withTimeout(90_000) {
            Socket("10.0.2.2", checkNotNull(port)).use { socket ->
                socket.soTimeout = 15_000
                val input = DataInputStream(socket.getInputStream())
                lateinit var peer: NearbyPeer
                do {
                    val invite = input.readUTF()
                    sync.transfer(NearbyMode.PAIR, NearbySnapshot(null, emptyList()), invite,
                        { error("Expected desktop invitation") }, { peer = it }, { error("Pairing delivered data") })
                    assertEquals("Monica Desktop", peer.name)
                } while (peer.localId > peer.remoteId)
                try {
                    peer = peer.copy(fullVault = true)
                    repeat(5) { index ->
                        val login = VaultEntry("phone", "Phone", "demo", "phone-$index")
                        var received = false
                        val rows = mutableListOf(NearbyRecord(login = login))
                        if (index == 4) {
                            rows += NearbyRecord(secure = VaultSecureItem("otp", VaultSecureItemType.AUTHENTICATOR, "OTP",
                                authenticator = VaultAuthenticatorData("JBSWY3DPEHPK3PXP", period = 45, digits = 8, algorithm = "SHA256")))
                            rows += NearbyRecord(secure = VaultSecureItem("card", VaultSecureItemType.BANK_CARD, "Card",
                                bankCard = VaultBankCardData("0000", "Sample", "01", "2030")))
                            rows += NearbyRecord(secure = VaultSecureItem("note", VaultSecureItemType.NOTE, "Note",
                                note = VaultNoteData("phone note", listOf("Label"))))
                        }
                        val snapshot = NearbySnapshot(peer, listOf(login), records = rows)
                        val delivered = sync.transfer(NearbyMode.BOTH, snapshot, "",
                            { error("Unexpected pairing") }, { peer = it }) { incoming ->
                            assertEquals(0, incoming.skipped)
                            val desktop = incoming.entries.single()
                            assertEquals("desktop-$index", desktop.password)
                            if (index == 4) {
                                assertEquals(listOf("Root", "Child"), incoming.records.single().path.map { it.title })
                                assertEquals("protected field", desktop.customFields.single().value)
                                check(desktop.customFields.single().isProtected && desktop.isFavorite)
                                assertEquals("older", desktop.passwordHistory.single().password)
                                val bytes = incoming.readAsset(desktop.attachments.single())
                                assertContentEquals(ByteArray(600_000) { (it % 191).toByte() }, bytes)
                            }
                            received = true
                        }
                        check(delivered && received)
                    }
                } finally { sync.revoke(peer) }
            }
        }
    }
}
