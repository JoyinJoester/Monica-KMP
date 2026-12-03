package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.steam.*
import com.monicapass.kmp.ui.secondary.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

/** Production dialogs, actual pointer input, synthetic vault and Steam responses only. */
@OptIn(ExperimentalTestApi::class)
class SteamDeepPagesInteractionTest {
    private val desktopBack = DesktopBackTestInput()
    @Test fun keyOnlyExplainsItsScopeAndCancelDropsSecretAtLargeText() = withVault { vault ->
        runDesktopComposeUiTest(width = 780, height = 540) {
            var visible by mutableStateOf(true)
            val app = content(vault) { state -> if (visible) LocalSteamKeyOnlyDialog(state) { visible = false } }
            onNodeWithTag("steam_key_only_description").assertExists()
            onNodeWithTag("steam_key_only_save").assertIsNotEnabled().assertIsDisplayed()
            onNodeWithTag("steam_key_only_account").performScrollTo().performTextInput("synthetic")
            onNodeWithTag("steam_key_only_secret").performScrollTo().performTextInput(SECRET)
            onNodeWithTag("steam_key_only_secret").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
            onNodeWithTag("steam_key_only_save").assertIsEnabled().assertIsDisplayed()
            capture("key-only-large-short-window")
            onNodeWithTag("steam_key_only_cancel").performMouseInput { click() }
            onNodeWithTag("steam_key_only_dialog").assertDoesNotExist()
            runOnIdle { visible = true }
            assertEquals("", onNodeWithTag("steam_key_only_secret").performScrollTo().fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
            assertEquals("", onNodeWithTag("steam_key_only_account").performScrollTo().fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
            runOnIdle { app.lock() }
            onNodeWithTag("steam_key_only_dialog").assertDoesNotExist()
            assertEquals(1, runBlocking { vault.unlock(MASTER); vault.getSecureItems() }.size)
        }
    }

    @Test fun savedPasswordPickerHasPointerScrollbarSearchAndFreshReopen() = withVault(passwords = 40) { vault ->
        runDesktopComposeUiTest(width = 780, height = 540) {
            var visible by mutableStateOf(true)
            var selected: VaultEntry? = null
            content(vault) { state -> if (visible) SteamLoginPasswordPicker(state,
                onSelect = { selected = it; visible = false }, onDismiss = { visible = false }) }
            onNodeWithTag("desktop_list_scrollbar").performMouseInput {
                moveTo(Offset(centerX, 6f)); press(); moveTo(Offset(centerX, height - 6f), delayMillis = 200); release()
            }
            waitForIdle()
            onNodeWithTag("steam_login_password_password-40").assertIsDisplayed()
            capture("password-picker-large-scroll-bottom")
            onNodeWithTag("steam_login_password_search").performTextInput("Password 40")
            onNodeWithTag("steam_login_password_password-40").assertIsDisplayed().performMouseInput { click() }
            assertEquals("password-40", selected?.id)
            onNodeWithTag("steam_login_password_picker").assertDoesNotExist()
            runOnIdle { visible = true }
            assertEquals("", onNodeWithTag("steam_login_password_search").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
            onNodeWithTag("steam_login_password_password-01").assertIsDisplayed()
            desktopBack.pressEscape(this)
            onNodeWithTag("steam_login_password_picker").assertDoesNotExist()
            assertEquals(40, runBlocking { vault.getAll() }.size)
        }
    }

    @Test fun loginRequestLongBodyScrollsAndActionsRemainVisibleAcrossLocales() {
        for (language in VaultLanguage.entries.filter { it != VaultLanguage.SYSTEM }) {
            runDesktopComposeUiTest(width = 780, height = 540) {
                var shown by mutableStateOf(true)
                val responses = mutableListOf<Boolean>()
                setContent { desktopBack.Install(); CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                    MonicaResourceProvider(language) { MonicaTheme(themeMode = VaultThemeMode.DARK) {
                        if (shown) SteamLoginRequestDialog(longLogin, true, { responses += it }, { shown = false })
                    } }
                } }
                onNodeWithTag("steam_login_request_cancel").assertIsDisplayed()
                onNodeWithTag("steam_login_approve_client-1").assertIsDisplayed()
                onNodeWithTag("steam_login_reject_client-1").assertIsDisplayed()
                onNodeWithTag("desktop_content_scrollbar").performMouseInput {
                    moveTo(Offset(centerX, 6f)); press(); moveTo(Offset(centerX, height - 6f), delayMillis = 200); release()
                }
                waitForIdle()
                onNodeWithTag("steam_login_request_client").assertIsDisplayed()
                capture("login-request-large-${language.name.lowercase()}")
                onNodeWithTag("steam_login_reject_client-1").performMouseInput { click() }
                assertEquals(listOf(false), responses)
                onNodeWithTag("steam_login_request_cancel").performMouseInput { click() }
                onNodeWithTag("steam_login_request_dialog").assertDoesNotExist()
            }
        }
    }

    @Test fun securityDetailsRequireSeparateReviewAndDisappearWhenRequestIsGone() = withVault { vault ->
        val security = object : SteamAccountSecurityService by UnavailableSteamAccountSecurityService {
            var rows = listOf(longLogin)
            val writes = mutableListOf<Boolean>()
            override suspend fun pendingLogins(session: SteamSession) = rows
            override suspend fun respondLogin(session: SteamSession, login: SteamPendingLogin, approve: Boolean) { writes += approve }
        }
        runDesktopComposeUiTest(width = 1100, height = 720) {
            val app = content(vault, security = security) { SteamVaultScreen(it) }
            onNodeWithTag("steam_online_menu").performMouseInput { click() }
            onNodeWithTag("steam_section_security").performMouseInput { click() }
            runOnIdle { app.refreshSteamPendingLogins("steam") }
            waitUntil(timeoutMillis = 15_000) { !app.steamNetworkBusy && app.steamPendingLogins.isNotEmpty() }
            onNodeWithTag("steam_login_details_client-1").performScrollTo().performMouseInput { click() }
            onNodeWithTag("steam_login_reject_client-1").assertIsDisplayed().assertIsEnabled().performMouseInput { click() }
            onNodeWithTag("steam_login_request_dialog").assertDoesNotExist()
            onNodeWithTag("steam_action_review").assertExists()
            onNodeWithTag("steam_action_submit").assertIsNotEnabled().assertIsDisplayed()
            assertTrue(security.writes.isEmpty())
            desktopBack.pressEscape(this)
            onNodeWithTag("steam_action_review").assertDoesNotExist()
            onNodeWithTag("steam_login_details_client-1").performScrollTo().performMouseInput { click() }
            runOnIdle { security.rows = emptyList(); app.refreshSteamPendingLogins("steam") }
            waitUntil(timeoutMillis = 15_000) { !app.steamNetworkBusy && app.steamPendingLogins.isEmpty() }
            onNodeWithTag("steam_login_request_dialog").assertDoesNotExist()
            assertTrue(security.writes.isEmpty())
        }
    }

    @Test fun nativeSessionSummaryScrollKeepsPasswordAndFooterVisibleInShortWindow() {
        ProtectedSteamOnlineFixture().use { f ->
            f.review()
            runDesktopComposeUiTest(width = 780, height = 540) {
                setContent { desktopBack.Install(); CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.DARK) {
                        NativeSteamSessionDialogs(f.app)
                    } }
                } }
                onNodeWithTag("steam_session_password").assertIsDisplayed()
                onNodeWithTag("steam_session_confirm").assertIsDisplayed().assertIsNotEnabled()
                onNodeWithTag("desktop_content_scrollbar").performMouseInput {
                    moveTo(Offset(centerX, 6f)); press(); moveTo(Offset(centerX, height - 6f), delayMillis = 200); release()
                }
                waitForIdle()
                onNodeWithTag("steam_session_password").assertIsDisplayed().performTextInput(f.server.password)
                onNodeWithTag("steam_session_confirm").assertIsDisplayed().assertIsEnabled()
                capture("native-session-short-window-pinned-password")
                assertEquals(0, f.server.allocations)
                onNodeWithTag("steam_session_cancel").assertIsDisplayed().performMouseInput { click() }
                onNodeWithTag("steam_session_review").assertDoesNotExist()
                assertEquals(0, f.server.allocations)
            }
        }
    }

    private fun ComposeUiTest.content(vault: SecureVaultService,
        security: SteamAccountSecurityService = UnavailableSteamAccountSecurityService,
        body: @Composable (VaultAppState) -> Unit): VaultAppState {
        var published: VaultAppState? = null
        setContent { desktopBack.Install();
            val scope = rememberCoroutineScope()
            val state = remember { VaultAppState(vault, scope, { 1_800_000_000_000L }, steamAccountSecurityService = security) }
            SideEffect { published = state }
            LaunchedEffect(Unit) { state.unlock(MASTER); state.selectDestination(VaultDestination.STEAM) }
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(themeMode = VaultThemeMode.LIGHT) {
                    if (state.isUnlocked) Box(Modifier.testTag("steam_deep_host")) { body(state) }
                } }
            }
        }
        waitUntil(timeoutMillis = 15_000) { published?.isUnlocked == true }
        waitForIdle()
        return published!!
    }

    private fun withVault(passwords: Int = 0, body: (SecureVaultService) -> Unit) {
        val vault = vault(passwords)
        try { body(vault) } finally { vault.close() }
    }

    private fun vault(passwords: Int = 0): SecureVaultService =
        SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000)).also { vault -> runBlocking {
            vault.create(MASTER)
            vault.saveSecureItem(VaultSecureItem("steam", VaultSecureItemType.AUTHENTICATOR, "Synthetic account",
                authenticator = VaultAuthenticatorData(secret = "steam://$SECRET", otpType = VaultOtpType.STEAM,
                    accountName = "synthetic", steamId = "76561198000000000", steamDeviceId = "android:synthetic",
                    steamIdentitySecret = "aWRlbnRpdHk=", steamAccessToken = "synthetic-token", steamSharedSecretBase64 = SECRET)), 100)
            for (i in 1..passwords) vault.saveEntry(VaultEntry("password-${i.toString().padStart(2, '0')}",
                "Password ${i.toString().padStart(2, '0')}", "synthetic-$i", "synthetic-secret-$i", "https://example.invalid/$i"), i.toLong())
            vault.lock()
        } }

    private fun ComposeUiTest.capture(name: String) {
        val bitmap = onNode(isDialog()).captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height); bitmap.readPixels(pixels)
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        val dir = File("C:/Users/joyins/Desktop/Monica-all/Monica-KMP/docs/design/20261124-steam-deep-pages/compose").also { it.mkdirs() }
        ImageIO.write(image, "png", File(dir, "$name.png"))
    }

    private companion object {
        const val MASTER = "master-password"
        const val SECRET = "MTIzNDU2Nzg5MDEyMzQ1Njc4OTA="
        val longLogin = SteamPendingLogin("client-1", 1, "192.0.2.10", "Synthetic city ".repeat(15),
            "Synthetic country ".repeat(15), "Synthetic computer ".repeat(35))
    }
}
