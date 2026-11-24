package com.monicapass.kmp.presentation

import com.monicapass.kmp.vault.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class LocalPageSearchStateTest {
    @Test fun eachDestinationRetainsItsOwnQueryAndLockRevokesEveryQuery() = runTest {
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        val state = VaultAppState(service, this, { 1L })
        try {
            state.createVault("local-search-password", "local-search-password")
            advanceUntilIdle()
            state.searchQuery = "password-only"
            state.selectDestination(VaultDestination.NOTES)
            assertEquals("", state.searchQuery)
            state.searchQuery = "note-only"
            state.selectDestination(VaultDestination.WALLET)
            assertEquals("", state.searchQuery)
            state.searchQuery = "wallet-only"
            state.selectDestination(VaultDestination.PASSWORDS)
            assertEquals("password-only", state.searchQuery)
            state.selectDestination(VaultDestination.NOTES)
            assertEquals("note-only", state.searchQuery)
            state.searchQuery = ""
            state.selectDestination(VaultDestination.PASSWORDS)
            assertEquals("password-only", state.searchQuery)
            state.lock()
            advanceUntilIdle()
            state.unlock("local-search-password")
            advanceUntilIdle()
            listOf(VaultDestination.PASSWORDS, VaultDestination.NOTES, VaultDestination.WALLET).forEach {
                state.selectDestination(it)
                assertEquals("", state.searchQuery)
            }
        } finally { service.close() }
    }
}
