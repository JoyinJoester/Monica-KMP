package com.monicapass.kmp.exchange

import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.VaultAuthenticationException
import kotlinx.serialization.json.*
import takagi.ru.monica.data.BackupEncryptionFormat
import takagi.ru.monica.utils.PortableBackupCrypto
import kotlin.test.*

/** Executes the verbatim Android crypto reference; original Android sources are never changed. */
class AndroidBackupEncryptionCompatibilityTest {
    @Test fun allTenPublishedAndroidPythonAndOpenJdkVectorsMatch() {
        val stream = checkNotNull(javaClass.getResourceAsStream("/interop/portable-backup-encryption-vectors.json"))
        val vectors = stream.use { Json.parseToJsonElement(it.readBytes().decodeToString()).jsonObject["vectors"]!!.jsonArray }
        assertEquals(10, vectors.size)
        for (element in vectors) {
            val vector = element.jsonObject
            fun text(key: String) = vector[key]!!.jsonPrimitive.content
            val version = text("version").toInt()
            val format = if (version == 1) AndroidBackupFormat.COMPATIBLE_V1 else AndroidBackupFormat.ENHANCED_V2
            val password = text("password")
            val plaintext = text("plaintextHex").unhex()
            val envelope = text("envelopeHex").unhex()
            assertContentEquals(plaintext, AndroidBackupEncryption.decrypt(envelope, password), text("id"))
            val encoded = AndroidBackupEncryption.encryptWithParameters(plaintext, password, format,
                text("saltHex").unhex(), text("nonceHex").unhex())
            assertContentEquals(envelope, encoded, text("id"))
            val chars = password.toCharArray()
            val key = try { JvmVaultCrypto().deriveKey(chars, text("saltHex").unhex(), text("iterations").toInt()) }
            finally { chars.fill('\u0000') }
            try { assertContentEquals(text("derivedKeyHex").unhex(), key, text("id")) } finally { key.fill(0) }
        }
    }

    @Test fun originalAndroidAndKmpDecryptEachOthersFreshArchives() {
        val plaintext = ByteArray(257) { it.toByte() }
        for ((format, androidFormat) in formats) {
            for (password in listOf("Synthetic-中文-🔒", " é ", "e\u0301")) {
                val original = PortableBackupCrypto.encrypt(plaintext, password, androidFormat)
                assertContentEquals(plaintext, AndroidBackupEncryption.decrypt(original, password))
                val kmp = AndroidBackupEncryption.encrypt(plaintext, password, format)
                assertContentEquals(plaintext, PortableBackupCrypto.decrypt(kmp, password))
                assertFalse(original.contentEquals(kmp))
                assertEquals(if (format == AndroidBackupFormat.COMPATIBLE_V1) "MONICA_ENC_V1" else "MONICA_ENC_V2", kmp.copyOfRange(0, 13).decodeToString())
            }
        }
    }

    @Test fun exactAndroidProfilesRejectUnknownVersionsAndEveryParameterChange() {
        val original = PortableBackupCrypto.encrypt(byteArrayOf(1,2,3), "synthetic", BackupEncryptionFormat.ENHANCED_V2)
        // No malformed parameter is allowed to select a different cost or allocation.
        for (index in 13..23) {
            val tampered = original.copyOf().also { it[index] = (it[index].toInt() xor 1).toByte() }
            assertFailsWith<IllegalArgumentException> { AndroidBackupEncryption.decrypt(tampered, "synthetic") }
        }
        val unknown = original.copyOf().also { it[12] = '9'.code.toByte() }
        val migration = MonicaAndroidMigrationCodec(JvmVaultCrypto())
        assertTrue(migration.isOriginalEncryptedBackup(unknown))
        assertFailsWith<MonicaMigrationFormatException> { migration.decodeOriginalAndroidBackup(unknown, "synthetic", 1) }
        for (length in listOf(0,12,13,57,67,68,83)) {
            assertFailsWith<IllegalArgumentException> { AndroidBackupEncryption.decrypt(original.copyOf(length), "synthetic") }
        }
    }

    @Test fun headerCiphertextAndTagAreAuthenticatedWithoutPasswordNormalization() {
        val password = " e\u0301 🔒 "
        val envelope = AndroidBackupEncryption.encrypt(byteArrayOf(1,2,3), password, AndroidBackupFormat.ENHANCED_V2)
        for (index in listOf(24,55,56,67,68,envelope.lastIndex)) {
            val tampered = envelope.copyOf().also { it[index] = (it[index].toInt() xor 1).toByte() }
            assertFailsWith<VaultAuthenticationException> { AndroidBackupEncryption.decrypt(tampered, password) }
        }
        for (wrong in listOf(password.trim(), password.replace("e\u0301", "é"), "wrong")) {
            assertFailsWith<VaultAuthenticationException> { AndroidBackupEncryption.decrypt(envelope, wrong) }
        }
        assertFailsWith<IllegalArgumentException> { AndroidBackupEncryption.encrypt(byteArrayOf(), "bad\uD800", AndroidBackupFormat.ENHANCED_V2) }
        assertFailsWith<IllegalArgumentException> { AndroidBackupEncryption.decrypt(envelope, "bad\uDC00") }
    }

    private val formats = listOf(AndroidBackupFormat.COMPATIBLE_V1 to BackupEncryptionFormat.COMPATIBLE_V1,
        AndroidBackupFormat.ENHANCED_V2 to BackupEncryptionFormat.ENHANCED_V2)

    private fun String.unhex(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
