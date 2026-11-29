package com.monicapass.kmp.presentation

import com.monicapass.kmp.steam.*
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.providers.DesktopMdbxWorkspaceGateway
import com.monicapass.kmp.providers.mdbx.SavedMdbxConnection
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import java.awt.datatransfer.*
import javax.swing.JPanel
import java.nio.file.Files
import kotlinx.coroutines.*
import kotlin.test.*

class NativeSteamGuardStateTest {
    @Test fun realKeePassGuardIsProcessOnlyAndExternalCiphertextChangeRejectsCopy() = runBlocking {
        KeePassSteamFixture(rawData = nativeSteamRaw).use { f ->
            prepareNativeSteam(f)
            val original = Files.readAllBytes(f.path); val local = f.vault.getSecureItems()
            val guard = f.app.nativeSteamGuard
            assertTrue(guard.refresh())
            val view = guard.visible(System.currentTimeMillis()/1000).single()
            assertEquals("synthetic", view.accountName); assertEquals("76561198000000001", view.steamId)
            assertEquals(5, view.code.length); assertFalse(view.toString().contains(view.code))
            val clipboard = Clipboard("synthetic-guard")
            clipboard.setContents(StringSelection("existing"), null)
            val copy = DesktopSensitiveClipboard(clipboard)
            try {
                assertTrue(guard.copy(view.id, copy)); assertEquals(5, (clipboard.getData(DataFlavor.stringFlavor) as String).length)
                copy.clearOwned(); clipboard.setContents(StringSelection("existing"), null)
                Files.write(f.path, original.copyOf().also { it[it.lastIndex] = (it.last()+1).toByte() })
                assertFalse(guard.copy(view.id, copy)); assertEquals("existing", clipboard.getData(DataFlavor.stringFlavor))
                assertFalse(f.app.steamNativeSourceCurrent); assertTrue(guard.visible(System.currentTimeMillis()/1000).isEmpty())
                assertEquals(local, f.vault.getSecureItems()); assertEquals(1, f.source.writes)
            } finally { copy.close() }
        }
    }

    @Test fun backgroundOrSourceSwitchDiscardsNonCancellableReadBeforeRevealOrCopy() = runBlocking {
        for (background in listOf(false,true)) for (copying in listOf(false,true)) {
            KeePassSteamFixture(rawData = nativeSteamRaw).use { f ->
                prepareNativeSteam(f); val id = f.app.steamOnlineAccounts.single().id
                val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
                f.source.reading = started; f.source.release = release
                val clipboard = Clipboard("late-guard").apply { setContents(StringSelection("existing"), null) }
                val copy = DesktopSensitiveClipboard(clipboard)
                try {
                    val pending = async(Dispatchers.Default) { if (copying) f.app.nativeSteamGuard.copy(id, copy) else f.app.nativeSteamGuard.reveal(id) }
                    withTimeout(10_000) { started.await() }
                    if (background) f.app.updateSteamForeground(false) else f.app.selectSteamNativeSource(null)
                    release.complete(Unit)
                    assertFalse(withTimeout(10_000) { pending.await() })
                    assertEquals("existing", clipboard.getData(DataFlavor.stringFlavor)); assertFalse(f.app.nativeSteamGuard.isRevealed(id))
                    assertEquals(1, f.source.writes)
                } finally { release.complete(Unit); copy.close() }
            }
        }
    }

    @Test fun delayedClipboardChecksLeaseAgainImmediatelyBeforePublication() = runBlocking {
        KeePassSteamFixture(rawData = nativeSteamRaw).use { f ->
            prepareNativeSteam(f); val id = f.app.steamOnlineAccounts.single().id
            val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>(); var publications = 0
            val clipboard = object : SensitiveClipboard {
                override suspend fun copySensitive(text: String, expiresAfterMillis: Long) { error("Unguarded copy") }
                override suspend fun copySensitiveIfCurrent(text: String, expiresAfterMillis: Long, current: () -> Boolean): Boolean {
                    started.complete(Unit); withContext(NonCancellable) { release.await() }
                    if (!current()) return false
                    publications++; return true
                }
                override fun clearOwned() = Unit
                override fun close() = Unit
            }
            val pending = async(Dispatchers.Default) { f.app.nativeSteamGuard.copy(id, clipboard) }
            withTimeout(10_000) { started.await() }; f.app.updateSteamForeground(false); release.complete(Unit)
            assertFalse(pending.await()); assertEquals(0, publications)
        }
    }

    @Test fun realMdbxGuardDetectsOtherSessionWriteAndKeepsNativeAndLocalRecords() = runBlocking {
        val gateway = com.monicapass.kmp.providers.mdbx.testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        KeePassSteamFixture(rawData = nativeSteamRaw, mdbxGateway = gateway).use { f ->
            prepareNativeSteam(f); f.app.clearSteamNativeSource()
            val state = f.state.mdbx; val path = f.root.resolve("guard.mdbx").toString()
            suspend fun settle() { withTimeout(20_000) { while (state.busy) delay(5) } }
            state.show(); settle(); state.connect(SavedMdbxConnection(path,"Synthetic MDBX"),"native-master",null,true,false) {}; settle()
            state.saveFolder("Steam") {}; settle(); state.select(state.folders.single()); settle()
            state.chooseLocalSteam(); settle(); state.copyLocalSteam(f.local); settle()
            val nativeId = state.items.single().id; assertNull(state.problem)
            f.app.selectSteamNativeSource(state.nativeSteamSource()); settleNativeSteam(f.app)
            assertTrue(f.app.nativeSteamGuard.refresh())
            val view = f.app.nativeSteamGuard.visible(System.currentTimeMillis()/1000).single()
            assertEquals(5,view.code.length)
            val other = gateway.session(path)
            try {
                val revision = other.open("native-master",null,false,false)
                other.write(revision,com.monicapass.kmp.providers.mdbx.MdbxChange.Folder(title="External folder"))
                assertFalse(f.app.nativeSteamGuard.validate(view.id)); assertFalse(f.app.steamNativeSourceCurrent)
            } finally { other.lock() }
            val cold = gateway.session(path)
            try {
                val revision = cold.open("native-master",null,false,false)
                assertEquals(nativeId,cold.exportItem(nativeId,revision).item.id)
                assertEquals(f.local,f.vault.getSecureItems().single())
            } finally { cold.lock() }
        }
    }
}
