package com.monicapass.kmp.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.platform.QrScanner
import com.monicapass.kmp.platform.UnavailableQrScanner
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.navigation.VaultShellDialogs
import com.monicapass.kmp.ui.secondary.AuthenticatorVaultScreen
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.*

/** Real list/editor/dialog/state/storage. Only the camera boundary supplies a synthetic QR. */
@OptIn(ExperimentalTestApi::class)
class MigrationGoogleAuthenticatorInteractionTest {
    @Test fun filePickerReviewsAegisDuplicatesBeforeWritingAndPreservesPeriodAndNotes() {
        val row = """{"type":"totp","name":"demo","issuer":"Test","note":"keep","info":{"secret":"JBSWY3DPEHPK3PXP","algo":"SHA256","period":45,"digits":8}}"""
        val bytes = """{"version":1,"db":{"entries":[$row,$row]}}""".encodeToByteArray()
        val files = object : ExchangeFileGateway {
            override suspend fun open(types: List<ExchangeFileType>) = ExchangeFile("test.json", bytes)
            override suspend fun save(request: ExchangeSaveRequest): String = error("Unexpected export")
        }
        MigrationInteractionFixture().use { fixture ->
            seed(fixture.service)
            lateinit var state: VaultAppState
            runDesktopComposeUiTest(width = 720, height = 900) {
                content(fixture.service, files = files) { state = it }
                await(hasTestTag("authenticator_list_more"))
                val before = fixture.vaultFile.readBytes()
                onNodeWithTag("authenticator_list_more").performClick()
                onNodeWithTag("authenticator_list_backup").performClick()
                await(hasTestTag("auth_migration_review"))
                assertContentEquals(before, fixture.vaultFile.readBytes())
                assertTrue(bytes.all { it == 0.toByte() })
                onNodeWithTag("auth_migration_check_0").assertIsOn()
                onNodeWithTag("auth_migration_check_1").assertIsOff().assertIsNotEnabled()
                onNodeWithTag("auth_migration_import").performClick()
                waitUntil(timeoutMillis = 15_000) { state.authenticatorMigrationImportedCount == 1 }
                val item = state.secureItems.single()
                assertEquals("keep", item.notes)
                assertEquals(45, item.authenticator?.period)
                assertEquals(8, item.authenticator?.digits)
                assertEquals("SHA256", item.authenticator?.algorithm)
            }
        }
    }

    @Test fun editorPasteReviewsDuplicatesAndExplicitCopyThenColdReadsTheSelectedBatch() {
        MigrationInteractionFixture().use { fixture ->
            val existing = GoogleMigrationFixture.items()[0].copy(id = "existing")
            seed(fixture.service, existing)
            lateinit var state: VaultAppState
            val payload = GoogleMigrationFixture.uri(GoogleMigrationFixture.payload(listOf(
                GoogleMigrationFixture.first, GoogleMigrationFixture.second, GoogleMigrationFixture.first)))
            runDesktopComposeUiTest(width = 440, height = 1100) {
                content(fixture.service) { state = it }
                await(hasContentDescription("Add Authenticator"))
                onNodeWithContentDescription("Add Authenticator").performClick()
                onNodeWithTag("item_editor_title").performTextInput("Unsaved parent draft")
                onNodeWithTag("item_editor_storage").performClick()
                onNodeWithText("Work").performClick()
                pasteInEditor(payload)
                onNodeWithTag("auth_migration_check_0").assertIsOff().assertIsEnabled()
                onNodeWithTag("auth_migration_check_1").assertIsOn()
                onNodeWithTag("auth_migration_check_2").assertIsOff().assertIsNotEnabled()
                assertEquals(1, state.secureItems.size, "Review must not write")
                onNodeWithTag("auth_migration_check_0").performClick()
                onNodeWithTag("auth_migration_import").performClick()
                waitUntil(timeoutMillis = 30_000) { state.authenticatorMigrationImportedCount == 2 }
                assertFalse(state.isSecondaryEditorOpen)
                assertEquals(3, state.secureItems.size)
                assertTrue(state.secureItems.none { it.title == "Unsaved parent draft" })
            }
            val cold = fixture.newService()
            try {
                runBlocking {
                    assertIs<VaultOpenResult.Success>(cold.unlock(PASSWORD))
                    val items = cold.getSecureItems()
                    assertEquals(existing, items.single { it.id == "existing" })
                    val imported = items.filterNot { it.id == "existing" }
                    assertEquals(2, imported.size)
                    assertTrue(imported.all { it.categoryId == "work" })
                    assertEquals(GoogleMigrationFixture.items().map { it.authenticator }, imported.map { it.authenticator })
                }
            } finally { cold.close() }
        }
    }

