package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultNoteData
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.vault.JvmVaultCrypto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MonicaAndroidMigrationCodecTest {
    private val codec = MonicaAndroidMigrationCodec(JvmVaultCrypto(defaultKdfIterations = 100_000))

    @Test
    fun `legacy Android CSV maps passwords and secure items with an explicit preview`() {
        val csv = buildString {
            append('\uFEFF')
            appendLine(HEADER)
            appendLine(row(
                "10", "PASSWORD", "Work", "username:joy;password:s3cret;website:https://example.com;email:a@example.com",
                "line one,\nline two", "true", "", "100", "200", "7", "3", "Root/Work", "4", "folder-a",
            ))
            appendLine(row(
                "11", "TOTP", "GitHub", """{"secret":"JBSWY3DPEHPK3PXP","issuer":"GitHub","accountName":"joy","otpType":"TOTP","boundPasswordId":10}""",
                "", "false", "[\"github.png\"]", "101", "201", "7", "", "", "", "",
            ))
            appendLine(row("12", "PASSWORD", "Locked", "username:joy;password:V2|ciphertext", "", "false", "", "102", "202"))
            appendLine(row("13", "ALIEN", "Unknown", "{}", "", "false", "", "103", "203"))
        }

        val result = codec.decodeLegacyCsv(csv.encodeToByteArray(), importedAtEpochMillis = 500)

        assertFalse(result.preview.authenticated)
        assertEquals(1, result.preview.passwordCount)
        assertEquals(1, result.preview.secureItemCount)
        assertEquals(0, result.preview.passkeyCount)
        assertEquals(2, result.preview.skippedItems.size)
        assertTrue(result.preview.skippedItems.any { "Keystore" in it.reason })
        assertTrue(result.preview.skippedItems.any { "Unsupported" in it.reason })

        val password = result.data.entries.single()
        assertEquals("android-password:10", password.id)
        assertEquals("joy", password.username)
        assertEquals("s3cret", password.password)
        assertEquals("line one,\nline two", password.notes)
        assertEquals(7, password.legacyCategoryId)
        assertEquals(3, password.keepassDatabaseId)
        assertEquals(4, password.bitwardenVaultId)

        val authenticator = result.data.secureItems.single().authenticator!!
        assertEquals("JBSWY3DPEHPK3PXP", authenticator.secret)
        assertEquals(10, authenticator.legacyBoundPasswordId)
        assertEquals(listOf("github.png"), result.data.secureItems.single().imageReferences)
    }

    @Test
    fun `legacy Android CSV rejects duplicate type-qualified IDs`() {
        val csv = buildString {
            appendLine(HEADER)
            appendLine(row("1", "PASSWORD", "First", "username:a;password:b", "", "false", "", "1", "1"))
            appendLine(row("1", "PASSWORD", "Second", "username:c;password:d", "", "false", "", "1", "1"))
        }

        val failure = assertFailsWith<MonicaMigrationFormatException> {
            codec.decodeLegacyCsv(csv.encodeToByteArray(), 10)
        }
        assertTrue("Duplicate" in failure.message.orEmpty())
    }

    @Test
    fun `legacy Android CSV reports malformed records without guessing`() {
        val csv = buildString {
            appendLine(HEADER)
            appendLine("1,PASSWORD,Only three fields")
        }

        val result = codec.decodeLegacyCsv(csv.encodeToByteArray(), 10)

        assertEquals(0, result.preview.importCount)
        assertEquals(1, result.preview.skippedItems.size)
        assertTrue("9 to 14" in result.preview.skippedItems.single().reason)
    }

    @Test
    fun `legacy Android CSV rejects ambiguous headers and unterminated quotes`() {
        assertFailsWith<MonicaMigrationFormatException> {
            codec.decodeLegacyCsv("name,url,username,password\n".encodeToByteArray(), 10)
        }
        assertFailsWith<MonicaMigrationFormatException> {
            codec.decodeLegacyCsv((HEADER + "\n1,PASSWORD,Title,\"unfinished").encodeToByteArray(), 10)
        }
    }

    @Test
    fun `authenticated Monica migration bundle round trips all portable records`() {
        val data = sampleData()

        val encoded = codec.encodeAuthenticatedBundle(data, "correct horse battery staple")
        val decoded = codec.decodeAuthenticatedBundle(encoded, "correct horse battery staple")

        assertTrue(codec.isAuthenticatedBundle(encoded))
        assertTrue(decoded.preview.authenticated)
        assertEquals(1, decoded.preview.passwordCount)
        assertEquals(1, decoded.preview.secureItemCount)
        assertEquals(data, decoded.data)
    }

    @Test
    fun `authenticated Monica migration bundle fails closed for wrong password`() {
        val encoded = codec.encodeAuthenticatedBundle(sampleData(), "right-password")

        assertFailsWith<MonicaMigrationAuthenticationException> {
            codec.decodeAuthenticatedBundle(encoded, "wrong-password")
        }
    }

    @Test
    fun `authenticated Monica migration bundle fails closed after ciphertext tampering`() {
        val encoded = codec.encodeAuthenticatedBundle(sampleData(), "right-password")
        val tampered = encoded.copyOf().also { it[it.lastIndex] = (it.last() xor 1) }

        assertFailsWith<MonicaMigrationAuthenticationException> {
            codec.decodeAuthenticatedBundle(tampered, "right-password")
        }
    }

    @Test
    fun `original Android ZIP backup imports supported CSV entries without manual extraction`() {
        val zip = zipOf(
            "passwords.csv" to (
                HEADER + "\n" +
                    row("1", "PASSWORD", "ZIP password", "username:zip;password:zip-secret", "", "false", "", "1", "2") + "\n"
            ),
            "secure_items.csv" to (
                HEADER + "\n" +
                    row("2", "NOTE", "ZIP note", "{\"content\":\"from zip\"}", "", "false", "", "1", "2") + "\n"
            ),
        )

        val result = codec.decodeOriginalAndroidBackup(zip, "", importedAtEpochMillis = 9)

        assertEquals(1, result.preview.passwordCount)
        assertEquals(1, result.preview.secureItemCount)
        assertEquals("zip-secret", result.data.entries.single().password)
        assertEquals("from zip", result.data.secureItems.single().note?.content)
    }

    @Test
    fun `original Android encrypted backup authenticates before ZIP parsing`() {
        val crypto = JvmVaultCrypto(defaultKdfIterations = 100_000)
        val encryptedCodec = MonicaAndroidMigrationCodec(crypto)
        val zip = zipOf("passwords.csv" to (HEADER + "\n" + row("1", "PASSWORD", "ZIP", "username:u;password:p", "", "false", "", "1", "2") + "\n"))
        val salt = crypto.randomBytes(32)
        val key = crypto.deriveKey("backup-password".toCharArray(), salt, 100_000)
        val payload = crypto.encrypt(key, zip, ByteArray(0))
        val encoded = "MONICA_ENC_V1".encodeToByteArray() + salt + payload.nonce + payload.ciphertext

        val result = encryptedCodec.decodeOriginalAndroidBackup(encoded, "backup-password", 9)
        assertTrue(result.preview.authenticated)
        assertEquals("p", result.data.entries.single().password)
        assertFailsWith<MonicaMigrationAuthenticationException> {
            encryptedCodec.decodeOriginalAndroidBackup(encoded, "wrong", 9)
        }
    }

    @Test
    fun `original Android ZIP rejects traversal entries`() {
        val zip = zipOf("../passwords.csv" to (HEADER + "\n"))

        assertFailsWith<MonicaMigrationFormatException> {
            codec.decodeOriginalAndroidBackup(zip, "", 9)
        }
    }

    private fun sampleData() = PortableVaultData(
        exportedAtEpochMillis = 123,
        entries = listOf(
            VaultEntry(
                id = "android-password:1",
                title = "Example",
                username = "joy",
                password = "secret",
                website = "https://example.com",
                legacyAndroidId = 1,
            ),
        ),
        secureItems = listOf(
            VaultSecureItem(
                id = "android-secure:note:2",
                itemType = VaultSecureItemType.NOTE,
                title = "Memo",
                updatedAtEpochMillis = 123,
                note = VaultNoteData("content"),
            ),
        ),
    )

    private fun row(vararg values: String): String = values.joinToString(",") { value ->
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
    }

    private infix fun Byte.xor(other: Int): Byte = (toInt() xor other).toByte()

    private fun zipOf(vararg entries: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { output ->
        ZipOutputStream(output).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.encodeToByteArray())
                zip.closeEntry()
            }
        }
    }.toByteArray()

    private companion object {
        const val HEADER = "ID,Type,Title,Data,Notes,Favorite,ImagePaths,CreatedAt,UpdatedAt,CategoryId,KeePassDatabaseId,KeePassGroupPath,BitwardenVaultId,BitwardenFolderId"
    }
}
