package com.monicapass.kmp.passkey

import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

class CredentialConfirmationControllerTest {
    private val password = "synthetic-password"
    private val create = """{"rp":{"id":"example.com","name":"Site label"},"user":{"id":"AQID","name":"synthetic-user","displayName":"Synthetic User"},"challenge":"AQIDBAUGBwgJCgsMDQ4PEA","pubKeyCredParams":[{"type":"public-key","alg":-7}],"authenticatorSelection":{"residentKey":"preferred"}}"""
    private val get = """{"rpId":"example.com","challenge":"AQIDBAUGBwgJCgsMDQ4PEA"}"""
    private class Storage : VaultStorage {
        var bytes: ByteArray? = null
        override suspend fun exists() = bytes != null
        override suspend fun read() = bytes?.copyOf()
        override suspend fun write(data: ByteArray) { bytes = data.copyOf() }
    }
    private class Fixture(val vault: SecureVaultService, val engine: PortablePasskeyEngine, val scope: CoroutineScope) : AutoCloseable {
        val controllers = mutableListOf<CredentialConfirmationController>()
        override fun close() { controllers.forEach { it.close() }; scope.cancel() }
    }
    private suspend fun fixture(crypto: PortablePasskeyCryptography = PortablePasskeyCrypto, time: () -> Long = System::nanoTime): Fixture {
        val vault = SecureVaultService(Storage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        vault.create(password)
        return Fixture(vault, PortablePasskeyEngine(vault, crypto, time), CoroutineScope(SupervisorJob() + Dispatchers.Default))
    }
    private fun controller(
        f: Fixture, kind: PasskeyOperationKind = PasskeyOperationKind.CREATE, current: () -> Boolean = { true },
        time: () -> Long = System::nanoTime, response: (PasskeyOperationResponse) -> Unit = {}, abort: (CredentialTermination) -> Unit = {},
    ): CredentialConfirmationController = CredentialConfirmationController(f.engine, f.vault, f.scope,
        if (kind == PasskeyOperationKind.CREATE) create else get, kind,
        VerifiedPasskeyCaller("synthetic-tab", "https://login.example.com", current), response, abort, time).also { f.controllers += it; it.start() }
    private suspend fun awaitCondition(c: CredentialConfirmationController, predicate: (CredentialConfirmationViewState) -> Boolean) =
        withContext(Dispatchers.Default) { withTimeout(10_000) { c.view.first(predicate) } }
    private suspend fun await(c: CredentialConfirmationController, phase: CredentialConfirmationPhase) =
        awaitCondition(c) { it.phase == phase }
    private suspend fun create(f: Fixture) {
        val c = controller(f); await(c, CredentialConfirmationPhase.CREATE)
        c.confirmCreation(); c.verifyPassword(password); await(c, CredentialConfirmationPhase.SUCCESS)
    }

    @Test fun creationRequiresTwoExplicitActionsAndStoresNoSecretInView() = runTest {
        fixture().use { f ->
            val count = AtomicInteger(); val c = controller(f, response = { count.incrementAndGet() })
            val initial = await(c, CredentialConfirmationPhase.CREATE)
            assertEquals("https://login.example.com", initial.site?.origin)
            assertEquals("synthetic-user", initial.account?.account)
            c.verifyPassword(password); assertTrue(f.vault.getPasskeys().isEmpty())
            c.confirmCreation(); assertEquals(CredentialConfirmationPhase.VERIFY, c.view.value.phase)
            assertTrue(f.vault.getPasskeys().isEmpty())
            c.verifyPassword(password); val result = await(c, CredentialConfirmationPhase.SUCCESS)
            val key = f.vault.getPasskeys().single()
            assertFalse(result.toString().contains(key.privateKeyPkcs8!!)); assertFalse(result.toString().contains(password))
            assertEquals(1, count.get()); c.verifyPassword(password); assertEquals(1, count.get())
        }
    }

    @Test fun selectedAccountIsConfirmedBeforeVerificationAndCannotBeSubstituted() = runTest {
        fixture().use { f ->
            create(f); val c = controller(f, PasskeyOperationKind.ASSERT)
            val list = await(c, CredentialConfirmationPhase.CHOOSE)
            c.confirmAccount("unoffered"); assertEquals(CredentialConfirmationPhase.CHOOSE, c.view.value.phase)
            c.confirmAccount(list.candidates.single().id)
            assertEquals(list.candidates.single(), c.view.value.account)
            assertTrue(c.view.value.candidates.isEmpty())
            c.verifyPassword(password); await(c, CredentialConfirmationPhase.SUCCESS)
            assertEquals(1, f.vault.getPasskeys().single().useCount)
        }
    }

    @Test fun providerEntryLimitsConfirmationToTheOriginallyOfferedRecord() = runTest {
        fixture().use { f ->
            create(f); create(f)
            val records = f.vault.getPasskeys()
            val selected = records.first().id
            val c = CredentialConfirmationController(f.engine, f.vault, f.scope, get, PasskeyOperationKind.ASSERT,
                VerifiedPasskeyCaller("synthetic-provider", "https://login.example.com") { true }, {}, {},
                allowedCandidateIds = setOf(selected)).also { f.controllers += it; it.start() }
            val offered = await(c, CredentialConfirmationPhase.CHOOSE)
            assertEquals(listOf(selected), offered.candidates.map { it.id })
            c.confirmAccount(records.last().id)
            assertEquals(CredentialConfirmationPhase.CHOOSE, c.view.value.phase)
            c.confirmAccount(selected); c.verifyPassword(password); await(c, CredentialConfirmationPhase.SUCCESS)
            assertEquals(1, f.vault.getPasskeys().single { it.id == selected }.useCount)
            assertEquals(0, f.vault.getPasskeys().single { it.id != selected }.useCount)
        }
    }

    @Test fun wrongPasswordRetryKeepsRequestAndSelectionWithoutWriting() = runTest {
        fixture().use { f ->
            create(f); val c = controller(f, PasskeyOperationKind.ASSERT)
            val list = await(c, CredentialConfirmationPhase.CHOOSE); c.confirmAccount(list.candidates.single().id)
            c.verifyPassword("wrong-password")
            val retry = awaitCondition(c) { it.phase == CredentialConfirmationPhase.VERIFY && it.passwordRejected }
            assertEquals(list.candidates.single(), retry.account)
            assertEquals(0, f.vault.getPasskeys().single().useCount)
            c.verifyPassword(password); await(c, CredentialConfirmationPhase.SUCCESS)
            assertEquals(1, f.vault.getPasskeys().single().useCount)
        }
    }

    @Test fun fifthWrongPasswordTerminatesAndCannotRetry() = runTest {
        fixture().use { f ->
            val c = controller(f); await(c, CredentialConfirmationPhase.CREATE); c.confirmCreation()
            repeat(5) { attempt ->
                c.verifyPassword("wrong-password")
                awaitCondition(c) { if (attempt < 4) it.phase == CredentialConfirmationPhase.VERIFY && it.passwordRejected else it.phase == CredentialConfirmationPhase.FAILED }
            }
            c.verifyPassword(password); assertEquals(CredentialConfirmationPhase.FAILED, c.view.value.phase)
            assertTrue(f.vault.getPasskeys().isEmpty()); assertNull(c.view.value.account)
        }
    }

    @Test fun cancellationDuringGenerationSuppressesLateResultAndDoesNotDeadlock() = runTest {
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        val crypto = object : PortablePasskeyCryptography by PortablePasskeyCrypto {
            override fun generate(algorithm: Int): PortableKeyMaterial { entered.countDown(); check(release.await(5, TimeUnit.SECONDS)); return PortablePasskeyCrypto.generate(algorithm) }
        }
        fixture(crypto).use { f ->
            val count = AtomicInteger(); val aborted = AtomicInteger()
            val c = controller(f, response = { count.incrementAndGet() }, abort = { aborted.incrementAndGet() })
            await(c, CredentialConfirmationPhase.CREATE); c.confirmCreation(); c.verifyPassword(password)
            try {
                assertTrue(entered.await(5, TimeUnit.SECONDS)); c.cancel(); c.cancel()
                await(c, CredentialConfirmationPhase.CANCELLED)
            } finally { release.countDown() }
            withContext(Dispatchers.Default) { f.scope.coroutineContext[Job]!!.children.filter { it.isCancelled }.toList().joinAll() }
            assertEquals(0, count.get()); assertEquals(1, aborted.get()); assertTrue(f.vault.getPasskeys().isEmpty())
        }
    }

    @Test fun navigationAndLockRevokeConfirmationPermanently() = runTest {
        fixture().use { f ->
            var current = true; val c = controller(f, current = { current })
            await(c, CredentialConfirmationPhase.CREATE); c.confirmCreation(); current = false; c.refreshValidity()
            assertEquals(CredentialConfirmationPhase.CANCELLED, c.view.value.phase)
            current = true; c.verifyPassword(password); assertTrue(f.vault.getPasskeys().isEmpty())
            val locked = controller(f); await(locked, CredentialConfirmationPhase.CREATE); locked.confirmCreation()
            f.vault.invalidateSessionAccess(); locked.refreshValidity()
            assertEquals(CredentialConfirmationPhase.LOCKED, locked.view.value.phase); assertNull(locked.view.value.account)
        }
    }

    @Test fun expiryUsesOriginalReceivedDeadlineAcrossPasswordRetries() = runTest {
        var now = 100L
        fixture(time = { now }).use { f ->
            val c = controller(f, time = { now }); await(c, CredentialConfirmationPhase.CREATE); c.confirmCreation()
            c.verifyPassword("wrong-password")
            awaitCondition(c) { it.passwordRejected }
            now += 120_000_000_000L; c.refreshValidity()
            assertEquals(CredentialConfirmationPhase.EXPIRED, c.view.value.phase)
            c.verifyPassword(password); assertTrue(f.vault.getPasskeys().isEmpty())
        }
    }

    @Test fun parentScopeDisposalClearsCandidateStateAndAbortsOnce() = runTest {
        fixture().use { f ->
            create(f); val aborted = AtomicInteger()
            val c = controller(f, PasskeyOperationKind.ASSERT, abort = { aborted.incrementAndGet() })
            await(c, CredentialConfirmationPhase.CHOOSE); f.scope.cancel()
            await(c, CredentialConfirmationPhase.CANCELLED)
            assertTrue(c.view.value.candidates.isEmpty()); assertNull(c.view.value.account); assertEquals(1, aborted.get())
        }
    }

    @Test fun failedDeliveryIsNotShownAsSuccessAndKeepsCommittedKey() = runTest {
        fixture().use { f ->
            val c = controller(f, response = { error("synthetic delivery failure") })
            await(c, CredentialConfirmationPhase.CREATE); c.confirmCreation(); c.verifyPassword(password)
            await(c, CredentialConfirmationPhase.FAILED)
            assertEquals(1, f.vault.getPasskeys().size)
        }
    }

    @Test fun emptyAccountListCannotAuthenticateAndSuccessfulAccountIsHiddenOnLock() = runTest {
        fixture().use { f ->
            val empty = controller(f, PasskeyOperationKind.ASSERT); await(empty, CredentialConfirmationPhase.CHOOSE)
            assertTrue(empty.view.value.candidates.isEmpty()); empty.verifyPassword(password); assertTrue(f.vault.getPasskeys().isEmpty())
            create(f); val c = controller(f, PasskeyOperationKind.ASSERT)
            val list = await(c, CredentialConfirmationPhase.CHOOSE); c.confirmAccount(list.candidates.single().id); c.verifyPassword(password)
            await(c, CredentialConfirmationPhase.SUCCESS); f.vault.invalidateSessionAccess(); c.refreshValidity()
            assertNull(c.view.value.account); assertEquals(CredentialConfirmationPhase.LOCKED, c.view.value.phase)
        }
    }
}
