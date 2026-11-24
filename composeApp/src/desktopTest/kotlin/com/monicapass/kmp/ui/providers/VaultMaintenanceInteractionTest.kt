package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.JvmBackupPayloadStore
import com.monicapass.kmp.providers.webdav.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.Before
import org.junit.After
import java.util.Locale
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class VaultMaintenanceInteractionTest {
    private lateinit var previousLocale: Locale
    @Before fun preserveLocale() { previousLocale = Locale.getDefault() }
    @After fun restoreLocale() { Locale.setDefault(previousLocale) }

    @Test fun fiveLanguagesRequireSelectionAndAcknowledgementThenOfferGuardedRecovery() {
        for (language in listOf(VaultLanguage.ENGLISH, VaultLanguage.CHINESE, VaultLanguage.JAPANESE, VaultLanguage.RUSSIAN, VaultLanguage.VIETNAMESE)) {
            Fixture().use { fixture ->
                runBlocking { fixture.vault.upsert(VaultEntry("a", "Synthetic duplicate", "u", "secret")); fixture.vault.upsert(VaultEntry("b", "Synthetic duplicate", "u", "secret")) }
                fixture.state.openMaintenance(); fixture.settle()
                render(fixture, language) {
                    onNodeWithTag("maintenance-analyze").performScrollTo().performClick()
                    waitUntil(timeoutMillis = 10_000) { fixture.state.dedupReview != null && !fixture.state.busy }
                    onNodeWithTag("maintenance-confirm").assertIsNotEnabled()
                    onNodeWithTag("maintenance-select-password:b").performClick()
                    onNodeWithTag("maintenance-confirm").assertIsNotEnabled()
                    onNodeWithTag("maintenance-reviewed").performClick()
                    onNodeWithText("secret").assertDoesNotExist()
                    save("dedup-${language.name.lowercase()}")
                    onNodeWithTag("maintenance-confirm").assertIsEnabled().performClick()
                    waitUntil(timeoutMillis = 10_000) { fixture.state.recoveryPoints.size == 1 && !fixture.state.busy }
                    assertTrue(runBlocking { fixture.vault.getAll().single { it.id == "b" }.isDeleted })
                    val recovery = fixture.state.recoveryPoints.single()
                    onNodeWithTag("maintenance-recovery-${recovery.id}").performScrollTo().performClick()
                    waitUntil(timeoutMillis = 10_000) { fixture.state.recoveryReview != null && !fixture.state.busy }
                    onNodeWithTag("maintenance-select-password:b").performClick()
                    onNodeWithTag("maintenance-reviewed").performClick()
                    onNodeWithTag("maintenance-confirm").performClick()
                    waitUntil(timeoutMillis = 10_000) { fixture.state.recoveryReview == null && !fixture.state.busy }
                    assertFalse(runBlocking { fixture.vault.getAll().single { it.id == "b" }.isDeleted })
                    onNodeWithTag("maintenance-cancel").performClick()
                    onNodeWithTag("maintenance-dialog").assertDoesNotExist()
                }
            }
        }
    }
    @Test fun syncReviewShowsDifferencesKeepsLocalByDefaultAndClearsOnBackground() {
        Fixture().use { fixture ->
            val remote = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
            try {
                runBlocking {
                    fixture.vault.upsert(VaultEntry("a", "Synthetic account", "u", "local-secret"))
                    val seed = fixture.vault.exportEncryptedBackup(); remote.restoreEncryptedBackup(seed, Fixture.password); seed.fill(0)
                    remote.upsert(remote.getAll().single().copy(password = "remote-secret"))
                    fixture.dav.objects[WebDavPath("fixture.mkv-sync")] = remote.exportSyncVersion()
                }
                fixture.state.connectWebDav("Synthetic", WebDavAccount("https://example.invalid", "", "")); fixture.settle()
                fixture.state.previewSync(fixture.state.webDavEntries.single()); fixture.settle()
                render(fixture, VaultLanguage.ENGLISH) {
                    onNodeWithTag("maintenance-confirm").assertIsNotEnabled()
                    onNodeWithText("Account / password", substring = true).assertIsDisplayed()
                    onNodeWithText("local-secret").assertDoesNotExist(); onNodeWithText("remote-secret").assertDoesNotExist()
                    save("sync-conflict-large")
                    onNodeWithTag("maintenance-select-password:a").performClick()
                    onNodeWithTag("maintenance-reviewed").performClick()
                    onNodeWithTag("maintenance-confirm").assertIsEnabled()
                    runOnIdle { fixture.state.suspendForBackground() }
                    onNodeWithTag("maintenance-dialog").assertDoesNotExist()
                    assertEquals("local-secret", runBlocking { fixture.vault.getAll().single().password })
                }
            } finally { remote.close() }
        }
    }
    private fun render(fixture: Fixture, language: VaultLanguage, block: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(width = 1100, height = 1000) {
        setContent { CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
            MonicaResourceProvider(language) { MonicaTheme(VaultThemeMode.LIGHT) { Box(Modifier.fillMaxSize()) { VaultMaintenanceDialogs(fixture.state) } } }
        } }; block()
    }
    private class Fixture : AutoCloseable {
        val directory = Files.createTempDirectory("monica-maintenance-ui-").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000), workerContext = Dispatchers.IO)
        val dav = MemoryDav()
        val state = ProviderWorkspaceState(vault, scope, UnavailableExchangeFileGateway, webDavFactory = { dav }, backupPayloads = JvmBackupPayloadStore(directory), backupClock = { 1795096800000 })
        init { runBlocking { vault.create(password); state.hydrate() } }
        fun settle() = runBlocking { withTimeout(10_000) { while (state.busy) delay(5) } }
        override fun close() { state.lock(); scope.cancel(); vault.close(); directory.deleteRecursively() }
        companion object { const val password = "Synthetic-maintenance-ui" }
    }
    private fun ComposeUiTest.save(name: String) {
        val bitmap = onNode(isDialog()).captureToImage(); val pixels = bitmap.toPixelMap()
        val out = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) out.setRGB(x, y, pixels[x,y].toArgb())
        val folder = File(System.getProperty("monica.kmp.uiEvidenceDir"), "maintenance").apply { mkdirs() }
        ImageIO.write(out, "png", File(folder, "$name.png"))
    }
}
