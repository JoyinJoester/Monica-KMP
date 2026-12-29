package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class LocalPageSearchStateTest {
    @Test fun clearingSearchReusesOnlyTheCurrentUnfilteredList() = runTest {
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        val state = VaultAppState(service, this, { 1L })
        try {
            service.create("local-search-password")
            val entry = VaultEntry("first", "Example", "user", "secret", isFavorite = true)
            service.upsert(entry)
            service.upsert(entry.copy(id = "second", email = "hidden@example.org", isFavorite = false))
            service.lock()
            state.initialize()
            advanceUntilIdle()
            state.unlock("local-search-password")
            advanceUntilIdle()
            val original = state.visibleEntries
            assertEquals("first", original.single().id)
            state.searchQuery = "hidden"
            assertEquals("second", state.visibleEntries.single().id)
            state.searchQuery = "  "
            assertSame(original, state.visibleEntries)
            state.searchQuery = "hidden"
            state.favoriteOnly = true
            assertTrue(state.visibleEntries.isEmpty())
            state.selectedCategory = "missing"
            state.searchQuery = ""
            assertTrue(state.visibleEntries.isEmpty())
            state.selectedCategory = null
            assertEquals("first", state.visibleEntries.single().id)
            state.lock()
            assertTrue(state.visibleEntries.isEmpty())
            advanceUntilIdle()
        } finally { service.close() }
    }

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
