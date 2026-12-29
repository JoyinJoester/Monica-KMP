package com.monicapass.kmp.presentation

import com.monicapass.kmp.steam.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class SteamEnrollmentStateTest {
    private val session = SteamAuthenticatedSession("76561198000000000", "alice", "synthetic-access", "synthetic-refresh")
    private var begins = 0
    private var finishes = 0
    private var loseBegin = false
    private var loseFinish = false
    private var invalidCode = false
    private var gate: CompletableDeferred<Unit>? = null
    private var onBeginResponse: (() -> Unit)? = null
    private var onFinishResponse: (() -> Unit)? = null
    private val auth = object : SteamAuthenticationService by UnavailableSteamAuthenticationService {
        override suspend fun beginCredentialLogin(accountName: String, password: String) = SteamCredentialLoginResult.Ready(session)
        override suspend fun beginAuthenticator(enrollment: SteamEnrollment): SteamEnrollmentStart {
            begins++; gate?.await(); if (loseBegin) error("Lost response")
            onBeginResponse?.invoke()
            return SteamEnrollmentStart.Activation(payload(enrollment), 3, "a***@example.test")
        }
        override suspend fun finalizeAuthenticator(enrollment: SteamEnrollment, activationCode: String): SteamEnrollmentFinish {
            finishes++; if (loseFinish) error("Lost response")
            onFinishResponse?.invoke()
            return if (invalidCode) SteamEnrollmentFinish.CodeRequired(89) else SteamEnrollmentFinish.Confirmed
        }
    }
    private fun payload(e: SteamEnrollment) = """{"steamid":"${e.session.steamId}","account_name":"alice","device_id":"${e.deviceId}","shared_secret":"MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=","identity_secret":"MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=","revocation_code":"R12345","serial_number":"123","access_token":"synthetic-access","refresh_token":"synthetic-refresh","fully_enrolled":false}"""
    private suspend fun TestScope.state(storage: VaultStorage = MemoryVaultStorage()): Pair<VaultAppState, SecureVaultService> {
        val vault = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
        val app = VaultAppState(vault, this, { 1_700_000_000_000 }, steamAuthenticationService = auth)
        app.createVault("master-password", "master-password"); advanceUntilIdle()
        app.beginSteamNewAccountLogin("alice", "steam-password"); advanceUntilIdle()
        return app to vault
    }

    @Test fun receivedSecretsAndConfirmationCanBeSavedAgainWithoutRepeatingEitherNetworkWrite() = runTest {
        val backing = MemoryVaultStorage()
        var failNext = false
        val storage = object : InterceptingVaultStorage(backing) {
            override suspend fun intercept(commit: suspend () -> Unit) {
                if (failNext) { failNext = false; error("Synthetic full disk") }
                commit()
            }
        }
        val (app, vault) = state(storage)
        onBeginResponse = { failNext = true }
        app.requestSteamAuthenticator(session, "master-password"); advanceUntilIdle()
        val received = assertNotNull(app.steamEnrollmentUnsaved)
        assertEquals(SteamEnrollmentStage.REQUESTED, app.steamEnrollments.single().stage)
        assertEquals(SteamEnrollmentStage.AWAITING_CODE, received.value.stage)
        app.retrySteamEnrollmentSave(received, "master-password"); advanceUntilIdle()
        assertNull(app.steamEnrollmentUnsaved); assertEquals(1, begins)
        onFinishResponse = { failNext = true }
        app.finalizeSteamAuthenticator(app.steamEnrollments.single(), "AB1234", "master-password"); advanceUntilIdle()
        val confirmed = assertNotNull(app.steamEnrollmentUnsaved)
        assertEquals(SteamEnrollmentStage.CONFIRMED, confirmed.value.stage)
        assertTrue(confirmed.value.payload.contains("\"fully_enrolled\":true"))
        app.retrySteamEnrollmentSave(confirmed, "master-password"); advanceUntilIdle()
        app.finalizeSteamAuthenticator(app.steamEnrollments.single(), "", "master-password"); advanceUntilIdle()
        assertEquals(1, begins); assertEquals(1, finishes); assertEquals(1, app.secureItems.size)
        assertNull(app.steamEnrollmentUnsaved); vault.close()
    }

    @Test fun wrongGenerationExistingAccountAndUnknownDismissalAreRejectedByVault() = runTest {
        val (app, vault) = state()
        app.requestSteamAuthenticator(session, "master-password"); advanceUntilIdle()
        val pending = app.steamEnrollments.single()
        assertFails { vault.checkSteamEnrollment(pending, vault.sessionGeneration + 1) }
        assertFails { vault.dismissRejectedSteamEnrollment(pending, vault.sessionGeneration) }
        assertEquals(1, vault.getUiPreferences().steamEnrollments.size)
        val existing = com.monicapass.kmp.domain.VaultSecureItem("conflict", com.monicapass.kmp.domain.VaultSecureItemType.AUTHENTICATOR,
            "Same account", authenticator = com.monicapass.kmp.domain.VaultAuthenticatorData("steam://MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=",
                otpType = com.monicapass.kmp.domain.VaultOtpType.STEAM, steamId = session.steamId))
        vault.saveSecureItem(existing, 10)
        app.finalizeSteamAuthenticator(pending, "AB1234", "master-password"); advanceUntilIdle()
        assertEquals(0, finishes)
        assertEquals("conflict", vault.getSecureItems().single().id)
        assertEquals(pending, vault.getUiPreferences().steamEnrollments.single()); vault.close()
    }

    @Test fun activationSurvivesColdOpenAndPublishesOnlyAfterConfirmedResponse() = runTest {
        val storage = MemoryVaultStorage()
        val (app, vault) = state(storage)
        app.requestSteamAuthenticator(session, "wrong"); advanceUntilIdle(); assertEquals(0, begins)
        app.beginSteamNewAccountLogin("alice", "steam-password", remark = "Personal Steam"); advanceUntilIdle()
        app.requestSteamAuthenticator(session, "master-password"); advanceUntilIdle()
        assertEquals(SteamEnrollmentStage.AWAITING_CODE, app.steamEnrollments.single().stage)
        assertEquals("Personal Steam", app.steamEnrollments.single().remark)
        assertTrue(app.secureItems.isEmpty())
        assertFalse(storage.bytes!!.decodeToString().contains("R12345"))
        assertFalse(storage.bytes!!.decodeToString().contains("synthetic-access"))
        // Ordinary queued preference saves must not overwrite pending recovery data.
        vault.saveUiPreferences(com.monicapass.kmp.domain.VaultUiPreferences())
        app.lock(); advanceUntilIdle()
        val coldVault = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
        val cold = VaultAppState(coldVault, this, { 1_700_000_000_001 }, steamAuthenticationService = auth)
        cold.unlock("master-password"); advanceUntilIdle()
        assertEquals(1, cold.steamEnrollments.size)
        assertEquals("Personal Steam", cold.steamEnrollments.single().remark)
        invalidCode = true
        cold.finalizeSteamAuthenticator(cold.steamEnrollments.single(), "AB1234", "master-password"); advanceUntilIdle()
        assertEquals(SteamEnrollmentStage.AWAITING_CODE, cold.steamEnrollments.single().stage)
        assertTrue(cold.secureItems.isEmpty())
        invalidCode = false
        cold.finalizeSteamAuthenticator(cold.steamEnrollments.single(), "AB1234", "master-password"); advanceUntilIdle()
        assertEquals(1, begins); assertEquals(2, finishes)
        assertTrue(cold.steamEnrollments.isEmpty()); assertEquals("R12345", cold.secureItems.single().authenticator!!.steamRevocationCode)
        assertEquals("Personal Steam", cold.secureItems.single().title)
        assertTrue(cold.secureItems.single().authenticator!!.steamRawJson.contains("\"fully_enrolled\":true"))
        vault.close(); coldVault.close()
    }

    @Test fun lostActivationResultRemainsEncryptedAndNeverReplaysOnReopen() = runTest {
        val (app, vault) = state()
        app.requestSteamAuthenticator(session, "master-password"); advanceUntilIdle()
        loseFinish = true
        val original = app.steamEnrollments.single()
        app.finalizeSteamAuthenticator(original, "AB1234", "master-password"); advanceUntilIdle()
        assertEquals(SteamEnrollmentStage.FINALIZING, app.steamEnrollments.single().stage)
        app.finalizeSteamAuthenticator(original, "AB1234", "master-password"); advanceUntilIdle()
        app.lock(); advanceUntilIdle(); app.unlock("master-password"); advanceUntilIdle()
        app.finalizeSteamAuthenticator(app.steamEnrollments.single(), "AB1234", "master-password"); advanceUntilIdle()
        assertEquals(1, finishes); assertTrue(app.secureItems.isEmpty())
        assertTrue(app.steamEnrollments.single().payload.contains("R12345")); vault.close()
    }

    @Test fun cancellationAfterBeginIntentKeepsUnknownRecordAndDuplicateAccountCannotWriteAgain() = runTest {
        val (app, vault) = state()
        gate = CompletableDeferred()
        app.requestSteamAuthenticator(session, "master-password"); runCurrent()
        assertEquals(1, begins)
        app.updateSteamForeground(false); runCurrent(); gate!!.complete(Unit); advanceUntilIdle()
        app.updateSteamForeground(true)
        assertEquals(SteamEnrollmentStage.REQUESTED, app.steamEnrollments.single().stage)
        app.beginSteamNewAccountLogin("alice", "steam-password"); advanceUntilIdle()
        assertNull(app.steamNewAccountSession)
        app.requestSteamAuthenticator(session, "master-password"); advanceUntilIdle()
        assertEquals(1, begins); assertTrue(app.secureItems.isEmpty()); vault.close()
    }
}
