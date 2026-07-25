package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.VaultSecureItemType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BitwardenJsonCodecTest {
    @Test
    fun standardExportMapsAllSupportedCipherTypesAndRemoteOwnership() {
        val encoded = checkNotNull(
            javaClass.classLoader.getResourceAsStream("fixtures/bitwarden-standard.json"),
        ).use { it.readBytes() }

        val result = BitwardenJsonCodec.decode(encoded, vaultId = 42, importedAtEpochMillis = 2_000)

        assertEquals(listOf("cipher-unknown"), result.skippedCipherIds)
        assertEquals(1, result.data.categories.size)
        assertEquals("bitwarden-folder:folder-work", result.data.categories.single().id)
        assertEquals(42, result.data.categories.single().bitwardenVaultId)
        assertEquals("folder-work", result.data.categories.single().bitwardenFolderId)

        val login = result.data.entries.single()
        assertEquals("Example Login", login.title)
        assertEquals(listOf("https://example.com", "androidapp://com.example.app"), login.allWebsites)
        assertEquals("old-password", login.passwordHistory.single().password)
        assertTrue(login.customFields.single().isProtected)
        assertEquals(42, login.bitwardenVaultId)
        assertEquals("cipher-login", login.bitwardenCipherId)
        assertEquals("folder-work", login.bitwardenFolderId)
        assertEquals("2026-07-20T10:11:12.000Z", login.bitwardenRevisionDate)
        assertFalse(login.bitwardenLocalModified)
        assertEquals("attachment-1", login.attachments.single().bitwardenAttachmentId)
        assertEquals("https://vault.bitwarden.test/attachment-1", login.attachments.single().bitwardenUrl)
        assertEquals("encrypted-file-key", login.attachments.single().bitwardenFileKeyEnc)

        assertEquals(
            setOf(VaultSecureItemType.NOTE, VaultSecureItemType.BANK_CARD, VaultSecureItemType.DOCUMENT),
            result.data.secureItems.map { it.itemType }.toSet(),
        )
        val card = result.data.secureItems.single { it.itemType == VaultSecureItemType.BANK_CARD }
        assertEquals("4111111111111111", card.bankCard?.cardNumber)
        assertEquals("folder-work", card.bitwardenFolderId)
        val identity = result.data.secureItems.single { it.itemType == VaultSecureItemType.DOCUMENT }
        assertEquals("Alice Q Example", identity.document?.fullName)
        assertEquals("District", identity.document?.address3)

        val material = result.passkeyMaterials.single()
        assertEquals("private-jwk-material", material.privateKeyValue)
        assertEquals(-7, material.passkey.publicKeyAlgorithm)
        assertEquals("public-cose-key", material.passkey.publicKey)
        assertEquals("bitwarden-import-pending:42:cipher-login:credential-1", material.passkey.privateKeyReference)
        assertEquals(7, material.passkey.signCount)
        assertTrue(material.passkey.isDiscoverable)
    }

    @Test
    fun encodedPortableDataCanBeDecodedWithoutLosingSupportedValues() {
        val fixture = checkNotNull(
            javaClass.classLoader.getResourceAsStream("fixtures/bitwarden-standard.json"),
        ).use { it.readBytes() }
        val importResult = BitwardenJsonCodec.decode(fixture, vaultId = 42, importedAtEpochMillis = 2_000)
        val imported = importResult.data
        val privateKeys = importResult.passkeyMaterials.associate { it.passkey.id to it.privateKeyValue }

        val decoded = BitwardenJsonCodec.decode(
            BitwardenJsonCodec.encode(imported, privateKeys),
            vaultId = 42,
            importedAtEpochMillis = 3_000,
        ).data

        assertEquals(imported.entries.single().title, decoded.entries.single().title)
        assertEquals(imported.entries.single().password, decoded.entries.single().password)
        assertEquals(imported.entries.single().passwordHistory.map { it.password }, decoded.entries.single().passwordHistory.map { it.password })
        assertEquals(imported.entries.single().customFields.map { it.value }, decoded.entries.single().customFields.map { it.value })
        assertEquals(imported.secureItems.map { it.itemType }.toSet(), decoded.secureItems.map { it.itemType }.toSet())
        assertEquals(imported.passkeys.single().credentialId, decoded.passkeys.single().credentialId)
        assertEquals(imported.passkeys.single().publicKey, decoded.passkeys.single().publicKey)
    }

    @Test
    fun encryptedExportIsRejectedBeforeReadingItems() {
        val error = assertFailsWith<IllegalArgumentException> {
            BitwardenJsonCodec.decode(
                """{"encrypted":true,"folders":[],"items":[]}""".encodeToByteArray(),
                vaultId = 1,
                importedAtEpochMillis = 1,
            )
        }

        assertTrue(error.message.orEmpty().contains("Encrypted Bitwarden JSON"))
    }

    @Test
    fun passkeyExportRequiresPrivateKeyMaterial() {
        val fixture = checkNotNull(
            javaClass.classLoader.getResourceAsStream("fixtures/bitwarden-standard.json"),
        ).use { it.readBytes() }
        val imported = BitwardenJsonCodec.decode(fixture, vaultId = 42, importedAtEpochMillis = 2_000).data

        assertFailsWith<IllegalArgumentException> {
            BitwardenJsonCodec.encode(imported)
        }
    }
}
