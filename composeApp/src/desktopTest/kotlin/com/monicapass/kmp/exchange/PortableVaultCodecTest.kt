package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultPasswordHistoryEntry
import com.monicapass.kmp.domain.PasswordUrlRules
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.MemoryVaultStorage
import com.monicapass.kmp.vault.SecureVaultService
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class PortableVaultCodecTest {
    @Test fun bitwardenLoginExportProjectsOnlyReviewedFields() {
        val rule = PasswordUrlRules.Rule("https://example.org", PasswordUrlRules.Mode.NEVER)
        val row = VaultEntry("omit-id", "Test", "name", "current", category = "Work", isFavorite = true,
            authenticatorKey = "JBSWY3DPEHPK3PXP", passwordHistory = listOf(VaultPasswordHistoryEntry("v", "old-secret", 101)),
            customFields = listOf(
                VaultCustomField("a", "monica.content.block.1", "omit-block"),
                VaultCustomField("b", "extra", "value", isProtected = true),
                VaultCustomField("c", PasswordUrlRules.FIELD, PasswordUrlRules.encode(listOf(rule))),
            ),
            attachments = listOf(VaultAttachment("file", "LOCAL", "omit-file", sizeBytes = 2,
                createdAtEpochMillis = 1, updatedAtEpochMillis = 1)),
            bitwardenLoginExtras = kotlinx.serialization.json.buildJsonObject {
                put("metadata", kotlinx.serialization.json.JsonPrimitive("omit-extra"))
            })
        val rows = listOf(row.copy(loginType = "password"), row.copy(isArchived = true), row.copy(isDeleted = true),
            row.copy(wifiMetadata = "omit-wifi"), row.copy(barcodePayload = "omit-barcode"),
            row.copy(loginType = VaultEntry.LOGIN_TYPE_SSH_KEY),
            row.copy(customFields = listOf(VaultCustomField("d", "monica_api_key_type", "API_KEY"))))
        for (otp in listOf(false, true)) for (history in listOf(false, true)) {
            val bytes = BitwardenJsonCodec.encode(bitwardenLoginData(rows, emptyList(), 5, otp, history))
            val json = bytes.decodeToString()
            assertFalse(json.contains("omit-"))
            assertEquals(otp, json.contains(row.authenticatorKey))
            assertEquals(history, json.contains("old-secret"))
            val login = BitwardenJsonCodec.decode(bytes, 1, 6).data.entries.single()
            assertEquals("Work", login.category)
            assertEquals(true, login.isFavorite)
            assertEquals(listOf(rule), PasswordUrlRules.read(login.customFields))
            assertEquals(true, login.customFields.single { it.title == "extra" }.isProtected)
            assertEquals(if (otp) row.authenticatorKey else "", login.authenticatorKey)
            assertEquals(if (history) "old-secret" else null, login.passwordHistory.singleOrNull()?.password)
        }
    }

    @Test fun staleReviewEmptyReplacementAndDanglingLinksCannotOverwriteTheVault() = runTest {
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        service.create("test-master")
        val original = VaultEntry("owner", "Original", "user", "example", websites = listOf("https://example.org"))
        service.upsert(original)
        val target = service.importTarget()
        val review = service.csvExportReview()
        assertEquals(1, review.extraUrls)
        val data = PortableVaultData(exportedAtEpochMillis = 1,
            entries = listOf(VaultEntry("sso", "Linked", "user", "", ssoRefEntryId = "owner")))
        kotlin.test.assertFailsWith<TransferBlocked> { service.importPortableData(data, PortableImportMode.REPLACE, 2, target) }
        kotlin.test.assertFailsWith<TransferBlocked> { service.importPortableData(data.copy(entries = emptyList()), PortableImportMode.REPLACE, 2) }
        assertEquals(listOf("owner"), service.getAll().map { it.id })
        service.importPortableData(data, PortableImportMode.MERGE, 2, target)
        kotlin.test.assertFailsWith<TransferBlocked> { service.reviewedCsvEntries(review.target) }
        kotlin.test.assertFailsWith<TransferBlocked> { service.importPortableData(data, PortableImportMode.MERGE, 3, target) }
        val newer = service.importTarget()
        service.lock()
        service.unlock("test-master")
        kotlin.test.assertFailsWith<TransferBlocked> { service.importPortableData(data, PortableImportMode.MERGE, 4, newer) }
        assertEquals(setOf("owner", "sso"), service.getAll().map { it.id }.toSet())
        service.close()
    }

    @Test
    fun versionedFixtureAcceptsUnknownFutureFields() {
        val encoded = checkNotNull(
            javaClass.classLoader.getResourceAsStream("fixtures/portable-vault-v1.json"),
        ).use { it.readBytes() }

        val decoded = PortableVaultCodec.decode(encoded)

        assertEquals(1, decoded.version)
        assertEquals("fixture-password", decoded.entries.single().id)
        assertEquals("fixture-secret", decoded.entries.single().password)
        assertEquals("Fixtures", decoded.categories.single().name)
    }

    @Test
    fun completeStructuredExportRoundTripsAllDomainCollections() {
        val original = PortableVaultData(
            exportedAtEpochMillis = 1_000,
            entries = listOf(VaultEntry("password", "Account", "user", "secret")),
            secureItems = listOf(
                VaultSecureItem(
                    id = "authenticator",
                    itemType = VaultSecureItemType.AUTHENTICATOR,
                    title = "OTP",
                    authenticator = VaultAuthenticatorData("JBSWY3DPEHPK3PXP"),
                ),
            ),
            passkeys = listOf(
                VaultPasskey(
                    id = "passkey-1",
                    credentialId = "credential-1",
                    rpId = "example.com",
                    rpName = "Example",
                    userId = "user-1",
                    userName = "user@example.com",
                    userDisplayName = "Example User",
                    publicKey = "public-key",
                    privateKeyReference = "platform:credential-1",
                    isFavorite = true,
                ),
            ),
        )

        assertEquals(original, PortableVaultCodec.decode(PortableVaultCodec.encode(original)))
    }

    @Test
    fun mergeAndReplaceImportsPersistInsideEncryptedVault() = runTest {
        val storage = MemoryVaultStorage()
        val service = SecureVaultService(
            storage,
            JvmVaultCrypto(defaultKdfIterations = 10_000),
        )
        service.create("master-password")
        service.saveEntry(
            VaultEntry("local", "Local", "user", "local-secret"),
            changedAtEpochMillis = 100,
        )
        val fixture = PortableVaultData(
            exportedAtEpochMillis = 200,
            entries = listOf(
                VaultEntry("imported", "Imported", "user", "imported-secret"),
            ),
        )

        service.importPortableData(fixture, PortableImportMode.MERGE, importedAtEpochMillis = 200)
        assertEquals(listOf("local", "imported"), service.getAll().map(VaultEntry::id))

        service.importPortableData(fixture, PortableImportMode.REPLACE, importedAtEpochMillis = 300)
        assertEquals(listOf("imported"), service.getAll().map(VaultEntry::id))
        assertFalse(storage.bytes!!.decodeToString().contains("imported-secret"))
    }
}
