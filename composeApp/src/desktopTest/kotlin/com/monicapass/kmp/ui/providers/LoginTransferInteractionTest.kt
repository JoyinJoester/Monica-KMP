package com.monicapass.kmp.ui.providers

import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.*
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class LoginTransferInteractionTest {
    @Test fun reviewRequiresExplicitAcknowledgementAndShowsOnlyRoleCounts() {
        KeePassSteamFixture(recovery = TransferRecovery()).use { f ->
            runBlocking {
                f.vault.saveEntry(VaultEntry("one", "研发文档", "sample", "synthetic-secret", "https://docs.example.invalid",
                    passwordHistory = listOf(VaultPasswordHistoryEntry("old", "synthetic-history", 1))), 1)
                val blob = f.vault.putAttachmentContent("file", byteArrayOf(1, 2, 3))
                val file = VaultAttachment("file", VaultAttachment.SOURCE_LOCAL, "synthetic.bin", sizeBytes = blob.plaintextSize,
                    sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath,
                    downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
                f.vault.saveEntry(VaultEntry("two", "团队日历", "account", "synthetic-password", notes = "synthetic-notes",
                    attachments = listOf(file), passwordHistory = listOf(VaultPasswordHistoryEntry("recent", "synthetic-old", System.currentTimeMillis()))), 1)
            }
            runDesktopComposeUiTest(width = 1100, height = 860) {
                setContent {
                    MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme(themeMode = VaultThemeMode.LIGHT) {
                        ProviderWorkspaceScreen(f.app)
                    } }
                }
                onNodeWithTag("keepass-more").performClick()
                onNodeWithTag("keepass-transfer").performClick()
                waitUntil(timeoutMillis = 15000) { f.state.loginTransfer.sheet != null && !f.state.busy }
                onNodeWithTag("migration-all").performClick()
                onNodeWithTag("migration-review").assertIsEnabled()
                capture("select")
                onNodeWithTag("migration-review").performClick()
                waitUntil(timeoutMillis = 15000) { f.state.loginTransfer.sheet?.review != null && !f.state.busy }
                onNodeWithTag("migration-confirm").assertIsNotEnabled()
                val review = f.state.loginTransfer.sheet!!.review!!
                assertEquals(1, review.retained[TransferRole.ATTACHMENT])
                assertEquals(1, review.retained[TransferRole.PASSWORD_HISTORY])
                assertEquals(1, review.losses[TransferRole.PASSWORD_HISTORY])
                onNodeWithText("synthetic", substring = true, ignoreCase = false).assertDoesNotExist()
                onNodeWithTag("migration-ack").performScrollTo().performClick()
                capture("review")
                onNodeWithTag("migration-confirm").performClick()
                waitUntil(timeoutMillis = 20000) { f.state.loginTransfer.sheet?.result != null && !f.state.busy }
                assertEquals(2, f.state.loginTransfer.sheet!!.result!!.verified)
                assertEquals(2, runBlocking { f.vault.getAll().count { !it.isDeleted } })
                capture("result")
            }
        }
    }

    private fun ComposeUiTest.capture(stage: String) {
        val directory = System.getProperty("monica.kmp.uiEvidenceDir")?.let { File(it).apply { mkdirs() } } ?: return
        val bitmap = onNodeWithTag("migration-dialog").captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height); bitmap.readPixels(pixels)
        val image = java.awt.image.BufferedImage(bitmap.width, bitmap.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        check(javax.imageio.ImageIO.write(image, "png", File(directory, "migration-$stage-zh.png")))
    }
}
