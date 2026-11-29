package com.monicapass.kmp.providers.mdbx

import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.providers.DesktopMdbxWorkspaceGateway
import com.monicapass.kmp.steam.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import java.nio.file.Files
import javax.swing.JPanel
import kotlin.test.*

class MdbxSteamSessionWriteTest {
    private val raw = """{"steamid":"76561198000000001","account_name":"synthetic","shared_secret":"AQIDBAUGBwgJCgsMDQ4PEBESExQ=","access_token":"old","refresh_token":"old-refresh","vendor":{"large":9007199254740993}}"""
    @Test fun realNativeSourceEnumeratesMultipleFoldersAndSavesSessionWithRecoveryAndAttachmentsIntact() = runBlocking {
        val root = Files.createTempDirectory("mdbx-steam-session-"); val path = root.resolve("synthetic.mdbx").toString()
        val gateway = com.monicapass.kmp.providers.mdbx.testMdbxGateway(DesktopExchangeFileGateway(JPanel())); val native = gateway.session(path)
        var revision = native.open("native-master", null, true, false); var recovery: String? = null
        try {
            for (name in listOf("First", "Second")) revision = native.write(revision, MdbxChange.Folder(title = name)).revision
            val folders = native.folders(expected = revision).items
            for ((index, folder) in folders.withIndex()) {
                val wrapper = buildJsonObject { put("kind", "steam_mafile"); put("mafile_json", raw); put("future", JsonPrimitive(9007199254740993L)) }
                val upload = MdbxUpload("plugin.bin", null, byteArrayOf(4,2,8))
                revision = native.write(revision, MdbxChange.Entry(folder = folder.id, type = "steam-mafile", title = "Original $index", payload = wrapper.toString(), uploads = listOf(upload))).revision
                upload.clear()
            }
            val captured = revision
            val source = MdbxNativeSteamSource("mdbx:$path", "Synthetic", native, captured, { revision === captured }, onWritten = {
                revision = it.revision; recovery = it.recoveryPath
            })
            val accounts = source.accounts(); assertEquals(2, accounts.size)
            val original = accounts.first(); val before = native.exportItem(original.entryId, revision)
            source.saveSession(original, SteamAuthenticatedSession(original.payload.steamId, "synthetic", "new-token"))
            assertNotNull(recovery); assertTrue(Files.exists(java.nio.file.Path.of(recovery!!))); assertFalse(source.current)
            assertFails { source.saveSession(original, SteamAuthenticatedSession(original.payload.steamId, "synthetic", "duplicate")) }
            native.lock()
            val cold = gateway.session(path); val fresh = cold.open("native-master", null, false, false)
            val updated = cold.exportItem(original.entryId, fresh)
            assertEquals(before.item, updated.item); assertEquals(before.attachments, updated.attachments)
            assertEquals("new-token", MdbxSteamPayload.decode(updated).accessToken)
            assertEquals("old-refresh", MdbxSteamPayload.decode(updated).refreshToken)
            assertEquals(Json.parseToJsonElement(before.payload).jsonObject["future"], Json.parseToJsonElement(updated.payload).jsonObject["future"])
            assertContentEquals(byteArrayOf(4,2,8), cold.attachment(fresh, updated.attachments.single()))
            val untouched = cold.exportItem(accounts.last().entryId, fresh); assertEquals("old", MdbxSteamPayload.decode(untouched).accessToken)
            cold.lock()
        } finally {
            native.lock(); check(root.fileName.toString().startsWith("mdbx-steam-session-")); root.toFile().deleteRecursively()
        }
    }
    @Test fun secondSessionChangingRealNativeFileRevokesOldSourceBeforeWrite() = runBlocking {
        val root = Files.createTempDirectory("mdbx-steam-conflict-"); val path = root.resolve("synthetic.mdbx").toString()
        val gateway = com.monicapass.kmp.providers.mdbx.testMdbxGateway(DesktopExchangeFileGateway(JPanel())); val native = gateway.session(path)
        val other = gateway.session(path)
        try {
            var revision = native.open("native-master", null, true, false)
            revision = native.write(revision, MdbxChange.Folder(title = "Accounts")).revision
            val folder = native.folders(expected = revision).items.single()
            revision = native.write(revision, MdbxChange.Entry(folder = folder.id, type = "steam-mafile", title = "Native", payload = raw)).revision
            val source = MdbxNativeSteamSource("mdbx:$path", "Native", native, revision, { true }, onWritten = { error("Must not publish") })
            val account = source.accounts().single()
            val fresh = other.open("native-master", null, false, false)
            other.write(fresh, MdbxChange.Entry(id = account.entryId, folder = folder.id, type = "steam-mafile", title = "Externally changed", payload = raw))
            assertEquals(MdbxProblem.CHANGED, assertFailsWith<MdbxWorkspaceException> {
                source.saveSession(account, SteamAuthenticatedSession(account.payload.steamId, "synthetic", "new"))
            }.problem)
        } finally {
            native.lock(); other.lock(); check(root.fileName.toString().startsWith("mdbx-steam-conflict-")); root.toFile().deleteRecursively()
        }
    }
}
