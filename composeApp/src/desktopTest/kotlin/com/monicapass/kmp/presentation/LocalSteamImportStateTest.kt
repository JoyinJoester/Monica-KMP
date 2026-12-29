package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.generateVaultOtp
import com.monicapass.kmp.exchange.ExchangeFile
import com.monicapass.kmp.exchange.ExchangeFileGateway
import com.monicapass.kmp.exchange.ExchangeFileType
import com.monicapass.kmp.exchange.ExchangeSaveRequest
import com.monicapass.kmp.vault.JvmFileVaultStorage
import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.SecureVaultService
import com.monicapass.kmp.vault.VaultOpenResult
import com.monicapass.kmp.vault.InterceptingVaultStorage
import com.monicapass.kmp.vault.VaultStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.*

/** The active state action, real source files, production encryption, and atomic vault storage. */
class LocalSteamImportStateTest {
    @Test
    fun unobservableReplacementLocksUiWithoutPublishingFalseSuccess() {
        runBlocking { Fixture().use { fixture ->
            val state = fixture.unlockedState(this)
            fixture.storage.failObservationAfterNextWrite = true
            fixture.importSource(state)
            assertFalse(state.isUnlocked)
            assertFalse(fixture.service.isUnlocked)
            assertNull(state.exchangeMessage)
            assertTrue(state.secureItems.isEmpty())
            val cold = fixture.coldItems()
            assertEquals(1, cold.size)
            assertEquals(STEAM_ID, cold.single().authenticator!!.steamId)
            assertTrue(fixture.gateway.deliveredBuffers.all { value -> value.all { it == 0.toByte() } })
        } }
    }

    @Test
    fun boundedSourceAndCancelledManifestLeaveExactFileAndWipeDeliveredSource() {
        runBlocking { Fixture().use { fixture ->
            val state = fixture.unlockedState(this)
            val bytes = fixture.vaultFile.readBytes()
            fixture.queueSource()
            state.importSteamMaFile(password = "synthetic", useManifest = true)
            awaitState { !state.exchangeBusy }
            assertContentEquals(bytes, fixture.vaultFile.readBytes())
            assertEquals(listOf(2 * 1024 * 1024, 2 * 1024 * 1024), fixture.gateway.boundedRequests)
            assertTrue(fixture.gateway.deliveredBuffers.all { value -> value.all { it == 0.toByte() } })
            assertTrue(fixture.coldItems().isEmpty())
        } }
    }

    @Test
    fun sourceChangeWhilePickerIsOpenIsRejectedWithoutOverwritingConcurrentEdit() {
        runBlocking { Fixture().use { fixture ->
            val state = fixture.unlockedState(this)
            fixture.importSource(state)
            val initial = fixture.service.getSecureItems().single()
            var changedBytes = ByteArray(0)
            fixture.gateway.beforeNextOpen = {
                fixture.service.saveSecureItem(initial.copy(notes = "Concurrent local change"), 20)
                changedBytes = fixture.vaultFile.readBytes()
            }
            fixture.importSource(state)
            val changed = fixture.service.getSecureItems().single()
            assertEquals("Concurrent local change", changed.notes)
            assertNotNull(state.exchangeError)
            assertEquals(listOf(changed), fixture.coldItems())
            assertContentEquals(changedBytes, fixture.vaultFile.readBytes())
            assertEquals(1, state.secureItems.size)
        } }
    }

    @Test
    fun noncooperativePickerAfterLockAndUnlockCannotImportIntoNewSession() {
        runBlocking { Fixture().use { fixture ->
            val state = fixture.unlockedState(this)
            val bytes = fixture.vaultFile.readBytes()
            val opened = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
            fixture.gateway.beforeNextOpen = { withContext(NonCancellable) { opened.complete(Unit); release.await() } }
            fixture.queueSource(); state.importSteamMaFile()
            withTimeout(30_000) { opened.await() }
            state.lock()
            awaitState { !fixture.service.isUnlocked }
            state.unlock(PASSWORD)
            awaitState { !state.isBusy }
            assertTrue(state.isUnlocked)
            release.complete(Unit)
            awaitState { fixture.gateway.deliveredBuffers.isNotEmpty() && fixture.gateway.deliveredBuffers.all { value -> value.all { it == 0.toByte() } } }
            assertContentEquals(bytes, fixture.vaultFile.readBytes())
            assertTrue(state.secureItems.isEmpty()); assertTrue(fixture.coldItems().isEmpty())
            assertNull(state.exchangeMessage)
        } }
    }

