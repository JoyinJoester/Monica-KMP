package com.monicapass.kmp.ui.providers

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.mdbx.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import javax.swing.JPanel
import javax.imageio.ImageIO
import java.awt.image.BufferedImage
import kotlin.test.*
import uniffi.mdbx_ffi.*

@OptIn(ExperimentalTestApi::class)
class MdbxTokenCollectionInteractionTest {
    private val folder = UUID.randomUUID().toString()
    private val other = UUID.randomUUID().toString()
    private val ids = listOf(UUID.randomUUID().toString(), UUID.randomUUID().toString())
    private fun seed(path: Path) = runBlocking {
        val local = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        assertIs<VaultCreateResult.Success>(local.create("synthetic-journal-master"))
        val secrets = object : com.monicapass.kmp.platform.SecureSecretStore {
            private val values = mutableMapOf<String, ByteArray>()
            override suspend fun put(alias: String, secret: ByteArray) { values[alias] = secret.copyOf() }
            override suspend fun get(alias: String) = values[alias]?.copyOf()
            override suspend fun contains(alias: String) = alias in values
            override suspend fun delete(alias: String) { values.remove(alias)?.fill(0) }
        }
        val access = NativeMdbxJournalAccess(local, path.resolveSibling(path.fileName.toString() + "-installation"), secrets)
        val session = NativeMdbxSession(path, access.deviceId(), journalFactory = access.journalFactory())
        try {
            val empty = session.create("native-master")
            val receipt = session.write(empty, listOf(MdbxWriteCommand.CreateProject(folder, "GitLab"), MdbxWriteCommand.CreateProject(other, "GitHub")) +
                ids.mapIndexed { index, id ->
                    MdbxWriteCommand.CreateEntry(id, if (index == 0) folder else other, "api-token", if (index == 0) "gitlab-work" else "github-ci",
                        "{\"schema\":\"monica.gateway.credential.v1\",\"provider\":\"gitlab\",\"token\":\"synthetic-secret-123456\"}")
                } + NativeMdbxTokenMetadataStore.commands(ids.first(), folder, null,
                    "{\"notes\":\"retain protected scope\",\"schema\":\"monica.api-token.fields.v1\"}", false),
                listOf(MdbxAttachmentBatchCommand.Create(UUID.randomUUID().toString(), folder, ids.first(), "scope.txt", "text/plain", byteArrayOf(9,8,7))))
            session.acknowledgeOperation(checkNotNull(receipt.operationId), checkNotNull(receipt.proof), receipt.commitId)
        } finally { session.close(); local.close() }
    }

