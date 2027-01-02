package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.exchange.googleMigrationPages
import com.monicapass.kmp.exchange.TransferFormat
import com.monicapass.kmp.exchange.ExchangeFile
import com.monicapass.kmp.exchange.ExchangeFileGateway
import com.monicapass.kmp.exchange.ExchangeFileType
import com.monicapass.kmp.exchange.ExchangeSaveRequest
import com.monicapass.kmp.exchange.PortableImportMode
import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.MemoryVaultStorage
import com.monicapass.kmp.vault.SecureVaultService
import com.monicapass.kmp.vault.MemoryAttachmentBlobStorage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.monicapass.kmp.platform.ShareInput
import com.monicapass.kmp.platform.QrScanner
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.VaultEntry

@OptIn(ExperimentalCoroutinesApi::class)
class VaultExchangeStateTest {
    @Test fun transferScannerRequiresTheCompleteMatchingBatchBeforeReview() = runTest {
        val rows = List(11) { VaultAuthenticatorData("JBSWY3DPEHPK3PXP", "Demo", "User$it") }
        val pages = googleMigrationPages(rows)
        val queue = ArrayDeque<String>()
        val scanner = object : QrScanner {
            override val isAvailable = true
            override suspend fun scan() = queue.removeFirstOrNull()
        }
        val state = unlockedState(MemoryExchangeFileGateway(), scanner)
        queue.add(pages.last())
        state.scanGoogleTransfer()
        runCurrent()
        assertNull(state.pendingAuthenticatorMigration)
        queue.add(pages.first())
        queue.add(googleMigrationPages(rows.take(1)).single())
        state.scanGoogleTransfer()
        runCurrent()
        assertNull(state.pendingAuthenticatorMigration)
        queue.addAll(pages.reversed())
        state.scanGoogleTransfer()
        runCurrent()
        assertTrue(state.secureItems.isEmpty())
        assertEquals(rows, checkNotNull(state.pendingAuthenticatorMigration).items.map { it.authenticator })
        state.lock()
        runCurrent()
        assertNull(state.pendingAuthenticatorMigration)
    }

    @Test fun encryptedJsonSettingsRouteReviewsBeforeWritingAndClearsBytes() = runTest {
        val gateway = MemoryExchangeFileGateway()
        val state = unlockedState(gateway)
        state.saveEntry(null, "Demo", "user", "example", "", "", "Work")
        runCurrent()
        state.previewBitwardenExport()
        runCurrent()
        state.exportBitwardenJson(checkNotNull(state.bitwardenReview), false, false, "test-file")
        runCurrent()
        val bytes = gateway.saved.single().bytes
        assertTrue(checkNotNull(gateway.lastBuffer).all { it == 0.toByte() })
        gateway.nextOpen = ExchangeFile("test.json", bytes.copyOf())
        state.chooseTransferFile(TransferFormat.BITWARDEN_JSON, PortableImportMode.MERGE, "incorrect")
        runCurrent()
        assertNull(state.fileReview)
        assertEquals(1, state.entries.size)
        gateway.nextOpen = ExchangeFile("test.json", bytes)
        state.chooseTransferFile(TransferFormat.BITWARDEN_JSON, PortableImportMode.MERGE, "test-file")
        runCurrent()
        val review = state.fileReview as FileImportReview.Records
        assertTrue(bytes.all { it == 0.toByte() })
        assertEquals(1, state.entries.size)
        state.confirmFileReview(review)
        runCurrent()
        assertEquals(2, state.entries.size)
    }

    @Test fun lockingDuringBitwardenSaveDiscardsPendingBytes() = runTest {
        val gateway = MemoryExchangeFileGateway()
        gateway.pauseBeforeSave = true
        val state = unlockedState(gateway)
        state.saveEntry(null, "Example", "user", "temporary-fixture", "", "", "Work")
        runCurrent()
        state.previewBitwardenExport()
        runCurrent()
        state.exportBitwardenJson(checkNotNull(state.bitwardenReview), false, false)
        runCurrent()
        val pending = checkNotNull(gateway.lastBuffer)
        assertTrue(pending.decodeToString().contains("temporary-fixture"))
        state.lock()
        runCurrent()
        assertTrue(pending.all { it == 0.toByte() })
        assertTrue(gateway.saved.isEmpty())
        assertFalse(state.exchangeBusy)
    }

