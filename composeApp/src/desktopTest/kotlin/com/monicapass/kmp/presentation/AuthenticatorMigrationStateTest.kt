package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.QrScanner
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.*
import kotlinx.coroutines.withContext
import org.junit.Test
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class AuthenticatorMigrationStateTest {
    @Test fun passwordMigrationScanFillsFirstDraftWithoutCreatingAnImportReviewOrWriting() = runTest {
        val scanner = object : QrScanner {
            override val isAvailable = true
            override suspend fun scan() = GoogleMigrationFixture.uri()
        }
        val storage = MemoryVaultStorage()
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000))
        val state = VaultAppState(service, this, { 1_000 }, qrScanner = scanner)
        state.createVault("master", "master"); advanceUntilIdle()
        val bytes = storage.read()!!
        state.isAddDialogOpen = true
        var received: VaultSecureItem? = null
        state.scanPasswordAuthenticatorForEditor { received = it }; advanceUntilIdle()
        assertEquals(GoogleMigrationFixture.items().first().authenticator, received?.authenticator)
        assertEquals(2, state.passwordAuthenticatorMigrationCount)
        assertNull(state.pendingAuthenticatorMigration)
        assertNull(state.pendingQrImport)
        assertTrue(service.getSecureItems().isEmpty())
        assertTrue(service.getAll().isEmpty())
        assertContentEquals(bytes, storage.read())
        state.cancelPasswordAuthenticatorScan()
        state.isAddDialogOpen = false
        assertNull(state.passwordAuthenticatorMigrationCount)
        assertContentEquals(bytes, storage.read())
        service.close()
    }

    @Test fun passwordScannerResultAfterCancelAndReopenOrLockCannotPublishIntoAnotherDraft() = runTest {
        var response = CompletableDeferred<String>()
        val scanner = object : QrScanner {
            override val isAvailable = true
            override suspend fun scan() = withContext(NonCancellable) { response.await() }
        }
        val storage = MemoryVaultStorage()
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000))
        val state = VaultAppState(service, this, { 1_000 }, qrScanner = scanner)
        state.createVault("master", "master"); advanceUntilIdle()
        val bytes = storage.read()!!
        state.isAddDialogOpen = true
        state.scanPasswordAuthenticatorForEditor { error("Cancelled draft must not receive OTP") }; runCurrent()
        state.cancelPasswordAuthenticatorScan()
        state.isAddDialogOpen = false
        state.isAddDialogOpen = true
        response.complete(GoogleMigrationFixture.uri()); advanceUntilIdle()
        assertNull(state.passwordAuthenticatorMigrationCount)
        assertNull(state.pendingAuthenticatorMigration)
        assertNull(state.operationError)
        response = CompletableDeferred()
        state.scanPasswordAuthenticatorForEditor { error("Locked draft must not receive OTP") }; runCurrent()
        state.lock(); runCurrent()
        response.complete(GoogleMigrationFixture.uri()); advanceUntilIdle()
        assertFalse(state.isUnlocked)
        assertNull(state.passwordAuthenticatorMigrationCount)
        assertNull(state.pendingAuthenticatorMigration)
        assertContentEquals(bytes, storage.read())
        service.close()
    }

    @Test fun returningFromEditorOrStartingANewerReviewRejectsAnOlderCameraResult() = runTest {
        var response = CompletableDeferred<String>()
        val scanner = object : QrScanner {
            override val isAvailable = true
            override suspend fun scan() = withContext(NonCancellable) { response.await() }
        }
        val storage = MemoryVaultStorage()
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000))
        val state = VaultAppState(service, this, { 1_000 }, qrScanner = scanner)
        state.createVault("master", "master"); advanceUntilIdle()
        val bytes = storage.read()!!
        state.openSecondaryEditor(null)
        state.scanAuthenticatorForEditor { error("Closed editor must not receive a result") }; runCurrent()
        state.closeSecondaryEditor()
        response.complete(GoogleMigrationFixture.uri()); advanceUntilIdle()
        assertNull(state.pendingAuthenticatorMigration)
        response = CompletableDeferred()
        state.scanQrCode(); runCurrent()
        state.previewQrPayload(GoogleMigrationFixture.uri())
        val current = state.pendingAuthenticatorMigration
        response.complete(GoogleMigrationFixture.uri()); advanceUntilIdle()
        assertSame(current, state.pendingAuthenticatorMigration)
        assertContentEquals(bytes, storage.read())
        service.close()
    }

    @Test fun changedDuplicateSetStaysInReviewAndConfirmedRetryImportsExactlyOnce() = runTest {
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        val state = VaultAppState(service, this, { 1_000 })
        state.createVault("master", "master"); advanceUntilIdle()
        state.previewQrPayload(GoogleMigrationFixture.uri())
        val plan = requireNotNull(state.pendingAuthenticatorMigration)
        service.saveSecureItem(plan.items[0].copy(id = "concurrent-existing"), 1_000)
        state.confirmAuthenticatorMigration(plan.items.mapTo(mutableSetOf()) { it.id })
        advanceUntilIdle()
        assertTrue(state.authenticatorMigrationReviewChanged)
        val reviewed = requireNotNull(state.pendingAuthenticatorMigration)
        assertEquals(setOf("concurrent-existing"), reviewed.existingIds[plan.items[0].id])
        assertEquals(1, service.getSecureItems().size)
        val selected = setOf(plan.items[1].id)
        state.confirmAuthenticatorMigration(selected)
        state.confirmAuthenticatorMigration(selected)
        advanceUntilIdle()
        assertNull(state.pendingAuthenticatorMigration)
        assertEquals(1, state.authenticatorMigrationImportedCount)
        assertEquals(2, service.getSecureItems().size)
        service.close()
    }

    @Test fun lateScannerResultAfterLockCannotPublishReviewOrChangeEncryptedBytes() = runTest {
        val response = CompletableDeferred<String>()
        val scanner = object : QrScanner {
            override val isAvailable = true
            override suspend fun scan() = withContext(NonCancellable) { response.await() }
        }
        val storage = MemoryVaultStorage()
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000))
        val state = VaultAppState(service, this, { 1_000 }, qrScanner = scanner)
        state.createVault("master", "master"); advanceUntilIdle()
        val bytes = storage.read()!!
        state.scanQrCode(); runCurrent()
        state.lock(); runCurrent()
        response.complete(GoogleMigrationFixture.uri()); advanceUntilIdle()
        assertNull(state.pendingAuthenticatorMigration)
        assertNull(state.pendingQrImport)
        assertFalse(state.isUnlocked)
        assertContentEquals(bytes, storage.read())
        service.close()
    }

    @Test fun lockDropsReviewAndInvalidMigrationNeverBecomesBarcodeOrPartialImport() = runTest {
        val storage = MemoryVaultStorage()
        val service = SecureVaultService(storage, JvmVaultCrypto(10_000))
        val state = VaultAppState(service, this, { 1_000 })
        state.createVault("master", "master"); advanceUntilIdle()
        val bytes = storage.read()!!
        state.previewQrPayload(GoogleMigrationFixture.uri(GoogleMigrationFixture.payload(batchSize = 2)))
        assertEquals(AuthenticatorMigrationFailure.MULTIPLE_QR, state.authenticatorMigrationFailure)
        assertNull(state.pendingQrImport)
        assertNull(state.pendingAuthenticatorMigration)
        state.dismissAuthenticatorMigrationMessage()
        state.previewQrPayload(GoogleMigrationFixture.uri())
        assertNotNull(state.pendingAuthenticatorMigration)
        state.lock(); advanceUntilIdle()
        assertNull(state.pendingAuthenticatorMigration)
        assertNull(state.authenticatorMigrationFailure)
        assertContentEquals(bytes, storage.read())
        service.close()
    }
}
