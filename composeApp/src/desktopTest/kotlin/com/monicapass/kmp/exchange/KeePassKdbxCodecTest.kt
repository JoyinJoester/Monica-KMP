package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultBankCardData
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultNoteData
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue

class KeePassKdbxCodecTest {
    private val data = PortableVaultData(
        exportedAtEpochMillis = 1_000,
        attachmentPayloads = mapOf("attachment" to java.util.Base64.getEncoder().encodeToString(ByteArray(128) { it.toByte() })),
        entries = listOf(
            VaultEntry(
                id = "local-entry",
                title = "Example",
                username = "user",
                password = "secret",
                website = "https://example.com",
                category = "Work",
                keepassGroupPath = "Work/Engineering",
                customFields = listOf(
                    VaultCustomField("recovery", "Recovery", "hidden", isProtected = true),
                ),
                passwordHistory = listOf(
                    com.monicapass.kmp.domain.VaultPasswordHistoryEntry(
                        id = "history",
                        password = "old-secret",
                        lastUsedAtEpochMillis = 900,
                    ),
                ),
                attachments = listOf(
                    VaultAttachment(
                        id = "attachment",
                        source = VaultAttachment.SOURCE_LOCAL,
                        fileName = "recovery.txt",
                        sizeBytes = 128,
                        localPath = "vault://attachment",
                        createdAtEpochMillis = 800,
                        updatedAtEpochMillis = 900,
                    ),
                ),
            ),
            VaultEntry(
                id = "deleted-entry",
                title = "Deleted",
                username = "old-user",
                password = "old-secret",
                isDeleted = true,
            ),
        ),
        secureItems = listOf(
            VaultSecureItem(
                id = "otp-item",
                itemType = VaultSecureItemType.AUTHENTICATOR,
                title = "Example OTP",
                keepassGroupPath = "Work/Authenticators",
                authenticator = VaultAuthenticatorData(
                    secret = "JBSWY3DPEHPK3PXP",
                    issuer = "Example",
                    accountName = "alice@example.com",
                    period = 45,
                    digits = 8,
                    algorithm = "SHA256",
                ),
            ),
            VaultSecureItem(
                id = "note-item",
                itemType = VaultSecureItemType.NOTE,
                title = "Recovery Note",
                note = VaultNoteData("multiline\nnote", tags = listOf("recovery"), isMarkdown = true),
            ),
            VaultSecureItem(
                id = "card-item",
                itemType = VaultSecureItemType.BANK_CARD,
                title = "Company Card",
                bankCard = VaultBankCardData(
                    cardNumber = "4111111111111111",
                    cardholderName = "Alice Example",
                    expiryMonth = "12",
                    expiryYear = "2030",
                    cvv = "123",
                    brand = "Visa",
                ),
            ),
        ),
        passkeys = listOf(
            VaultPasskey(
                id = "passkey-item",
                credentialId = "credential-id",
                rpId = "example.com",
                rpName = "Example",
                userId = "user-handle",
                userName = "alice@example.com",
                userDisplayName = "Alice",
                publicKey = "public-cose-key",
                privateKeyReference = "platform-key-reference",
                boundPasswordId = "local-entry",
            ),
        ),
    )

    @Test fun missingOrUnownedBytesAreRejectedBeforeKdbxWrite() {
        for (payloads in listOf(emptyMap(), mapOf("attachment" to "AQI="), data.attachmentPayloads + ("orphan" to "AA=="))) {
            kotlin.test.assertFailsWith<TransferBlocked> {
                encodeKeePassKdbx(data.copy(attachmentPayloads = payloads), KdbxCredentials(password = "test"))
            }
        }
    }

    @Test
    fun kdbx4PasswordRoundTripPreservesOwnershipFieldsAndRecycleBin() {
        val credentials = KdbxCredentials(password = "kdbx-password")
        val encoded = encodeKeePassKdbx(data, credentials, "Monica Test")
        val decoded = decodeKeePassKdbx(encoded, credentials, databaseId = 7, importedAtEpochMillis = 2_000)

        assertEquals(2, decoded.entries.size)
        val active = decoded.entries.first { it.id == "local-entry" }
        assertEquals("Example", active.title)
        assertEquals("Work/Engineering", active.keepassGroupPath)
        assertEquals(7, active.keepassDatabaseId)
        assertEquals("hidden", active.customFields.single().value)
        assertTrue(active.customFields.single().isProtected)
        assertEquals(listOf("old-secret"), active.passwordHistory.map { it.password })
        assertEquals(null, active.attachments.single().localPath)
        assertEquals(data.attachmentPayloads, decoded.attachmentPayloads)
        assertTrue(decoded.entries.first { it.id == "deleted-entry" }.isDeleted)
        assertEquals(3, decoded.secureItems.size)
        val authenticator = decoded.secureItems.single { it.id == "otp-item" }
        assertEquals("JBSWY3DPEHPK3PXP", authenticator.authenticator?.secret)
        assertEquals(45, authenticator.authenticator?.period)
        assertEquals("Work/Authenticators", authenticator.keepassGroupPath)
        assertEquals("multiline\nnote", decoded.secureItems.single { it.id == "note-item" }.note?.content)
        assertEquals("123", decoded.secureItems.single { it.id == "card-item" }.bankCard?.cvv)
        val passkey = decoded.passkeys.single()
        assertEquals("credential-id", passkey.credentialId)
        assertEquals("public-cose-key", passkey.publicKey)
        assertTrue(passkey.privateKeyReference.startsWith("keepass-import-pending:"))
        assertEquals("MATERIAL_REQUIRED", passkey.syncStatus)
        assertEquals(VaultPasskey.MODE_KEEPASS, passkey.passkeyMode)
    }

    @Test
    fun wrongPasswordIsRejectedBeforeImport() {
        val encoded = encodeKeePassKdbx(data, KdbxCredentials(password = "correct"))
        assertFails {
            decodeKeePassKdbx(encoded, KdbxCredentials(password = "wrong"), 1, 2_000)
        }
    }

    @Test
    fun keyFileCredentialRoundTripUsesRawThirtyTwoByteKey() {
        val keyFile = ByteArray(32) { it.toByte() }
        val credentials = KdbxCredentials(keyFileBytes = keyFile)
        val encoded = encodeKeePassKdbx(data, credentials)
        val decoded = decodeKeePassKdbx(encoded, credentials, databaseId = 3, importedAtEpochMillis = 2_000)
        assertEquals(setOf("local-entry", "deleted-entry"), decoded.entries.map { it.id }.toSet())
    }
}