    @Test fun bitwardenExportRequiresCurrentReviewAndClearsBytes() = runTest {
        val gateway = MemoryExchangeFileGateway()
        val state = unlockedState(gateway)
        state.previewBitwardenExport()
        state.cancelBitwardenExport()
        runCurrent()
        assertNull(state.bitwardenReview)
        state.previewBitwardenExport()
        runCurrent()
        val empty = checkNotNull(state.bitwardenReview)
        state.exportBitwardenJson(empty, false, false)
        runCurrent()
        assertTrue(gateway.saved.isEmpty())
        state.cancelBitwardenExport()
        state.saveEntry(null, "Fixture", "user", "fixture-secret", "https://example.org", "memo", "Work")
        runCurrent()
        state.previewBitwardenExport()
        runCurrent()
        val stale = checkNotNull(state.bitwardenReview)
        state.saveEntry(state.entries.single().id, "Updated", "user", "changed", "", "", "Work")
        runCurrent()
        state.exportBitwardenJson(stale, false, false)
        runCurrent()
        assertTrue(state.exchangeError != null)
        assertTrue(gateway.saved.isEmpty())
        state.previewBitwardenExport()
        runCurrent()
        val current = checkNotNull(state.bitwardenReview)
        state.exportBitwardenJson(stale, true, true)
        state.exportBitwardenJson(current, false, false)
        runCurrent()
        val saved = gateway.saved.single()
        assertEquals("application/json", saved.mimeType)
        assertTrue(checkNotNull(gateway.lastBuffer).all { it == 0.toByte() })
        assertFalse(saved.bytes.decodeToString().contains("fixture-secret"))
        gateway.nextOpen = ExchangeFile(saved.suggestedName, saved.bytes)
        state.chooseImportFile(PortableImportMode.MERGE)
        runCurrent()
        val imported = state.fileReview as FileImportReview.Records
        assertEquals(ImportFormat.BITWARDEN, imported.format)
        assertEquals("changed", imported.data.entries.single().password)
        state.cancelFileReview()
        state.previewBitwardenExport()
        runCurrent()
        val beforeLock = checkNotNull(state.bitwardenReview)
        state.lock()
        runCurrent()
        assertNull(state.bitwardenReview)
        state.exportBitwardenJson(beforeLock, true, true)
        runCurrent()
        assertEquals(1, gateway.saved.size)
    }

    @Test
    fun encryptedBackupExportAndRestoreUsePlatformGatewayAndRefreshState() = runTest {
        val gateway = MemoryExchangeFileGateway()
        val state = unlockedState(gateway)
        state.saveEntry(null, "Original", "alice", "secret", "https://example.com", "", "Work")
        runCurrent()

        state.exportEncryptedBackup()
        runCurrent()
        val backup = gateway.saved.single()
        assertTrue(backup.suggestedName.endsWith(".mkv"))

        state.saveEntry(state.entries.single().id, "Changed", "alice", "new-secret", "", "", "Work")
        runCurrent()
        gateway.nextOpen = ExchangeFile(backup.suggestedName, backup.bytes)
        state.chooseRestoreBackup()
        runCurrent()
        assertEquals("Changed", state.entries.single().title)
        state.confirmFileReview(checkNotNull(state.fileReview), "master-password")
        runCurrent()

        assertEquals("Original", state.entries.single().title)
        assertEquals("secret", state.entries.single().password)
        assertEquals("备份已恢复", state.exchangeMessage)
        assertNull(state.exchangeError)
    }

    @Test
    fun portableAndCsvImportModesChangeEncryptedVaultData() = runTest {
        val gateway = MemoryExchangeFileGateway()
        val state = unlockedState(gateway)
        state.saveEntry(null, "Local", "local", "local-secret", "", "", "Local")
        runCurrent()

        state.exportPortableJson()
        runCurrent()
        val portable = gateway.saved.last()
        state.saveEntry(null, "Second", "second", "second-secret", "", "", "Local")
        runCurrent()
        gateway.nextOpen = ExchangeFile(portable.suggestedName, portable.bytes)
        state.chooseImportFile(PortableImportMode.REPLACE)
        runCurrent()
        assertEquals(2, state.entries.size)
        val preview = state.fileReview as FileImportReview.Records
        assertEquals(2, preview.affected)
        state.confirmFileReview(preview)
        runCurrent()
        assertEquals(listOf("Local"), state.entries.map { it.title })

        gateway.nextOpen = ExchangeFile(
            "passwords.csv",
            "name,username,password,url\nImported,user,imported-secret,https://imported.example".encodeToByteArray(),
        )
        state.chooseImportFile(PortableImportMode.MERGE)
        runCurrent()
        assertEquals(listOf("Local"), state.entries.map { it.title })
        state.confirmFileReview(checkNotNull(state.fileReview))
        runCurrent()

        assertEquals(setOf("Local", "Imported"), state.entries.map { it.title }.toSet())
        assertFalse(state.exchangeBusy)
        assertNull(state.exchangeError)
    }

