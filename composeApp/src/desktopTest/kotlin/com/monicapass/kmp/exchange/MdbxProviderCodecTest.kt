package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultBankCardData
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultNoteData
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class MdbxProviderCodecTest {
    private val keys = com.monicapass.kmp.passkey.PortablePasskeyCrypto.generate(-50)
    private val data = PortableVaultData(
        exportedAtEpochMillis = 1_000,
        categories = listOf(
            VaultCategory(
                id = "mdbx-folder:9:work",
                name = "Work",
                mdbxDatabaseId = 9,
            ),
        ),
        entries = listOf(
            VaultEntry(
                id = "password-room",
                title = "Example",
                username = "alice",
                password = "secret",
                category = "Work",
                categoryId = "mdbx-folder:9:work",
                mdbxDatabaseId = 9,
                mdbxFolderId = "work",
                customFields = emptyList(),
                attachments = listOf(
                    VaultAttachment(
                        id = "attachment-1",
                        source = VaultAttachment.SOURCE_LOCAL,
                        fileName = "recovery.txt",
                        mimeType = "text/plain",
                        sizeBytes = 128,
                        sha256Hex = "abc",
                        wrappedCek = "wrapped",
                        localPath = "webdav://attachment-1",
                        createdAtEpochMillis = 800,
                        updatedAtEpochMillis = 900,
                    ),
                ),
            ),
        ),
        secureItems = listOf(
            VaultSecureItem(
                id = "otp",
                itemType = VaultSecureItemType.AUTHENTICATOR,
                title = "OTP",
                authenticator = VaultAuthenticatorData(
                    secret = "JBSWY3DPEHPK3PXP",
                    issuer = "Example",
                    accountName = "alice",
                    period = 45,
                ),
                mdbxDatabaseId = 9,
                mdbxFolderId = "work",
                categoryId = "mdbx-folder:9:work",
            ),
            VaultSecureItem(
                id = "note",
                itemType = VaultSecureItemType.NOTE,
                title = "Note",
                note = VaultNoteData("private note"),
            ),
            VaultSecureItem(
                id = "card",
                itemType = VaultSecureItemType.BANK_CARD,
                title = "Card",
                bankCard = VaultBankCardData(
                    cardNumber = "4111111111111111",
                    cardholderName = "Alice",
                    expiryMonth = "12",
                    expiryYear = "2030",
                    cvv = "123",
                ),
            ),
        ),
        passkeys = listOf(
            VaultPasskey(
                id = "passkey",
                credentialId = "credential",
                rpId = "example.com",
                rpName = "Example",
                userId = "user",
                userName = "alice",
                userDisplayName = "Alice",
                publicKey = keys.publicSpki, publicKeyAlgorithm = -50,
                privateKeyReference = "", privateKeyPkcs8 = keys.privatePkcs8,
                passkeyMode = VaultPasskey.MODE_SOFTWARE, isBackupEligible = true,
                fido2Extensions = kotlinx.serialization.json.Json.parseToJsonElement("""{"future":{"version":1}}"""),
                mdbxMetadata = kotlinx.serialization.json.buildJsonObject { put("future", kotlinx.serialization.json.JsonPrimitive(42)) },
                mdbxEntryId = "original-key-id",
                boundPasswordId = "password-room",
                mdbxDatabaseId = 9,
                mdbxFolderId = "work",
            ),
        ),
    )

    @Test
    fun mdbx1RoundTripPreservesDomainAndSyncState() {
        val snapshot = MdbxProviderCodec.encode(
            data = data,
            databaseId = 9,
            remoteStates = mapOf(
                "password-room" to MdbxRemoteState("commit-1", 7, "2026-07-21T00:00:00Z"),
                "passkey" to MdbxRemoteState("commit-2", 8, "2026-07-21T00:00:00Z"),
            ),
            pendingMutations = listOf(MdbxPendingMutation("mutation-1", "entry", "password:password-room", "UPDATE")),
            tombstones = listOf(MdbxTombstone("entry", "deleted-entry", "commit-0")),
            conflicts = listOf(
                MdbxConflictEvidence(
                    conflictId = "conflict-1",
                    objectType = "entry",
                    objectId = "password:password-room",
                    baseCommitId = "base",
                    localCommitId = "local",
                    incomingCommitId = "incoming",
                    conflictingFields = listOf("password"),
                ),
            ),
        )

        val result = MdbxProviderCodec.decode(snapshot, importedAtEpochMillis = 2_000)

        assertEquals("secret", result.data.entries.single().password)
        assertEquals(VaultAttachment.SOURCE_MDBX, result.data.entries.single().attachments.single().source)
        assertEquals("webdav://attachment-1", result.data.entries.single().attachments.single().localPath)
        assertEquals("commit-1", result.remoteStates["password-room"]?.headCommitId)
        assertEquals(7, result.remoteStates["password-room"]?.objectClock)
        assertEquals("JBSWY3DPEHPK3PXP", result.data.secureItems.single { it.id == "otp" }.authenticator?.secret)
        assertEquals("private note", result.data.secureItems.single { it.id == "note" }.note?.content)
        assertEquals("4111111111111111", result.data.secureItems.single { it.id == "card" }.bankCard?.cardNumber)
        val imported = result.data.passkeys.single()
        assertEquals("original-key-id", imported.mdbxEntryId)
        assertEquals(kotlinx.serialization.json.JsonPrimitive(42), imported.mdbxMetadata?.get("future"))
        assertEquals("commit-2", result.remoteStates["passkey"]?.headCommitId)
        assertEquals(8L, result.remoteStates["passkey"]?.objectClock)
        assertTrue(keys.privatePkcs8 == imported.privateKeyPkcs8)
        assertEquals(-50, imported.publicKeyAlgorithm)
        assertEquals("password-room", imported.boundPasswordId)
        assertEquals(data.passkeys.single().fido2Extensions, imported.fido2Extensions)
        assertTrue(imported.isBackupEligible && !imported.isBackedUp)
        assertEquals(1, result.pendingMutations.size)
        assertEquals(1, result.tombstones.size)
        assertEquals(1, result.conflicts.size)
    }

    @Test
    fun legacyAndroidPayloadsMapWithoutPortableExtension() {
        val snapshot = MdbxDecryptedSnapshot(
            databaseId = 12,
            folders = listOf(MdbxDecryptedFolderRecord("folder-1", name = "Personal")),
            entries = listOf(
                MdbxDecryptedEntryRecord(
                    entryId = "password:1",
                    entryType = "login",
                    title = "Legacy Login",
                    payloadJson = """
                        {
                          "kind":"password",
                          "monica_id":"1",
                          "username":"legacy-user",
                          "password_plain":"legacy-secret",
                          "website":"https://legacy.example",
                          "mdbx_folder_id":"folder-1",
                          "custom_fields":[{"title":"Recovery","value":"code","is_protected":true,"sort_order":2}]
                        }
                    """.trimIndent(),
                ),
                MdbxDecryptedEntryRecord(
                    entryId = "totp:2",
                    entryType = "totp",
                    title = "Legacy OTP",
                    payloadJson = """
                        {"kind":"totp","monica_id":"2","mdbx_folder_id":"folder-1",
                         "item_data":"{\"secret\":\"JBSWY3DPEHPK3PXP\",\"issuer\":\"Legacy\"}"}
                    """.trimIndent(),
                ),
            ),
        )

        val result = MdbxProviderCodec.decode(snapshot, importedAtEpochMillis = 3_000)

        assertEquals("legacy-secret", result.data.entries.single().password)
        assertEquals("Personal", result.data.entries.single().category)
        assertTrue(result.data.entries.single().customFields.single().isProtected)
        assertEquals("Legacy", result.data.secureItems.single().authenticator?.issuer)
    }

    @Test
    fun passkeyExportRequiresPlatformMaterialAndFormatVersionIsChecked() {
        assertFailsWith<IllegalArgumentException> {
            MdbxProviderCodec.encode(data.copy(passkeys = listOf(data.passkeys.single().copy(
                privateKeyPkcs8 = null, privateKeyReference = "device", passkeyMode = VaultPasskey.MODE_LEGACY))), databaseId = 9)
        }
        assertFailsWith<IllegalArgumentException> {
            MdbxProviderCodec.decode(
                MdbxDecryptedSnapshot(formatVersion = "MDBX-0", databaseId = 9),
                importedAtEpochMillis = 1,
            )
        }
    }
}
