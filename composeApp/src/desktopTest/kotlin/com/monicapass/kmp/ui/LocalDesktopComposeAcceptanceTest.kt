package com.monicapass.kmp.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.runDesktopComposeUiTest
import com.monicapass.kmp.App
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.vault.JvmFileAttachmentBlobStorage
import com.monicapass.kmp.vault.JvmFileVaultStorage
import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.SecureVaultService
import com.monicapass.kmp.vault.VaultOpenResult
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import java.util.Locale
import javax.imageio.ImageIO
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Official Compose Desktop test surface and semantic actions; no OS mouse/keyboard automation.
 * Images are Skia/Compose raster captures of this test host, not native Windows/CUA screenshots.
 */
@OptIn(ExperimentalTestApi::class)
class LocalDesktopComposeAcceptanceTest {
    @Test
    fun localVaultCreationEditingNavigationLockingAndReopening() {
        val directory = Files.createTempDirectory("monica-kmp-compose-ui-").toFile()
        val evidence = File(checkNotNull(System.getProperty("monica.kmp.uiEvidenceDir")))
        check(evidence.isDirectory || evidence.mkdirs())
        val vaultFile = File(directory, "vault.mkv")
        val service = newService(directory)
        val previousLocale = Locale.getDefault()
        val completed = mutableListOf<String>()
        val report = File(evidence, "windows-compose-acceptance.txt")
        var outcome = "FAILED"
        var persistedUsername = USERNAME
        try {
            Locale.setDefault(Locale.US)
            runDesktopComposeUiTest(width = 1180, height = 800) {
                try {
                    setContent {
                        App(
                            vaultService = service,
                            fileGateway = UnavailableExchangeFileGateway,
                            remoteTransportFactory = UnavailableRemoteTransportFactory,
                            nowEpochMillis = System::currentTimeMillis,
                            // The test owns its raster surface. No user window capture setting is changed.
                            screenCaptureProtection = {},
                        )
                    }
                    awaitNode(hasText("Set Up Password"))
                    capture(evidence, "01-create", completed)
                    field("Master Password").performTextInput(MASTER_PASSWORD)
                    onNodeWithText("Set Up Password").performClick()
                    awaitNode(hasText("Confirm Master Password") and hasSetTextAction())
                    field("Master Password").assertDoesNotExist()
                    capture(evidence, "01b-confirm-password", completed)
                    field("Confirm Master Password").performTextInput(MASTER_PASSWORD)
                    onNodeWithText("Confirm").performClick()
                    awaitNode(hasTestTag("desktop-setup"))
                    capture(evidence, "01c-quick-setup", completed)
                    onNodeWithTag("setup-local").performClick()
                    awaitNode(hasText("Title *") and hasSetTextAction())
                    assertTrue(runBlocking { service.getUiPreferences().quickSetupCompleted })
                    assertTrue(vaultFile.isFile)
                    field("Title *").performTextInput(TITLE)
                    field("Username").performScrollTo().performTextInput(USERNAME)
                    field("Password").performScrollTo().performTextInput(ENTRY_PASSWORD)
                    field("Title *").performScrollTo()
                    capture(evidence, "03-password-editor", completed)
                    // Extended FAB keeps its label in the unmerged child semantics on Desktop.
                    onNodeWithText("Save", useUnmergedTree = true).assertIsDisplayed().performClick()
                    awaitNode(hasContentDescription("Edit"))
                    assertColdRecord(directory, persistedUsername)
                    capture(evidence, "04-saved-password", completed)

                    // Reopen through the real detail action, then cancel an actual edited draft.
                    onNodeWithContentDescription("Edit").performClick()
                    awaitNode(hasText("Edit Password"))
                    field("Title *").assertTextContains(TITLE)
                    field("Title *").performTextReplacement("Discarded synthetic draft")
                    onNodeWithContentDescription("Back").performClick()
                    awaitNode(hasContentDescription("Edit"))
                    onNodeWithContentDescription("Edit").performClick()
                    awaitNode(hasText("Edit Password"))
                    field("Title *").assertTextContains(TITLE)
                    capture(evidence, "05-password-reopened", completed)
                    field("Username").performScrollTo().performTextReplacement(UPDATED_USERNAME)
                    onNodeWithText("Save", useUnmergedTree = true).assertIsDisplayed().performClick()
                    awaitNode(hasContentDescription("Edit"))
                    persistedUsername = UPDATED_USERNAME
                    assertColdRecord(directory, persistedUsername)
                    capture(evidence, "05b-password-updated", completed)

                    navigationTab("Settings").performClick()
                    awaitNode(hasText("Master Password & Locking"))
                    capture(evidence, "06-settings", completed)
                    onNodeWithText("Master Password & Locking").performScrollTo().performClick()
                    awaitNode(hasText("Auto Lock"))
                    onNodeWithText("Auto Lock").assertIsDisplayed()
                    capture(evidence, "07-security-settings", completed)
                    // Wide desktop settings keeps its index visible beside the selected page.
                    onNodeWithTag("desktop_master_list").assertIsDisplayed()
                    onNodeWithTag("desktop_master_detail").assertIsDisplayed()
                    awaitNode(hasText("Data Management"))

                    onNodeWithText("Bottom Navigation").performScrollTo().performClick()
                    awaitNode(hasTestTag("navigation_settings_list"))
                    onNodeWithTag("navigation_settings_list").performScrollToNode(hasTestTag("navigation_switch_NOTES"))
                    // The onboarding choice keeps Notes hidden until explicitly enabled.
                    assertColdRecord(directory, persistedUsername, expectedNotesEnabled = false)
                    onNodeWithTag("navigation_switch_NOTES").assertIsOff().performClick()
                    awaitNode(hasTestTag("navigation_switch_NOTES") and isOn())
                    onNodeWithTag("navigation_switch_NOTES").assertIsOn()
                    onNodeWithContentDescription("Back").performClick()
                    awaitNode(hasText("Data Management"))
                    assertColdRecord(directory, persistedUsername, expectedNotesEnabled = true)

                    navigationTab("Notes").performClick()
                    awaitNode(hasText("No notes yet"))
                    onNodeWithContentDescription("Add Note").assertIsDisplayed()
                    capture(evidence, "08-notes", completed)
                    onNodeWithContentDescription("Add Note").performClick()
                    awaitNode(hasTestTag("note_editor_source"))
                    onNodeWithContentDescription("Back to notes").assertIsDisplayed()
                    capture(evidence, "09-note-editor", completed)
                    onNodeWithContentDescription("Back to notes").performClick()
                    awaitNode(hasText("No notes yet"))

                    navigationTab("Passwords").performClick()
                    awaitNode(hasContentDescription("More Options"))
                    onNodeWithContentDescription("More Options").performClick()
                    awaitNode(hasText("Lock vault"))
                    onNodeWithText("Lock vault").performClick()
                    awaitNode(hasText("Unlock"))
                    onNodeWithText(TITLE).assertDoesNotExist()
                    assertFalse(service.isUnlocked)
                    capture(evidence, "10-locked", completed)
                    val lockedCiphertext = vaultFile.readBytes()
                    field("Master Password").performTextInput("wrong-synthetic-password")
                    onNodeWithText("Unlock").performClick()
                    awaitNode(hasText("主密码错误"))
                    assertFalse(service.isUnlocked)
                    onNodeWithText(TITLE).assertDoesNotExist()
                    assertContentEquals(lockedCiphertext, vaultFile.readBytes())
                    capture(evidence, "11-wrong-password", completed)

                    field("Master Password").performTextReplacement(MASTER_PASSWORD)
                    onNodeWithText("Unlock").performClick()
                    awaitNode(hasContentDescription("Edit"))
                    assertTrue(onAllNodesWithText(TITLE).fetchSemanticsNodes().isNotEmpty())
                    assertColdRecord(directory, persistedUsername, expectedNotesEnabled = true)
                    capture(evidence, "12-unlocked-again", completed)
                    outcome = "PASSED"
                } catch (failure: Throwable) {
                    runCatching { capture(evidence, "failure", completed) }
                    throw failure
                }
            }
        } finally {
            report.writeText(
                """
                Result: $outcome
                Host: official Compose Desktop UI test, 1180 x 800 pixels
                Input: Compose semantic actions; two-step master setup, direct local-login shortcut, Back buttons, no OS Escape assertion
                Checks: create/read/update, cancelled edit preserves saved title, cold encrypted storage, Quick Setup completion persists, lock/wrong-password/ciphertext preservation/reopen
                Images: captureToImage raster output, NOT native Windows or CUA screenshots
                Storage: independent temporary JvmFileVaultStorage; synthetic credentials only
                Crypto: real JvmVaultCrypto PBKDF2/AES-GCM with production KDF defaults
                Capture protection: no-op only in the test host; production settings unchanged
                Completed render checkpoints: ${completed.joinToString(", ")}
                Not covered: installed distribution input, OS window capture, Windows Hello, DPAPI, browser bridge
                """.trimIndent() + "\n",
            )
            service.close()
            Locale.setDefault(previousLocale)
            directory.deleteRecursively()
        }
    }

