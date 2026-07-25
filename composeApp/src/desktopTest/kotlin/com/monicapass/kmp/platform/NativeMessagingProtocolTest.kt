package com.monicapass.kmp.platform

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.MemoryVaultStorage
import com.monicapass.kmp.vault.SecureVaultService
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NativeMessagingProtocolTest {
    @Test
    fun `native frame codec uses bounded little endian frames`() {
        val payload = "{\"type\":\"status\"}".encodeToByteArray()
        val frame = NativeMessagingFrameCodec.encode(payload)

        assertEquals(payload.size.toByte(), frame[0])
        assertTrue(NativeMessagingFrameCodec.decode(frame).contentEquals(payload))
        assertFailsWith<IllegalArgumentException> {
            NativeMessagingFrameCodec.decode(frame.copyOf(frame.size - 1))
        }
        assertFailsWith<IllegalArgumentException> {
            NativeMessagingFrameCodec.encode(ByteArray(NativeMessagingFrameCodec.MAX_FRAME_BYTES + 1))
        }
    }

    @Test
    fun `native host forwards only allowed origin requests to an unlocked bridge`() = runTest {
        val store = MemorySecretStore()
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        vault.create("master-password")
        vault.upsert(VaultEntry("1", "Example", "alice", "secret", "https://example.com"))
        val origin = "chrome-extension://dhocecodmplfgimajabbfokjbpdglnik/"
        val bridge = DesktopBrowserBridge(
            vault = vault,
            allowedOrigins = setOf(origin),
            descriptorStore = store,
            nowEpochMillis = { 1_000 },
        )
        bridge.start()
        try {
            val host = DesktopNativeMessagingHost(store) { 2_000 }
            val request = NativeMessagingJson.instance.encodeToString(
                NativeMessagingRequest(type = "credentials", requestId = "r1", url = "https://accounts.example.com/login"),
            ).encodeToByteArray()
            val input = ByteArrayInputStream(NativeMessagingFrameCodec.encode(request))
            val output = ByteArrayOutputStream()

            assertEquals(1, host.run(input, output, origin))
            val response = NativeMessagingJson.instance.decodeFromString(
                NativeMessagingResponse.serializer(),
                NativeMessagingFrameCodec.decode(output.toByteArray()).decodeToString(),
            )
            assertTrue(response.ok, response.toString())
            assertEquals("r1", response.requestId)
            assertTrue(response.body.contains("alice"))
            assertTrue(response.body.contains("secret"))
        } finally {
            bridge.close()
        }
        assertFalse(store.contains("monica.browser.bridge.v1"))
    }

    @Test
    fun `native host rejects unpaired origins and expired descriptors`() = runTest {
        val store = MemorySecretStore()
        val descriptor = DesktopBridgeDescriptor(
            port = 1234,
            token = "x".repeat(43),
            expiresAtEpochMillis = 10,
        )
        store.put(
            "monica.browser.bridge.v1",
            NativeMessagingJson.instance.encodeToString(descriptor).encodeToByteArray(),
        )
        val host = DesktopNativeMessagingHost(store) { 11 }
        val request = NativeMessagingJson.instance.encodeToString(NativeMessagingRequest("status", "r2"))
            .encodeToByteArray()

        val expired = host.handlePayload(request, NativeMessagingOrigins.ALLOWED.first())
        val rejected = host.handlePayload(request, "chrome-extension://attacker/")

        assertEquals("desktop_bridge_expired", expired.error)
        assertEquals(423, expired.status)
        assertEquals("origin_not_allowed", rejected.error)
        assertEquals(403, rejected.status)
    }

    private class MemorySecretStore : SecureSecretStore {
        private val values = mutableMapOf<String, ByteArray>()
        override suspend fun put(alias: String, secret: ByteArray) {
            values[alias] = secret.copyOf()
        }
        override suspend fun get(alias: String): ByteArray? = values[alias]?.copyOf()
        override suspend fun contains(alias: String): Boolean = alias in values
        override suspend fun delete(alias: String) {
            values.remove(alias)?.fill(0)
        }
    }
}
