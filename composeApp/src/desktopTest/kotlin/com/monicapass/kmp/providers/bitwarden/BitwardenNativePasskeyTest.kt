package com.monicapass.kmp.providers.bitwarden

import com.monicapass.kmp.passkey.PortablePasskeyCrypto
import com.monicapass.kmp.send.JvmBitwardenCrypto
import kotlinx.serialization.json.*
import kotlin.test.*

class BitwardenNativePasskeyTest {
    @Test fun nativeEncryptedReadAndEditPreserveP384AndRejectCurveConfusion() {
        val key = JvmBitwardenCrypto.SymmetricKey(ByteArray(32) { 3 }, ByteArray(32) { 7 })
        val pair = PortablePasskeyCrypto.generate(-35)
        fun encrypt(value: String) = JvmBitwardenCrypto.encryptString(value, key)
        fun source(curve: String) = buildJsonObject {
            put("id", "synthetic"); put("type", 1); put("name", encrypt("Account"))
            put("revisionDate", "2026-12-14T00:00:00Z")
            put("login", buildJsonObject {
                put("fido2Credentials", buildJsonArray {
                    add(buildJsonObject {
                        put("credentialId", encrypt("AQID")); put("rpId", encrypt("example.com"))
                        put("keyType", encrypt("public-key")); put("keyAlgorithm", encrypt("ECDSA"))
                        put("keyCurve", encrypt(curve)); put("keyValue", encrypt(pair.privatePkcs8))
                        put("counter", encrypt("0"))
                    })
                })
            })
        }
        val draft = BitwardenVaultCipherDraft(id = "synthetic", name = "Edited")
        val document = BitwardenNativeDocument
        val valid = source("P-384")
        assertEquals(1, document.project(valid, key, emptyMap()).nativePasskeyCount)
        val updated = document.patch(valid, draft, key, "2026-12-15T00:00:00Z")
        assertTrue(updated["login"] == valid["login"])
        val wrong = source("P-256")
        assertEquals(0, document.project(wrong, key, emptyMap()).nativePasskeyCount)
        assertFails { document.patch(wrong, draft, key, "2026-12-15T00:00:00Z") }
    }
}