    private fun ComposeUiTest.awaitNode(matcher: SemanticsMatcher) {
        waitUntil(timeoutMillis = 30_000) {
            onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun ComposeUiTest.field(label: String) = onNode(hasSetTextAction() and hasText(label))

    private fun ComposeUiTest.navigationTab(label: String) = onNodeWithTag(when (label) {
        "Settings" -> "dock_settings"
        "Notes" -> "dock_icon_NOTES"
        "Passwords" -> "dock_icon_PASSWORDS"
        else -> error("Unsupported test destination: $label")
    }, useUnmergedTree = true)

    private fun ComposeUiTest.capture(directory: File, name: String, completed: MutableList<String>) {
        waitForIdle()
        val roots = onAllNodes(isRoot())
        val root = roots[0]
        val bitmap = root.captureToImage()
        assertEquals(1180, bitmap.width)
        assertEquals(800, bitmap.height)
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.readPixels(pixels)
        assertTrue(pixels.asSequence().distinct().take(16).count() >= 16, "Capture must contain rendered UI")
        val raster = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        raster.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        check(ImageIO.write(raster, "png", File(directory, "windows-compose-$name.png")))
        File(directory, "windows-compose-$name-semantics.txt").writeText(root.printToString())
        File(directory, "windows-compose-$name-unmerged-semantics.txt").writeText(onAllNodes(isRoot(), useUnmergedTree = true)[0].printToString())
        completed += name
    }

    private fun assertColdRecord(directory: File, expectedUsername: String, expectedNotesEnabled: Boolean? = null) = runBlocking {
        val cold = newService(directory)
        try {
            assertIs<VaultOpenResult.Success>(cold.unlock(MASTER_PASSWORD))
            val entry = cold.getAll().single()
            assertEquals(TITLE, entry.title)
            assertEquals(expectedUsername, entry.username)
            assertEquals(ENTRY_PASSWORD, entry.password)
            assertTrue(cold.getSecureItems().isEmpty())
            assertTrue(cold.getUiPreferences().quickSetupCompleted)
            expectedNotesEnabled?.let { expected ->
                assertEquals(expected, "NOTES" in cold.getUiPreferences().destinationOrder)
            }
            val stored = File(directory, "vault.mkv").readBytes().decodeToString()
            assertFalse(stored.contains(ENTRY_PASSWORD))
            assertFalse(stored.contains(TITLE))
        } finally {
            cold.close()
        }
    }

    private fun newService(directory: File) = SecureVaultService(
        storage = JvmFileVaultStorage(File(directory, "vault.mkv")),
        crypto = JvmVaultCrypto(),
        attachmentStorage = JvmFileAttachmentBlobStorage(File(directory, "attachments")),
        workerContext = Dispatchers.IO.limitedParallelism(1),
    )

    private companion object {
        const val MASTER_PASSWORD = "Compose-Synthetic-Master-2026!"
        const val TITLE = "Compose Synthetic Account"
        const val USERNAME = "compose.synthetic@example.invalid"
        const val UPDATED_USERNAME = "compose.updated@example.invalid"
        const val ENTRY_PASSWORD = "Synthetic-Only-P4ssword!"
    }
}