    @Test fun cancellingBatchKeepsParentDraftThenParentBackKeepsExactVaultBytes() {
        MigrationInteractionFixture().use { fixture ->
            seed(fixture.service)
            lateinit var state: VaultAppState
            runDesktopComposeUiTest(width = 440, height = 1100) {
                content(fixture.service) { state = it }
                await(hasContentDescription("Add Authenticator"))
                val before = fixture.vaultFile.readBytes()
                onNodeWithContentDescription("Add Authenticator").performClick()
                onNodeWithTag("item_editor_title").performTextInput("Keep my draft")
                pasteInEditor(GoogleMigrationFixture.uri())
                onNodeWithTag("auth_migration_cancel").performClick()
                onNodeWithTag("auth_migration_review").assertDoesNotExist()
                onNodeWithTag("item_editor_title").assertTextContains("Keep my draft")
                assertTrue(state.secureItems.isEmpty())
                assertContentEquals(before, fixture.vaultFile.readBytes())
                onNodeWithContentDescription("Back").performClick()
                waitUntil(timeoutMillis = 15_000) { !state.isSecondaryEditorOpen }
                assertContentEquals(before, fixture.vaultFile.readBytes())
                assertTrue(runBlocking { fixture.service.getSecureItems() }.isEmpty())
            }
        }
    }

    @Test fun listCameraOpensReviewSelectionControlsAndFailureRetryKeepStableIds() {
        MigrationInteractionFixture().use { fixture ->
            var rejectWrite = false
            val disk = JvmFileVaultStorage(fixture.vaultFile)
            val storage = object : InterceptingVaultStorage(disk) {
                override suspend fun intercept(commit: suspend () -> Unit) {
                    check(!rejectWrite) { "Synthetic import write failure" }
                    commit()
                }
            }
            val service = SecureVaultService(storage, JvmVaultCrypto())
            try {
                seed(service)
                var scans = 0
                val scanner = object : QrScanner {
                    override val isAvailable = true
                    override suspend fun scan(): String { scans++; return GoogleMigrationFixture.uri() }
                }
                lateinit var state: VaultAppState
                runDesktopComposeUiTest(width = 440, height = 1100) {
                    content(service, scanner) { state = it }
                    await(hasTestTag("authenticator_list_more"))
                    val before = fixture.vaultFile.readBytes()
                    onNodeWithTag("authenticator_list_more").performClick()
                    onNodeWithTag("authenticator_list_scan").performClick()
                    await(hasTestTag("auth_migration_review"))
                    assertEquals(1, scans)
                    val ids = requireNotNull(state.pendingAuthenticatorMigration).items.map { it.id }
                    onNodeWithTag("auth_migration_select_all").performClick()
                    onNodeWithTag("auth_migration_import").assertIsNotEnabled()
                    onNodeWithTag("auth_migration_check_1").performClick()
                    rejectWrite = true
                    onNodeWithTag("auth_migration_import").performClick()
                    await(hasTestTag("auth_migration_save_error"))
                    onNodeWithTag("auth_migration_check_0").assertIsOff()
                    onNodeWithTag("auth_migration_check_1").assertIsOn()
                    assertEquals(ids, requireNotNull(state.pendingAuthenticatorMigration).items.map { it.id })
                    assertTrue(state.secureItems.isEmpty())
                    assertContentEquals(before, fixture.vaultFile.readBytes())
                    rejectWrite = false
                    onNodeWithTag("auth_migration_import").performClick()
                    waitUntil(timeoutMillis = 30_000) { state.authenticatorMigrationImportedCount == 1 }
                    assertNull(state.pendingAuthenticatorMigration)
                    assertEquals(ids[1], state.secureItems.single().id)
                }
                val cold = fixture.newService()
                try {
                    runBlocking {
                        assertIs<VaultOpenResult.Success>(cold.unlock(PASSWORD))
                        assertEquals(GoogleMigrationFixture.items()[1].authenticator, cold.getSecureItems().single().authenticator)
                    }
                } finally { cold.close() }
            } finally { service.close() }
        }
    }

