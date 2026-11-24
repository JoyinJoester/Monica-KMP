package com.monicapass.kmp.passkey

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import java.awt.image.BufferedImage
import java.io.File
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class CredentialConfirmationInteractionTest {
    private val site = PasskeySite("https://login.example.com", "example.com")
    private val accounts = (0..49).map { PasskeyCandidate("account-$it", "user-$it@example.com", "Synthetic account $it", "example.com") }
    private lateinit var locale: Locale
    @Before fun preserveLocale() { locale = Locale.getDefault() }
    @After fun restoreLocale() { Locale.setDefault(locale) }
    @Composable private fun theme(dark: Boolean = false, scale: Float = 1f, chinese: Boolean = false, content: @Composable () -> Unit) {
        MonicaResourceProvider(if (chinese) VaultLanguage.CHINESE else VaultLanguage.ENGLISH) {
            MonicaTheme(if (dark) VaultThemeMode.DARK else VaultThemeMode.LIGHT) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                    Surface(Modifier.fillMaxSize()) { content() }
                }
            }
        }
    }

    @Test fun mouseSelectsWithoutAuthenticatingAndContinueConfirmsOnlyThatAccount() = runDesktopComposeUiTest(width = 680, height = 850) {
        var chosen: String? = null
        val view = CredentialConfirmationViewState(CredentialConfirmationPhase.CHOOSE, PasskeyOperationKind.ASSERT, site, accounts.take(2))
        setContent { theme { CredentialConfirmationContent(view, { chosen = it }, {}, {}, {}, {}) } }
        onNodeWithTag("credential_continue").assertIsNotEnabled()
        onNodeWithTag("credential_account_account-1").performClick().assertIsSelected()
        assertNull(chosen)
        onNodeWithTag("credential_continue").performClick()
        assertEquals("account-1", chosen)
    }

    @Test fun arrowsScrollToSelectedAccountEnterConfirmsAndControlFSearches() = runDesktopComposeUiTest(width = 680, height = 850) {
        var chosen: String? = null
        val view = CredentialConfirmationViewState(CredentialConfirmationPhase.CHOOSE, PasskeyOperationKind.ASSERT, site, accounts)
        setContent { theme { CredentialConfirmationContent(view, { chosen = it }, {}, {}, {}, {}) } }
        onNodeWithTag("credential_search").assertIsFocused().performKeyInput { repeat(21) { pressKey(Key.DirectionDown) } }
        waitForIdle()
        onNodeWithTag("credential_account_account-20").assertIsDisplayed().assertIsSelected()
        onNodeWithTag("credential_search").performKeyInput { pressKey(Key.Enter) }
        assertEquals("account-20", chosen)
        onNodeWithTag("credential_search").performKeyInput { keyDown(Key.CtrlLeft); pressKey(Key.F); keyUp(Key.CtrlLeft) }
        onNodeWithTag("credential_search").assertIsFocused().performTextInput("user-4@example.com")
        waitForIdle()
        onNodeWithTag("credential_account_account-4").assertIsDisplayed()
        onNodeWithTag("credential_account_account-20").assertDoesNotExist()
        onNodeWithTag("credential_continue").assertIsNotEnabled()
    }

    @Test fun passwordSubmitClearsInputAndEscapeClearsBeforeCancelling() = runDesktopComposeUiTest(width = 680, height = 850) {
        val submitted = mutableListOf<String>(); var cancelled = 0
        val view = CredentialConfirmationViewState(CredentialConfirmationPhase.VERIFY, PasskeyOperationKind.ASSERT, site, account = accounts.first())
        setContent { theme { CredentialConfirmationContent(view, {}, {}, { submitted += it }, { cancelled++ }, {}) } }
        onNodeWithTag("credential_verify").assertIsNotEnabled()
        onNodeWithTag("credential_password").performTextInput("Synthetic secret")
        onNodeWithTag("credential_password").performKeyInput { pressKey(Key.Enter) }
        onNodeWithTag("credential_password").performKeyInput { repeat(2) { pressKey(Key.Enter) } }
        onNodeWithTag("credential_password").performImeAction()
        assertEquals(listOf("Synthetic secret"), submitted)
        assertEquals("", onNodeWithTag("credential_password").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        onNodeWithTag("credential_password").performTextInput("Another synthetic secret")
        onNodeWithTag("credential_password").performKeyInput { pressKey(Key.Escape) }
        assertEquals(1, cancelled)
        assertEquals("", onNodeWithTag("credential_password").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }

    @Test fun narrowLargeChineseTextAllowsScrollingToInputAndWrappingActions() = runDesktopComposeUiTest(width = 360, height = 700) {
        var submitted = false
        val view = CredentialConfirmationViewState(CredentialConfirmationPhase.VERIFY, PasskeyOperationKind.CREATE, site, account = accounts.first())
        setContent { theme(scale = 1.5f, chinese = true) { CredentialConfirmationContent(view, {}, {}, { submitted = true }, {}, {}) } }
        onNodeWithTag("credential_site").performScrollTo().assertIsDisplayed()
        onNodeWithTag("credential_password").performScrollTo().performTextInput("Synthetic-password")
        onNodeWithTag("credential_verify").performScrollTo().assertIsDisplayed().performClick()
        assertTrue(submitted)
        save("narrow-chinese-large", onNodeWithTag("credential_confirmation").captureToImage())
    }

    @Test fun allLightStatesRenderAndTerminalStatesRemovePassword() = captureStates(false)
    @Test fun allDarkStatesRenderAndTerminalStatesRemovePassword() = captureStates(true)

    private fun captureStates(dark: Boolean) = runDesktopComposeUiTest(width = 680, height = 850) {
        val state = mutableStateOf(CredentialConfirmationViewState(kind = PasskeyOperationKind.CREATE, site = site))
        setContent { theme(dark) { CredentialConfirmationContent(state.value, {}, {}, {}, {}, {}) } }
        for (phase in CredentialConfirmationPhase.entries) {
            runOnIdle { state.value = CredentialConfirmationViewState(phase, PasskeyOperationKind.CREATE, site,
                candidates = if (phase == CredentialConfirmationPhase.CHOOSE) accounts.take(2) else emptyList(),
                account = if (phase in listOf(CredentialConfirmationPhase.CREATE, CredentialConfirmationPhase.VERIFY)) accounts.first() else null) }
            waitForIdle()
            onNodeWithTag("credential_site").assertIsDisplayed()
            if (phase != CredentialConfirmationPhase.VERIFY) onNodeWithTag("credential_password").assertDoesNotExist()
            save("${phase.name.lowercase()}-${if (dark) "dark" else "light"}", onNodeWithTag("credential_confirmation").captureToImage())
        }
    }

    private class Storage : VaultStorage {
        var bytes: ByteArray? = null
        override suspend fun exists() = bytes != null
        override suspend fun read() = bytes?.copyOf()
        override suspend fun write(data: ByteArray) { bytes = data.copyOf() }
    }

    @Test fun sharedInputCandidateCommitBetweenKeyEdgesDoesNotSubmitAndOrdinaryEnterWorks() = runDesktopComposeUiTest(width = 680, height = 850) {
        val composing = androidx.compose.ui.text.input.TextFieldValue("Synthetic candidate", selection = androidx.compose.ui.text.TextRange(19), composition = androidx.compose.ui.text.TextRange(10, 19))
        val value = mutableStateOf(androidx.compose.ui.text.input.TextFieldValue())
        var submissions = 0
        setContent { theme {
            val policy = remember { com.monicapass.kmp.ui.screens.VaultPasswordEnterPolicy() }
            com.monicapass.kmp.ui.screens.MasterPasswordInput(value.value, { text, _ -> value.value = text }, "Master password", true, false, {}, { submissions++ }, policy, Modifier.testTag("shared_password"))
        } }
        onNodeWithTag("shared_password").performClick()
        runOnIdle { value.value = composing }
        assertNotNull(value.value.composition)
        onNodeWithTag("shared_password").performKeyInput { keyDown(Key.Enter) }
        runOnIdle { value.value = composing.copy(composition = null) }
        onNodeWithTag("shared_password").performKeyInput { keyUp(Key.Enter) }
        assertEquals(0, submissions)
        onNodeWithTag("shared_password").performKeyInput { pressKey(Key.Enter) }
        assertEquals(1, submissions)
    }
    private val password = "synthetic-password"
    private val createJson = """{"rp":{"id":"example.com","name":"Synthetic"},"user":{"id":"AQID","name":"user","displayName":"User"},"challenge":"AQIDBAUGBwgJCgsMDQ4PEA","pubKeyCredParams":[{"type":"public-key","alg":-7}],"authenticatorSelection":{"residentKey":"preferred"}}"""
    private val getJson = """{"rpId":"example.com","challenge":"AQIDBAUGBwgJCgsMDQ4PEA"}"""
    private fun caller() = VerifiedPasskeyCaller("synthetic-browser-tab", "https://login.example.com") { true }
    private suspend fun seed(vault: SecureVaultService, engine: PortablePasskeyEngine) {
        vault.create(password)
        val p = engine.beginRegistration(createJson, caller()); engine.confirmCreation(p.token)
        engine.executeWithPassword(p.token, password) { }
    }

    @Test fun realControllerUiSignsOnlyAfterSelectionAndPasswordAndDisposesCleanly() {
        val vault = SecureVaultService(Storage(), JvmVaultCrypto(defaultKdfIterations = 10_000)); val engine = PortablePasskeyEngine(vault)
        runBlocking { seed(vault, engine) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val responses = AtomicInteger(); val aborts = AtomicInteger()
        val controller = CredentialConfirmationController(engine, vault, scope, getJson, PasskeyOperationKind.ASSERT, caller(),
            { responses.incrementAndGet() }, { aborts.incrementAndGet() })
        try {
            runDesktopComposeUiTest(width = 680, height = 850) {
                val shown = mutableStateOf(true)
                setContent { theme { if (shown.value) CredentialConfirmation(controller, { shown.value = false }) else Box(Modifier.testTag("credential_closed")) } }
                waitUntil(timeoutMillis = 10_000) { controller.view.value.phase == CredentialConfirmationPhase.CHOOSE }
                waitForIdle()
                val id = controller.view.value.candidates.single().id
                onNodeWithTag("credential_account_$id").performClick()
                assertEquals(0, responses.get())
                onNodeWithTag("credential_continue").performClick()
                onNodeWithTag("credential_password").performTextInput(password)
                onNodeWithTag("credential_verify").performClick()
                waitUntil(timeoutMillis = 10_000) { controller.view.value.phase == CredentialConfirmationPhase.SUCCESS }
                waitForIdle()
                onNodeWithTag("credential_password").assertDoesNotExist()
                assertEquals(1, responses.get()); assertEquals(1, runBlocking { vault.getPasskeys().single().useCount })
                onNodeWithTag("credential_close").performClick()
                onNodeWithTag("credential_confirmation").assertDoesNotExist()
                assertEquals(0, aborts.get())
            }
        } finally { controller.close(); scope.cancel() }
    }

    @Test fun escapeDuringRealSigningRevokesResponseAndRemovesPassword() {
        val entered = CountDownLatch(1); val release = CountDownLatch(1)
        val crypto = object : PortablePasskeyCryptography by PortablePasskeyCrypto {
            override fun sign(record: com.monicapass.kmp.domain.VaultPasskey, data: ByteArray): ByteArray {
                entered.countDown(); check(release.await(5, TimeUnit.SECONDS)); return PortablePasskeyCrypto.sign(record, data)
            }
        }
        val vault = SecureVaultService(Storage(), JvmVaultCrypto(defaultKdfIterations = 10_000)); val engine = PortablePasskeyEngine(vault, crypto)
        runBlocking { seed(vault, engine) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default); val responses = AtomicInteger(); val aborts = AtomicInteger()
        val controller = CredentialConfirmationController(engine, vault, scope, getJson, PasskeyOperationKind.ASSERT, caller(),
            { responses.incrementAndGet() }, { aborts.incrementAndGet() })
        try {
            runDesktopComposeUiTest(width = 680, height = 850) {
                setContent { theme { CredentialConfirmation(controller, {}) } }
                waitUntil(timeoutMillis = 10_000) { controller.view.value.phase == CredentialConfirmationPhase.CHOOSE }; waitForIdle()
                onNodeWithTag("credential_account_${controller.view.value.candidates.single().id}").performClick()
                onNodeWithTag("credential_continue").performClick()
                onNodeWithTag("credential_password").performTextInput(password); onNodeWithTag("credential_verify").performClick()
                waitUntil(timeoutMillis = 5_000) { entered.count == 0L }; waitForIdle()
                onNodeWithTag("credential_password").assertDoesNotExist()
                onNodeWithTag("credential_confirmation").performKeyInput { pressKey(Key.Escape) }
                assertEquals(CredentialConfirmationPhase.CANCELLED, controller.view.value.phase)
                release.countDown()
                assertEquals(0, responses.get()); assertEquals(1, aborts.get())
                assertEquals(0, runBlocking { vault.getPasskeys().single().useCount })
            }
        } finally { release.countDown(); controller.close(); scope.cancel() }
    }

    @Test fun replacingControllerAtSameVerificationPhaseClearsPasswordAndRevokesOldRequest() {
        val vault = SecureVaultService(Storage(), JvmVaultCrypto(defaultKdfIterations = 10_000)); val engine = PortablePasskeyEngine(vault)
        runBlocking { seed(vault, engine) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val responses = AtomicInteger(); val aborts = AtomicInteger()
        fun controller() = CredentialConfirmationController(engine, vault, scope, getJson, PasskeyOperationKind.ASSERT, caller(), { responses.incrementAndGet() }, { aborts.incrementAndGet() })
        val first = controller(); val second = controller()
        try {
            runDesktopComposeUiTest(width = 680, height = 850) {
                val current = mutableStateOf(first)
                setContent { theme { CredentialConfirmation(current.value, {}) } }
                waitUntil(timeoutMillis = 10_000) { first.view.value.phase == CredentialConfirmationPhase.CHOOSE }; waitForIdle()
                onNodeWithTag("credential_account_${first.view.value.candidates.single().id}").performClick()
                onNodeWithTag("credential_continue").performClick()
                onNodeWithTag("credential_password").performTextInput(password)
                onNodeWithContentDescription("Show password").performClick()
                second.start()
                waitUntil(timeoutMillis = 10_000) { second.view.value.phase == CredentialConfirmationPhase.CHOOSE }
                second.confirmAccount(second.view.value.candidates.single().id)
                assertEquals(CredentialConfirmationPhase.VERIFY, second.view.value.phase)
                runOnIdle { current.value = second }; waitForIdle()
                assertEquals("", onNodeWithTag("credential_password").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
                onNodeWithContentDescription("Show password").assertExists()
                onNodeWithTag("credential_password").assertIsFocused()
                onNodeWithTag("credential_verify").assertIsNotEnabled()
                assertEquals(CredentialConfirmationPhase.CANCELLED, first.view.value.phase)
                first.verifyPassword(password)
                assertEquals(0, responses.get()); assertEquals(1, aborts.get())
                assertEquals(0, runBlocking { vault.getPasskeys().single().useCount })
            }
        } finally { first.close(); second.close(); scope.cancel() }
    }

    private fun save(name: String, bitmap: ImageBitmap) {
        val base = System.getProperty("monica.kmp.uiEvidenceDir") ?: return
        val folder = File(base, "credentials-$screenshotRun").apply { check(isDirectory || mkdirs()) }
        val pixels = bitmap.toPixelMap()
        val output = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) output.setRGB(x, y, pixels[x, y].toArgb())
        ImageIO.write(output, "png", File(folder, "$name.png"))
    }
    companion object { private val screenshotRun = System.currentTimeMillis() }
}
