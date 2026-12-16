package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.test.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import takagi.ru.monica.utils.PortableBackupCrypto
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class AndroidArchiveExchangeStateTest {
    @Test fun androidImportRequiresReviewAndCancelOrLockRetainsExistingBytes() = runTest {
        val storage = MemoryVaultStorage(); val service = SecureVaultService(storage, JvmVaultCrypto(10_000))
        val gateway = Gateway()
        val state = VaultAppState(service, this, { 100 }, fileGateway = gateway)
        state.initialize(); runCurrent(); state.createVault(MASTER, MASTER); runCurrent()
        service.upsert(VaultEntry("original", "Existing", "u", "p"))
        val original = storage.bytes!!.copyOf()
        val input = encodeAndroidArchive(PortableVaultData(exportedAtEpochMillis = 1, entries = listOf(VaultEntry("new", "Imported", "u", "secret"))))
        fun queue() { gateway.next = ExchangeFile("android.enc.zip", AndroidBackupEncryption.encrypt(input, MASTER, AndroidBackupFormat.ENHANCED_V2)) }
        queue(); state.previewMonicaAndroidMigration(MASTER, PortableImportMode.MERGE); runCurrent()
        assertTrue((state.fileReview as FileImportReview.Records).migration!!.authenticated)
        assertContentEquals(original, storage.bytes)
        state.cancelFileReview(); assertNull(state.fileReview)
        assertContentEquals(original, storage.bytes)
        queue(); state.previewMonicaAndroidMigration(MASTER, PortableImportMode.MERGE); runCurrent()
        val stale = assertNotNull(state.fileReview)
        state.lock(); runCurrent(); state.confirmFileReview(stale); runCurrent()
        assertNull(state.fileReview); assertContentEquals(original, storage.bytes)
        assertFalse(state.isUnlocked)
        service.close()
    }

    @Test fun exportActionSavesOnlyAuthenticatedAndroidEnvelopeAndClearsItsDeliveredBuffer() = runTest {
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000)); val gateway = Gateway()
        val state = VaultAppState(service, this, { 100 }, fileGateway = gateway)
        state.initialize(); runCurrent(); state.createVault(MASTER, MASTER); runCurrent()
        service.upsert(VaultEntry("original", "S", "u", " p\n "))
        for (enhanced in listOf(true, false)) {
            state.exportAndroidBackup(MASTER, enhanced); runCurrent()
            assertNull(state.exchangeError)
            val exported = gateway.saved.last()
            assertTrue(exported.suggestedName.endsWith(".enc.zip"))
            assertEquals(if (enhanced) "MONICA_ENC_V2" else "MONICA_ENC_V1", exported.bytes.copyOfRange(0,13).decodeToString())
            assertTrue(PortableBackupCrypto.decrypt(exported.bytes, MASTER).size > 0)
            assertEquals(" p\n ", MonicaAndroidMigrationCodec(JvmVaultCrypto()).decodeOriginalAndroidBackup(exported.bytes, MASTER, 1).data.entries.single().password)
            assertTrue(gateway.delivered!!.all { it == 0.toByte() })
        }
        state.lock(); runCurrent(); service.close()
    }

    private class Gateway : ExchangeFileGateway {
        var next: ExchangeFile? = null
        val saved = mutableListOf<ExchangeSaveRequest>()
        var delivered: ByteArray? = null
        override suspend fun open(types: List<ExchangeFileType>) = next.also { next = null }
        override suspend fun save(request: ExchangeSaveRequest): String {
            delivered = request.bytes
            saved += request.copy(bytes = request.bytes.copyOf())
            return request.suggestedName
        }
    }
    private companion object { const val MASTER = "Synthetic-Archive-中文!" }
}