    @Test
    fun repeatedRealAccountImportKeepsOneStableItemAndExactEncryptedFile() {
        runBlocking {
            Fixture().use { fixture ->
                val state = fixture.unlockedState(this)
                fixture.importSource(state)
                assertNull(state.exchangeError)
                val original = state.secureItems.single()
                val bytes = fixture.vaultFile.readBytes()
                val writes = fixture.storage.writes

                fixture.importSource(state)
                val cold = fixture.coldItems()
                val observation = RepeatObservation(
                    uiCount = state.secureItems.size,
                    coldCount = cold.size,
                    sameItem = state.secureItems.singleOrNull() == original && cold.singleOrNull() == original,
                    identityRetained = cold.all { it.authenticator?.steamId == STEAM_ID },
                    sameEncryptedBytes = bytes.contentEquals(fixture.vaultFile.readBytes()),
                    additionalWrites = fixture.storage.writes - writes,
                    confirmedSuccess = state.exchangeError == null && !state.exchangeMessage.isNullOrBlank(),
                    coldCodesValid = cold.all { generateVaultOtp(requireNotNull(it.authenticator), 59) == "PV9M4" },
                )
                assertEquals(RepeatObservation(), observation)
                assertTrue(fixture.gateway.deliveredBuffers.all { bytes -> bytes.all { it == 0.toByte() } })
            }
        }
    }

    @Test
    fun observedAtomicReplacementErrorReportsSuccessAndRetryDoesNotCreateAnotherAccount() {
        runBlocking {
            Fixture().use { fixture ->
                val state = fixture.unlockedState(this)
                val writesBefore = fixture.storage.writes
                fixture.storage.throwAfterNextWrite = true
                fixture.importSource(state)

                // Inspect the real adopted/cold snapshot even if the first UI result is an error.
                // The retry must run before the final assertion so the old duplicate is observable.
                val committed = fixture.service.getSecureItems().single()
                val firstCold = fixture.coldItems()
                val firstUiCount = state.secureItems.size
                val firstReportedSuccess = state.exchangeError == null && !state.exchangeMessage.isNullOrBlank()
                val firstBytes = fixture.vaultFile.readBytes()
                fixture.importSource(state)
                val retryCold = fixture.coldItems()
                val observation = ReplacementObservation(
                    firstUiCount = firstUiCount,
                    firstColdCount = firstCold.size,
                    firstReportedSuccess = firstReportedSuccess,
                    retryUiCount = state.secureItems.size,
                    retryColdCount = retryCold.size,
                    sameItem = state.secureItems.singleOrNull() == committed && retryCold.singleOrNull() == committed,
                    sameEncryptedBytes = firstBytes.contentEquals(fixture.vaultFile.readBytes()),
                    totalImportWrites = fixture.storage.writes - writesBefore,
                    retryReportedSuccess = state.exchangeError == null && !state.exchangeMessage.isNullOrBlank(),
                    coldCodesValid = retryCold.all { generateVaultOtp(requireNotNull(it.authenticator), 59) == "PV9M4" },
                )
                assertEquals(ReplacementObservation(), observation)
                assertTrue(fixture.gateway.deliveredBuffers.all { bytes -> bytes.all { it == 0.toByte() } })
            }
        }
    }

    @Test
    fun repeatedExplicitCodeOnlyImportRetainsOriginalLocalIdentityAndOneColdRecord() {
        runBlocking {
            Fixture(codeOnly = true).use { fixture ->
                val state = fixture.unlockedState(this)
                fixture.importSource(state)
                assertNull(state.exchangeError)
                val original = state.secureItems.single()
                val bytes = fixture.vaultFile.readBytes()
                val writes = fixture.storage.writes

                fixture.importSource(state)
                val cold = fixture.coldItems()
                val observation = RepeatObservation(
                    uiCount = state.secureItems.size,
                    coldCount = cold.size,
                    sameItem = state.secureItems.singleOrNull() == original && cold.singleOrNull() == original,
                    identityRetained = cold.all { it.authenticator?.steamId == LOCAL_ID },
                    sameEncryptedBytes = bytes.contentEquals(fixture.vaultFile.readBytes()),
                    additionalWrites = fixture.storage.writes - writes,
                    confirmedSuccess = state.exchangeError == null && !state.exchangeMessage.isNullOrBlank(),
                    coldCodesValid = cold.all { generateVaultOtp(requireNotNull(it.authenticator), 59) == "PV9M4" },
                )
                assertEquals(RepeatObservation(), observation)
                assertTrue(fixture.gateway.deliveredBuffers.all { bytes -> bytes.all { it == 0.toByte() } })
            }
        }
    }

    // These observations intentionally omit account secrets and raw JSON from failure output.
    private data class RepeatObservation(
        val uiCount: Int = 1,
        val coldCount: Int = 1,
        val sameItem: Boolean = true,
        val identityRetained: Boolean = true,
        val sameEncryptedBytes: Boolean = true,
        val additionalWrites: Int = 0,
        val confirmedSuccess: Boolean = true,
        val coldCodesValid: Boolean = true,
    )

    private data class ReplacementObservation(
        val firstUiCount: Int = 1,
        val firstColdCount: Int = 1,
        val firstReportedSuccess: Boolean = true,
        val retryUiCount: Int = 1,
        val retryColdCount: Int = 1,
        val sameItem: Boolean = true,
        val sameEncryptedBytes: Boolean = true,
        val totalImportWrites: Int = 1,
        val retryReportedSuccess: Boolean = true,
        val coldCodesValid: Boolean = true,
    )