    @Test fun actualNativeCollectionSelectionFavoriteStacksReopenAndSourceIsolation() {
        val root = Files.createTempDirectory("mdbx-collection-ui-")
        val path = root.resolve("tokens.mdbx"); val second = root.resolve("second.mdbx"); seed(path); seed(second)
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        runBlocking { vault.create("local-master") }
        val desktop = com.monicapass.kmp.providers.mdbx.testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        var reveals = 0
        val gateway = object : MdbxWorkspaceGateway by desktop {
            override fun session(location: String): MdbxWorkspaceSession {
                val session = desktop.session(location)
                return object : MdbxWorkspaceSession by session {
                    override suspend fun reveal(id: String, expected: MdbxRevision): MdbxDetail { reveals++; return session.reveal(id, expected) }
                }
            }
        }
        val connection = SavedMdbxConnection(path.toString(), "Development")
        var state: MdbxWorkspaceState? = null; var focused by mutableStateOf(true)
        try { runDesktopComposeUiTest(width = 1040, height = 1000) {
            setContent {
                val scope = rememberCoroutineScope(); val current = remember { MdbxWorkspaceState(vault, scope, gateway) }; SideEffect { state = current }
                LaunchedEffect(Unit) { current.connect(connection, "native-master", null, false, false) {} }
                CompositionLocalProvider(com.monicapass.kmp.ui.platform.LocalAppResumed provides focused) {
                    MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme(themeMode = VaultThemeMode.LIGHT) { MdbxWorkspaceScreen(current) } }
                }
            }
            waitUntil(timeoutMillis = 20_000) { state?.unlocked == true && !state!!.busy }
            onNodeWithTag("mdbx-token-collection").performClick()
            waitUntil(timeoutMillis = 20_000) { state!!.tokenCollection && !state!!.busy }
            while (state!!.hasMore) { onNodeWithTag("mdbx-token-more").performScrollTo().performClick(); waitUntil(timeoutMillis = 20_000) { !state!!.busy } }
            assertEquals(2, state!!.items.size); assertEquals(0, reveals)
            onAllNodesWithText("synthetic-secret-123456").assertCountEquals(0)
            onAllNodesWithText("retain protected scope").assertCountEquals(0)
            onNodeWithTag("mdbx-token-select-${ids[0]}").performClick()
            onNodeWithTag("mdbx-token-select-all").performClick()
            assertEquals(ids.toSet(), state!!.tokenSelection)
            onNodeWithTag("mdbx-token-batch-favorite").performClick()
            waitUntil(timeoutMillis = 20_000) { !state!!.busy && state!!.tokenSelection.isEmpty() }
            while (state!!.hasMore) { runOnIdle { state!!.more() }; waitUntil(timeoutMillis = 20_000) { !state!!.busy } }
            assertTrue(state!!.items.all { it.favorite }); assertEquals(0, reveals)
            onNodeWithTag("mdbx-token-select-${ids[0]}").performClick()
            onNodeWithTag("mdbx-token-select-all").performClick()
            onNodeWithTag("mdbx-token-stack").performClick()
            waitUntil(timeoutMillis = 20_000) { !state!!.busy && state!!.tokenStacks.size == 1 }
            val original = state!!.tokenStacks.single()
            val toggle = onNodeWithTag("mdbx-token-stack-${original.ids.first()}")
            val group = onNodeWithTag("mdbx-token-group-${original.ids.first()}")
            val last = original.ids.last()
            fun groupHeight() = group.fetchSemanticsNode().boundsInRoot.height
            val collapsed = groupHeight()
            mainClock.autoAdvance = false
            try {
                toggle.performClick()
                mainClock.advanceTimeBy(96)
                val opening = groupHeight()
                mainClock.advanceTimeBy(1000)
                val expanded = groupHeight()
                assertTrue(opening > collapsed && opening < expanded, "$collapsed -> $opening -> $expanded")
                toggle.performClick()
                mainClock.advanceTimeBy(80)
                onNodeWithTag("mdbx-token-up-$last").assertDoesNotExist()
                val closing = groupHeight()
                assertTrue(closing > collapsed && closing < expanded, "$expanded -> $closing -> $collapsed")
                mainClock.advanceTimeBy(1000)
                assertEquals(collapsed, groupHeight())
            } finally { mainClock.autoAdvance = true }
            toggle.performClick()
            onNodeWithTag("mdbx-token-up-$last").performScrollTo().performClick()
            waitUntil(timeoutMillis = 20_000) { !state!!.busy && state!!.tokenStacks.single().ids.first() == last }
            capture("token-collection-zh")
            assertEquals(0, reveals)
            val retained = runBlocking { vault.getProviderConnections().mdbxTokenStacks }
            assertTrue(runBlocking { vault.getAll().isEmpty() })
            runOnIdle { state!!.lock(); state!!.connect(connection, "native-master", null, false, false) {} }
            waitUntil(timeoutMillis = 20_000) { state!!.unlocked && !state!!.busy }
            assertEquals(retained, state!!.tokenStacks)
            runOnIdle { state!!.showTokenCollection(null) }
            waitUntil(timeoutMillis = 20_000) { !state!!.busy }
            while (state!!.hasMore) { runOnIdle { state!!.more() }; waitUntil(timeoutMillis = 20_000) { !state!!.busy } }
            runOnIdle { state!!.toggleToken(state!!.items.first()); state!!.selectAllTokens() }
            onNodeWithTag("mdbx-token-batch-trash").performClick()
            onNodeWithTag("mdbx-token-review-confirm").assertIsDisplayed()
            val review = state!!.tokenReview!!
            runOnIdle { state!!.query = "github"; state!!.confirmTokenDeletion(review) }
            assertNull(state!!.tokenReview); assertFalse(state!!.busy)
            onNodeWithTag("mdbx-token-review-confirm").assertDoesNotExist()
            runOnIdle { state!!.query = ""; state!!.toggleToken(state!!.items.first()) }
            onNodeWithTag("mdbx-back").performClick()
            assertTrue(state!!.tokenCollection); assertTrue(state!!.tokenSelection.isEmpty())
            onNodeWithTag("mdbx-token-folder-filter").assertIsDisplayed().performClick()
            onNodeWithTag("mdbx-token-filter-$folder").assertIsDisplayed().performClick()
            waitUntil(timeoutMillis = 20_000) { !state!!.busy && state!!.tokenFolder?.id == folder }
            assertEquals(listOf(ids.first()), state!!.items.map { it.id })
            runOnIdle { state!!.toggleToken(state!!.items.single()) }
            onNodeWithTag("mdbx-token-batch-trash").performClick()
            onNodeWithTag("mdbx-token-review-confirm").performClick()
            waitUntil(timeoutMillis = 20_000) { !state!!.busy && state!!.items.isEmpty() }
            onNodeWithTag("mdbx-token-trash-filter").performClick()
            waitUntil(timeoutMillis = 20_000) { !state!!.busy && state!!.items.size == 1 }
            runOnIdle { state!!.toggleToken(state!!.items.single()) }
            onNodeWithTag("mdbx-token-batch-trash").performClick()
            onNodeWithTag("mdbx-token-review-confirm").performClick()
            waitUntil(timeoutMillis = 20_000) { !state!!.busy && state!!.items.isEmpty() }
            onNodeWithTag("mdbx-token-trash-filter").performClick()
            waitUntil(timeoutMillis = 20_000) { !state!!.busy && state!!.items.size == 1 }
            runOnIdle { state!!.toggleToken(state!!.items.single()) }
            onNodeWithTag("mdbx-token-batch-move").performClick()
            onNodeWithTag("mdbx-token-review-confirm").assertIsNotEnabled()
            onNodeWithTag("mdbx-token-move-target-$other").performScrollTo().performClick()
            capture("token-collection-move-review-zh", dialog = true)
            onNodeWithTag("mdbx-token-review-confirm").performClick()
            waitUntil(timeoutMillis = 20_000) { !state!!.busy && state!!.items.isEmpty() }
            assertNull(state!!.problem)
            runOnIdle { state!!.showTokenCollection(state!!.folders.single { it.id == other }) }
            waitUntil(timeoutMillis = 20_000) { !state!!.busy && state!!.items.size == 2 }
            runOnIdle { state!!.reveal(state!!.items.single { it.id == ids.first() }) }
            waitUntil(timeoutMillis = 20_000) { !state!!.busy && state!!.detail != null }
            assertEquals("retain protected scope", MdbxApiTokenMetadata.notes(state!!.detail!!.tokenMetadata!!.payload))
            assertContentEquals(byteArrayOf(9,8,7), runBlocking { state!!.readAttachment(state!!.detail!!, state!!.detail!!.attachments.single()) })
            assertTrue(state!!.detail!!.tokenMetadata!!.favorite)
            runOnIdle { state!!.lock(); state!!.connect(SavedMdbxConnection(second.toString(), "Second"), "native-master", null, false, false) {} }
            waitUntil(timeoutMillis = 20_000) { !state!!.busy && state!!.unlocked }
            assertTrue(state!!.tokenStacks.isEmpty())
            assertEquals(retained, runBlocking { vault.getProviderConnections().mdbxTokenStacks })
            runOnIdle { state!!.showTokenCollection(null) }
            waitUntil(timeoutMillis = 20_000) { !state!!.busy }
            runOnIdle { state!!.toggleToken(state!!.items.first()); focused = false }
            waitUntil(timeoutMillis = 20_000) { !state!!.unlocked }
            assertTrue(state!!.tokenSelection.isEmpty()); assertTrue(state!!.tokenStacks.isEmpty())
            onNodeWithTag("mdbx-token-list").assertDoesNotExist()
        } } finally { state?.lock(true); vault.close() }
    }

    @Test fun actualUngroupRemovesOnlyStackMetadataAndSurvivesIndependentVaultReopen() {
        val path = Files.createTempDirectory("mdbx-ungroup-ui-").resolve("tokens.mdbx"); seed(path)
        val storage = MemoryVaultStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
        runBlocking {
            vault.create("local-master")
            vault.saveMdbxTokenStacks(path.toString(), emptyList(), listOf(MdbxTokenStack(path.toString(), ids)), vault.sessionGeneration)
        }
        val gateway = com.monicapass.kmp.providers.mdbx.testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        var state: MdbxWorkspaceState? = null
        try { runDesktopComposeUiTest(width = 1040, height = 1000) {
            setContent {
                val scope = rememberCoroutineScope(); val current = remember { MdbxWorkspaceState(vault, scope, gateway) }; SideEffect { state = current }
                LaunchedEffect(Unit) { current.connect(SavedMdbxConnection(path.toString(), "Development"), "native-master", null, false, false) {} }
                MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme { MdbxWorkspaceScreen(current) } }
            }
            waitUntil(timeoutMillis = 20_000) { state?.unlocked == true && !state!!.busy }
            runOnIdle { state!!.showTokenCollection(null) }
            waitUntil(timeoutMillis = 20_000) { !state!!.busy }
            while (state!!.hasMore) { runOnIdle { state!!.more() }; waitUntil(timeoutMillis = 20_000) { !state!!.busy } }
            onNodeWithTag("mdbx-token-stack-${ids.first()}").performClick()
            onNodeWithTag("mdbx-token-select-${ids.first()}").performClick()
            onNodeWithTag("mdbx-token-ungroup").performClick()
            waitUntil(timeoutMillis = 20_000) { !state!!.busy && state!!.tokenStacks.isEmpty() }
            assertTrue(state!!.tokenSelection.isEmpty())
            onNodeWithTag("mdbx-token-stack-${ids.first()}").assertDoesNotExist()
            ids.forEach { onNodeWithTag("mdbx-token-row-$it").assertIsDisplayed() }
            val reopened = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
            try { runBlocking {
                assertEquals(VaultOpenResult.Success, reopened.unlock("local-master"))
                assertTrue(reopened.getProviderConnections().mdbxTokenStacks.isEmpty())
                assertTrue(reopened.getAll().isEmpty())
            } } finally { reopened.close() }
            runOnIdle { state!!.reveal(state!!.items.single { it.id == ids.first() }) }
            waitUntil(timeoutMillis = 20_000) { !state!!.busy && state!!.detail != null }
            assertEquals("retain protected scope", MdbxApiTokenMetadata.notes(state!!.detail!!.tokenMetadata!!.payload))
            assertContentEquals(byteArrayOf(9,8,7), runBlocking { state!!.readAttachment(state!!.detail!!, state!!.detail!!.attachments.single()) })
        } } finally { state?.lock(true); vault.close() }
    }

    @Test fun staleRealNativeReviewFailsAndFiveLocalesKeepBatchActionsReachable() {
        for (language in listOf(VaultLanguage.ENGLISH, VaultLanguage.CHINESE, VaultLanguage.JAPANESE, VaultLanguage.RUSSIAN, VaultLanguage.VIETNAMESE)) {
            val path = Files.createTempDirectory("mdbx-collection-locale-").resolve("tokens.mdbx"); seed(path)
            val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
            runBlocking { vault.create("local-master") }
            val gateway = com.monicapass.kmp.providers.mdbx.testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
            var state: MdbxWorkspaceState? = null
            try { runDesktopComposeUiTest(width = 590, height = 960) {
                setContent {
                    val scope = rememberCoroutineScope(); val current = remember { MdbxWorkspaceState(vault, scope, gateway) }; SideEffect { state = current }
                    LaunchedEffect(Unit) { current.connect(SavedMdbxConnection(path.toString(), "Development"), "native-master", null, false, false) {} }
                    CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                        MonicaResourceProvider(language) { MonicaTheme(themeMode = VaultThemeMode.DARK) { MdbxWorkspaceScreen(current) } }
                    }
                }
                waitUntil(timeoutMillis = 20_000) { state?.unlocked == true && !state!!.busy }
                runOnIdle { state!!.showTokenCollection(null) }
                waitUntil(timeoutMillis = 20_000) { !state!!.busy }
                while (state!!.hasMore) { runOnIdle { state!!.more() }; waitUntil(timeoutMillis = 20_000) { !state!!.busy } }
                runOnIdle { state!!.toggleToken(state!!.items.first()); state!!.selectAllTokens() }
                val search = onNodeWithTag("mdbx-search").fetchSemanticsNode().boundsInRoot
                val trash = onNodeWithTag("mdbx-token-trash-filter").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                assertTrue(trash.top >= search.bottom, "Token filters belong below the search field ($language)")
                onNodeWithTag("mdbx-token-batch-favorite").assertIsDisplayed()
                onNodeWithTag("mdbx-token-stack").assertIsDisplayed()
                onNodeWithTag("mdbx-token-batch-trash").assertIsDisplayed()
                if (language in listOf(VaultLanguage.CHINESE, VaultLanguage.RUSSIAN)) capture("token-collection-large-${language.name.lowercase()}")
                if (language == VaultLanguage.ENGLISH) {
                    onNodeWithTag("mdbx-token-batch-trash").performClick()
                    openVault(path.toString(), "native-master", "external-writer").use { it.updateEntry(folder, ids.first(), "api-token", "external", "{}") }
                    onNodeWithTag("mdbx-token-review-confirm").performClick()
                    waitUntil(timeoutMillis = 20_000) { !state!!.busy }
                    assertEquals(MdbxProblem.CHANGED, state!!.problem)
                    assertNull(state!!.tokenReview)
                    runOnIdle { state!!.refresh() }
                    waitUntil(timeoutMillis = 20_000) { !state!!.busy }
                    while (state!!.hasMore) { runOnIdle { state!!.more() }; waitUntil(timeoutMillis = 20_000) { !state!!.busy } }
                    assertEquals(2, state!!.items.size); assertTrue(state!!.items.any { it.title == "external" })
                }
            } } finally { state?.lock(true); vault.close() }
        }
    }

    private fun ComposeUiTest.capture(name: String, dialog: Boolean = false) {
        val pixels = (if (dialog) onNode(isDialog()) else onRoot()).captureToImage().toPixelMap()
        val result = BufferedImage(pixels.width, pixels.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) result.setRGB(x, y, pixels[x, y].toArgb())
        val target = File(requireNotNull(System.getProperty("monica.kmp.uiEvidenceDir")), "$name.png")
        target.parentFile.mkdirs(); ImageIO.write(result, "png", target)
    }
}