    @Test fun cancelledAndStaleBackupReviewsNeverReplaceTheCurrentVault() = runTest {
        val gateway = MemoryExchangeFileGateway()
        val state = unlockedState(gateway)
        state.exportEncryptedBackup()
        runCurrent()
        val backup = gateway.saved.single()
        fun review(): FileImportReview.Backup {
            gateway.nextOpen = ExchangeFile("fixture.mkv", backup.bytes.copyOf())
            state.chooseRestoreBackup()
            runCurrent()
            return state.fileReview as FileImportReview.Backup
        }
        val cancelled = review()
        state.cancelFileReview()
        assertTrue(cancelled.bytes.all { it == 0.toByte() })
        val stale = review()
        state.saveEntry(null, "After review", "user", "fixture", "", "", "")
        runCurrent()
        state.confirmFileReview(stale, "master-password")
        runCurrent()
        assertTrue(state.exchangeError != null)
        assertTrue(stale.bytes.all { it == 0.toByte() })
        assertEquals("After review", state.entries.single().title)
        val locked = review()
        state.lock()
        runCurrent()
        assertNull(state.fileReview)
        assertTrue(locked.bytes.all { it == 0.toByte() })
    }

    @Test fun csvReplacementRejectsEmptyAndStaleReviewsAndPreservesNotes() = runTest {
        val gateway = MemoryExchangeFileGateway()
        val state = unlockedState(gateway)
        state.saveEntry(null, "Existing", "alice", "secret", "", "", "Local")
        runCurrent()
        fun choose(csv: String) {
            gateway.nextOpen = ExchangeFile("test.csv", csv.encodeToByteArray())
            state.chooseImportFile(PortableImportMode.REPLACE)
            runCurrent()
        }
        choose("title,username,password")
        assertNull(state.fileReview)
        assertEquals("Existing", state.entries.single().title)
        val input = "title,username,password\nNew,example,fixture"
        choose(input)
        val stale = checkNotNull(state.fileReview)
        state.saveSecureItem(VaultSecureItem("note", VaultSecureItemType.NOTE, "Keep",
            note = com.monicapass.kmp.domain.VaultNoteData("text")))
        runCurrent()
        state.confirmFileReview(stale)
        runCurrent()
        assertTrue(state.exchangeError != null)
        assertEquals("Existing", state.entries.single().title)
        choose(input)
        state.cancelFileReview()
        assertNull(state.fileReview)
        choose(input)
        state.confirmFileReview(checkNotNull(state.fileReview))
        runCurrent()
        assertEquals("Keep", state.secureItems.single().title)
        assertEquals("Existing", state.entries.single { it.isDeleted }.title)
        assertEquals("New", state.entries.single { !it.isDeleted }.title)
    }

    @Test
    fun sharedCsvRequiresConfirmationBeforeImport() = runTest {
        val state = unlockedState(MemoryExchangeFileGateway())
        val input = ShareInput(
            mimeType = "text/csv",
            fileName = "shared.csv",
            bytes = "name,username,password\nShared,user,shared-secret".encodeToByteArray(),
        )

        state.receiveShareInput(input)
        runCurrent()
        assertTrue(state.entries.isEmpty())
        assertEquals("shared.csv", state.pendingShareInput?.fileName)

        state.importPendingShare()
        runCurrent()
        assertTrue(state.entries.isEmpty())
        state.confirmFileReview(checkNotNull(state.fileReview))
        runCurrent()
        assertEquals("Shared", state.entries.single().title)
        assertNull(state.pendingShareInput)
    }