    private class Fixture(codeOnly: Boolean = false) : AutoCloseable {
        val directory = Files.createTempDirectory("monica-kmp-local-steam-import-").toFile()
        val vaultFile = File(directory, "vault.mkv")
        private val sourceFile = File(directory, "synthetic-account.maFile").apply {
            writeText(if (codeOnly) CODE_ONLY_MAFILE else REAL_ACCOUNT_MAFILE)
        }
        val gateway = QueuedFileGateway()
        val storage = PostWriteFailureStorage(JvmFileVaultStorage(vaultFile))
        val service = newService(storage)
        private var now = 1_700_000_000_000L

        suspend fun unlockedState(scope: CoroutineScope): VaultAppState {
            val state = VaultAppState(service, scope, { now }, fileGateway = gateway)
            state.initialize()
            awaitCompletion { state.isInitialized }
            state.createVault(PASSWORD, PASSWORD)
            awaitCompletion { !state.isBusy }
            assertTrue(state.isUnlocked, "Synthetic file vault must be unlocked before import")
            return state
        }

        suspend fun importSource(state: VaultAppState) {
            now += 1_000
            queueSource()
            state.importSteamMaFile()
            awaitCompletion { !state.exchangeBusy }
            assertFalse(state.exchangeBusy)
            assertTrue(gateway.sources.isEmpty(), "The active import action must consume its queued file")
        }

        fun queueSource() { gateway.sources.add(sourceFile) }

        suspend fun coldItems(): List<VaultSecureItem> {
            val cold = newService(JvmFileVaultStorage(vaultFile))
            return try {
                assertIs<VaultOpenResult.Success>(cold.unlock(PASSWORD))
                cold.getSecureItems()
            } finally { cold.close() }
        }

        private fun newService(storage: VaultStorage) = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))

        private suspend fun awaitCompletion(finished: () -> Boolean) = withTimeout(30_000) {
            while (!finished()) delay(5)
        }

        override fun close() {
            service.close()
            check(directory.name.startsWith("monica-kmp-local-steam-import-"))
            directory.deleteRecursively()
        }
    }

    private class QueuedFileGateway : ExchangeFileGateway {
        val sources = ArrayDeque<File>()
        val deliveredBuffers = mutableListOf<ByteArray>()
        val boundedRequests = mutableListOf<Int>()
        var beforeNextOpen: (suspend () -> Unit)? = null
        override suspend fun open(types: List<ExchangeFileType>): ExchangeFile? {
            val callback = beforeNextOpen.also { beforeNextOpen = null }
            callback?.invoke()
            return sources.removeFirstOrNull()?.let { file ->
            val bytes = file.readBytes()
            deliveredBuffers.add(bytes)
            ExchangeFile(file.name, bytes)
            }
        }
        override suspend fun openBounded(types: List<ExchangeFileType>, maxBytes: Int): ExchangeFile? {
            boundedRequests.add(maxBytes)
            return open(types)?.also { require(it.bytes.size <= maxBytes) }
        }
        override suspend fun save(request: ExchangeSaveRequest): String? = error("Export is not part of this test")
    }

    private class PostWriteFailureStorage(private val delegate: VaultStorage) : InterceptingVaultStorage(delegate) {
        var writes = 0
        var throwAfterNextWrite = false
        var failObservationAfterNextWrite = false
        private var observationFails = false
        override suspend fun read(): ByteArray? {
            check(!observationFails) { "Synthetic post-write observation failure" }
            return delegate.read()
        }
        override suspend fun intercept(commit: suspend () -> Unit) {
            writes++
            commit()
            if (failObservationAfterNextWrite) {
                failObservationAfterNextWrite = false
                observationFails = true
                error("Synthetic failure after unobservable vault replacement")
            }
            if (throwAfterNextWrite) {
                throwAfterNextWrite = false
                error("Synthetic failure after atomic vault replacement")
            }
        }
    }

    private companion object {
        suspend fun awaitState(finished: () -> Boolean) = withTimeout(30_000) { while (!finished()) delay(5) }
        const val PASSWORD = "Local-Steam-Synthetic!"
        const val STEAM_ID = "76561198000000000"
        const val LOCAL_ID = "monica-missing-steamid-1234567890abcdef12345678"
        const val REAL_ACCOUNT_MAFILE = """{"steamid":"76561198000000000","account_name":"synthetic_local_account","shared_secret":"MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=","identity_secret":"aWRlbnRpdHk=","device_id":"android:synthetic-device","revocation_code":"R-SYNTHETIC","token_gid":"synthetic-token-gid","vendor_extension":{"preserve":"synthetic-unknown"}}"""
        const val CODE_ONLY_MAFILE = """{"monica_missing_steamid":true,"monica_local_steamid":"monica-missing-steamid-1234567890abcdef12345678","account_name":"synthetic_code_only","shared_secret":"MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=","vendor_extension":{"preserve":"synthetic-unknown"}}"""
    }
}
