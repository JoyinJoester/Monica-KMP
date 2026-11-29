package com.monicapass.kmp.providers.mdbx

import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.exchange.SteamMaFileParser
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.providers.DesktopMdbxWorkspaceGateway
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import java.nio.file.Files
import javax.swing.JPanel
import kotlin.test.*

class MdbxSteamTransferTest {
    private val raw = """{"steamid":"76561198000000001","account_name":"synthetic","shared_secret":"AQIDBAUGBwgJCgsMDQ4PEBESExQ=","identity_secret":"synthetic-identity","future":9007199254740993}"""
    private suspend fun settle(state: MdbxWorkspaceState) {
        withTimeout(20_000) { while (state.busy) delay(10) }
        assertNull(state.problem)
    }

    @Test fun copiesAccountThroughAndroidNativeWrapperWithoutRemovingSourceOrDuplicatingRepeat() = runBlocking {
        val root = Files.createTempDirectory("mdbx-steam-transfer-")
        val local = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        val receiver = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        local.create("local-master"); receiver.create("receiver-master")
        val source = local.upsertLocalSteamImport(SteamMaFileParser.parse(raw.encodeToByteArray(), "fixture.maFile"),
            emptyList(), local.sessionGeneration, 1)
        val gateway = com.monicapass.kmp.providers.mdbx.testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        val connection = SavedMdbxConnection(root.resolve("steam.mdbx").toString(), "Steam")
        val state = MdbxWorkspaceState(local, this, gateway)
        val incoming = MdbxWorkspaceState(receiver, this, gateway)
        try {
            state.connect(connection, "native-password", null, true, false) {}; settle(state)
            state.saveFolder("Accounts") {}; settle(state)
            state.select(state.folders.single()); settle(state)
            state.chooseLocalSteam(); settle(state)
            state.copyLocalSteam(source); settle(state)
            assertTrue(state.copiedSteam); assertEquals(source, local.getSecureItems().single())
            val id = state.items.single().id
            state.reveal(state.items.single()); settle(state)
            assertEquals("steam-mafile", state.detail!!.item.type)
            assertTrue(MdbxSteamPayload.decode(state.detail!!).rawJson.contains("9007199254740993"))
            state.lock()
            incoming.connect(connection, "native-password", null, false, false) {}; settle(incoming)
            incoming.select(incoming.folders.single()); settle(incoming)
            repeat(2) {
                incoming.reveal(incoming.items.single()); settle(incoming)
                incoming.copyNativeSteam(incoming.detail!!); settle(incoming)
            }
            val copied = receiver.getSecureItems().single()
            assertEquals(source.authenticator!!.steamSharedSecretBase64, copied.authenticator!!.steamSharedSecretBase64)
            assertTrue(copied.authenticator!!.steamRawJson.contains("9007199254740993"))
            assertEquals(id, incoming.items.single().id)
            assertFalse(incoming.items.single().deleted)
            assertEquals(source, local.getSecureItems().single())
        } finally { state.lock(true); incoming.lock(true); local.close(); receiver.close() }
    }
}