    @Test fun listManualImportCancelsBackToListAndRejectsMultiQrWithNoWrite() {
        MigrationInteractionFixture().use { fixture ->
            seed(fixture.service)
            lateinit var state: VaultAppState
            runDesktopComposeUiTest(width = 440, height = 1100) {
                content(fixture.service) { state = it }
                await(hasTestTag("authenticator_list_more"))
                val before = fixture.vaultFile.readBytes()
                fun paste(payload: String) {
                    onNodeWithTag("authenticator_list_more").performClick()
                    onNodeWithTag("authenticator_list_import").performClick()
                    onNodeWithTag("authenticator_list_import_uri").performTextInput(payload)
                    onNodeWithText("Confirm").performClick()
                }
                paste(GoogleMigrationFixture.uri())
                await(hasTestTag("auth_migration_review"))
                onNodeWithTag("auth_migration_cancel").performClick()
                onNodeWithTag("authenticator_list_more").assertIsDisplayed()
                assertFalse(state.isSecondaryEditorOpen)
                paste(GoogleMigrationFixture.uri(GoogleMigrationFixture.payload(batchSize = 2)))
                await(hasTestTag("auth_migration_result"))
                assertEquals(AuthenticatorMigrationFailure.MULTIPLE_QR, state.authenticatorMigrationFailure)
                assertNull(state.pendingAuthenticatorMigration)
                assertNull(state.pendingQrImport)
                assertTrue(state.secureItems.isEmpty())
                assertContentEquals(before, fixture.vaultFile.readBytes())
            }
        }
    }

    @Test fun editorCameraBatchCancelRetainsDraftAndSingleCameraOnlyUpdatesTheDraft() {
        MigrationInteractionFixture().use { fixture ->
            seed(fixture.service)
            var payload = GoogleMigrationFixture.uri()
            var scans = 0
            val scanner = object : QrScanner {
                override val isAvailable = true
                override suspend fun scan(): String { scans++; return payload }
            }
            lateinit var state: VaultAppState
            runDesktopComposeUiTest(width = 440, height = 1100) {
                content(fixture.service, scanner) { state = it }
                await(hasContentDescription("Add Authenticator"))
                val before = fixture.vaultFile.readBytes()
                onNodeWithContentDescription("Add Authenticator").performClick()
                onNodeWithTag("item_editor_title").performTextInput("Camera draft")
                onNodeWithTag("authenticator_editor_list").performScrollToNode(hasTestTag("authenticator_editor_scan"))
                onNodeWithTag("authenticator_editor_scan").performClick()
                await(hasTestTag("auth_migration_review"))
                onNodeWithTag("auth_migration_cancel").performClick()
                onNodeWithTag("item_editor_title").assertTextContains("Camera draft")
                payload = GoogleMigrationFixture.uri(GoogleMigrationFixture.payload(listOf(GoogleMigrationFixture.first)))
                onNodeWithTag("authenticator_editor_scan").performClick()
                await(hasTestTag("item_editor_secret") and hasText("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"))
                onNodeWithTag("item_editor_title").assertTextContains("Camera draft")
                assertEquals(2, scans)
                assertNull(state.pendingAuthenticatorMigration)
                assertTrue(state.secureItems.isEmpty())
                assertContentEquals(before, fixture.vaultFile.readBytes())
            }
        }
    }

    private fun seed(service: SecureVaultService, existing: VaultSecureItem? = null) = runBlocking {
        assertIs<VaultCreateResult.Success>(service.create(PASSWORD))
        service.upsertCategory(VaultCategory("work", "Work"))
        if (existing != null) service.saveSecureItem(existing, 1_000)
        service.lock()
    }

    private fun ComposeUiTest.pasteInEditor(payload: String) {
        onNodeWithTag("authenticator_editor_list").performScrollToNode(hasTestTag("authenticator_import_uri_open"))
        onNodeWithTag("authenticator_import_uri_open").performClick()
        onNodeWithTag("authenticator_import_uri").performTextInput(payload)
        onNodeWithTag("authenticator_import_uri_confirm").performClick()
        await(hasTestTag("auth_migration_review"))
    }

    private fun ComposeUiTest.content(service: SecureVaultService, scanner: QrScanner = UnavailableQrScanner,
        files: ExchangeFileGateway = UnavailableExchangeFileGateway, publish: (VaultAppState) -> Unit) {
        setContent {
            val scope = rememberCoroutineScope()
            val state = remember { VaultAppState(service, scope, System::currentTimeMillis, qrScanner = scanner, fileGateway = files) }
            publish(state)
            LaunchedEffect(Unit) { state.initialize() }
            LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(PASSWORD) }
            MaterialTheme { if (state.isUnlocked) { AuthenticatorVaultScreen(state); VaultShellDialogs(state) } }
        }
    }
    private fun ComposeUiTest.await(matcher: SemanticsMatcher) = waitUntil(timeoutMillis = 30_000) { onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    private companion object { const val PASSWORD = "Google-Migration-Synthetic-2026!" }
}