    @Test
    fun localAttachmentCanBeAddedExportedAndDeleted() = runTest {
        val gateway = MemoryExchangeFileGateway()
        val state = unlockedState(gateway)
        state.saveEntry(null, "Entry", "user", "secret", "", "", "Local")
        runCurrent()
        val entryId = state.entries.single().id
        val content = "attachment content".encodeToByteArray()
        gateway.nextOpen = ExchangeFile("document.txt", content.copyOf())

        state.addAttachment(entryId)
        runCurrent()
        val attachment = state.entries.single().attachments.single()
        assertEquals("document.txt", attachment.fileName)
        assertFalse(attachment.wrappedCek.isNullOrBlank())

        state.exportAttachment(entryId, attachment.id)
        runCurrent()
        assertTrue(gateway.saved.last().bytes.contentEquals(content))

        state.deleteAttachment(entryId, attachment.id)
        runCurrent()
        assertTrue(state.entries.single().attachments.isEmpty())
    }

    @Test
    fun qrScanRequiresConfirmationBeforeAuthenticatorPersistence() = runTest {
        val scanner = object : QrScanner {
            override val isAvailable = true
            override suspend fun scan(): String =
                "otpauth://totp/GitHub:user%40example.com?secret=JBSWY3DPEHPK3PXP&issuer=GitHub"
        }
        val state = unlockedState(MemoryExchangeFileGateway(), scanner)

        state.scanQrCode()
        runCurrent()
        assertTrue(state.secureItems.isEmpty())
        assertEquals("验证器", state.pendingQrImport?.title)

        state.confirmQrImport()
        runCurrent()
        assertEquals(VaultSecureItemType.AUTHENTICATOR, state.secureItems.single().itemType)
        assertNull(state.pendingQrImport)
    }

    @Test
    fun editorQrScanReturnsDraftWithoutPersistingIt() = runTest {
        val scanner = object : QrScanner {
            override val isAvailable = true
            override suspend fun scan(): String =
                "otpauth://totp/GitHub:user%40example.com?secret=JBSWY3DPEHPK3PXP&issuer=GitHub"
        }
        val state = unlockedState(MemoryExchangeFileGateway(), scanner)
        var scannedItem: VaultSecureItem? = null

        state.scanAuthenticatorForEditor { scannedItem = it }
        runCurrent()

        assertTrue(state.secureItems.isEmpty())
        assertNull(state.pendingQrImport)
        assertEquals(VaultSecureItemType.AUTHENTICATOR, scannedItem?.itemType)
        assertEquals("GitHub", scannedItem?.authenticator?.issuer)
        assertEquals("user@example.com", scannedItem?.authenticator?.accountName)
    }

    @Test
    fun monicaAndroidMigrationPreviewsBeforeEncryptedImport() = runTest {
        val gateway = MemoryExchangeFileGateway()
        val state = unlockedState(gateway)
        state.saveEntry(null, "Existing", "local", "local-secret", "", "", "Local")
        runCurrent()
        gateway.nextOpen = ExchangeFile(
            "monica-export.csv",
            ("ID,Type,Title,Data,Notes,Favorite,ImagePaths,CreatedAt,UpdatedAt\n" +
                "77,PASSWORD,Imported,username:remote;password:remote-secret,Notes,false,,1,2\n")
                .encodeToByteArray(),
        )

        state.previewMonicaAndroidMigration("", PortableImportMode.MERGE)
        runCurrent()

        assertEquals(1, (state.fileReview as FileImportReview.Records).migration?.passwordCount)
        assertEquals(listOf("Existing"), state.entries.map(VaultEntry::title))

        state.confirmFileReview(checkNotNull(state.fileReview))
        runCurrent()

        assertEquals(setOf("Existing", "Imported"), state.entries.map(VaultEntry::title).toSet())
        assertNull(state.fileReview)
        assertNull(state.exchangeError)
    }

    @Test fun detectsContentAndCountsOverwritesAndUnmappedColumnsWithoutWriting() = runTest {
        val gateway = MemoryExchangeFileGateway()
        val state = unlockedState(gateway)
        state.saveEntry(null, "Existing", "u", "secret", "", "", "Local")
        runCurrent()
        val entry = state.entries.single()
        val json = com.monicapass.kmp.exchange.PortableVaultCodec.encode(
            com.monicapass.kmp.exchange.PortableVaultData(exportedAtEpochMillis = 1, entries = listOf(entry.copy(title = "New"))))
        gateway.nextOpen = ExchangeFile("wrong.csv", json)
        state.chooseImportFile(PortableImportMode.MERGE)
        runCurrent()
        val first = state.fileReview as FileImportReview.Records
        assertEquals(ImportFormat.PORTABLE, first.format)
        assertEquals(1, first.affected)
        assertTrue(json.all { it == 0.toByte() })
        assertEquals("Existing", state.entries.single().title)
        state.cancelFileReview()
        gateway.nextOpen = ExchangeFile("wrong.json", "title,password,other\nNew,fixture,extra".encodeToByteArray())
        state.chooseImportFile(PortableImportMode.REPLACE)
        runCurrent()
        val next = state.fileReview as FileImportReview.Records
        assertEquals(ImportFormat.PASSWORD_CSV, next.format)
        assertEquals(1, next.omittedColumns)
        assertEquals(1, next.affected)
        state.confirmFileReview(first)
        runCurrent()
        assertTrue(state.fileReview === next)
        state.lock()
        runCurrent()
        assertNull(state.fileReview)
    }

