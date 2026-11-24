package com.monicapass.kmp.presentation

import com.monicapass.kmp.platform.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class BoardingPassScanStateTest {
    private val payload = "M1DESMARAIS/LUC       EABC123 YULFRAAC 0834 326J001A0025 100"

    @Test fun onlyOriginalBoardingFormatsAcceptValidAsciiPayloadWithoutTrimming() {
        for (format in listOf("PDF_417", "AZTEC", "QR_CODE", "DATA_MATRIX")) {
            assertTrue(ScannedBarcode(payload + "\r\n", format).isSupportedBoardingPass(), format)
        }
        assertFalse(ScannedBarcode(payload, "CODE_128").isSupportedBoardingPass())
        assertFalse(ScannedBarcode(payload, "pdf417").isSupportedBoardingPass())
        assertFalse(ScannedBarcode("https://example.com", "QR_CODE").isSupportedBoardingPass())
        assertFalse(ScannedBarcode(payload + "汉", "QR_CODE").isSupportedBoardingPass())
        assertFalse(ScannedBarcode(payload.padEnd(8193, ' '), "QR_CODE").isSupportedBoardingPass())
    }

    @Test fun stateUsesValidatedScannerAndRetainsOriginalPayloadButDoesNotPersistDraft() = runTest {
        var scanCalls = 0
        var next: ScannedBarcode? = ScannedBarcode(payload + "\r\n", "PDF_417")
        val scanner = object : QrScanner {
            override val isAvailable = true
            override suspend fun scan(): String? = error("Generic scanner must not be used")
            override suspend fun scanBoardingPass(): ScannedBarcode? { scanCalls++; return next }
        }
        val storage = MemoryVaultStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000))
        val state = VaultAppState(vault, this, { 1L }, qrScanner = scanner)
        state.createVault("scan-password", "scan-password")
        advanceUntilIdle()
        val before = storage.read()!!.copyOf()
        val code = assertNotNull(state.scanWalletBarcode())
        assertEquals(payload + "\r\n", code.rawValue)
        assertEquals("PDF_417", code.format)
        next = ScannedBarcode(payload, "CODE_128")
        assertNull(state.scanWalletBarcode(), "State must revalidate even an incorrect platform implementation")
        next = null
        assertNull(state.scanWalletBarcode())
        assertEquals(3, scanCalls)
        assertContentEquals(before, storage.read())
        assertTrue(vault.getSecureItems().isEmpty())
        vault.close()
    }

    @Test fun lateScanAfterLockAndSecondUnlockCannotPublishOrWrite() = runTest {
        val result = CompletableDeferred<ScannedBarcode?>()
        val started = CompletableDeferred<Unit>()
        val scanner = object : QrScanner {
            override val isAvailable = true
            override suspend fun scan(): String? = error("Generic scanner must not be used")
            override suspend fun scanBoardingPass(): ScannedBarcode? { started.complete(Unit); return result.await() }
        }
        val storage = MemoryVaultStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000))
        val state = VaultAppState(vault, this, { 1L }, qrScanner = scanner)
        state.createVault("scan-password", "scan-password")
        advanceUntilIdle()
        val before = storage.read()!!.copyOf()
        val pending = async { state.scanWalletBarcode() }
        started.await()
        state.lock()
        advanceUntilIdle()
        state.unlock("scan-password")
        advanceUntilIdle()
        result.complete(ScannedBarcode(payload, "QR_CODE"))
        assertNull(pending.await())
        assertContentEquals(before, storage.read())
        assertTrue(vault.getSecureItems().isEmpty())
        vault.close()
    }
}
