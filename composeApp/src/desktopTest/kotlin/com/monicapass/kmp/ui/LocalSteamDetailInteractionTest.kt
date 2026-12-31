package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.SteamMaFileParser
import com.monicapass.kmp.platform.SensitiveClipboard
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import com.monicapass.kmp.ui.secondary.LocalSteamGuardScreen
import com.monicapass.kmp.ui.secondary.LocalSteamCredentialCard
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Locale
import kotlin.test.*

/** Actual local page interactions against encrypted persistence; all material is synthetic. */
@OptIn(ExperimentalTestApi::class)
class LocalSteamDetailInteractionTest {
    @Test fun credentialOrderMaskAndCopyPreserveExactValuesWithoutWriting() = Fixture(bound = true).use { f ->
        runDesktopComposeUiTest(width = 440, height = 1800) {
            content(f); openDetail(f)
            val bytes = f.file.readBytes()
            val tags = listOf("remark_row", "account_row", "device_row", "binding_label", "binding_title", "username_row", "password_row", "binding_actions", "recovery_row", "identity_card")
            val tops = tags.map { onNodeWithTag("steam_$it", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top }
            assertTrue(tops.zipWithNext().all { (a, b) -> b > a }, tops.toString())
            onNodeWithTag("steam_password_value").assertTextEquals("••••••••")
            onNodeWithTag("steam_recovery_value").assertTextEquals("••••••••")
            onNodeWithText(SECRET_PASSWORD, useUnmergedTree = true).assertDoesNotExist()
            onNodeWithText(RECOVERY, useUnmergedTree = true).assertDoesNotExist()
            onNodeWithTag("steam_credentials").capturePageDesign("steam-credentials")
            onNodeWithTag("steam_password_copy").performClick(); waitUntil(timeoutMillis = 30_000) { f.clipboard.values.size == 1 }
            assertEquals(SECRET_PASSWORD, f.clipboard.values.last())
            onNodeWithTag("steam_recovery_copy").performClick(); waitUntil(timeoutMillis = 30_000) { f.clipboard.values.size == 2 }
            assertEquals(RECOVERY, f.clipboard.values.last())
            onNodeWithTag("steam_password_reveal").performClick(); onNodeWithTag("steam_password_value").assertTextEquals(SECRET_PASSWORD)
            onNodeWithTag("steam_recovery_reveal").performClick(); onNodeWithTag("steam_recovery_value").assertTextEquals(RECOVERY)
            onNodeWithTag("steam_detail_back").performClick(); openDetail(f)
            onNodeWithTag("steam_password_value").assertTextEquals("••••••••"); onNodeWithTag("steam_recovery_value").assertTextEquals("••••••••")
            assertContentEquals(bytes, f.file.readBytes())
        }
        assertEquals(listOf(f.initial), f.coldItems())
    }

    @Test fun syntheticIdUsesAccountFallbackAndEmptyValuesHaveNoRevealOrCopyActions() = Fixture(missingIdentity = true).use { f ->
        runDesktopComposeUiTest(width = 440, height = 1500) {
            content(f); openDetail(f)
            onNodeWithText(f.initial.authenticator!!.steamId, useUnmergedTree = true).assertDoesNotExist()
            onNodeWithTag("steam_account_value").assertTextEquals("Steam")
            onNodeWithTag("steam_remark_value").assertTextEquals("Not available")
            onNodeWithTag("steam_device_value").assertTextEquals("Not available")
            onNodeWithTag("steam_recovery_value").assertTextEquals("Not available")
            onNodeWithTag("steam_device_copy").assertDoesNotExist(); onNodeWithTag("steam_recovery_copy").assertDoesNotExist()
            onNodeWithTag("steam_recovery_reveal").assertDoesNotExist(); onNodeWithTag("steam_identity_card").assertDoesNotExist()
            onNodeWithTag("steam_identity_unavailable").assertExists()
        }
        assertEquals(listOf(f.initial), f.coldItems())
    }

    @Test fun identityDialogUsesOriginalOrderCopiesEveryExactFormatAndOpensCanonicalProfile() = Fixture().use { f ->
        runDesktopComposeUiTest(width = 440, height = 1600) {
            content(f); openDetail(f); onNodeWithTag("steam_identity_card").performScrollTo().performClick()
            await("steam_identity_dialog")
            val tags = listOf("friend", "id3", "id2", "id64")
            val tops = tags.map { onNodeWithTag("steam_identity_$it").fetchSemanticsNode().boundsInRoot.top }
            assertTrue(tops.zipWithNext().all { (a, b) -> b > a })
            val expected = listOf("39734272", "[U:1:39734272]", "STEAM_0:0:19867136", STEAM_ID)
            tags.forEachIndexed { index, tag ->
                onNodeWithTag("steam_identity_${tag}_copy").performClick(); waitUntil(timeoutMillis = 30_000) { f.clipboard.values.size == index + 1 }
                assertEquals(expected[index], f.clipboard.values[index])
            }
            onNodeWithTag("steam_identity_open_profile").performClick()
            assertEquals(listOf("https://steamcommunity.com/profiles/$STEAM_ID/"), f.uris)
            f.failOpen = true; onNodeWithTag("steam_identity_open_profile").performClick()
            onNodeWithTag("steam_identity_open_error").assertExists()
            onNodeWithTag("steam_identity_close").performClick(); onNodeWithTag("steam_identity_dialog").assertDoesNotExist()
        }
        assertEquals(listOf(f.initial), f.coldItems())
    }

    @Test fun bindingCancelAndFailureRetainStateThenRetryAndUnbindPersistAcrossColdReads() = Fixture().use { f ->
        runDesktopComposeUiTest(width = 440, height = 1500) {
            content(f); openDetail(f)
            val bytes = f.file.readBytes()
            onNodeWithTag("steam_bind_password").performScrollTo().performClick(); await("steam_binding_dialog")
            onNodeWithTag("steam_binding_cancel").performClick(); awaitGone("steam_binding_dialog")
            assertContentEquals(bytes, f.file.readBytes())
            onNodeWithTag("steam_bind_password").performScrollTo().performClick(); await("steam_binding_option_password")
            f.storage.failBefore = true; onNodeWithTag("steam_binding_option_password").performClick(); await("steam_binding_error")
            onNodeWithTag("steam_binding_dialog").assertExists(); onNodeWithTag("steam_binding_option_password").assertExists()
            onNodeWithTag("steam_binding_selected_password", useUnmergedTree = true).assertExists()
            assertContentEquals(bytes, f.file.readBytes()); assertEquals(listOf(f.initial), f.coldItems())
            f.storage.failBefore = false; onNodeWithTag("steam_binding_option_password").performClick(); awaitGone("steam_binding_dialog")
            onNodeWithTag("steam_binding_title").assertTextEquals("Synthetic login")
            val bound = f.coldItems().single(); assertEquals("password", bound.authenticator!!.boundPasswordId)
            assertEquals(f.initial, bound.copy(authenticator = bound.authenticator!!.copy(boundPasswordId = null), updatedAtEpochMillis = f.initial.updatedAtEpochMillis))
            val boundBytes = f.file.readBytes(); f.storage.failBefore = true
            onNodeWithTag("steam_unbind_password").performScrollTo().performClick(); await("steam_unbind_error")
            assertContentEquals(boundBytes, f.file.readBytes()); assertEquals(listOf(bound), f.coldItems())
            f.storage.failBefore = false; onNodeWithTag("steam_unbind_password").performClick(); awaitGone("steam_unbind_password")
            assertNull(f.coldItems().single().authenticator!!.boundPasswordId)
        }
        assertEquals(listOf(f.target), f.coldEntries())
    }

    @Test fun accountFallbackRemarkStartsEmptyAndCancelReopensEmptyWithoutWriting() = Fixture(remarkIsAccount = true).use { f ->
        runDesktopComposeUiTest(width = 440, height = 1500) {
            content(f); openDetail(f); val bytes = f.file.readBytes()
            onNodeWithTag("steam_remark_value").assertTextEquals("Not available")
            onNodeWithTag("steam_edit_remark").performClick()
            assertEquals("", onNodeWithTag("steam_remark_input").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
            onNodeWithTag("steam_remark_input").performTextInput("Temporary")
            onNodeWithTag("steam_remark_cancel").performClick(); onNodeWithTag("steam_edit_remark").performClick()
            assertEquals("", onNodeWithTag("steam_remark_input").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
            onNodeWithTag("steam_remark_confirm").performClick(); awaitGone("steam_remark_dialog")
            assertContentEquals(bytes, f.file.readBytes())
        }
        assertEquals(listOf(f.initial), f.coldItems())
    }

    @Test fun revealAndIdentityDialogAreDiscardedOnLockAndNewSession() = Fixture(bound = true).use { f ->
        runDesktopComposeUiTest(width = 440, height = 1600) {
            val state = content(f); openDetail(f)
            onNodeWithTag("steam_password_reveal").performScrollTo().performClick()
            onNodeWithTag("steam_identity_card").performScrollTo().performClick(); await("steam_identity_dialog")
            runOnIdle { state.value!!.lock() }; waitUntil(timeoutMillis = 30_000) { !state.value!!.isUnlocked }
            onNodeWithTag("steam_identity_dialog").assertDoesNotExist(); onNodeWithText(SECRET_PASSWORD, useUnmergedTree = true).assertDoesNotExist()
            runOnIdle { state.value!!.unlock(PASSWORD) }; waitUntil(timeoutMillis = 30_000) { state.value!!.isUnlocked }
            // This isolated host mounts Steam regardless of the real app's PASSWORDS route after lock.
            // First verify that its re-created detail discarded secrets, then perform the real route action.
            assertEquals(VaultDestination.PASSWORDS, state.value!!.currentDestination)
            assertEquals(f.initial.id, state.value!!.secondaryDetailItemId)
            await("steam_detail_page")
            onNodeWithTag("steam_password_value").assertTextEquals("••••••••")
            onNodeWithTag("steam_identity_dialog").assertDoesNotExist()
            runOnIdle { state.value!!.selectDestination(VaultDestination.STEAM) }
            assertNull(state.value!!.secondaryDetailItemId)
            openDetail(f); onNodeWithTag("steam_password_value").assertTextEquals("••••••••")
            onNodeWithTag("steam_identity_dialog").assertDoesNotExist()
        }
    }

    @Test fun largeFontRtlDetailAndIdentityRemainScrollableToTheirActions() = Fixture(bound = true).use { f ->
        runDesktopComposeUiTest(width = 360, height = 900) {
            content(f, largeRtl = true); openDetail(f)
            onNodeWithTag("steam_recovery_reveal").performScrollTo().performClick()
            onNodeWithTag("steam_recovery_value").assertTextEquals(RECOVERY)
            onNodeWithTag("steam_identity_card").performScrollTo().performClick(); await("steam_identity_dialog")
            onNodeWithTag("steam_identity_id64_copy").performScrollTo().performClick(); waitUntil(timeoutMillis = 30_000) { f.clipboard.values.isNotEmpty() }
            assertEquals(STEAM_ID, f.clipboard.values.last())
            onNodeWithTag("steam_identity_close").performClick(); onNodeWithTag("steam_identity_dialog").assertDoesNotExist()
        }
    }

    @Test fun sameSecretOnAnotherOwnerDoesNotInheritRevealState() = Fixture(bound = true).use { f ->
        runDesktopComposeUiTest(width = 440, height = 1500) {
            val owner = mutableStateOf(f.initial)
            setContent { MaterialTheme {
                LocalSteamCredentialCard(owner.value, f.target, 1, true, {}, {}, { true }, {})
            } }
            onNodeWithTag("steam_password_reveal").performClick(); onNodeWithTag("steam_recovery_reveal").performClick()
            onNodeWithTag("steam_password_value").assertTextEquals(SECRET_PASSWORD)
            onNodeWithTag("steam_recovery_value").assertTextEquals(RECOVERY)
            runOnIdle { owner.value = f.initial.copy(id = "another-owner") }
            onNodeWithTag("steam_password_value").assertTextEquals("••••••••")
            onNodeWithTag("steam_recovery_value").assertTextEquals("••••••••")
        }
    }

    private fun ComposeUiTest.content(f: Fixture, largeRtl: Boolean = false): State<VaultAppState?> {
        val published = mutableStateOf<VaultAppState?>(null)
        setContent {
            val scope = rememberCoroutineScope()
            val state = remember { VaultAppState(f.service, scope, System::currentTimeMillis) }
            SideEffect { published.value = state }
            LaunchedEffect(Unit) { state.initialize() }
            LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock(PASSWORD) }
            val density = LocalDensity.current
            CompositionLocalProvider(LocalSensitiveClipboard provides f.clipboard, LocalUriHandler provides f.uriHandler,
                LocalDensity provides Density(density.density, if (largeRtl) 1.5f else 1f),
                LocalLayoutDirection provides if (largeRtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                MaterialTheme { Box(Modifier.fillMaxSize()) { if (state.isUnlocked) LocalSteamGuardScreen(state) } }
            }
        }
        return published
    }
    private fun ComposeUiTest.await(tag: String) = waitUntil(timeoutMillis = 30_000) { onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    private fun ComposeUiTest.awaitGone(tag: String) = waitUntil(timeoutMillis = 30_000) { onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
    private fun ComposeUiTest.openDetail(f: Fixture) { await("authenticator_card_${f.initial.id}"); onNodeWithTag("authenticator_card_${f.initial.id}").performClick(); await("steam_detail_page") }

    private class Fixture(bound: Boolean = false, missingIdentity: Boolean = false, remarkIsAccount: Boolean = false) : AutoCloseable {
        val directory = Files.createTempDirectory("monica-kmp-steam-detail-").toFile()
        val file = File(directory, "vault.mkv")
        val storage = FaultStorage(JvmFileVaultStorage(file))
        val service = newService(storage)
        val clipboard = RecordingClipboard()
        val uris = mutableListOf<String>()
        var failOpen = false
        val uriHandler = object : UriHandler { override fun openUri(uri: String) { check(!failOpen); uris.add(uri) } }
        val target = VaultEntry("password", "Synthetic login", " user with spaces ", SECRET_PASSWORD)
        val initial: VaultSecureItem
        private val locale = Locale.getDefault()
        init {
            Locale.setDefault(Locale.US)
            initial = runBlocking {
                assertIs<VaultCreateResult.Success>(service.create(PASSWORD)); service.upsert(target)
                val imported = service.upsertLocalSteamImport(SteamMaFileParser.parse(MAFILE.encodeToByteArray(), "synthetic.maFile"), emptyList(), service.sessionGeneration, 1_000)
                val data = imported.authenticator!!
                val stored = imported.copy(title = if (missingIdentity) "monica-missing-steamid-local" else if (remarkIsAccount) "synthetic" else "Personal remark",
                    authenticator = data.copy(accountName = if (missingIdentity) "" else "synthetic", steamId = if (missingIdentity) "monica-missing-steamid-local" else STEAM_ID,
                        steamDeviceId = if (missingIdentity) "" else "android:synthetic", steamRevocationCode = if (missingIdentity) "" else RECOVERY,
                        boundPasswordId = if (bound) target.id else null))
                service.saveSecureItem(stored, 2_000)
                service.saveUiPreferences(service.getUiPreferences().copy(reduceAnimations = true))
                service.getSecureItems().single().also { service.lock() }
            }
        }
        fun coldItems(): List<VaultSecureItem> = cold { getSecureItems() }
        fun coldEntries(): List<VaultEntry> = cold { getAll() }
        private fun <T> cold(read: suspend SecureVaultService.() -> T): T {
            val reader = newService(JvmFileVaultStorage(file))
            return try { runBlocking { assertIs<VaultOpenResult.Success>(reader.unlock(PASSWORD)); reader.read() } } finally { reader.close() }
        }
        private fun newService(storage: VaultStorage) = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000), workerContext = Dispatchers.IO.limitedParallelism(1))
        override fun close() { service.close(); Locale.setDefault(locale); check(directory.name.startsWith("monica-kmp-steam-detail-")); directory.deleteRecursively() }
    }
    private class FaultStorage(private val delegate: VaultStorage) : VaultStorage by delegate {
        @Volatile var failBefore = false
        override suspend fun write(data: ByteArray) { check(!failBefore); delegate.write(data) }
        override suspend fun writeIfUnchanged(data: ByteArray, expected: ByteArray) {
            check(!failBefore)
            delegate.writeIfUnchanged(data, expected)
        }
    }
    private class RecordingClipboard : SensitiveClipboard {
        val values = mutableListOf<String>()
        override suspend fun copySensitive(text: String, expiresAfterMillis: Long) { values.add(text) }
        override fun clearOwned() = Unit
        override fun close() = Unit
    }
    private companion object {
        const val PASSWORD = "Steam-Detail-Synthetic!"
        const val STEAM_ID = "76561198000000000"
        const val SECRET_PASSWORD = " secret with spaces \n and another line "
        const val RECOVERY = " R-SYNTHETIC \n recovery "
        const val MAFILE = """{"steamid":"76561198000000000","account_name":"synthetic","shared_secret":"MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=","vendor_extension":{"preserve":"local"}}"""
    }
}
