package com.monicapass.kmp.providers.bitwarden

import com.monicapass.kmp.send.JvmBitwardenCrypto
import kotlinx.serialization.json.*
import kotlin.test.*

class BitwardenLoginHistoryTest {
    @Test fun nativeHistoryIsEncryptedAndRetainedOnEdit() {
        val key = JvmBitwardenCrypto.SymmetricKey(ByteArray(32) { 3 }, ByteArray(32) { 7 })
        val timestamp = "2026-01-02T00:00:00.123456Z"
        val version = BitwardenLoginVersion("old-synthetic-value", timestamp)
        val draft = BitwardenVaultCipherDraft(name = "Synthetic", values = mapOf("password" to "new"), passwordHistory = listOf(version))
        val encoded = BitwardenNativeDocument.patch(null, draft, key, timestamp)
        assertFalse(encoded.toString().contains(version.password))
        val remote = JsonObject(encoded + mapOf("id" to JsonPrimitive("one"), "revisionDate" to JsonPrimitive(timestamp)))
        val view = BitwardenNativeDocument.project(remote, key, emptyMap())
        assertEquals(listOf(version), view.passwordHistory)
        assertEquals(encoded["passwordHistory"], BitwardenNativeDocument.patch(remote, view.draft(), key, timestamp)["passwordHistory"])
        assertFails { BitwardenNativeDocument.patch(remote, draft, key, timestamp) }
    }
}