    @Test fun malformedHybridAndEncryptedFilesAreRejectedWithoutEchoingInput() = runTest {
        val gateway = MemoryExchangeFileGateway()
        val state = unlockedState(gateway)
        for (text in listOf(
            """{"items":[{"id":"synthetic-secret","type":2}],"secureItems":[]}""",
            """{"encrypted":true,"data":"synthetic-secret"}""",
            """{"format":"monica-portable-vault","exportedAtEpochMillis":"synthetic-secret"}""",
            """{"entries":[],"exportedAtEpochMillis":10,"other":"synthetic-secret"}""",
            "title,password,password\nT,synthetic-secret,other",
            "title,unrelated\nT,synthetic-secret",
        )) {
            val bytes = text.encodeToByteArray()
            gateway.nextOpen = ExchangeFile("file.json", bytes)
            state.chooseImportFile(PortableImportMode.REPLACE)
            runCurrent()
            assertNull(state.fileReview)
            assertFalse(checkNotNull(state.exchangeError).contains("synthetic-secret"))
            assertTrue(bytes.all { it == 0.toByte() })
            assertTrue(state.entries.isEmpty())
        }
    }

    @Test fun legacyAndroidCsvUsesStructuredDataAndBlocksIncompleteReplacement() = runTest {
        val gateway = MemoryExchangeFileGateway()
        val state = unlockedState(gateway)
        val csv = "ID,Type,Title,Data,Notes,Favorite,ImagePaths,CreatedAt,UpdatedAt\n" +
            "77,PASSWORD,Imported,username:remote;password:fixture,Notes,false,,1,2\n" +
            "78,UNKNOWN,Unsupported,opaque,,false,,1,2\n"
        gateway.nextOpen = ExchangeFile("android.csv", csv.encodeToByteArray())
        state.chooseImportFile(PortableImportMode.REPLACE)
        runCurrent()
        val review = state.fileReview as FileImportReview.Records
        assertEquals(ImportFormat.ANDROID, review.format)
        assertEquals("fixture", review.data.entries.single().password)
        assertTrue(review.blocked)
        state.confirmFileReview(review)
        runCurrent()
        assertTrue(state.entries.isEmpty())
        assertTrue(state.exchangeError != null)
    }

    private suspend fun kotlinx.coroutines.test.TestScope.unlockedState(
        gateway: MemoryExchangeFileGateway,
        qrScanner: QrScanner = com.monicapass.kmp.platform.UnavailableQrScanner,
    ): VaultAppState {
        val service = SecureVaultService(
            MemoryVaultStorage(),
            JvmVaultCrypto(defaultKdfIterations = 10_000),
            MemoryAttachmentBlobStorage(),
        )
        val state = VaultAppState(
            vault = service,
            scope = this,
            nowEpochMillis = { testScheduler.currentTime },
            fileGateway = gateway,
            qrScanner = qrScanner,
        )
        state.initialize()
        runCurrent()
        state.createVault("master-password", "master-password")
        runCurrent()
        return state
    }

    private class MemoryExchangeFileGateway : ExchangeFileGateway {
        var nextOpen: ExchangeFile? = null
        val saved = mutableListOf<ExchangeSaveRequest>()
        var lastBuffer: ByteArray? = null
        var pauseBeforeSave = false

        override suspend fun open(types: List<ExchangeFileType>): ExchangeFile? = nextOpen.also { nextOpen = null }
        override suspend fun save(request: ExchangeSaveRequest): String {
            lastBuffer = request.bytes
            if (pauseBeforeSave) kotlinx.coroutines.awaitCancellation()
            saved += request.copy(bytes = request.bytes.copyOf())
            return request.suggestedName
        }
    }
}
