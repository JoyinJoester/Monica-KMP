package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.ui.desktop.DesktopCommandHost
import com.monicapass.kmp.ui.navigation.LocalDestinationContent
import com.monicapass.kmp.ui.platform.LocalDesktopWorkspace
import com.monicapass.kmp.vault.*
import java.nio.file.Files
import javax.swing.JPanel
import kotlinx.coroutines.*
import org.junit.Test
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class NativeItemCatalogTest {
    @Test fun regularNotesPageOpensExactMarkedKdbxRowAndReturnsWithoutExposingPlainFieldsInList() {
        val folder = Files.createTempDirectory("catalog-keepass-")
        val path = folder.resolve("catalog.kdbx").toString()
        val gateway = object : LocalKeePassGateway {
            override val available = true
            override suspend fun choose(create: Boolean) = LocalKeePassSelection("catalog.kdbx",path,source(path))
            override fun source(location: String) = JvmLocalKeePassSource(location)
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val local = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        val app = VaultAppState(local,scope,System::currentTimeMillis,localKeePassGateway=gateway)
        val provider = app.providers
        fun settle() = runBlocking { withTimeout(20_000) { while(provider.busy) delay(5) } }
        try {
            runBlocking { local.create("master"); provider.hydrate() }
            provider.chooseKeePass(true,"KDBX","native-master"); settle()
            val root = assertNotNull(provider.keepassWorkspace).rootGroupId
            fun add(type:String,secret:Boolean=false,protectedTitle:Boolean=false) {
                provider.saveKeePass(null,root,NativeKeePassEntryPatch(listOf(
                    NativeKeePassField("Title",if (protectedTitle) "Protected native title" else "Same title",protectedTitle),NativeKeePassField("MonicaItemType",type,secret),
                    NativeKeePassField("Notes","synthetic note body",true))))
                settle()
            }
            add("NOTE"); add("UNKNOWN"); add("NOTE", true); add("NOTE", protectedTitle = true)
            provider.clearDetail(); provider.hide()
            app.selectDestination(VaultDestination.NOTES); assertEquals(VaultDestination.NOTES,app.currentDestination)
            val catalog = provider.itemCatalogs().single()
            val row = runBlocking { catalog.rows(NativeItemPage.NOTES).single() }
            val overview = runBlocking { catalog.rows(NativeItemPage.VAULT_V2) }
            assertEquals(3, overview.size)
            assertEquals(3, overview.map { it.id }.distinct().size)
            val unknown = overview.first { it.id != row.id }
            runBlocking { catalog.open(unknown) }
            assertEquals(unknown.id, provider.keepassDetail?.entry?.id)
            provider.clearDetail(); provider.hide()
            runDesktopComposeUiTest(width=1100,height=840) {
                setContent {
                    val settingsNavigation = remember { com.monicapass.kmp.ui.settings.SettingsNavigationState() }
                    val base = LocalWindowInfo.current
                    val window = remember(base) { object : WindowInfo by base { override val isWindowFocused get() = true } }
                    CompositionLocalProvider(LocalWindowInfo provides window,LocalDesktopWorkspace provides app.desktopWorkspace) {
                        MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme {
                            DesktopCommandHost(true,Modifier.fillMaxSize()) {
                                if (provider.visible) ProviderWorkspaceScreen(app) else LocalDestinationContent(app, settingsNavigation = settingsNavigation)
                            }
                        } }
                    }
                }
                waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("native-catalog-item-" + row.id).fetchSemanticsNodes().isNotEmpty() }
                onNodeWithText("synthetic note body").assertDoesNotExist()
                runOnIdle { app.openSecondaryEditor(null) }
                onNodeWithTag("native-catalog-item-" + row.id).assertDoesNotExist()
                runOnIdle { app.closeSecondaryEditor() }
                waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("native-catalog-item-" + row.id).fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag("native-catalog-item-" + row.id).performClick()
                waitUntil(timeoutMillis = 10_000) { provider.visible && provider.keepassDetail?.entry?.id == row.id }
                assertEquals("synthetic note body",provider.keepassDetail!!.fields.single { it.name == "Notes" }.value)
                onNodeWithContentDescription("Return to local vault").performClick()
                waitUntil(timeoutMillis = 10_000) { !provider.visible }
                onNodeWithTag("native-catalog-item-" + row.id).assertIsDisplayed()
                runOnIdle { app.selectDestination(VaultDestination.VAULT_V2) }
                val overviewTag = "vault-item-" + nativeUnifiedVaultItem(catalog.key, catalog.name, unknown).key
                waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(overviewTag).fetchSemanticsNodes().isNotEmpty() }
                onNodeWithText("Protected native title").assertDoesNotExist()
                onNodeWithText("synthetic note body").assertDoesNotExist()
                onNodeWithTag(overviewTag).performClick()
                waitUntil(timeoutMillis = 10_000) { provider.visible && provider.keepassDetail?.entry?.id == unknown.id }
                onNodeWithContentDescription("Return to local vault").performClick()
                waitUntil(timeoutMillis = 10_000) { !provider.visible }
                onNodeWithTag(overviewTag).assertIsDisplayed()
                runOnIdle { provider.suspendForBackground() }
                waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(overviewTag).fetchSemanticsNodes().isEmpty() }
                waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("native-catalog-item-" + row.id).fetchSemanticsNodes().isEmpty() }
            }
            assertFails { runBlocking { catalog.open(row) } }
        } finally { provider.lock(); local.close(); scope.cancel() }
    }

    @Test fun mdbxCatalogUsesOnlySummariesUntilOpenAndRevokesAfterWriteOrLock() = runBlocking<Unit> {
        val gateway = testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var reveals = 0
        val traced = object : MdbxWorkspaceGateway by gateway {
            override fun session(location:String): MdbxWorkspaceSession {
                val real = gateway.session(location); return object : MdbxWorkspaceSession by real {
                    override suspend fun reveal(id:String,expected:MdbxRevision):MdbxDetail { reveals++; return real.reveal(id,expected) }
                }
            }
        }
        val state = MdbxWorkspaceState(vault,scope,traced)
        suspend fun settle() = withTimeout(20_000) { while(state.busy) delay(5) }
        try {
            vault.create("master")
            state.connect(SavedMdbxConnection(Files.createTempDirectory("catalog-mdbx-").resolve("native.mdbx").toString(),"Native"),
                "native-master",null,true,false) {}; settle(); state.saveFolder("Folder") {}; settle()
            state.select(state.folders.single()); settle()
            val seed = MdbxSecureFields.seed("note",state.folder!!.id); val fields = MdbxSecureFields.read(seed)!!
            state.saveSecureFields(seed,"External note",fields.values + ("content" to "secret text"),emptyList(),emptySet(),true) {}; settle()
            val baseline = reveals; var opened = false
            val native = state.nativeItemCatalog { opened = true }!!
            val row = native.rows(NativeItemPage.NOTES).single()
            val overview = native.rows(NativeItemPage.VAULT_V2).single()
            assertEquals(row.id, overview.id)
            assertEquals("note", overview.type)
            assertTrue(native.rows(NativeItemPage.PASSKEY).isEmpty()); assertEquals(baseline,reveals)
            native.open(overview); assertTrue(opened); assertEquals(baseline+1,reveals); assertEquals(row.id,state.detail?.item?.id)
            state.closeDetail(); state.saveFolder("Change revision") {}; settle()
            assertFalse(native.current()); assertFails { native.open(row) }
            val renewed = state.nativeItemCatalog {}!!; state.lock(); assertFails { renewed.open(row) }
        } finally { state.lock(); vault.close(); scope.cancel() }
    }

    @Test fun bitwardenCatalogUsesNativeKindsAndOmitsProtectedAndTrashedCiphers() {
        fun cipher(type:Int) = BitwardenVaultCipher("id",type,"Title","hidden",null,false,0, emptyMap(),emptyList(),emptyList(),emptyList(),"r")
        assertEquals(setOf(NativeItemPage.NOTES),cipher(2).catalogPages())
        assertEquals(setOf(NativeItemPage.WALLET),cipher(3).catalogPages())
        assertEquals(setOf(NativeItemPage.WALLET),cipher(4).catalogPages())
        val login = cipher(1).copy(nativePasskeyCount=1,values=mapOf("totp" to "secret"))
        assertEquals("login", login.overviewSummary().type)
        assertEquals(login.id, login.overviewSummary().id)
        assertEquals(setOf(NativeItemPage.AUTHENTICATOR,NativeItemPage.PASSKEY),login.catalogPages())
        val steam = cipher(2).copy(customFields = listOf(BitwardenVaultCustomField("Monica.Type","steam_mafile_v1")))
        assertEquals(setOf(NativeItemPage.STEAM),steam.catalogPages())
        for (bad in listOf(login.copy(reprompt=1),cipher(2).copy(deletedDate="date"),steam.copy(readOnlyReason=BitwardenVaultReadOnlyReason.KEY_UNAVAILABLE)))
            assertTrue(bad.catalogPages().isEmpty())
    }
}
