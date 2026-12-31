package com.monicapass.kmp.ui.providers

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.*
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.ui.password.LocalApiKeyLauncher
import java.net.URI
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.nio.file.Files
import java.io.File
import javax.swing.JPanel
import javax.imageio.ImageIO
import java.awt.image.BufferedImage
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class MdbxApiTokenInteractionTest {
    @Test fun nativeTokenCanImportEditSaveRevealRecycleAndReopenWithoutLocalMirroring() {
        val root = Files.createTempDirectory("mdbx-token-ui-")
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        runBlocking { vault.create("local-master") }
        val native = com.monicapass.kmp.providers.mdbx.testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        val gateway = object : MdbxWorkspaceGateway by native {
            override suspend fun chooseAttachment() = MdbxUpload("scope.txt", "text/plain", "synthetic token scope".encodeToByteArray())
        }
        val connection = SavedMdbxConnection(root.resolve("token.mdbx").toString(), "Development")
        var state: MdbxWorkspaceState? = null
        val imports = mutableListOf<URI>()
        val copies = mutableListOf<String>()
        val clipboard = object : com.monicapass.kmp.platform.SensitiveClipboard by com.monicapass.kmp.platform.NoOpSensitiveClipboard {
            override suspend fun copySensitive(text: String, expiresAfterMillis: Long) { copies.add(text) }
        }
        var focused by mutableStateOf(true)
        val raw = """{"schema":"monica.gateway.credential.v1","provider":"gitlab","api_base":"https://gitlab.com/api/v4/","token":"synthetic-token-123456","vendor":{"integer":9007199254740993}}"""
        try { runDesktopComposeUiTest(width = 1120, height = 1050) {
            setContent {
                val scope = rememberCoroutineScope()
                val current = remember { MdbxWorkspaceState(vault, scope, gateway) }; SideEffect { state = current }
                LaunchedEffect(Unit) { current.connect(connection, "native-master", null, true, false) {} }
                CompositionLocalProvider(
                    com.monicapass.kmp.ui.platform.LocalAppResumed provides focused,
                    com.monicapass.kmp.ui.platform.LocalSensitiveClipboard provides clipboard,
                    LocalApiKeyLauncher provides { imports.add(it) },
                ) {
                    MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme(themeMode = VaultThemeMode.LIGHT) { MdbxWorkspaceScreen(current) } }
                }
            }
            waitUntil(timeoutMillis = 20_000) { state?.unlocked == true && !state!!.busy }
            runOnIdle { state!!.saveFolder("API") {} }
            waitUntil(timeoutMillis = 20_000) { state!!.folders.size == 1 && !state!!.busy }
            runOnIdle { state!!.select(state!!.folders.single()) }
            waitUntil(timeoutMillis = 10_000) { state!!.folder != null && !state!!.busy }
            onNodeWithTag("mdbx-create-menu").performClick()
            onNodeWithTag("mdbx-new-token").performClick()
            onNodeWithTag("mdbx-token-title").performTextInput("gitlab-work")
            onNodeWithTag("mdbx-token-import").performScrollTo().performClick()
            onNodeWithTag("mdbx-token-import-json").performTextInput(raw)
            onNodeWithTag("mdbx-token-import-confirm").performClick()
            onNodeWithTag("mdbx-token-notes").performScrollTo().performTextInput("Retain project scope")
            onNodeWithTag("mdbx-token-favorite").performClick()
            onNodeWithTag("mdbx-token-add-field").performScrollTo().performClick()
            onNodeWithTag("mdbx-token-field-title-0").performScrollTo().performTextInput("Environment")
            onNodeWithTag("mdbx-token-field-value-0").performScrollTo().performTextInput("synthetic protected value")
            onNodeWithTag("mdbx-token-field-protected-0").performScrollTo().performClick()
            onNodeWithTag("mdbx-token-add-attachment").performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { !state!!.busy }
            onNodeWithText("scope.txt").assertIsDisplayed()
            capture("mdbx-api-token-editor-zh")
            onNodeWithTag("mdbx-token-save").performClick()
            waitUntil(timeoutMillis = 20_000) { state!!.items.size == 1 && !state!!.busy }
            assertNull(state!!.problem); assertNotNull(state!!.recoveryPath)
            val item = state!!.items.single(); assertEquals("api-token", item.type)
            assertTrue(runBlocking { vault.getAll().isEmpty() })
            runOnIdle { state!!.reveal(item) }
            waitUntil(timeoutMillis = 10_000) { state!!.detail != null && !state!!.busy }
            val detail = state!!.detail!!
            assertEquals(Json.parseToJsonElement(raw).jsonObject["vendor"], Json.parseToJsonElement(detail.payload).jsonObject["vendor"])
            assertTrue(detail.tokenMetadata!!.favorite)
            assertEquals("Retain project scope", MdbxApiTokenMetadata.notes(detail.tokenMetadata!!.payload))
            assertEquals(1, detail.attachments.size)
            onNodeWithTag("mdbx-token-detail-secret").assertTextEquals("••••••••")
            onNodeWithTag("mdbx-token-raw").assertDoesNotExist()
            onNodeWithTag("mdbx-token-detail-secret-copy").performClick()
            onNodeWithTag("mdbx-token-detail-secret").assertTextEquals("••••••••")
            onNodeWithTag("mdbx-token-detail-endpoint-copy").performClick()
            onNodeWithTag("mdbx-token-detail-field-0-copy").performScrollTo().performClick()
            onNodeWithTag("mdbx-token-detail-field-0").assertTextEquals("••••••••")
            assertEquals(listOf("synthetic-token-123456", "https://gitlab.com/api/v4/", "synthetic protected value"), copies)
            onNodeWithTag("mdbx-token-advanced").performScrollTo().performClick()
            onNodeWithTag("mdbx-token-item-id").assertTextEquals(item.id)
            onNodeWithTag("mdbx-token-collection-id").assertTextEquals(item.folderId)
            onNodeWithTag("mdbx-token-raw").assertTextEquals("••••••••")
            onNodeWithTag("mdbx-token-raw-toggle").performScrollTo().performClick()
            onNodeWithTag("mdbx-token-raw").assertTextEquals(detail.payload)
            onNodeWithTag("mdbx-token-advanced").performScrollTo().performClick()
            onNodeWithTag("mdbx-token-raw").assertDoesNotExist()
            onNodeWithTag("mdbx-token-detail-provider-copy").performScrollTo()
            capture("mdbx-token-detail")
            onNodeWithTag("api_import_MAGPIE").performScrollTo().performClick()
            assertTrue(imports.isEmpty())
            onNodeWithTag("api_import_confirm").performClick()
            assertEquals("name=gitlab&responses=https://gitlab.com/api/v4&key=synthetic-token-123456", imports.single().query)
            onNodeWithTag("mdbx-token-detail-secret-toggle").performClick()
            onNodeWithTag("mdbx-token-detail-secret").assertTextEquals("synthetic-token-123456")
            onNodeWithTag("mdbx-token-detail-field-0").assertTextEquals("••••••••")
            onNodeWithTag("mdbx-detail-edit").performClick()
            onNodeWithTag("mdbx-token-title").performTextReplacement("gitlab-renamed")
            onNodeWithTag("mdbx-token-back").performClick()
            onNodeWithTag("mdbx-token-discard").assertIsDisplayed()
            onNode(hasText("取消") and hasAnyAncestor(isDialog())).performClick()
            onNodeWithTag("mdbx-token-save").performClick()
            waitUntil(timeoutMillis = 20_000) { state!!.items.single().title == "gitlab-renamed" && !state!!.busy }
            runOnIdle { state!!.trashItem(state!!.items.single()) {} }
            waitUntil(timeoutMillis = 20_000) { state!!.items.isEmpty() && !state!!.busy }
            runOnIdle { state!!.toggleTrash() }
            waitUntil(timeoutMillis = 10_000) { state!!.items.size == 1 && !state!!.busy }
            runOnIdle { state!!.trashItem(state!!.items.single()) {} }
            waitUntil(timeoutMillis = 20_000) { state!!.items.isEmpty() && !state!!.busy }
            runOnIdle { state!!.lock(); state!!.connect(connection, "native-master", null, false, false) {} }
            waitUntil(timeoutMillis = 20_000) { state!!.unlocked && !state!!.busy }
            runOnIdle { state!!.select(state!!.folders.single()) }
            waitUntil(timeoutMillis = 10_000) { state!!.items.size == 1 && !state!!.busy }
            runOnIdle { state!!.reveal(state!!.items.single()) }
            waitUntil(timeoutMillis = 10_000) { state!!.detail != null && !state!!.busy }
            val restored = state!!.detail!!
            assertEquals(detail.tokenMetadata!!.payload, restored.tokenMetadata!!.payload)
            assertEquals(detail.payload, restored.payload)
            assertEquals(detail.attachments, restored.attachments)
            runOnIdle { focused = false }
            waitUntil(timeoutMillis = 10_000) { !state!!.unlocked }
            onNodeWithTag("mdbx-token-detail-secret").assertDoesNotExist()
        } } finally { state?.lock(true); vault.close() }
    }

    @Test fun allFiveLocalesKeepSaveReachableAtLargeFontAndMaskTheToken() {
        for (language in listOf(VaultLanguage.ENGLISH, VaultLanguage.CHINESE, VaultLanguage.JAPANESE, VaultLanguage.RUSSIAN, VaultLanguage.VIETNAMESE)) {
            val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
            runBlocking { vault.create("local-master") }
            var state: MdbxWorkspaceState? = null
            try { runDesktopComposeUiTest(width = 540, height = 760) {
                val payload = MdbxApiTokenPayload.update(MdbxApiTokenPayload.empty().toString(), "token", "synthetic-hidden-token-123456")
                val original = MdbxDetail(MdbxItem("id", "folder", "api-token", "gitlab-work", 1u, false), payload,
                    tokenMetadata = MdbxTokenMetadata(MdbxApiTokenMetadata.empty(), false))
                setContent {
                    val scope = rememberCoroutineScope(); val current = remember { MdbxWorkspaceState(vault, scope, UnavailableMdbxWorkspaceGateway) }
                    SideEffect { state = current }
                    CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                        MonicaResourceProvider(language) { MonicaTheme(themeMode = VaultThemeMode.DARK) { MdbxApiTokenEditor(current, original) {} } }
                    }
                }
                onNodeWithTag("mdbx-token-save").assertIsDisplayed().assertIsEnabled()
                onNodeWithTag("mdbx-token-token").performScrollTo()
                onNodeWithTag("mdbx-token-token").assert(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Password))
                if (language == VaultLanguage.RUSSIAN || language == VaultLanguage.CHINESE) capture("mdbx-api-token-large-${language.name.lowercase()}")
            } } finally { state?.lock(true); vault.close() }
        }
    }

    private fun ComposeUiTest.capture(name: String) {
        val pixels = onRoot().captureToImage().toPixelMap()
        val result = BufferedImage(pixels.width, pixels.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) result.setRGB(x, y, pixels[x, y].toArgb())
        val target = File(requireNotNull(System.getProperty("monica.kmp.uiEvidenceDir")), "$name.png")
        target.parentFile.mkdirs(); ImageIO.write(result, "png", target)
    }
}
