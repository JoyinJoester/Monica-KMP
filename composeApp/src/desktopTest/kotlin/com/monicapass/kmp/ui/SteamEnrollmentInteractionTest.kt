package com.monicapass.kmp.ui

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.*
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toArgb
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.steam.*
import com.monicapass.kmp.ui.secondary.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import java.util.Locale
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class SteamEnrollmentInteractionTest {
    @Test fun activationUsesAndroidDialogInFiveLanguagesAndClearsInputsOnBackground() {
        val previous = Locale.getDefault()
        try { for (language in listOf(VaultLanguage.ENGLISH, VaultLanguage.CHINESE, VaultLanguage.JAPANESE, VaultLanguage.RUSSIAN, VaultLanguage.VIETNAMESE)) {
            runDesktopComposeUiTest(width = 1000, height = 1100) {
                val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
                runBlocking {
                    vault.create("master-password")
                    val session = SteamAuthenticatedSession("76561198000000000", "synthetic_account", "access", "refresh")
                    val record = SteamEnrollment("activation", session, "android:12345678-1234-1234-1234-123456789abc", 100,
                        stage = SteamEnrollmentStage.AWAITING_CODE, payload = "synthetic-recovery", confirmationType = 3)
                    vault.saveSteamEnrollment(record, null, vault.sessionGeneration); vault.lock()
                }
                var state: VaultAppState? = null
                var open by mutableStateOf(true)
                setContent {
                    val scope = rememberCoroutineScope()
                    val app = remember { VaultAppState(vault, scope, { 1_800_000_000_000L }) }
                    SideEffect { state = app }; LaunchedEffect(Unit) { app.unlock("master-password") }
                    CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                        MonicaResourceProvider(language) { MonicaTheme(themeMode = VaultThemeMode.DARK) {
                            if (app.isUnlocked && open) SteamOnboardingDialog(app, SteamAuthenticationMode.CREDENTIALS, true) { open = false }
                        } }
                    }
                }
                waitUntil(timeoutMillis = 15_000) { state?.steamEnrollments?.size == 1 }
                onNodeWithTag("steam_enrollment_code").performTextInput("AB1234")
                onNodeWithTag("steam_enrollment_password").performTextInput("master-password")
                onNodeWithTag("steam_enrollment_submit").assertIsEnabled()
                capture("steam-enrollment-${language.name.lowercase()}-dark-large")
                runOnIdle { state!!.updateSteamForeground(false) }
                waitUntil(timeoutMillis = 15_000) { !open }
                onNodeWithTag("steam_enrollment_dialog").assertDoesNotExist()
                runOnIdle { state!!.updateSteamForeground(true); open = true }
                onNodeWithTag("steam_enrollment_submit").assertIsNotEnabled()
                assertEquals(SteamEnrollmentStage.AWAITING_CODE, state!!.steamEnrollments.single().stage)
                vault.close()
            }
        } } finally { Locale.setDefault(previous) }
    }

    @Test fun androidLoginDialogRequiresReviewedPasswordThenResumesEncryptedActivation() {
        val previous = Locale.getDefault()
        try { runDesktopComposeUiTest(width = 1100, height = 1000) {
            val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
            runBlocking {
                vault.create("master-password")
                vault.upsert(VaultEntry("saved-login", "Steam account", "synthetic_account", "  synthetic-password  "))
                vault.upsert(VaultEntry("archived-login", "Archived Steam", "archived", "hidden", isArchived = true))
                vault.upsert(VaultEntry("deleted-login", "Deleted Steam", "deleted", "hidden", isDeleted = true))
                vault.upsert(VaultEntry("sso-login", "Steam SSO", "sso", "hidden", loginType = VaultEntry.LOGIN_TYPE_SSO))
                vault.lock()
            }
            var begins = 0; var finishes = 0
            var state: VaultAppState? = null
            val auth = object : SteamAuthenticationService by UnavailableSteamAuthenticationService {
                override suspend fun beginCredentialLogin(accountName: String, password: String): SteamCredentialLoginResult {
                    assertEquals("synthetic_account", accountName)
                    assertEquals("  synthetic-password  ", password)
                    return SteamCredentialLoginResult.Ready(SteamAuthenticatedSession("76561198000000000", "synthetic_account", "access", "refresh"))
                }
                override suspend fun beginAuthenticator(enrollment: SteamEnrollment): SteamEnrollmentStart {
                    begins++
                    return SteamEnrollmentStart.Activation("""{"steamid":"${enrollment.session.steamId}","device_id":"${enrollment.deviceId}","account_name":"synthetic_account","shared_secret":"MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=","identity_secret":"MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=","revocation_code":"R12345","fully_enrolled":false}""", 3, "s***@example.test")
                }
                override suspend fun finalizeAuthenticator(enrollment: SteamEnrollment, activationCode: String): SteamEnrollmentFinish {
                    assertEquals("AB1234", activationCode); finishes++; return SteamEnrollmentFinish.Confirmed
                }
            }
            setContent {
                val scope = rememberCoroutineScope()
                val app = remember { VaultAppState(vault, scope, { 1_800_000_000_000L }, steamAuthenticationService = auth) }
                SideEffect { state = app }; LaunchedEffect(Unit) { app.unlock("master-password") }
                MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme(themeMode = VaultThemeMode.LIGHT) {
                    if (app.isUnlocked) LocalSteamGuardScreen(app)
                } }
            }
            waitUntil(timeoutMillis = 15_000) { state?.isUnlocked == true }
            onNodeWithTag("steam_add").performClick(); onNodeWithTag("steam_choose_login").performClick()
            onNodeWithTag("steam_login_choose_password").performClick()
            onNodeWithTag("steam_login_password_archived-login").assertDoesNotExist()
            onNodeWithTag("steam_login_password_deleted-login").assertDoesNotExist()
            onNodeWithTag("steam_login_password_sso-login").assertDoesNotExist()
            onNodeWithText("  synthetic-password  ").assertDoesNotExist()
            onNodeWithTag("steam_login_password_search").performTextInput("no match")
            onNodeWithTag("steam_login_password_saved-login").assertDoesNotExist()
            onNodeWithTag("steam_login_password_search").performTextReplacement("Steam")
            onNodeWithTag("steam_login_password_saved-login").performClick()
            onNodeWithTag("steam_login_account").assertTextContains("synthetic_account")
            assertNull(state!!.steamNewAccountSession)
            onNodeWithTag("steam_login_remark").performTextInput("My Steam")
            capture("steam-enrollment-login-zh-light")
            onNodeWithTag("steam_login_submit").performClick()
            waitUntil(timeoutMillis = 15_000) { state!!.steamNewAccountSession != null }
            onNodeWithTag("steam_enrollment_submit").assertIsNotEnabled(); assertEquals(0, begins)
            onNodeWithTag("steam_enrollment_password").performTextInput("master-password")
            onNodeWithTag("steam_enrollment_submit").performClick()
            waitUntil(timeoutMillis = 15_000) { state!!.steamEnrollments.firstOrNull()?.stage == SteamEnrollmentStage.AWAITING_CODE }
            assertEquals(1, begins); assertEquals(0, finishes)
            capture("steam-enrollment-activation-zh-light")
            onNodeWithText("关闭").performClick()
            onNodeWithTag("steam_add").performClick(); onNodeWithTag("steam_resume_enrollment").performClick()
            onNodeWithTag("steam_enrollment_code").performTextInput("AB1234")
            onNodeWithTag("steam_enrollment_password").performTextInput("master-password")
            onNodeWithTag("steam_enrollment_submit").performClick()
            waitUntil(timeoutMillis = 15_000) { state!!.secureItems.size == 1 }
            assertEquals(1, begins); assertEquals(1, finishes); assertTrue(state!!.steamEnrollments.isEmpty())
            assertEquals("My Steam", state!!.secureItems.single().title)
            vault.close()
        } } finally { Locale.setDefault(previous) }
    }

    private fun ComposeUiTest.capture(name: String) {
        val bitmap = onNode(isDialog()).captureToImage(); val pixels = bitmap.toPixelMap()
        val image = java.awt.image.BufferedImage(bitmap.width, bitmap.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) image.setRGB(x, y, pixels[x, y].toArgb())
        val directory = java.io.File(System.getProperty("monica.kmp.uiEvidenceDir")); directory.mkdirs()
        javax.imageio.ImageIO.write(image, "png", java.io.File(directory, "$name.png"))
    }
}
