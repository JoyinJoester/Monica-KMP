package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultEntry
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
