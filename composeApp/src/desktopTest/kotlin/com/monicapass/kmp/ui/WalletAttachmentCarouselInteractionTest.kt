package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.PhotoImportProcessorTest
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.ui.secondary.WalletVaultScreen
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale
import kotlin.test.*

/** Actual standalone detail and saved-owner reads with encrypted synthetic face/photo/file assets. */
@OptIn(ExperimentalTestApi::class)
class WalletAttachmentCarouselInteractionTest {
    @Test fun bankCardCarouselExcludesItsFaceByIdAndLeavesOrdinaryFilesReadable() = assertDetail(VaultSecureItemType.BANK_CARD, faceByName = false)
    @Test fun documentCarouselExcludesItsFaceByNameAndLeavesOrdinaryFilesReadable() = assertDetail(VaultSecureItemType.DOCUMENT, faceByName = true)
    @Test fun addressCarouselExcludesItsFaceAndLeavesOrdinaryFilesReadable() = assertDetail(VaultSecureItemType.BILLING_ADDRESS, faceByName = false)

    private fun assertDetail(type: VaultSecureItemType, faceByName: Boolean) {
        val directory = Files.createTempDirectory("monica-wallet-carousel-").toFile()
        val originalLocale = Locale.getDefault()
        val vault = service(directory)
        val image = PhotoImportProcessorTest.fixture()
        val text = "Ordinary saved wallet attachment".encodeToByteArray()
        try {
            Locale.setDefault(Locale.US)
            val expected = runBlocking {
                assertIs<VaultCreateResult.Success>(vault.create(MASTER))
                suspend fun store(id: String, name: String, role: String? = null, picture: Boolean = true): VaultAttachment {
                    val blob = vault.putAttachmentContent(id, if (picture) image else text)
                    return VaultAttachment(id, VaultAttachment.SOURCE_LOCAL, name, if (picture) "image/png" else "text/plain", blob.plaintextSize,
                        sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath,
                        downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED, walletPhotoRole = role,
                        createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
                }
                val face = store("custom-face", "custom-face.png")
                val files = listOf(store("front", "front.png", VaultAttachment.PHOTO_FRONT),
                    store("back", "back.png", VaultAttachment.PHOTO_BACK), face,
                    store("old-managed-face", "monica_card_face_0123456789abcdef.jpg"),
                    store("ordinary", "ordinary.txt", picture = false),
                    store("ordinary-lookalike", "monica_card_face_personal-notes.txt", picture = false),
                    store("deleted", "deleted.txt", picture = false).copy(isDeleted = true, deletedAtEpochMillis = 2))
                val config = VaultCardFaceConfig(if (faceByName) face.fileName else face.id)
                val item = when (type) {
                    VaultSecureItemType.BANK_CARD -> VaultSecureItem("wallet", type, "Synthetic card",
                        bankCard = VaultBankCardData("4111111111111111", "Synthetic holder", "12", "2030", cardFace = config))
                    VaultSecureItemType.DOCUMENT -> VaultSecureItem("wallet", type, "Synthetic document",
                        document = VaultDocumentData(VaultDocumentType.ID_CARD, "SYNTHETIC-2048", "Synthetic holder", cardFace = config))
                    else -> VaultSecureItem("wallet", type, "Synthetic address",
                        billingAddress = VaultBillingAddressData(fullName = "Synthetic holder", streetAddress = "Synthetic street", cardFace = config))
                }
                vault.saveSecureItem(item.copy(attachments = files), 3)
                vault.getSecureItems().single()
            }
            val originalBytes = File(directory, "vault.mkv").readBytes()
            runDesktopComposeUiTest(width = 480, height = 960) {
                var captured: VaultAppState? = null
                setContent {
                    val scope = rememberCoroutineScope()
                    val state = remember { VaultAppState(vault, scope, System::currentTimeMillis) }
                    captured = state
                    LaunchedEffect(state) { state.initialize(); state.unlock(MASTER) }
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                        Surface(Modifier.fillMaxSize()) { if (state.isUnlocked) WalletVaultScreen(state) }
                    } }
                }
                waitUntil(timeoutMillis = 15_000) { captured?.isInitialized == true && captured?.isUnlocked == true }
                runOnIdle { captured!!.selectDestination(VaultDestination.WALLET); captured!!.openSecondaryDetail(expected.id) }
                waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("attachment_carousel").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag("attachment_carousel_track").performScrollTo()
                onNodeWithTag("attachment_carousel_position").assertTextEquals("1 / 2")
                listOf("front", "back", "custom-face", "old-managed-face", "deleted").forEach { id ->
                    onNodeWithTag("attachment_tile_$id").assertDoesNotExist()
                }
                onNodeWithTag("attachment_tile_ordinary-lookalike").assertExists()
                onNodeWithTag("attachment_tile_ordinary").performClick()
                waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("attachment_preview_text").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag("attachment_preview_text").assertTextEquals(text.decodeToString())
                onNodeWithTag("attachment_preview_close").performClick()
                onNodeWithTag("attachment_carousel_position").assertTextEquals("1 / 2")
                assertContentEquals(originalBytes, File(directory, "vault.mkv").readBytes())
                val cold = service(directory)
                try { runBlocking {
                    assertIs<VaultOpenResult.Success>(cold.unlock(MASTER))
                    assertEquals(expected, cold.getSecureItems().single())
                    val read = cold.readAttachmentContent("ordinary")
                    try { assertContentEquals(text, read) } finally { read.fill(0) }
                } } finally { cold.close() }
            }
            originalBytes.fill(0)
        } finally {
            image.fill(0); text.fill(0); vault.close(); Locale.setDefault(originalLocale)
            check(directory.name.startsWith("monica-wallet-carousel-")); directory.deleteRecursively()
        }
    }

    private fun service(directory: File) = SecureVaultService(JvmFileVaultStorage(File(directory, "vault.mkv")),
        JvmVaultCrypto(10_000), JvmFileAttachmentBlobStorage(File(directory, "attachments")),
        workerContext = Dispatchers.IO.limitedParallelism(1))
    private companion object { const val MASTER = "Wallet-Carousel-Synthetic-Master!" }
}
