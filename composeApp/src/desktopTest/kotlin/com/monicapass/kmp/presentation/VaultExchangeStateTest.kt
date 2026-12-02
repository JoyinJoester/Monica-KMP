package com.monicapass.kmp.presentation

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
        state.importPortableJson(PortableImportMode.REPLACE)
        runCurrent()
        assertEquals(listOf("Local"), state.entries.map { it.title })

        gateway.nextOpen = ExchangeFile(
            "passwords.csv",
            "name,username,password,url\nImported,user,imported-secret,https://imported.example".encodeToByteArray(),
        )
        state.importPasswordCsv(PortableImportMode.MERGE)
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
            state.importPasswordCsv(PortableImportMode.REPLACE)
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

        assertEquals(1, state.migrationPreview?.passwordCount)
        assertEquals(listOf("Existing"), state.entries.map(VaultEntry::title))

        state.confirmMonicaAndroidMigration()
        runCurrent()

        assertEquals(setOf("Existing", "Imported"), state.entries.map(VaultEntry::title).toSet())
        assertNull(state.migrationPreview)
        assertNull(state.exchangeError)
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

        override suspend fun open(types: List<ExchangeFileType>): ExchangeFile? = nextOpen.also { nextOpen = null }
        override suspend fun save(request: ExchangeSaveRequest): String {
            saved += request.copy(bytes = request.bytes.copyOf())
            return request.suggestedName
        }
    }
}
