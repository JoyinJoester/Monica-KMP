package com.monicapass.kmp.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.QrScanner
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.screens.PasswordVaultScreen
import com.monicapass.kmp.vault.*
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.*

/** Actual password screen and scan button; only the camera receives a synthetic migration QR. */
@OptIn(ExperimentalTestApi::class)
class MigrationPasswordOtpInteractionTest {
    @Test fun passwordScanFillsOnlyTheFirstOtpAndParentCancelKeepsExactEncryptedBytes() {
        MigrationInteractionFixture().use { fixture ->
            seed(fixture.service)
            val scanner = object : QrScanner {
                override val isAvailable = true
                override suspend fun scan() = GoogleMigrationFixture.uri()
            }
            lateinit var state: VaultAppState
            runDesktopComposeUiTest(width = 1180, height = 800) {
                content(fixture.service, scanner) { state = it }
                await(hasContentDescription("Add Password"))
                val before = fixture.vaultFile.readBytes()
                startPassword("Cancelled scanned password")
                onNodeWithContentDescription("Scan QR code").performScrollTo().performClick()
                await(hasTestTag("auth_migration_result"))
                onNodeWithText("This migration QR contains 2 authenticators. Filled the first one only.").assertExists()
                onNodeWithTag("auth_migration_review").assertDoesNotExist()
                assertNull(state.pendingAuthenticatorMigration)
                assertTrue(state.entries.isEmpty())
                assertTrue(state.secureItems.isEmpty())
                assertContentEquals(before, fixture.vaultFile.readBytes())
                onNodeWithText("OK").performClick()
                assertEquals(expectedOtp(), otpValue())
                onNodeWithContentDescription("Back").performClick()
                await(hasContentDescription("Add Password"))
                assertFalse(state.isAddDialogOpen)
                assertContentEquals(before, fixture.vaultFile.readBytes())
            }
            cold(fixture) {
                assertTrue(getAll().isEmpty())
                assertTrue(getSecureItems().isEmpty())
            }
        }
    }

    @Test fun delayedMigrationScanStaysWithIndependentAccountBAndOnlyParentSaveCommitsIt() {
        MigrationInteractionFixture().use { fixture ->
            seed(fixture.service)
            val response = CompletableDeferred<String>()
            val calls = AtomicInteger()
            val scanner = object : QrScanner {
                override val isAvailable = true
                override suspend fun scan(): String { calls.incrementAndGet(); return response.await() }
            }
            lateinit var state: VaultAppState
            runDesktopComposeUiTest(width = 1180, height = 800) {
                content(fixture.service, scanner) { state = it }
                await(hasContentDescription("Add Password"))
                val before = fixture.vaultFile.readBytes()
                startPassword("Independent scanned accounts")
                field("Username").performScrollTo().performTextInput("account-a")
                field("Password").performScrollTo().performTextInput("Secret-A")
                onNodeWithTag("password_independent_add").performClick()
                await(hasTestTag("independent_editor"))
                field("Username").performScrollTo().performTextInput("account-b")
                field("Password").performScrollTo().performTextInput("Secret-B")
                onNodeWithContentDescription("Scan QR code").performScrollTo().performClick()
                waitUntil(timeoutMillis = 15_000) { calls.get() == 1 }
                chooseAccount(0)
                response.complete(GoogleMigrationFixture.uri())
                await(hasTestTag("auth_migration_result"))
                onNodeWithTag("auth_migration_review").assertDoesNotExist()
                assertContentEquals(before, fixture.vaultFile.readBytes())
                onNodeWithText("OK").performClick()
                assertEquals("", otpValue(), "The late B scan must not fill the selected A account")
                chooseAccount(1)
                assertEquals(expectedOtp(), otpValue())
                assertTrue(state.entries.isEmpty())
                assertTrue(state.secureItems.isEmpty())
                assertContentEquals(before, fixture.vaultFile.readBytes())
                onNodeWithTag("independent_save").performClick()
                // Confirmed independent writes close the editor before the list refresh;
                // wait for that refresh to finish before inspecting its published rows.
                waitUntil(timeoutMillis = 30_000) { !state.isAddDialogOpen && !state.editorSaveBusy }
                assertEquals(2, state.entries.size)
                assertTrue(state.secureItems.isEmpty())
            }
            cold(fixture) {
                val entries = getAll()
                assertEquals(2, entries.size)
                assertEquals("", entries.single { it.username == "account-a" }.authenticatorKey)
                assertEquals(expectedOtp(), entries.single { it.username == "account-b" }.authenticatorKey)
                assertTrue(getSecureItems().isEmpty(), "Scanning a password OTP must not import standalone authenticators")
            }
        }
    }

    private fun seed(service: SecureVaultService) = runBlocking {
        assertIs<VaultCreateResult.Success>(service.create(PASSWORD))
        service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 2, quickSetupCompleted = true, language = "en"))
        service.lock()
    }

    private fun ComposeUiTest.content(service: SecureVaultService, scanner: QrScanner, publish: (VaultAppState) -> Unit) {
        setContent {
            val scope = rememberCoroutineScope()
            val state = remember { VaultAppState(service, scope, System::currentTimeMillis, qrScanner = scanner) }
            publish(state)
            LaunchedEffect(Unit) { state.initialize() }
            LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(PASSWORD) }
            MaterialTheme { if (state.isUnlocked) PasswordVaultScreen(state) }
        }
    }

    private fun ComposeUiTest.startPassword(title: String) {
        onNodeWithContentDescription("Add Password").performClick()
        await(hasText("Title *") and hasSetTextAction())
        field("Title *").performTextInput(title)
    }

    private fun ComposeUiTest.chooseAccount(index: Int) {
        onNodeWithTag("independent_picker").performClick()
        val tag = "independent_choose_$index"
        await(hasTestTag(tag))
        onNodeWithTag(tag).performScrollTo().performClick()
        waitUntil(timeoutMillis = 15_000) { onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty() }
    }

    private fun ComposeUiTest.otpValue(): String {
        val field = field("Verification key (optional)").performScrollTo()
        return field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text
    }

    private fun expectedOtp() = buildOtpAuthUri(requireNotNull(GoogleMigrationFixture.items().first().authenticator))
    private fun ComposeUiTest.field(label: String) = onNode(hasText(label) and hasSetTextAction())
    private fun ComposeUiTest.await(matcher: SemanticsMatcher) = waitUntil(timeoutMillis = 30_000) { onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    private fun cold(fixture: MigrationInteractionFixture, check: suspend SecureVaultService.() -> Unit) {
        val service = fixture.newService()
        try { runBlocking { assertIs<VaultOpenResult.Success>(service.unlock(PASSWORD)); service.check() } }
        finally { service.close() }
    }
    private companion object { const val PASSWORD = "Password-OTP-Synthetic-2026!" }
}
