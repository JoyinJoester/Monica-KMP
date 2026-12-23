package com.monicapass.kmp.ui.providers

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.capturePageDesign
import com.monicapass.kmp.vault.*
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPInputStream
import javax.swing.JPanel
import kotlin.test.*
import kotlinx.coroutines.runBlocking

@OptIn(ExperimentalTestApi::class)
class MdbxFormatReviewTest {
    private val fixtures = Path.of("../mdbxNative")
    private fun gateway() = testMdbxGateway(DesktopExchangeFileGateway(JPanel()))

    @Test fun sealedCopyNeedsAuthenticationAndReviewOfTheSameFile() = runBlocking<Unit> {
        val source = Files.createTempDirectory("sealed-review-").resolve("old.mdbx")
        GZIPInputStream(Files.newInputStream(fixtures.resolve("src/test/resources/synthetic-mdbx2.gz"))).use { Files.copy(it, source) }
        val original = Files.readAllBytes(source)
        val gateway = gateway()
        val value = SavedMdbxConnection(source.toString(), "old")
        val review = gateway.inspect(value)
        assertEquals(MdbxFileKind.SEALED_V2, review.kind)
        val password = "Synthetic-Legacy-Only!"
        val direct = gateway.session(value.location)
        try {
            assertEquals(MdbxProblem.MIGRATION_REQUIRED, assertFailsWith<MdbxWorkspaceException> {
                direct.open(password, null, false, false)
            }.problem)
        } finally { direct.lock() }
        val downloaded = value.copy(remoteSync = MdbxSyncBinding("account", "folder", bootstrapDigest = "0".repeat(64)))
        assertFailsWith<MdbxWorkspaceException> { gateway.upgradeCopy(downloaded, review, password, null) }
        assertFails { gateway.upgradeCopy(value, review, "wrong", null) }
        assertContentEquals(original, Files.readAllBytes(source))
        val copy = gateway.upgradeCopy(value, review, password, null)
        assertNull(copy.remoteSync)
        assertEquals(MdbxFileKind.CURRENT, gateway.inspect(copy).kind)
        val session = gateway.session(copy.location)
        try { session.open(password, null, false, false) } finally { session.lock() }
        assertContentEquals(original, Files.readAllBytes(source))
        val replacement = Files.write(source.resolveSibling("other.mdbx"), original)
        assertEquals(MdbxProblem.CHANGED, assertFailsWith<MdbxWorkspaceException> {
            gateway.upgradeCopy(value.copy(location = replacement.toString()), review, password, null)
        }.problem)
    }

    @Test fun downloadedLegacyCopyIsIdentifiedButCannotBeUpgraded() {
        val source = Files.createTempDirectory("download-review-").resolve("download.mdbx")
        GZIPInputStream(Files.newInputStream(fixtures.resolve("src/test/resources/synthetic-mdbx2.gz"))).use { Files.copy(it, source) }
        val original = Files.readAllBytes(source)
        val value = SavedMdbxConnection(source.toString(), "download", remoteSync = MdbxSyncBinding("id", "test", bootstrapDigest = "0".repeat(64)))
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        runBlocking { vault.create("synthetic-local-password") }
        val gateway = gateway()
        try {
            runDesktopComposeUiTest(width = 1120, height = 800) {
                setContent {
                    val scope = rememberCoroutineScope()
                    val state = remember { MdbxWorkspaceState(vault, scope, gateway) }
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                        MdbxConnectDialog(state, value, false) { fail() }
                    } }
                }
                waitUntil(timeoutMillis = 15_000) { onAllNodesWithText("MDBX-2", substring = true).fetchSemanticsNodes().isNotEmpty() }
                onNodeWithText("Download an MDBX-3 copy to open this vault.").assertIsDisplayed()
                onNodeWithTag("mdbx-unlock-password").performTextInput("synthetic")
                onNodeWithTag("mdbx-connect-confirm").assertIsNotEnabled()
                onNodeWithTag("mdbx-upgrade-copy").assertDoesNotExist()
                onNodeWithTag("mdbx-open-read-only").assertDoesNotExist()
                onNode(isDialog()).capturePageDesign("mdbx-downloaded-light")
            }
            assertContentEquals(original, Files.readAllBytes(source))
        } finally { vault.close() }
    }

    @Test fun legacyDialogRequiresConsentAndPublishesOnlyAnIndependentReopenableCopy() {
        val original = Files.readAllBytes(fixtures.resolve("native/crates/mdbx-storage/test-data/mdbx1-release-1.0.mdbx"))
        val source = Files.write(Files.createTempDirectory("legacy-review-").resolve("before.mdbx"), original)
        val value = SavedMdbxConnection(source.toString(), "before.mdbx")
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        runBlocking { vault.create("synthetic-local-password") }
        val gateway = gateway()
        val password = "mdbx1-golden-password"
        lateinit var state: MdbxWorkspaceState
        try {
            runDesktopComposeUiTest(width = 540, height = 720) {
                var show by mutableStateOf(true)
                setContent {
                    val scope = rememberCoroutineScope()
                    state = remember { MdbxWorkspaceState(vault, scope, gateway) }
                    CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                        MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.DARK) {
                            if (show) MdbxConnectDialog(state, value, false) { show = false }
                        } }
                    }
                }
                waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("mdbx-upgrade-copy").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag("mdbx-open-read-only").assertDoesNotExist()
                onNodeWithTag("mdbx-unlock-password").performScrollTo().performTextInput(password)
                onNodeWithTag("mdbx-connect-confirm").assertIsNotEnabled()
                onNodeWithTag("mdbx-upgrade-copy").performScrollTo().performClick()
                onNode(isDialog()).capturePageDesign("mdbx-upgrade-dark-150")
                onNodeWithTag("mdbx-connect-confirm").assertIsEnabled().performClick()
                waitUntil(timeoutMillis = 40_000) { !state.busy }
                assertNull(state.problem)
                assertFalse(show)
                assertEquals(value.location, state.upgradedFrom)
                val copy = runBlocking { vault.getProviderConnections().localMdbx.single() }
                assertNotEquals(value.location, copy.location)
                assertNull(copy.remoteSync)
                assertNotNull(copy.sourceIdentity)
                runOnIdle { state.lock() }
                assertNull(state.upgradedFrom)
                runBlocking {
                    val session = gateway.session(copy.location)
                    try {
                        val revision = session.open(password, null, false, false)
                        val folder = session.folders(expected = revision).items.single()
                        val item = session.items(folder.id, revision).items.single()
                        assertEquals("MDBX1 Golden Login", item.title)
                        val attachment = session.reveal(item.id, revision).attachments.single()
                        assertEquals("MDBX1 golden attachment bytes\n", session.attachment(revision, attachment).decodeToString())
                    } finally { session.lock() }
                }
                assertContentEquals(original, Files.readAllBytes(source))
            }
        } finally { vault.close() }
    }
}
