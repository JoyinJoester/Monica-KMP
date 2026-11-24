package com.monicapass.kmp.presentation

import com.monicapass.kmp.send.BitwardenLoginResult
import com.monicapass.kmp.send.BitwardenFileSendDraft
import com.monicapass.kmp.send.BitwardenSendConnection
import com.monicapass.kmp.send.BitwardenSendCreateResult
import com.monicapass.kmp.send.BitwardenSendItem
import com.monicapass.kmp.send.BitwardenSendService
import com.monicapass.kmp.send.BitwardenSendSyncResult
import com.monicapass.kmp.send.BitwardenTextSendDraft
import com.monicapass.kmp.send.BitwardenTwoFactorChallenge
import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.MemoryVaultStorage
import com.monicapass.kmp.vault.SecureVaultService
import com.monicapass.kmp.exchange.ExchangeFile
import com.monicapass.kmp.exchange.ExchangeFileGateway
import com.monicapass.kmp.exchange.ExchangeFileType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class BitwardenSendVaultAppStateTest {
    @Test fun queuedAppearanceSaveCannotErasePendingSendSubmission() = runTest {
        val storage=MemoryVaultStorage()
        val vault=SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations=10_000))
        vault.create("master-password")
        val old=vault.getUiPreferences()
        val pending=com.monicapass.kmp.send.BitwardenSendPendingOperation("intent", "create-text", "Synthetic", null, NOW, emptySet())
        val saved=com.monicapass.kmp.send.BitwardenSendPreferences(connection=CONNECTION, pendingOperation=pending)
        vault.saveSendPreferences(saved, vault.sessionGeneration)
        vault.saveUiPreferences(old.copy(language="ja"))
        assertEquals(saved,vault.getUiPreferences().bitwardenSend)
        assertEquals("ja",vault.getUiPreferences().language)
        vault.close()
        val cold=SecureVaultService(storage,JvmVaultCrypto(defaultKdfIterations=10_000))
        cold.unlock("master-password")
        assertEquals(saved,cold.getUiPreferences().bitwardenSend)
        cold.close()
    }

    @Test fun formerlyIndependentSendCannotBypassAnAddedFrozenVaultAccount() = runTest {
        var requests = 0
        val sendService = object : EmptySendService() {
            override suspend fun sync(connection: BitwardenSendConnection): BitwardenSendSyncResult { requests++; error("Network forbidden") }
            override suspend fun createTextSend(connection: BitwardenSendConnection, draft: BitwardenTextSendDraft, nowEpochMillis: Long): BitwardenSendCreateResult { requests++; error("Network forbidden") }
        }
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        vault.create("master-password")
        vault.saveSendPreferences(com.monicapass.kmp.send.BitwardenSendPreferences(connection = CONNECTION, cachedItems = listOf(SEND_ITEM)), vault.sessionGeneration)
        val account = com.monicapass.kmp.providers.bitwarden.BitwardenVaultAccount("account", CONNECTION.vaultUrl,
            CONNECTION.identityUrl, CONNECTION.apiUrl, CONNECTION.email, CONNECTION.deviceIdentifier,
            CONNECTION.accessToken, vaultKeyBase64 = CONNECTION.vaultKeyBase64, securityOperationId = "uncertain")
        val saved = com.monicapass.kmp.providers.SavedBitwardenConnection(account,
            com.monicapass.kmp.providers.bitwarden.BitwardenVaultSnapshot(account.accountId, account.vaultUrl, account.email, "{}", NOW))
        vault.saveProviderConnections(com.monicapass.kmp.providers.ProviderConnections(bitwarden = listOf(saved)), vault.sessionGeneration, expected = vault.getProviderConnections())
        vault.lock()
        val state = VaultAppState(vault, this, { NOW }, bitwardenSendService = sendService)
        state.unlock("master-password"); advanceUntilIdle()
        state.refreshBitwardenSends(); advanceUntilIdle()
        state.createBitwardenTextSend(BitwardenTextSendDraft("Synthetic", "body")); advanceUntilIdle()
        assertEquals(0, requests)
        assertNotNull(state.bitwardenSendError)
        assertNull(state.bitwardenSendPreferences.pendingOperation)
        assertEquals(listOf(SEND_ITEM), state.bitwardenSends)
        vault.close()
    }

    @Test fun backgroundRevokesLateLogin() = runTest {
        val delayed=CompletableDeferred<BitwardenLoginResult>()
        val service=object: EmptySendService() {
            override suspend fun beginLogin(vaultUrl:String,email:String,password:String,captchaResponse:String?) =
                withContext(NonCancellable) { delayed.await() }
        }
        val state=unlockedState(service)
        state.beginBitwardenSendLogin(CONNECTION.vaultUrl,CONNECTION.email,"synthetic")
        runCurrent(); state.updateSendForeground(false)
        delayed.complete(BitwardenLoginResult.Ready(CONNECTION)); advanceUntilIdle()
        assertNull(state.bitwardenSendConnection)
        assertFalse(state.bitwardenSendBusy)
        state.updateSendForeground(true)
        assertNull(state.bitwardenSendConnection)
    }

    @Test
    fun connectionAndSendCachePersistEncryptedAcrossLockAndUnlock() = runTest {
        val storage = MemoryVaultStorage()
        val service = SuccessfulSendService()
        val state = unlockedState(service, storage)

        state.beginBitwardenSendLogin(
            vaultUrl = CONNECTION.vaultUrl,
            email = CONNECTION.email,
            password = "bitwarden-master-password",
        )
        advanceUntilIdle()

        assertEquals(CONNECTION.accessToken, state.bitwardenSendConnection?.accessToken)
        assertEquals(listOf(SEND_ITEM), state.bitwardenSends)
        val persisted = storage.bytes?.decodeToString() ?: error("vault was not persisted")
        assertFalse(persisted.contains(CONNECTION.accessToken))
        assertFalse(persisted.contains(CONNECTION.refreshToken))
        assertFalse(persisted.contains(CONNECTION.vaultKeyBase64))
        assertFalse(persisted.contains(SEND_ITEM.textContent))
        assertFalse(persisted.contains(SEND_ITEM.shareUrl))

        state.lock()
        advanceUntilIdle()
        assertTrue(state.bitwardenSends.isEmpty())
        assertNull(state.bitwardenSendConnection)

        state.unlock("master-password")
        advanceUntilIdle()

        assertEquals(CONNECTION.accessToken, state.bitwardenSendConnection?.accessToken)
        assertEquals(listOf(SEND_ITEM), state.bitwardenSends)
    }

    @Test
    fun lockingVaultDiscardsLateBitwardenLoginResult() = runTest {
        val deferred = CompletableDeferred<BitwardenLoginResult>()
        val service = object : EmptySendService() {
            override suspend fun beginLogin(
                vaultUrl: String,
                email: String,
                password: String,
                captchaResponse: String?,
            ): BitwardenLoginResult = withContext(NonCancellable) { deferred.await() }
        }
        val state = unlockedState(service)

        state.beginBitwardenSendLogin(CONNECTION.vaultUrl, CONNECTION.email, "bitwarden-master-password")
        runCurrent()
        assertTrue(state.bitwardenSendBusy)

        state.lock()
        deferred.complete(BitwardenLoginResult.Ready(CONNECTION))
        advanceUntilIdle()

        assertFalse(state.isUnlocked)
        assertFalse(state.bitwardenSendBusy)
        assertNull(state.bitwardenSendConnection)
        assertTrue(state.bitwardenSends.isEmpty())

        state.unlock("master-password")
        advanceUntilIdle()
        assertNull(state.bitwardenSendConnection)
        assertTrue(state.bitwardenSends.isEmpty())
    }

    @Test
    fun lockingVaultCancelsPendingBitwardenChallenge() = runTest {
        val service = RecordingChallengeService()
        val state = unlockedState(service)

        state.beginBitwardenSendLogin(CONNECTION.vaultUrl, CONNECTION.email, "bitwarden-master-password")
        advanceUntilIdle()
        assertEquals(PENDING_SESSION_ID, state.bitwardenSendLoginChallenge?.pendingSessionId)

        state.lock()
        advanceUntilIdle()

        assertEquals(listOf(PENDING_SESSION_ID), service.cancelledSessionIds)
        assertNull(state.bitwardenSendLoginChallenge)
        assertNull(state.bitwardenSendConnection)
    }

    @Test
    fun failedCreateAndDeleteNeverMutateTheLocalSendCache() = runTest {
        val service = SuccessfulSendService()
        val state = unlockedState(service)
        state.beginBitwardenSendLogin(CONNECTION.vaultUrl, CONNECTION.email, "bitwarden-master-password")
        advanceUntilIdle()
        assertEquals(listOf(SEND_ITEM), state.bitwardenSends)

        service.failCreate = true
        state.createBitwardenTextSend(
            BitwardenTextSendDraft(
                name = "New Send",
                text = "server must accept this",
            ),
        )
        advanceUntilIdle()

        assertEquals(listOf(SEND_ITEM), state.bitwardenSends)
        assertTrue(state.bitwardenSendError.orEmpty().contains("create failed"))
        assertNull(state.bitwardenSendMessage)

        assertTrue(state.bitwardenSendWriteFrozen)
        state.disconnectBitwardenSend()
        assertNotNull(state.bitwardenSendConnection)
        state.deleteBitwardenSend(SEND_ITEM.id)
        advanceUntilIdle()
        assertEquals("create-text", state.bitwardenSendPreferences.pendingOperation?.action)
        state.lock(); advanceUntilIdle()
        state.unlock("master-password"); advanceUntilIdle()
        assertTrue(state.bitwardenSendWriteFrozen)
        assertFalse(state.bitwardenSendReviewReady)
        state.acknowledgeReviewedSendSubmission(); advanceUntilIdle()
        assertTrue(state.bitwardenSendWriteFrozen)
        state.refreshBitwardenSends(); advanceUntilIdle()
        assertTrue(state.bitwardenSendWriteFrozen)
        state.acknowledgeReviewedSendSubmission(); advanceUntilIdle()
        assertFalse(state.bitwardenSendWriteFrozen)
        assertEquals(1, state.bitwardenSendPreferences.reviewedOperations.size)
        state.clearBitwardenSendResult()
        service.failDelete = true
        state.deleteBitwardenSend(SEND_ITEM.id)
        advanceUntilIdle()

        assertEquals(listOf(SEND_ITEM), state.bitwardenSends)
        assertTrue(state.bitwardenSendError.orEmpty().contains("delete failed"))
        assertNull(state.bitwardenSendMessage)
    }

    @Test
    fun fileSelectionAndCreationAddEncryptedFileSendAndClearSourceBytes() = runTest {
        val sourceBytes = "private attachment".encodeToByteArray()
        val service = SuccessfulSendService()
        val state = unlockedState(
            bitwardenSendService = service,
            fileGateway = object : ExchangeFileGateway {
                override suspend fun open(types: List<ExchangeFileType>) = ExchangeFile("archive.txt", sourceBytes)
                override suspend fun save(request: com.monicapass.kmp.exchange.ExchangeSaveRequest): String? = null
            },
        )
        state.beginBitwardenSendLogin(CONNECTION.vaultUrl, CONNECTION.email, "bitwarden-master-password")
        advanceUntilIdle()

        val selected = state.chooseBitwardenSendFile() ?: error("file was not selected")
        state.createBitwardenFileSend(
            BitwardenFileSendDraft("Archive", selected.displayName, selected.bytes),
        )
        advanceUntilIdle()

        assertEquals("archive.txt", service.receivedFileName)
        assertEquals(BitwardenSendItem.TYPE_FILE, state.bitwardenSends.first().type)
        assertTrue(selected.bytes.all { it == 0.toByte() })
    }

    private suspend fun kotlinx.coroutines.test.TestScope.unlockedState(
        bitwardenSendService: BitwardenSendService,
        storage: MemoryVaultStorage = MemoryVaultStorage(),
        fileGateway: ExchangeFileGateway = com.monicapass.kmp.exchange.UnavailableExchangeFileGateway,
    ): VaultAppState {
        val vault = SecureVaultService(
            storage = storage,
            crypto = JvmVaultCrypto(defaultKdfIterations = 10_000),
        )
        val state = VaultAppState(
            vault = vault,
            scope = this,
            nowEpochMillis = { NOW },
            bitwardenSendService = bitwardenSendService,
            fileGateway = fileGateway,
        )
        state.createVault("master-password", "master-password")
        advanceUntilIdle()
        return state
    }

    private open class EmptySendService : BitwardenSendService {
        override suspend fun beginLogin(
            vaultUrl: String,
            email: String,
            password: String,
            captchaResponse: String?,
        ): BitwardenLoginResult = error("unused")

        override suspend fun submitTwoFactor(
            pendingSessionId: String,
            code: String,
            provider: Int,
            remember: Boolean,
        ): BitwardenLoginResult = error("unused")

        override suspend fun requestEmailCode(pendingSessionId: String): Boolean = error("unused")

        override suspend fun sync(connection: BitwardenSendConnection): BitwardenSendSyncResult = error("unused")

        override suspend fun createTextSend(
            connection: BitwardenSendConnection,
            draft: BitwardenTextSendDraft,
            nowEpochMillis: Long,
        ): BitwardenSendCreateResult = error("unused")

        override suspend fun createFileSend(
            connection: BitwardenSendConnection,
            draft: BitwardenFileSendDraft,
            nowEpochMillis: Long,
        ): BitwardenSendCreateResult = error("unused")

        override suspend fun deleteSend(
            connection: BitwardenSendConnection,
            sendId: String,
        ): BitwardenSendConnection = error("unused")

        override fun cancel(pendingSessionId: String) = Unit
    }

    private class SuccessfulSendService : EmptySendService() {
        var failCreate = false
        var failDelete = false
        var receivedFileName: String? = null

        override suspend fun beginLogin(
            vaultUrl: String,
            email: String,
            password: String,
            captchaResponse: String?,
        ): BitwardenLoginResult = BitwardenLoginResult.Ready(CONNECTION)

        override suspend fun sync(connection: BitwardenSendConnection): BitwardenSendSyncResult =
            BitwardenSendSyncResult(connection, listOf(SEND_ITEM))

        override suspend fun createTextSend(
            connection: BitwardenSendConnection,
            draft: BitwardenTextSendDraft,
            nowEpochMillis: Long,
        ): BitwardenSendCreateResult {
            if (failCreate) error("create failed at server")
            return BitwardenSendCreateResult(
                connection,
                SEND_ITEM.copy(id = "send-created", name = draft.name, textContent = draft.text),
            )
        }

        override suspend fun deleteSend(
            connection: BitwardenSendConnection,
            sendId: String,
        ): BitwardenSendConnection {
            if (failDelete) error("delete failed at server")
            return connection
        }

        override suspend fun createFileSend(
            connection: BitwardenSendConnection,
            draft: BitwardenFileSendDraft,
            nowEpochMillis: Long,
        ): BitwardenSendCreateResult {
            receivedFileName = draft.fileName
            return BitwardenSendCreateResult(
                connection,
                SEND_ITEM.copy(id = "file-created", type = BitwardenSendItem.TYPE_FILE, fileName = draft.fileName),
            )
        }
    }

    private class RecordingChallengeService : EmptySendService() {
        val cancelledSessionIds = mutableListOf<String>()

        override suspend fun beginLogin(
            vaultUrl: String,
            email: String,
            password: String,
            captchaResponse: String?,
        ): BitwardenLoginResult = BitwardenLoginResult.ChallengeRequired(
            BitwardenTwoFactorChallenge(
                pendingSessionId = PENDING_SESSION_ID,
                providers = listOf(BitwardenSendService.PROVIDER_AUTHENTICATOR),
            ),
        )

        override fun cancel(pendingSessionId: String) {
            cancelledSessionIds += pendingSessionId
        }
    }

    private companion object {
        const val NOW = 1_700_000_000_000L
        const val PENDING_SESSION_ID = "pending-bitwarden-login"

        val CONNECTION = BitwardenSendConnection(
            vaultUrl = "https://vault.bitwarden.com",
            identityUrl = "https://identity.bitwarden.com",
            apiUrl = "https://api.bitwarden.com",
            email = "alice@example.com",
            deviceIdentifier = "desktop-device",
            accessToken = "secret-access-token",
            refreshToken = "secret-refresh-token",
            accessTokenExpiresAtEpochMillis = NOW + 3_600_000L,
            vaultKeyBase64 = "secret-vault-key",
            premium = true,
        )

        val SEND_ITEM = BitwardenSendItem(
            id = "send-1",
            accessId = "access-1",
            keyBase64 = "send-key-secret",
            type = BitwardenSendItem.TYPE_TEXT,
            name = "Recovery information",
            notes = "private notes",
            textContent = "highly confidential payload",
            accessCount = 2,
            maxAccessCount = 5,
            revisionDate = "2026-08-01T00:00:00Z",
            expirationAtEpochMillis = NOW + 86_400_000L,
            deletionAtEpochMillis = NOW + 172_800_000L,
            shareUrl = "https://send.bitwarden.com/#/send/access-1/private-key",
        )
    }
}
