package com.monicapass.kmp.ui.providers

import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.providers.mdbx.SavedMdbxConnection
import com.monicapass.kmp.providers.mdbx.testMdbxGateway
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import javax.swing.JPanel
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

    @Test fun switchingPeerAndDirectionClearsSelectionAndMoveConsent() {
        val gateway = testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        KeePassSteamFixture(mdbxGateway = gateway, recovery = TransferRecovery()).use { f ->
            val db = f.state.mdbx
            val transfer = f.state.loginTransfer
            runBlocking {
                suspend fun settleDb() { withTimeout(20000) { while (db.busy) delay(10) }; assertNull(db.problem) }
                f.vault.saveEntry(VaultEntry("one", "研发文档", "sample", "synthetic-secret"), 1)
                f.state.openLoginTransfer(); f.settle()
                transfer.review(setOf("one"), false, false); f.settle()
                transfer.confirm(transfer.sheet!!.review!!, false); f.settle(); transfer.dismiss()
                db.connect(SavedMdbxConnection(f.root.resolve("design.mdbx").toString(), "工作库"),
                    "synthetic-master", null, true, false) {}; settleDb()
                db.saveFolder("登录信息") {}; settleDb(); db.select(db.folders.single()); settleDb()
                db.returnToPasswords()
            }
            runDesktopComposeUiTest(width = 1100, height = 860) {
                setContent {
                    MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme(themeMode = VaultThemeMode.LIGHT) {
                        ProviderWorkspaceScreen(f.app)
                    } }
                }
                onNodeWithTag("keepass-more").performClick()
                onNodeWithTag("keepass-transfer").performClick()
                waitUntil(timeoutMillis = 15000) { transfer.sheet != null && !f.state.busy }
                onNodeWithTag("migration-all").performClick()
                onNodeWithTag("migration-move").performClick()
                onNodeWithTag("migration-direct").performClick()
                waitUntil(timeoutMillis = 15000) { transfer.sheet?.direct == true && !f.state.busy }
                onNodeWithTag("migration-review").assertIsNotEnabled()
                onNodeWithTag("migration-move").assertIsEnabled()
                onNodeWithTag("migration-swap").performClick()
                waitUntil(timeoutMillis = 15000) { transfer.sheet?.outbound == false && !f.state.busy }
                onNodeWithTag("migration-all").performClick()
                capture("direct")
                onNodeWithTag("migration-review").performClick()
                waitUntil(timeoutMillis = 15000) { transfer.sheet?.review != null && !f.state.busy }
                assertFalse(transfer.sheet!!.review!!.move)
                onNodeWithText("工作库 / 登录信息", substring = true).assertExists()
                onNodeWithText("synthetic-secret", substring = true).assertDoesNotExist()
                onNodeWithTag("migration-confirm").performClick()
                waitUntil(timeoutMillis = 20000) { transfer.sheet?.result != null && !f.state.busy }
                assertEquals(TransferResult(1, 0, 0, 0, false), transfer.sheet?.result)
                assertEquals("研发文档", db.items.single().title)
                assertEquals(1, f.source.writes)
            }
        }
    }

    @Test fun unlockedKeePassAndMdbxAreDistinctPeersForBitwarden() {
        val server = LoginTransferTest.TransferServer()
        val gateway = testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        KeePassSteamFixture(mdbxGateway = gateway, bitwarden = server, recovery = TransferRecovery()).use { f ->
            val state = f.state
            val transfer = state.loginTransfer
            val db = state.mdbx
            runBlocking {
                suspend fun settle() { withTimeout(20000) { while (db.busy || state.busy) delay(10) } }
                f.vault.saveEntry(VaultEntry("one", "设计资料", "sample", "synthetic-secret"), 1)
                state.openLoginTransfer(); settle(); transfer.review(setOf("one"), false, false); settle()
                transfer.confirm(transfer.sheet!!.review!!, false); settle(); transfer.dismiss()
                state.loginBitwarden(server.account.vaultUrl, server.account.email, "synthetic"); settle()
                db.connect(SavedMdbxConnection(f.root.resolve("peers.mdbx").toString(), "工作库"),
                    "synthetic-master", null, true, false) {}; settle()
                db.saveFolder("登录信息") {}; settle(); db.select(db.folders.single()); settle()
                state.openLoginTransfer(); settle()
                assertEquals(2, transfer.sheet!!.peers.size)
            }
            runDesktopComposeUiTest(width = 1100, height = 860) {
                setContent { MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme(themeMode = VaultThemeMode.LIGHT) {
                    LoginTransferDialog(transfer, state.busy)
                } } }
                onNodeWithTag("migration-peer-1").performClick()
                waitUntil(timeoutMillis = 15000) { transfer.sheet?.peerFormat == LoginFormat.KEEPASS && !state.busy }
                onNodeWithTag("migration-all").performScrollTo().performClick()
                onNodeWithTag("migration-review").assertIsEnabled()
                capture("peers")
                onNodeWithTag("migration-peer-0").performScrollTo().performClick()
                waitUntil(timeoutMillis = 15000) { transfer.sheet?.peerFormat == LoginFormat.MDBX && !state.busy }
                onNodeWithTag("migration-review").assertIsNotEnabled()
                onNodeWithText("设计资料").assertDoesNotExist()
                onNodeWithTag("migration-peer-1").performClick()
                waitUntil(timeoutMillis = 15000) { transfer.sheet?.peerFormat == LoginFormat.KEEPASS && !state.busy }
                onNodeWithTag("migration-review").assertIsNotEnabled()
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
