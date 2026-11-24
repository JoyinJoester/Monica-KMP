package com.monicapass.kmp.presentation

import com.monicapass.kmp.KmpBuildInfo
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import kotlin.test.*

class KmpUpdateStateTest {
    @Test fun unavailablePlatformAndEqualVersionsHaveDistinctUserFacingStates() = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        var result: Result<UpdateRelease> = Result.failure(Exception("Synthetic offline"))
        val delivery = object : UpdateDelivery {
            override val isAvailable = true
            override suspend fun checkLatestRelease(currentVersion: String): Result<UpdateRelease> {
                assertEquals(KmpBuildInfo.VERSION_NAME, currentVersion); return result
            }
        }
        val state = VaultAppState(vault, this, { 0 }, updateDelivery = delivery)
        val current = KmpBuildInfo.VERSION_NAME
        val release = UpdateRelease(current, "99.0.0", null, "https://github.com/${KmpBuildInfo.RELEASE_REPOSITORY}/releases", null, null, null)
        try {
            for ((value, expected) in listOf(
                Result.success(release.copy(channelAvailable = false)) to VaultAppState.UpdateCheckStatus.CHANNEL_UNAVAILABLE,
                Result.success(release) to VaultAppState.UpdateCheckStatus.PLATFORM_UNAVAILABLE,
                Result.success(release.copy(latestVersion = current)) to VaultAppState.UpdateCheckStatus.UP_TO_DATE,
                Result.failure<UpdateRelease>(Exception("Synthetic offline")) to VaultAppState.UpdateCheckStatus.FAILED,
            )) {
                result = value; state.checkForUpdates()
                withTimeout(5000) { while (state.updateCheckStatus == VaultAppState.UpdateCheckStatus.CHECKING) delay(5) }
                assertEquals(expected, state.updateCheckStatus)
            }
        } finally { state.providers.lock(); vault.close() }
    }
}
