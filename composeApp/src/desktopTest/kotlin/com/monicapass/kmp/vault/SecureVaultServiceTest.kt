package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultLinkedApp
import com.monicapass.kmp.domain.VaultPasswordHistoryEntry
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultBankCardData
import com.monicapass.kmp.domain.VaultBillingAddressData
import com.monicapass.kmp.domain.VaultDocumentData
import com.monicapass.kmp.domain.VaultDocumentType
import com.monicapass.kmp.domain.VaultNoteData
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.domain.VaultPaymentAccountData
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.nearby.NearbyReceived
import com.monicapass.kmp.nearby.NearbyMode
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SecureVaultServiceTest {
    @Test fun deviceTrustIsLocalAndIncomingLoginsAreAdditiveAcrossRetries() = runTest {
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        service.create("test-vault")
        val generation = service.sessionGeneration
        val peer = com.monicapass.kmp.nearby.NearbyPeer("a", "b", "device", "id", "synthetic", "127.0.0.1")
        service.saveNearbyPeer(generation, null, peer)
        val row = VaultEntry("nearby-1", "Test", "alice", "synthetic")
        val initial = service.receiveNearby(generation, peer, NearbyReceived(listOf(row, row), 0))
        assertEquals(1, initial.added)
        assertEquals(1, initial.skipped)
        val update = NearbyReceived(listOf(row.copy(password = "changed")), 0)
        val review = service.receiveNearby(generation, initial.peer, update)
        assertEquals(0, review.added)
        assertEquals(row, review.changes.single().local.login)
        assertEquals(row.password, service.getAll().single().password)
        val backup = service.exportEncryptedBackup()
        service.lock()
        service.unlock("test-vault")
        val current = service.sessionGeneration
        assertEquals(review.peer, service.nearbySnapshot(current).peer)
        assertEquals(1, service.nearbySnapshot(current).changes.size)
        kotlin.test.assertFails { service.applyNearby(generation, review, setOf(row.id), 10) }
        val fresh = service.receiveNearby(current, review.peer, update)
        service.applyNearby(current, fresh, setOf(row.id), 20)
        val saved = service.getAll().single()
        assertEquals("changed", saved.password)
        assertEquals(row.password, saved.passwordHistory.single().password)
        assertTrue(service.nearbySnapshot(current).outgoing(NearbyMode.BOTH).isEmpty())
        val paired = checkNotNull(service.nearbySnapshot(current).peer)
        val stale = service.receiveNearby(current, paired, NearbyReceived(listOf(row), 0))
        service.upsert(saved.copy(notes = "edited locally"))
        kotlin.test.assertFails { service.applyNearby(current, stale, setOf(row.id), 30) }
        assertTrue(service.receiveNearby(current, stale.peer, update).changes.isEmpty())
        val outgoing = service.nearbySnapshot(current)
        assertTrue(outgoing.changes.isEmpty())
        assertTrue(outgoing.outgoing(NearbyMode.SEND).isEmpty())
        assertEquals("edited locally", outgoing.outgoing(NearbyMode.BOTH).single().notes)
        service.saveNearbyPeer(current, outgoing.peer, null)
        service.saveNearbyPeer(current, null, peer.copy(remoteId = "c"))
        assertTrue(service.nearbySnapshot(current).outgoing(NearbyMode.BOTH).isEmpty())
        val other = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        other.restoreEncryptedBackup(backup, "test-vault")
        other.unlock("test-vault")
        assertEquals(row.password, other.getAll().single().password)
        assertEquals(null, other.nearbySnapshot(other.sessionGeneration).peer)
    }

    @Test fun nearbyReplayCannotUndoAConfirmedEditOrDisplaceANewerReview() = runTest {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        vault.create("test-vault")
        val generation = vault.sessionGeneration
        val peer = com.monicapass.kmp.nearby.NearbyPeer("a", "b", "Phone", "p", "synthetic", "127.0.0.1")
        vault.saveNearbyPeer(generation, null, peer)
        val row = VaultEntry("nearby-1", "Site", "user", "initial")
        fun incoming(password: String, version: Int): NearbyReceived {
            val clock = kotlinx.serialization.json.JsonObject(mapOf("b" to kotlinx.serialization.json.JsonPrimitive(version)))
            return NearbyReceived(listOf(row.copy(password = password)), 0, clocks = mapOf(row.id to clock))
        }
        val added = vault.receiveNearby(generation, peer, incoming("initial", 1))
        assertTrue(vault.nearbySnapshot(generation).returning.isEmpty())
        val edited = row.copy(password = "edited")
        vault.upsert(edited)
        assertEquals(edited, vault.nearbySnapshot(generation).returning.single())
        val confirmed = vault.confirmNearby(generation, added.peer, listOf(edited))
        assertTrue(vault.receiveNearby(generation, confirmed, incoming("initial", 1)).changes.isEmpty())
        val review = vault.receiveNearby(generation, confirmed, incoming("latest", 3))
        assertTrue(vault.receiveNearby(generation, review.peer, incoming("old", 2)).changes.isEmpty())
        assertEquals("latest", vault.nearbySnapshot(generation).changes.single().remote.login?.password)
        vault.applyNearby(generation, review, emptySet(), 50)
        assertEquals(edited, vault.nearbySnapshot(generation).returning.single())
        vault.close()
    }

    @Test fun nearbyDeltaTracksEachDeviceAndReviewsConflictTrashAndRestore() = runTest {
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        service.create("test-vault")
        val generation = service.sessionGeneration
        val first = com.monicapass.kmp.nearby.NearbyPeer("a", "b", "One", "p1", "synthetic", "127.0.0.1", automatic = true)
        val second = first.copy(remoteId = "c", pairId = "p2", automatic = false)
        val local = VaultEntry("local", "Site", "user", "old")
        service.upsert(local)
        service.upsert(local.copy(id = "never-sent", isDeleted = true, deletedAtEpochMillis = 1))
        service.saveNearbyPeer(generation, null, first)
        service.saveNearbyPeer(generation, null, second)
        assertEquals(listOf("p1"), service.automaticDevices(generation))
        fun remote(row: VaultEntry) = NearbyReceived(listOf(row.copy(id = "nearby-1")), 0, mapOf("nearby-1" to local.id))
        var peer = service.confirmNearby(generation, first, listOf(local))
        assertTrue(service.nearbySnapshot(generation, "p1").entries.isEmpty())
        assertEquals(listOf(local), service.nearbySnapshot(generation, "p2").entries)
        service.upsert(local.copy(notes = "offline"))
        val update = local.copy(password = "new", isFavorite = true, category = "Work",
            passwordHistory = listOf(VaultPasswordHistoryEntry("remote", "old", 15)))
        val conflict = service.receiveNearby(generation, peer, remote(update))
        assertTrue(conflict.changes.single().conflict)
        assertTrue(service.nearbySnapshot(generation, "p1").entries.isEmpty())
        service.applyNearby(generation, conflict, setOf(local.id), 20)
        val changed = service.getAll().single { it.id == local.id }
        assertTrue(changed.isFavorite)
        assertEquals(service.getCategories().single().id, changed.categoryId)
        assertEquals(listOf("old"), changed.passwordHistory.map { it.password })
        peer = checkNotNull(service.nearbySnapshot(generation, "p1").peer)
        val trash = service.receiveNearby(generation, peer, remote(update.copy(isDeleted = true, deletedAtEpochMillis = 25)))
        assertFalse(trash.changes.single().conflict)
        assertFalse(service.getAll().single { it.id == local.id }.isDeleted)
        service.applyNearby(generation, trash, setOf(local.id), 30)
        peer = checkNotNull(service.nearbySnapshot(generation, "p1").peer)
        val restore = service.receiveNearby(generation, peer, remote(update))
        assertTrue(restore.changes.single().local.isDeleted)
        service.applyNearby(generation, restore, setOf(local.id), 40)
        assertFalse(service.getAll().single { it.id == local.id }.isDeleted)
        service.saveNearbyPeer(generation, second, null)
        assertEquals("p1", service.nearbySnapshot(generation).devices.single().pairId)
        service.lock()
        assertTrue(service.automaticDevices(generation).isEmpty())
        service.unlock("test-vault")
        assertTrue(service.automaticDevices(generation).isEmpty())
        assertEquals(listOf("p1"), service.automaticDevices(service.sessionGeneration))
        service.close()
    }

    @Test fun archivedCsvPasswordsRemainArchivedAcrossReplacementAndUnlock() = runTest {
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        service.create("test-vault")
        val archived = VaultEntry("old", "Archive", "demo", "example", isArchived = true)
        service.importPasswordRows(listOf(archived), false, service.importTarget(), 10L)
        assertEquals(0, service.importTarget().activePasswords)
        service.importPasswordRows(listOf(archived.copy(id = "new", isArchived = false)), true, service.importTarget(), 20L)
        service.lock()
        assertIs<VaultOpenResult.Success>(service.unlock("test-vault"))
        val retained = service.getAll().single { it.id == "old" }
        assertTrue(retained.isArchived && !retained.isDeleted)
        service.close()
    }

    @Test fun projectRestoreChecksMembershipAndCsvKeepsReferencedProjects() = runTest {
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        service.create("test-vault")
        val row = VaultEntry("a", "Project", "one", "fixture", passwordGroupId = "project")
        service.upsert(row)
        service.upsert(row.copy(id = "b", username = "two"))
        service.upsert(row.copy(id = "ref", passwordGroupId = null, ssoRefEntryId = "a"))
        service.upsert(row.copy(id = "replace", passwordGroupId = null))
        val target = service.importTarget()
        assertEquals(1, target.activePasswords)
        service.importPasswordRows(listOf(row.copy(id = "imported", passwordGroupId = null)), true, target, 10L)
        assertEquals(setOf("replace"), service.getAll().filter { it.isDeleted }.map { it.id }.toSet())
        service.softDelete("a", 11L)
        service.softDelete("b", 11L)
        assertTrue(runCatching { service.restorePasswordGroup(setOf("a"), service.sessionGeneration, 12L) }.isFailure)
        assertEquals(3, service.getAll().count { it.isDeleted })
        service.restorePasswordGroup(setOf("a", "b"), service.sessionGeneration, 12L)
        service.lock()
        assertIs<VaultOpenResult.Success>(service.unlock("test-vault"))
        assertEquals(setOf("replace"), service.getAll().filter { it.isDeleted }.map { it.id }.toSet())
    }

    @Test
    fun createEncryptPersistLockAndUnlockAcrossServiceInstances() = runTest {
        val storage = MemoryVaultStorage()
        val first = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))

        assertIs<VaultCreateResult.Success>(first.create("master-password"))
        first.upsert(
            VaultEntry(
                id = "github",
                title = "GitHub",
                username = "doow",
                password = "top-secret",
                website = "https://github.com",
            ),
        )

        val persistedText = storage.bytes!!.decodeToString()
        assertFalse(persistedText.contains("GitHub"))
        assertFalse(persistedText.contains("top-secret"))

        first.lock()
        assertFalse(first.isUnlocked)
        assertTrue(first.getAll().isEmpty())

        val reopened = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
        assertIs<VaultOpenResult.InvalidCredentials>(reopened.unlock("wrong-password"))
        assertFalse(reopened.isUnlocked)

        assertIs<VaultOpenResult.Success>(reopened.unlock("master-password"))
        assertEquals(listOf("github"), reopened.getAll().map(VaultEntry::id))
        assertEquals("top-secret", reopened.getAll().single().password)
    }

    @Test
    fun createRejectsPasswordsBelowAndroidMinimum() = runTest {
        val service = SecureVaultService(
            MemoryVaultStorage(),
            JvmVaultCrypto(defaultKdfIterations = 10_000),
        )

        assertIs<VaultCreateResult.InvalidPassword>(service.create("ab"))
        assertFalse(service.isUnlocked)
    }

    @Test
    fun authenticatedEncryptionRejectsTamperedVaultData() = runTest {
        val storage = MemoryVaultStorage()
        val crypto = JvmVaultCrypto(defaultKdfIterations = 10_000)
        val service = SecureVaultService(storage, crypto)
        assertIs<VaultCreateResult.Success>(service.create("master-password"))
        service.upsert(VaultEntry("1", "Example", "user", "secret"))
        service.lock()

        storage.bytes = storage.bytes!!.copyOf().also { bytes ->
            bytes[bytes.lastIndex] = (bytes.last().toInt() xor 0x01).toByte()
        }

        val reopened = SecureVaultService(storage, crypto)
        assertIs<VaultOpenResult.Corrupted>(reopened.unlock("master-password"))
        assertFalse(reopened.isUnlocked)
    }

    @Test
    fun lockedVaultRejectsMutations() = runTest {
        val service = SecureVaultService(
            MemoryVaultStorage(),
            JvmVaultCrypto(defaultKdfIterations = 10_000),
        )

        val failure = runCatching {
            service.upsert(VaultEntry("1", "Example", "user", "secret"))
        }.exceptionOrNull()

        assertIs<VaultLockedException>(failure)
    }

    @Test
    fun interruptedWriteArtifactsSurviveSuccessfulAndRejectedCommits() = runTest {
        val directory = Files.createTempDirectory("monica-vault-recovery").toFile()
        try {
            val storage = JvmFileVaultStorage(File(directory, "vault.mkv"))
            val previous = File(directory, "vault.mkv.tmp")
            previous.writeText("previous interrupted write")
            storage.write(byteArrayOf(1))
            storage.writeIfUnchanged(byteArrayOf(2), byteArrayOf(1))
            assertFailsWith<IllegalStateException> { storage.writeIfUnchanged(byteArrayOf(3), byteArrayOf(1)) }
            assertContentEquals(byteArrayOf(2), storage.read())
            assertEquals("previous interrupted write", previous.readText())
            assertEquals(listOf(previous), directory.listFiles()!!.filter { it.extension == "tmp" })
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun atomicFileStorageSurvivesServiceReconstruction() = runTest {
        val directory = Files.createTempDirectory("monica-kmp-vault-test").toFile()
        val vaultFile = File(directory, "nested/vault.mkv")
        try {
            val first = SecureVaultService(
                JvmFileVaultStorage(vaultFile),
                JvmVaultCrypto(defaultKdfIterations = 10_000),
            )
            assertIs<VaultCreateResult.Success>(first.create("master-password"))
            first.upsert(VaultEntry("1", "Disk entry", "user", "disk-secret"))
            first.close()

            assertTrue(vaultFile.isFile)
            assertFalse(vaultFile.readText().contains("disk-secret"))
            assertTrue(vaultFile.parentFile.listFiles()!!.none { it.extension == "tmp" })

            val reopened = SecureVaultService(
                JvmFileVaultStorage(vaultFile),
                JvmVaultCrypto(defaultKdfIterations = 10_000),
            )
            assertIs<VaultOpenResult.Success>(reopened.unlock("master-password"))
            assertEquals("disk-secret", reopened.getAll().single().password)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun completePasswordModelSurvivesEncryptedRoundTrip() = runTest {
        val storage = MemoryVaultStorage()
        val crypto = JvmVaultCrypto(defaultKdfIterations = 10_000)
        val service = SecureVaultService(storage, crypto)
        service.create("master-password")
        val complete = VaultEntry(
            id = "full-entry",
            title = "Complete",
            username = "account",
            password = "secret",
            website = "https://example.com",
            websites = listOf("https://login.example.com"),
            notes = "notes",
            isFavorite = true,
            category = "Work",
            hasAuthenticator = true,
            isArchived = true,
            legacyAndroidId = 42,
            createdAtEpochMillis = 100,
            updatedAtEpochMillis = 200,
            appPackageName = "com.example.app",
            appName = "Example",
            linkedApps = listOf(VaultLinkedApp("com.example.second", "Second")),
            email = "mail@example.com",
            phone = "+100000000",
            addressLine = "Address",
            city = "City",
            state = "State",
            zipCode = "100000",
            country = "Country",
            creditCardNumber = "4111111111111111",
            creditCardHolder = "Holder",
            creditCardExpiry = "01/30",
            creditCardCVV = "123",
            categoryId = "category-1",
            boundNoteId = "note-1",
            keepassDatabaseId = 3,
            keepassGroupPath = "/Internet",
            keepassEntryUuid = "kp-entry",
            keepassGroupUuid = "kp-group",
            authenticatorKey = "JBSWY3DPEHPK3PXP",
            passkeyBindings = "[{\"credentialId\":\"id\"}]",
            sshKeyData = "{\"type\":\"ED25519\"}",
            loginType = VaultEntry.LOGIN_TYPE_SSO,
            ssoProvider = "GITHUB",
            ssoRefEntryId = "ref-entry",
            wifiMetadata = "{\"ssid\":\"Monica\"}",
            customIconType = VaultEntry.ICON_TYPE_SIMPLE,
            customIconValue = "github",
            archivedAtEpochMillis = 190,
            replicaGroupId = "replica-1",
            bitwardenVaultId = 5,
            bitwardenCipherId = "cipher-id",
            bitwardenFolderId = "folder-id",
            bitwardenRevisionDate = "2026-07-20T00:00:00Z",
            bitwardenLocalModified = true,
            customFields = listOf(
                VaultCustomField(
                    id = "field-1",
                    title = "PIN",
                    value = "1234",
                    isProtected = true,
                    sortOrder = 7,
                    legacyAndroidId = 9,
                    presetId = "preset-pin",
                    fieldType = VaultCustomField.FIELD_TYPE_NUMBER,
                    placeholder = "Enter six digits",
                    isRequired = true,
                ),
            ),
            passwordHistory = listOf(VaultPasswordHistoryEntry("history-1", "old", 150)),
            attachments = listOf(
                VaultAttachment(
                    id = "attachment-1",
                    source = VaultAttachment.SOURCE_LOCAL,
                    fileName = "document.pdf",
                    sizeBytes = 128,
                    createdAtEpochMillis = 100,
                    updatedAtEpochMillis = 100,
                ),
            ),
        )
        service.upsert(complete)
        service.close()

        val reopened = SecureVaultService(storage, crypto)
        assertIs<VaultOpenResult.Success>(reopened.unlock("master-password"))
        assertEquals(complete, reopened.getAll().single())
        assertFalse(storage.bytes!!.decodeToString().contains("4111111111111111"))
        assertFalse(storage.bytes!!.decodeToString().contains("JBSWY3DPEHPK3PXP"))
        assertFalse(storage.bytes!!.decodeToString().contains("preset-pin"))
        assertFalse(storage.bytes!!.decodeToString().contains("Enter six digits"))
    }

    @Test
    fun passwordChangesAppendTrimmedHistoryAndPreserveRelatedData() = runTest {
        val service = SecureVaultService(
            MemoryVaultStorage(),
            JvmVaultCrypto(defaultKdfIterations = 10_000),
        )
        service.create("master-password")
        val original = VaultEntry(
            id = "entry",
            title = "Example",
            username = "user",
            password = "password-1",
            customFields = listOf(
                VaultCustomField("valid", "PIN", "1234", isProtected = true, sortOrder = 2),
                VaultCustomField("empty", "", "ignored", sortOrder = 1),
            ),
            attachments = listOf(
                VaultAttachment(
                    id = "attachment",
                    source = VaultAttachment.SOURCE_LOCAL,
                    fileName = "file.txt",
                    sizeBytes = 12,
                    createdAtEpochMillis = 1,
                    updatedAtEpochMillis = 1,
                ),
            ),
        )
        service.saveEntry(original, changedAtEpochMillis = 100, historyLimit = 2)
        service.saveEntry(original.copy(password = "password-2"), 200, historyLimit = 2)
        service.saveEntry(original.copy(password = "password-3"), 300, historyLimit = 2)
        service.saveEntry(original.copy(password = "password-4"), 400, historyLimit = 2)

        val saved = service.getAll().single()
        assertEquals(listOf("password-3", "password-2"), saved.passwordHistory.map { it.password })
        assertEquals(listOf("valid"), saved.customFields.map { it.id })
        assertEquals(listOf("attachment"), saved.attachments.map { it.id })
        assertEquals(100, saved.createdAtEpochMillis)
        assertEquals(400, saved.updatedAtEpochMillis)
    }

    @Test
    fun categoryDeleteTrashRestoreAndPermanentDeleteMaintainRelationships() = runTest {
        val service = SecureVaultService(
            MemoryVaultStorage(),
            JvmVaultCrypto(defaultKdfIterations = 10_000),
        )
        service.create("master-password")
        val category = VaultCategory("work", "工作", sortOrder = 1)
        service.upsertCategory(category)
        service.saveEntry(
            VaultEntry(
                id = "entry",
                title = "Example",
                username = "user",
                password = "secret",
                category = category.name,
                categoryId = category.id,
            ),
            changedAtEpochMillis = 100,
        )

        service.softDelete("entry", 200)
        assertTrue(service.getAll().single().isDeleted)
        assertEquals(200, service.getAll().single().deletedAtEpochMillis)

        service.restore("entry", 300)
        assertFalse(service.getAll().single().isDeleted)
        assertEquals(null, service.getAll().single().deletedAtEpochMillis)

        service.deleteCategory("work")
        assertTrue(service.getCategories().isEmpty())
        assertEquals("未分类", service.getAll().single().category)
        assertEquals(null, service.getAll().single().categoryId)

        service.permanentlyDelete("entry")
        assertTrue(service.getAll().isEmpty())
    }

    @Test
    fun secondaryDomainsSurviveEncryptedRoundTrip() = runTest {
        val storage = MemoryVaultStorage()
        val crypto = JvmVaultCrypto(defaultKdfIterations = 10_000)
        val service = SecureVaultService(storage, crypto)
        service.create("master-password")

        val items = listOf(
            VaultSecureItem(
                id = "auth",
                itemType = VaultSecureItemType.AUTHENTICATOR,
                title = "GitHub OTP",
                categoryId = "work",
                authenticator = VaultAuthenticatorData(
                    secret = "JBSW Y3DP-EHPK3PXP",
                    issuer = "GitHub",
                    accountName = "account@example.com",
                    boundPasswordId = "password",
                ),
            ),
            VaultSecureItem(
                id = "note",
                itemType = VaultSecureItemType.NOTE,
                title = "Recovery",
                imageReferences = listOf(" image-1 ", "image-1"),
                note = VaultNoteData("recovery phrase", listOf(" private ", "private"), true),
            ),
            VaultSecureItem(
                id = "card",
                itemType = VaultSecureItemType.BANK_CARD,
                title = "Main card",
                bankCard = VaultBankCardData("4111111111111111", "Monica", "12", "2030", "123"),
            ),
            VaultSecureItem(
                id = "document",
                itemType = VaultSecureItemType.DOCUMENT,
                title = "Passport",
                document = VaultDocumentData(VaultDocumentType.PASSPORT, "P1234567", "Monica"),
            ),
            VaultSecureItem(
                id = "address",
                itemType = VaultSecureItemType.BILLING_ADDRESS,
                title = "Home",
                billingAddress = VaultBillingAddressData(fullName = "Monica", streetAddress = "Secret street"),
            ),
            VaultSecureItem(
                id = "payment",
                itemType = VaultSecureItemType.PAYMENT_ACCOUNT,
                title = "Wallet",
                paymentAccount = VaultPaymentAccountData(provider = "Provider", accountId = "private-account"),
            ),
        )
        items.forEach { service.saveSecureItem(it, changedAtEpochMillis = 100) }
        val passkey = VaultPasskey(
            id = "passkey",
            credentialId = "credential-id",
            rpId = "Example.COM",
            rpName = "Example",
            userId = "user-id",
            userName = "account@example.com",
            userDisplayName = "Account",
            publicKey = "public-key",
            privateKeyReference = "platform-key-reference",
            boundPasswordId = "password",
            categoryId = "work",
        )
        service.savePasskey(passkey, changedAtEpochMillis = 100)
        service.close()

        val encoded = storage.bytes!!.decodeToString()
        assertFalse(encoded.contains("recovery phrase"))
        assertFalse(encoded.contains("4111111111111111"))
        assertFalse(encoded.contains("platform-key-reference"))

        val reopened = SecureVaultService(storage, crypto)
        assertIs<VaultOpenResult.Success>(reopened.unlock("master-password"))
        assertEquals(items.map(VaultSecureItem::id), reopened.getSecureItems().map(VaultSecureItem::id))
        assertEquals("JBSWY3DPEHPK3PXP", reopened.getSecureItems().first().authenticator?.secret)
        assertEquals(listOf("private"), reopened.getSecureItems()[1].note?.tags)
        assertEquals(listOf("image-1"), reopened.getSecureItems()[1].imageReferences)
        assertEquals("example.com", reopened.getPasskeys().single().rpId)
    }

    @Test
    fun secondaryRelationshipCleanupPreventsDanglingReferences() = runTest {
        val service = SecureVaultService(
            MemoryVaultStorage(),
            JvmVaultCrypto(defaultKdfIterations = 10_000),
        )
        service.create("master-password")
        service.upsertCategory(VaultCategory("category", "Work"))
        service.saveEntry(
            VaultEntry(
                id = "password",
                title = "Account",
                username = "user",
                password = "secret",
                categoryId = "category",
                boundNoteId = "note",
            ),
            changedAtEpochMillis = 100,
        )
        service.saveSecureItem(
            VaultSecureItem(
                id = "auth",
                itemType = VaultSecureItemType.AUTHENTICATOR,
                title = "OTP",
                categoryId = "category",
                authenticator = VaultAuthenticatorData("JBSWY3DPEHPK3PXP", boundPasswordId = "password"),
            ),
            changedAtEpochMillis = 100,
        )
        service.saveSecureItem(
            VaultSecureItem(
                id = "note",
                itemType = VaultSecureItemType.NOTE,
                title = "Note",
                note = VaultNoteData("content"),
            ),
            changedAtEpochMillis = 100,
        )
        service.savePasskey(
            VaultPasskey(
                id = "passkey",
                credentialId = "credential",
                rpId = "example.com",
                rpName = "Example",
                userId = "user",
                userName = "user",
                userDisplayName = "User",
                publicKey = "public-key",
                privateKeyReference = "key-reference",
                boundPasswordId = "password",
                categoryId = "category",
            ),
            changedAtEpochMillis = 100,
        )

        service.deleteCategory("category")
        assertEquals(null, service.getSecureItems().first { it.id == "auth" }.categoryId)
        assertEquals(null, service.getPasskeys().single().categoryId)

        service.permanentlyDelete("password")
        assertEquals(null, service.getSecureItems().first { it.id == "auth" }.authenticator?.boundPasswordId)
        assertEquals(null, service.getPasskeys().single().boundPasswordId)

        service.saveEntry(
            VaultEntry("password-2", "Second", "user", "secret", boundNoteId = "note"),
            changedAtEpochMillis = 200,
        )
        service.permanentlyDeleteSecureItem("note")
        assertEquals(null, service.getAll().single().boundNoteId)
    }

    @Test
    fun authenticatedBackupRestoreValidatesBeforeReplacingActiveVault() = runTest {
        val crypto = JvmVaultCrypto(defaultKdfIterations = 10_000)
        val candidateStorage = MemoryVaultStorage()
        val candidate = SecureVaultService(candidateStorage, crypto)
        candidate.create("candidate-password")
        candidate.saveEntry(
            VaultEntry("candidate", "Candidate", "user", "candidate-secret"),
            changedAtEpochMillis = 100,
        )
        val backup = candidate.exportEncryptedBackup()

        val activeStorage = MemoryVaultStorage()
        val active = SecureVaultService(activeStorage, crypto)
        active.create("active-password")
        active.saveEntry(
            VaultEntry("active", "Active", "user", "active-secret"),
            changedAtEpochMillis = 100,
        )

        assertIs<VaultRestoreResult.InvalidCredentials>(
            active.restoreEncryptedBackup(backup, "wrong-password"),
        )
        assertEquals("active", active.getAll().single().id)

        val tampered = backup.copyOf().also { bytes ->
            bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        }
        assertIs<VaultRestoreResult.Corrupted>(
            active.restoreEncryptedBackup(tampered, "candidate-password"),
        )
        assertEquals("active", active.getAll().single().id)

        assertIs<VaultRestoreResult.Success>(
            active.restoreEncryptedBackup(backup, "candidate-password"),
        )
        assertEquals("candidate", active.getAll().single().id)
        assertEquals("candidate-secret", active.getAll().single().password)

        active.lock()
        val reopened = SecureVaultService(activeStorage, crypto)
        assertIs<VaultOpenResult.InvalidCredentials>(reopened.unlock("active-password"))
        assertIs<VaultOpenResult.Success>(reopened.unlock("candidate-password"))
        assertEquals("candidate", reopened.getAll().single().id)
    }

    @Test
    fun backupExportRequiresAnUnlockedSession() = runTest {
        val service = SecureVaultService(
            MemoryVaultStorage(),
            JvmVaultCrypto(defaultKdfIterations = 10_000),
        )

        assertIs<VaultLockedException>(
            runCatching { service.exportEncryptedBackup() }.exceptionOrNull(),
        )
    }

    @Test
    fun masterPasswordVerificationDoesNotReplaceUnlockedSession() = runTest {
        val storage = MemoryVaultStorage()
        val service = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
        service.create("master-password")
        service.upsert(VaultEntry("active", "Active", "user", "secret"))

        assertTrue(service.verifyMasterPassword("master-password"))
        assertFalse(service.verifyMasterPassword("wrong-password"))
        assertTrue(service.isUnlocked)
        assertEquals("active", service.getAll().single().id)
    }
}

internal class MemoryVaultStorage : VaultStorage {
    var bytes: ByteArray? = null

    override suspend fun exists(): Boolean = bytes != null

    override suspend fun read(): ByteArray? = bytes?.copyOf()

    override suspend fun write(data: ByteArray) {
        bytes = data.copyOf()
    }
}
