package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.platform.BiometricAuthenticator
import com.monicapass.kmp.platform.BiometricAuthenticationKind
import com.monicapass.kmp.platform.SecureSecretStore
import com.monicapass.kmp.ui.settings.SettingsScreen
import com.monicapass.kmp.ui.screens.VaultAccessScreen
import com.monicapass.kmp.ui.screens.VaultPasswordEnterPolicy
import java.awt.image.BufferedImage
import java.io.File
import java.util.Locale
import javax.imageio.ImageIO
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.test.assertContentEquals
import kotlinx.coroutines.runBlocking

/** Rendered Compose fixtures use callbacks only; no native authentication prompt is invoked. */
@OptIn(ExperimentalTestApi::class)
class VaultAccessAppearanceInteractionTest {
    private lateinit var previousLocale: Locale
    @Before fun preserveProcessLocale() { previousLocale = Locale.getDefault() }
    @After fun restoreProcessLocale() { Locale.setDefault(previousLocale) }

    @Test fun unavailableHelloStillAllowsRemovingItsEnabledAliasWithoutAuthenticatingOrChangingTheVault() {
        MigrationInteractionFixture().use { fixture ->
            runBlocking { fixture.service.create(PASSWORD) }
            val stored = java.util.concurrent.atomic.AtomicBoolean(true)
            val authentications = java.util.concurrent.atomic.AtomicInteger()
            val authenticator = object : BiometricAuthenticator {
                override val isAvailable = false
                override val kind = BiometricAuthenticationKind.WINDOWS_HELLO
                override suspend fun authenticate(reason: String): Boolean { authentications.incrementAndGet(); return false }
            }
            val secrets = object : SecureSecretStore {
                override suspend fun put(alias: String, secret: ByteArray) = error("Must not enable unavailable Hello")
                override suspend fun get(alias: String): ByteArray? = error("Disable must not decrypt a password")
                override suspend fun contains(alias: String) = stored.get()
                override suspend fun delete(alias: String) { stored.set(false) }
            }
            lateinit var state: VaultAppState
            runDesktopComposeUiTest(width = 800, height = 900) {
                setContent {
                    val scope = rememberCoroutineScope()
                    state = remember { VaultAppState(fixture.service, scope, System::currentTimeMillis, biometricAuthenticator = authenticator, secureSecretStore = secrets) }
                    LaunchedEffect(state) { state.initialize(); state.unlock(PASSWORD) }
                    MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                        Surface(Modifier.fillMaxSize()) { SettingsScreen(state) }
                    } }
                }
                waitUntil(timeoutMillis = 15_000) { state.isUnlocked && state.biometricEnabled && !state.biometricAvailable }
                val before = fixture.vaultFile.readBytes()
                onNode(hasText("Master Password & Locking") and hasClickAction()).performScrollTo().performClick()
                onNode(hasText("Windows Hello") and hasClickAction()).performScrollTo().assertIsEnabled().performClick()
                waitUntil(timeoutMillis = 15_000) { !state.biometricEnabled && !stored.get() }
                onNode(hasText("Windows Hello") and hasClickAction()).assertIsNotEnabled()
                assertEquals(0, authentications.get())
                assertContentEquals(before, fixture.vaultFile.readBytes())
            }
        }
    }

    @Test fun lightPasswordPillKeepsItsInFieldHintAccessibleAndSupportsManualHello() = verifyPasswordPill(false)
    @Test fun darkPasswordPillKeepsItsInFieldHintAccessibleAndSupportsManualHello() = verifyPasswordPill(true)

    @Test fun candidateCompositionConfirmedBeforeKeyUpCannotAuthenticateAndTheNextOrdinaryEnterWorks() {
        val policy = VaultPasswordEnterPolicy()
        val composing = TextFieldValue("Synthetic candidate", selection = TextRange(19), composition = TextRange(10, 19))
        val committed = composing.copy(composition = null)
        var submissions = 0
        assertFalse(policy.allowsImeAction(composing))
        assertFalse(policy.keyDown(composing))
        // The IME commits the candidate between key edges; this is an actual composition
        // transition rather than treating non-ASCII committed characters as composition.
        assertFalse(policy.allowsImeAction(committed))
        assertFalse(policy.keyUp(committed) { submissions++ })
        assertEquals(0, submissions)
        assertTrue(policy.allowsImeAction(committed))
        assertTrue(policy.keyDown(committed))
        assertTrue(policy.keyUp(committed) { submissions++ })
        assertEquals(1, submissions)
        assertFalse(policy.keyDown(composing))
        assertFalse(policy.keyUp(composing) { submissions++ })
        assertEquals(1, submissions)
    }

    private fun verifyPasswordPill(dark: Boolean) = runDesktopComposeUiTest(width = 640, height = 720) {
        val submitted = mutableListOf<String>()
        var biometric = 0
        var inputChanges = 0
        setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) {
            MonicaTheme(if (dark) VaultThemeMode.DARK else VaultThemeMode.LIGHT) { Surface(Modifier.fillMaxSize()) {
                VaultAccessScreen(true, false, null, { inputChanges++ }, { submitted += it },
                    biometricAvailable = true, onBiometricUnlock = { biometric++ }, onCreateVault = { _, _ -> error("Unexpected setup") },
                    biometricLabel = "Use Windows Hello", autoBiometricPrompt = false)
            } }
        } }
        val field = passwordField()
        val name = onNodeWithText("Monica").assertIsDisplayed()
        val prompt = onNodeWithText("Enter your master password").assertIsDisplayed()
        assertTrue(name.getUnclippedBoundsInRoot().bottom <= prompt.getUnclippedBoundsInRoot().top)
        field.assertTextContains("Master Password")
        val idleFill = assertBorderlessPasswordField()
        field.assertIsDisplayed().assert(SemanticsMatcher.expectValue(SemanticsProperties.Password, Unit)).performClick()
        field.assertIsFocused()
        assertNotEquals(idleFill, assertBorderlessPasswordField(), "Focus should change the fill")
        onNodeWithTag("vault_access_submit").assertIsNotEnabled()
        assertEquals(0, biometric)
        onNodeWithText("Use Windows Hello").assertIsDisplayed()
        val logo = onNodeWithTag("vault_access_logo").assertIsDisplayed().getUnclippedBoundsInRoot()
        val logoWidth = logo.right - logo.left
        assertTrue(logoWidth > logo.bottom - logo.top && logoWidth.value >= 100f)
        val submitBounds = onNodeWithTag("vault_access_submit").getUnclippedBoundsInRoot()
        val helloBounds = onNodeWithTag("vault_access_biometric").getUnclippedBoundsInRoot()
        assertEquals(submitBounds.top, helloBounds.top)
        assertTrue(submitBounds.right <= helloBounds.left)
        val pixels = onRoot().captureToImage().toPixelMap()
        assertEquals(pixels[0, 0].toArgb(), pixels[120, 320].toArgb(), "Form should sit directly on the theme surface")
        saveUnlockScreenshot(dark)
        onNodeWithTag("vault_access_biometric").performClick()
        assertEquals(1, biometric)
        field.performTextInput(PASSWORD)
        assertTrue(inputChanges > 0)
        passwordField().assertTextContains("Master Password")
        passwordField().assertRenderedPassword("\u2022".repeat(PASSWORD.length))
        saveUnlockScreenshot(dark, suffix = "-ready")
        onNodeWithContentDescription("Show password").performClick()
        onNodeWithContentDescription("Hide password").assertExists()
        passwordField().assertRenderedPassword(PASSWORD)
        onNodeWithContentDescription("Hide password").performClick()
        passwordField().assert(SemanticsMatcher.expectValue(SemanticsProperties.Password, Unit))
        passwordField().assertRenderedPassword("\u2022".repeat(PASSWORD.length))
        onNodeWithTag("vault_access_submit").performClick()
        assertEquals(listOf(PASSWORD), submitted)
    }

    @Test fun busyStateDisablesPasswordVisibilityAndEveryActionThenEnterAndImeEachSubmitOnce() = runDesktopComposeUiTest(width = 640, height = 720) {
        val busy = mutableStateOf(false)
        val submitted = mutableListOf<String>()
        var biometric = 0
        var recovery = 0
        setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) { Surface(Modifier.fillMaxSize()) {
            VaultAccessScreen(true, busy.value, null, {}, { submitted += it }, true, { biometric++ },
                { _, _ -> error("Unexpected setup") }, { recovery++ }, "Use Windows Hello", false)
        } } } }
        passwordField().performTextInput(PASSWORD)
        runOnIdle { busy.value = true }
        onNodeWithTag("vault_access_logo").assertDoesNotExist()
        passwordField().assertIsNotEnabled()
        onNodeWithContentDescription("Show password").assertIsNotEnabled()
        onNodeWithTag("vault_access_submit").assertIsNotEnabled()
        onNodeWithTag("vault_access_biometric").assertIsNotEnabled()
        onNodeWithText("Forgot Password?").assertIsNotEnabled()
        onNodeWithTag("vault_access_screen").performKeyInput { pressKey(Key.Enter) }
        assertTrue(submitted.isEmpty())
        assertEquals(0, biometric)
        assertEquals(0, recovery)
        runOnIdle { busy.value = false }
        passwordField().performClick().performKeyInput { pressKey(Key.Enter) }
        assertEquals(listOf(PASSWORD), submitted)
        passwordField().performImeAction()
        assertEquals(listOf(PASSWORD, PASSWORD), submitted)
    }

    @Test fun setupRequiresTwoStepsRejectsShortAndMismatchedConfirmationAndResetsVisibility() = runDesktopComposeUiTest(width = 640, height = 720) {
        val created = mutableListOf<Pair<String, String>>()
        setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) { Surface(Modifier.fillMaxSize()) {
            VaultAccessScreen(false, false, null, {}, { error("Unexpected unlock") },
                onCreateVault = { first, second -> created += first to second })
        } } } }
        onNodeWithTag("vault_access_submit").assertIsNotEnabled()
        onNodeWithTag("vault_access_logo").assertIsDisplayed()
        passwordField().performTextInput("ab")
        passwordField().performImeAction()
        onNodeWithTag("vault_access_logo").assertDoesNotExist()
        confirmationField().performTextInput("ab")
        confirmationField().performKeyInput { pressKey(Key.Enter) }
        passwordField().assertExists()
        assertTrue(created.isEmpty())
        passwordField().performTextReplacement(PASSWORD)
        onNodeWithContentDescription("Show password").performClick()
        passwordField().performImeAction()
        assertTrue(created.isEmpty())
        confirmationField().assert(SemanticsMatcher.expectValue(SemanticsProperties.Password, Unit))
        onNodeWithTag("vault_access_submit").assertIsNotEnabled()
        confirmationField().performTextInput("mismatched")
        confirmationField().performKeyInput { pressKey(Key.Enter) }
        onNodeWithText("Passwords do not match").assertIsDisplayed()
        assertTrue(created.isEmpty())
        passwordField().performImeAction()
        confirmationField().performTextInput(PASSWORD)
        confirmationField().performKeyInput { pressKey(Key.Enter) }
        assertEquals(listOf(PASSWORD to PASSWORD), created)
    }

    @Test fun smallHeightLargeChineseTextKeepsPasswordHelloRecoveryAndErrorsReachable() = runDesktopComposeUiTest(width = 420, height = 260) {
        val submitted = mutableListOf<String>()
        var biometric = 0
        var recovery = 0
        val message = "合成认证错误，请重新输入主密码。"
        setContent { CompositionLocalProvider(LocalDensity provides Density(1.2f, 1.6f)) {
            MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme(VaultThemeMode.DARK) { Surface(Modifier.fillMaxSize()) {
                VaultAccessScreen(true, false, message, {}, { submitted += it }, true, { biometric++ },
                    { _, _ -> error("Unexpected setup") }, { recovery++ }, "使用 Windows Hello", false)
            } } }
        } }
        onNodeWithTag("vault_access_password").performScrollTo().assertIsDisplayed().performTextInput(PASSWORD)
        val submit = onNodeWithTag("vault_access_submit").getUnclippedBoundsInRoot()
        val hello = onNodeWithTag("vault_access_biometric").getUnclippedBoundsInRoot()
        assertTrue(submit.bottom <= hello.top, "Large labels should stack without clipping")
        onNodeWithText(message).performScrollTo().assertIsDisplayed()
        onNodeWithTag("vault_access_submit").performScrollTo().assertIsDisplayed().performClick()
        onNodeWithTag("vault_access_biometric").performScrollTo().assertIsDisplayed().performClick()
        onNodeWithTag("vault_access_forgot_password").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(listOf(PASSWORD), submitted)
        assertEquals(1, biometric)
        assertEquals(1, recovery)
    }

    @Test fun defaultBiometricPromptRunsOnceWhenIdleAndNeverDuringInitialBusyOrSetup() = runDesktopComposeUiTest(width = 640, height = 720) {
        val busy = mutableStateOf(true)
        val exists = mutableStateOf(true)
        var biometric = 0
        setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) { Surface(Modifier.fillMaxSize()) {
            VaultAccessScreen(exists.value, busy.value, null, {}, {}, true, { biometric++ }, { _, _ -> })
        } } } }
        assertEquals(0, biometric)
        runOnIdle { busy.value = false }
        waitForIdle()
        assertEquals(1, biometric)
        runOnIdle { busy.value = true }
        runOnIdle { busy.value = false }
        assertEquals(1, biometric)
        runOnIdle { exists.value = false }
        onNodeWithTag("vault_access_biometric").assertDoesNotExist()
        assertEquals(1, biometric)
    }

    private fun ComposeUiTest.passwordField() = onNodeWithTag("vault_access_password")
    private fun ComposeUiTest.confirmationField() = onNode(hasText("Confirm Master Password") and hasSetTextAction())

    private fun SemanticsNodeInteraction.assertRenderedPassword(expected: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> assertTrue(action(layouts)) }
        assertEquals(expected, layouts.single().layoutInput.text.text)
    }

    private fun ComposeUiTest.assertBorderlessPasswordField(): Int {
        val fieldBitmap = onNodeWithTag("vault_access_password").captureToImage()
        val fieldPixels = fieldBitmap.toPixelMap()
        val center = fieldBitmap.width / 2
        val fill = fieldPixels[center, 8].toArgb()
        assertEquals(fill, fieldPixels[center, 1].toArgb(), "The upper edge should blend into the fill")
        assertEquals(fill, fieldPixels[center, fieldBitmap.height - 2].toArgb(), "The lower edge should blend into the fill")
        return fill
    }

    private fun ComposeUiTest.saveUnlockScreenshot(dark: Boolean, suffix: String = "") {
        val evidenceDirectory = System.getProperty("monica.kmp.uiEvidenceDir") ?: return
        val directory = File(evidenceDirectory).apply { check(isDirectory || mkdirs()) }
        val bitmap = onNodeWithTag("vault_access_screen").captureToImage()
        val pixels = bitmap.toPixelMap()
        val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        try {
            for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) image.setRGB(x, y, pixels[x, y].toArgb())
            check(ImageIO.write(image, "png", File(directory, "vault-access-${if (dark) "dark" else "light"}$suffix.png")))
        } finally { image.flush() }
    }

    private companion object { const val PASSWORD = "Synthetic-Access-Password!" }
}
