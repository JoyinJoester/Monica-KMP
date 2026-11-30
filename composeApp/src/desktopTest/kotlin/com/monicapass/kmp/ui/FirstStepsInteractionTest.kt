package com.monicapass.kmp.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import com.monicapass.kmp.App
import com.monicapass.kmp.domain.VaultUiPreferences
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.exchange.KdbxCredentials
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.ui.settings.LocalRegisteredFillShortcut
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class FirstStepsInteractionTest {
    @Test fun cancellingFileSelectionPreservesTheFormAndRetryOpensTheEncryptedKdbx() {
        val directory = Files.createTempDirectory("monica-first-steps-kdbx").toFile()
        val file = directory.resolve("existing.kdbx")
        val source = JvmLocalKeePassSource(file.absolutePath)
        val native = createNativeKeePassSession(source)
        val password = "Synthetic-Existing-File!"
        try {
            runBlocking {
                val root = native.create("Fixture", KdbxCredentials(password)).rootGroupId
                native.createEntry(root, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "First steps KDBX item", false))))
            }
            native.lock()
            val original = file.readBytes()
            val picks = AtomicInteger()
            val picker = object : LocalKeePassGateway {
                override val available = true
                override fun source(location: String) = JvmLocalKeePassSource(location)
                override suspend fun choose(create: Boolean): LocalKeePassSelection? {
                    check(!create)
                    if (picks.incrementAndGet() == 1) return null
                    return LocalKeePassSelection(file.name, file.absolutePath, source(file.absolutePath))
                }
            }
            firstRun(true, picker) { app ->
                onNodeWithTag("setup-KEEPASS").performScrollTo().performClick()
                val secretField = hasText("Password") and hasSetTextAction()
                await(secretField)
                onNode(secretField).performTextInput(password)
                onNodeWithText("Connect or open").performClick()
                waitUntil(timeoutMillis = 15_000) { picks.get() == 1 && !app.providers.busy }
                onNodeWithText("Choose a key file (optional)").assertIsDisplayed()
                assertTrue(app.providers.connections.localKeePass.isEmpty())
                onNodeWithText("Connect or open").performClick()
                await(hasText("First steps KDBX item"))
                assertEquals(2, picks.get())
                assertContentEquals(original, file.readBytes())
                runOnIdle { app.lock() }
                onNodeWithText("First steps KDBX item").assertDoesNotExist()
            }
        } finally {
            native.lock()
            directory.deleteRecursively()
        }
    }

    @Test fun providerShortcutsOpenTheCorrectFormsAndCancelWithoutConnecting() = firstRun(true) { app ->
        System.getProperty("monica.kmp.firstStepsCapture")?.let { path ->
            val bitmap = onRoot().captureToImage()
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.readPixels(pixels)
            val image = java.awt.image.BufferedImage(bitmap.width, bitmap.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
            image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
            check(javax.imageio.ImageIO.write(image, "png", java.io.File(path)))
        }
        for ((route, field) in listOf("KEEPASS" to "Choose a key file (optional)", "BITWARDEN" to "Server URL")) {
            runOnIdle { app.openQuickSetup() }
            onNodeWithTag("setup-$route").performScrollTo().performClick()
            await(hasText(field))
            onNodeWithText(field).assertIsDisplayed()
            if (route == "BITWARDEN") onNode(hasText("Account or email") and hasSetTextAction()).performTextInput("fixture@example.invalid")
            onNodeWithText("Cancel").performClick()
            onNodeWithText(field).assertDoesNotExist()
            onNodeWithTag("provider-workspace").assertIsDisplayed()
            runOnIdle {
                assertTrue(app.providers.connections.localKeePass.isEmpty() && app.providers.connections.bitwarden.isEmpty())
                assertNull(app.providers.newConnection)
                app.providers.hide()
            }
        }
        runOnIdle { app.openQuickSetup() }
        onNodeWithTag("setup-mdbx").performScrollTo().performClick()
        await(hasTestTag("mdbx-back"))
        waitUntil(timeoutMillis = 15_000) { !app.providers.mdbx.busy }
        onNodeWithTag("mdbx-back").assertIsDisplayed()
        onNodeWithTag("mdbx-back").performClick()
        onNodeWithTag("provider-workspace").assertIsDisplayed()
    }

    @Test fun lockedConnectionFormDoesNotReturnOnUnlock() = firstRun(true) { app ->
        onNodeWithTag("setup-BITWARDEN").performScrollTo().performClick()
        await(hasText("Account or email") and hasSetTextAction())
        onNode(hasText("Account or email") and hasSetTextAction()).performTextInput("not-retained@example.invalid")
        runOnIdle { app.lock() }
        waitUntil { !app.isUnlocked }
        onNodeWithText("not-retained@example.invalid").assertDoesNotExist()
        runOnIdle { app.unlock(passphrase) }
        waitUntil(timeoutMillis = 15_000) { app.isUnlocked && !app.isBusy }
        onNodeWithTag("provider-workspace").assertDoesNotExist()
        onNodeWithTag("setup-local").assertDoesNotExist()
        runOnIdle { assertTrue(app.quickSetupCompleted); assertNull(app.providers.newConnection) }
    }

    @Test fun unavailableSourcesAreHiddenAndAutofillShowsTheRegisteredShortcut() = firstRun(false) {
        listOf("KEEPASS", "BITWARDEN", "mdbx").forEach { onNodeWithTag("setup-$it").assertDoesNotExist() }
        onNodeWithTag("setup-autofill").performScrollTo().performClick()
        await(hasText("Global fill"))
        onNodeWithText("Global fill").assertIsDisplayed()
        onNodeWithText("Ctrl+Alt+F8", substring = true).assertIsDisplayed()
    }

    @Test fun skipPersistsAndSettingsCanReopenTheGuide() = firstRun(false) { app ->
        onNodeWithText("Skip").performClick()
        waitUntil { !app.isQuickSetupVisible && app.quickSetupCompleted }
        runOnIdle { app.openQuickSetup() }
        onNodeWithTag("setup-local").assertIsDisplayed()
        onNodeWithText("Customize").performClick()
        onNodeWithText("Step 2 of 7").assertIsDisplayed()
        onNodeWithText("Back").performClick()
        onNodeWithTag("setup-local").assertIsDisplayed()
    }

    private fun ComposeUiTest.await(matcher: SemanticsMatcher) = waitUntil(timeoutMillis = 15_000) {
        onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    }

    private fun firstRun(connectedPlatforms: Boolean, picker: LocalKeePassGateway? = null,
        block: ComposeUiTest.(VaultAppState) -> Unit) {
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        runBlocking {
            assertEquals(VaultCreateResult.Success, service.create(passphrase))
            service.saveUiPreferences(VaultUiPreferences(language = "en", reduceAnimations = true))
            service.lock()
        }
        try {
            runDesktopComposeUiTest(width = 1000, height = 720) {
                var app: VaultAppState? = null
                val kp = object : LocalKeePassGateway by UnavailableLocalKeePassGateway { override val available = connectedPlatforms }
                val bw = object : BitwardenVaultService by UnavailableBitwardenVaultService { override val available = connectedPlatforms }
                val mdbx = object : MdbxWorkspaceGateway by UnavailableMdbxWorkspaceGateway { override val available = connectedPlatforms }
                setContent {
                    CompositionLocalProvider(LocalRegisteredFillShortcut provides "Ctrl+Alt+F8") {
                        App(service, UnavailableExchangeFileGateway, UnavailableRemoteTransportFactory, { 1_000L },
                            desktopWorkspaceEnabled = true, localKeePassGateway = picker ?: kp, bitwardenVaultService = bw,
                            mdbxGateway = mdbx, onStateReady = { app = it })
                    }
                }
                waitUntil(timeoutMillis = 15_000) { app?.isInitialized == true }
                runOnIdle { app!!.unlock(passphrase) }
                waitUntil(timeoutMillis = 15_000) { app?.isQuickSetupVisible == true && app?.isBusy == false }
                block(app!!)
            }
        } finally { service.close() }
    }
    private val passphrase = "Synthetic-First-Steps!"
}
