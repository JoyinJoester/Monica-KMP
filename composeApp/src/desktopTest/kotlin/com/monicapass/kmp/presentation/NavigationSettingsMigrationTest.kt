package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.VaultUiPreferences
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class NavigationSettingsMigrationTest {
    @Test fun newVaultUsesOriginalRuntimeTabsAndOldAbsentPreferencesKeepLegacyTabs() = runTest {
        val fresh = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        val state = VaultAppState(fresh, this, { 1L })
        state.createVault("new", "new")
        advanceUntilIdle()
        assertEquals(listOf(VaultDestination.PASSWORDS, VaultDestination.AUTHENTICATOR, VaultDestination.WALLET, VaultDestination.SETTINGS), state.visibleDestinations)
        assertEquals(LocalNavigationPolicy.originalDestinationOrder, state.navigationDestinationOrder)
        val oldStorage = MemoryVaultStorage()
        val legacy = SecureVaultService(oldStorage, JvmVaultCrypto(10_000))
        legacy.create("old")
        legacy.saveUiPreferences(Json.decodeFromString<VaultUiPreferences>("{}"))
        legacy.lock()
        val old = VaultAppState(legacy, this, { 1L })
        old.unlock("old")
        advanceUntilIdle()
        assertEquals(LocalNavigationPolicy.defaultDestinations, old.visibleDestinations)
        assertFalse(old.autoHideBottomNavWhenSingleTab)
        assertTrue(VaultDestination.NOTES in old.visibleDestinations)
    }

    @Test fun hiddenOrderAndVisibilitySurviveReopenAndFailureDoesNotPublishPartialSettings() = runTest {
        val storage = MemoryVaultStorage()
        var rejectWrite = false
        val boundary = object : VaultStorage by storage {
            override suspend fun write(data: ByteArray) {
                if (rejectWrite) error("Synthetic navigation write failure")
                storage.write(data)
            }
        }
        val service = SecureVaultService(boundary, JvmVaultCrypto(10_000))
        val state = VaultAppState(service, this, { 1L })
        state.createVault("new", "new")
        advanceUntilIdle()
        val order = listOf(VaultDestination.GENERATOR) + LocalNavigationPolicy.originalDestinationOrder.filterNot { it == VaultDestination.GENERATOR }
        assertTrue(state.applyNavigationSettings(order, listOf(VaultDestination.PASSWORDS), true))
        val bytes = storage.read()!!
        rejectWrite = true
        assertFalse(state.applyNavigationSettings(order.reversed(), listOf(VaultDestination.NOTES), false))
        assertEquals(order, state.navigationDestinationOrder)
        assertEquals(listOf(VaultDestination.PASSWORDS, VaultDestination.SETTINGS), state.visibleDestinations)
        assertTrue(state.shouldAutoHideBottomNavigation)
        assertContentEquals(bytes, storage.read())
        assertFalse(state.applyNavigationSettings(order, emptyList(), false))
        assertContentEquals(bytes, storage.read())
        rejectWrite = false
        val cold = SecureVaultService(storage, JvmVaultCrypto(10_000))
        assertIs<VaultOpenResult.Success>(cold.unlock("new"))
        assertEquals(order.map { it.name }, cold.getUiPreferences().navigationDestinationOrder)
        assertEquals(listOf("PASSWORDS", "SETTINGS"), cold.getUiPreferences().destinationOrder)
        assertTrue(cold.getUiPreferences().autoHideBottomNavWhenSingleTab)
    }
}
