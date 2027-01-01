package com.monicapass.kmp.providers.keepass

import app.keemobile.kotpass.cryptography.EncryptedValue
import app.keemobile.kotpass.database.*
import app.keemobile.kotpass.database.header.KdfParameters
import app.keemobile.kotpass.models.Meta
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.steam.*
import kotlinx.coroutines.*
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayOutputStream
import kotlin.test.*

class KeePassSteamSessionWriteTest {
    private val raw = """{"steamid":"76561198000000001","account_name":"synthetic","shared_secret":"AQIDBAUGBwgJCgsMDQ4PEBESExQ=","refresh_token":"old-refresh","future":9007199254740993}"""
    private class Source(var bytes: ByteArray) : KeePassSource {
        override val writable = true
        var revision = "0"; var writes = 0; var uncertain = false; var fail = false
        var reading: CompletableDeferred<Unit>? = null; var release: CompletableDeferred<Unit>? = null
        val recoveries = mutableListOf<ByteArray>()
        override suspend fun read(): KeePassSourceSnapshot {
            reading?.complete(Unit); release?.let { withContext(NonCancellable) { it.await() } }
            return KeePassSourceSnapshot(bytes.copyOf(), revision)
        }
        override suspend fun write(expectedRevision: String, previousBytes: ByteArray, newBytes: ByteArray, ensureActive: () -> Unit): String {
            ensureActive()
            if (expectedRevision != revision || !previousBytes.contentEquals(bytes)) throw KeePassProviderException(KeePassFailureCode.CONFLICT)
            if (fail) throw KeePassProviderException(KeePassFailureCode.IO_ERROR)
            recoveries += bytes.copyOf(); bytes = newBytes.copyOf(); revision = (++writes).toString()
            if (uncertain) throw KeePassProviderException(KeePassFailureCode.WRITE_UNCERTAIN)
            return revision
        }
    }
    private fun source(major: Int): Source {
        val credentials = Credentials.from(EncryptedValue.fromString("native-password"))
        val db = if (major == 3) KeePassDatabase.Ver3x.create("Root", Meta(name = "Synthetic"), credentials)
        else KeePassDatabase.Ver4x.create("Root", Meta(name = "Synthetic"), credentials).let {
            it.copy(header = it.header.copy(kdfParameters = KdfParameters.Aes(6000UL, ByteArray(32) { 9 }.toByteString())))
        }
        return Source(ByteArrayOutputStream().also { db.encode(it) }.toByteArray())
    }
    private suspend fun open(source: Source) = JvmNativeKeePassSession(source).also { it.open(KdbxCredentials("native-password")) }
    private suspend fun seed(session: NativeKeePassSession, rawData: String = raw): NativeKeePassEntryDetail {
        val workspace = session.workspace(); val payload = SteamMaFileParser.parse(rawData.encodeToByteArray(), "source.maFile")
        val written = session.createEntryWithAttachment(workspace.rootGroupId, KeePassSteamPayload.patch(payload), "source.maFile", rawData.encodeToByteArray(), workspace.revision)
        val id = written.entries.single().id
        session.updateEntry(id, NativeKeePassEntryPatch(listOf(NativeKeePassField("Password", "native-secret", true),
            NativeKeePassField("Plugin", "\t unknown ", true)), tags = listOf("native")))
        session.addAttachment(id, "plugin.bin", byteArrayOf(3, 1, 4))
        return session.entry(id)
    }
    private suspend fun replace(session: NativeKeePassSession, original: NativeKeePassEntryDetail, hash: String = original.attachments.single { it.name == "source.maFile" }.hash): NativeKeePassWorkspace {
        val bytes = SteamMaFileSessionUpdate.encode(SteamMaFileParser.parse(raw.encodeToByteArray(), "source.maFile"),
            SteamAuthenticatedSession("76561198000000001", "synthetic", "new-token"), KeePassSteamPayload.MAX_BYTES)
        return try { session.replaceAttachment(original.entry.id, "source.maFile", hash, bytes, session.workspace().revision) } finally { bytes.fill(0) }
    }
    @Test fun nativeIdentityCompletionRetainsKdbx3And4FieldsAttachmentsHistoryAndEncryptedRecovery() = runBlocking {
        val missing=raw.replace("\"steamid\":\"76561198000000001\",", "")
        for(major in listOf(3,4)) {
            val source=source(major); val session=open(source); val original=seed(session,missing)
            val before=source.bytes.copyOf(); val writes=source.writes
            val owner=KeePassNativeSteamSource("synthetic", "Synthetic", session, session.workspace(), { true }, {})
            val account=owner.accounts().single()
            owner.completeIdentity(account,SteamAuthenticatedSession("76561198000000001", "synthetic", "new-token"))
            val next=session.entry(original.entry.id)
            assertEquals(writes+1,source.writes); assertContentEquals(before,source.recoveries.last())
            assertEquals(original.fields,next.fields); assertEquals(original.tags,next.tags)
            assertEquals(original.entry.historyCount+1,next.entry.historyCount)
            assertContentEquals(byteArrayOf(3,1,4),session.readAttachment(original.entry.id,"plugin.bin"))
            assertEquals(missing,session.readAttachment(original.entry.id,"source.maFile",original.entry.historyCount).decodeToString())
            session.lock(); val cold=open(source)
            try {
                val bytes=cold.readAttachment(original.entry.id,"source.maFile")
                val parsed=try { SteamMaFileParser.parse(bytes,"source.maFile") } finally { bytes.fill(0) }
                assertEquals("76561198000000001",parsed.steamId); assertEquals("new-token",parsed.accessToken)
                assertEquals("old-refresh",parsed.refreshToken); assertEquals(original.entry.id,cold.workspace().entries.single().id)
            } finally { cold.lock() }
            val recovery=open(Source(before))
            try { assertEquals(missing,recovery.readAttachment(original.entry.id,"source.maFile").decodeToString()) } finally { recovery.lock() }
        }
    }
    @Test fun oneSaveRetainsNativeFieldsOtherAttachmentsAndOldMaFileInKdbx3And4HistoryAndRecovery() = runBlocking {
        for (major in listOf(3,4)) {
            val source = source(major); val session = open(source); val original = seed(session)
            val before = source.bytes.copyOf(); val count = source.writes
            val result = replace(session, original); val next = session.entry(original.entry.id)
            assertEquals(count+1, source.writes); assertContentEquals(before, source.recoveries.last())
            assertEquals(original.fields, next.fields); assertEquals(original.tags, next.tags)
            assertEquals(original.entry.historyCount+1, next.entry.historyCount)
            val historical = session.entry(original.entry.id, original.entry.historyCount)
            assertEquals(result.revision, historical.sourceRevision)
            assertEquals(next.historyVersions, historical.historyVersions)
            assertFalse(original.historical)
            assertTrue(historical.historical)
            assertEquals(original, historical.copy(
                historical = false,
                entry = historical.entry.copy(writable = original.entry.writable, historyCount = original.entry.historyCount),
                sourceRevision = original.sourceRevision, historyVersions = original.historyVersions))
            assertContentEquals(byteArrayOf(3,1,4), session.readAttachment(original.entry.id, "plugin.bin"))
            assertEquals(raw, session.readAttachment(original.entry.id, "source.maFile", original.entry.historyCount).decodeToString())
            session.lock(); val cold = open(source)
            val bytes = cold.readAttachment(original.entry.id, "source.maFile")
            assertEquals("new-token", SteamMaFileParser.parse(bytes, "source.maFile").accessToken); bytes.fill(0)
            assertEquals(result.entries.single().id, cold.workspace().entries.single().id); cold.lock()
            val recovery = open(Source(before)); assertEquals(raw, recovery.readAttachment(original.entry.id, "source.maFile").decodeToString()); recovery.lock()
        }
    }
    @Test fun wrongAttachmentHashAndSameRevisionChangedCiphertextNeverWrite() = runBlocking {
        for (changeBytes in listOf(false,true)) {
            val source = source(4); val session = open(source); val original = seed(session); val writes = source.writes
            if (changeBytes) source.bytes = source.bytes.copyOf().also { it[it.lastIndex] = (it.last()+1).toByte() }
            assertEquals(KeePassFailureCode.CONFLICT, assertFailsWith<KeePassProviderException> { replace(session, original, if (changeBytes) original.attachments.single { it.name == "source.maFile" }.hash else "wrong") }.code)
            assertEquals(writes, source.writes); session.lock()
        }
    }
    @Test fun failedAndUnknownWritesRetainRecoveryAndUnknownCannotAutomaticallyRetry() = runBlocking {
        val source = source(4); val session = open(source); val original = seed(session); val before = source.bytes.copyOf(); val count = source.writes
        source.fail = true
        assertEquals(KeePassFailureCode.IO_ERROR, assertFailsWith<KeePassProviderException> { replace(session, original) }.code)
        assertContentEquals(before, source.bytes); assertEquals(count, source.writes)
        source.fail = false; source.uncertain = true
        assertEquals(KeePassFailureCode.WRITE_UNCERTAIN, assertFailsWith<KeePassProviderException> { replace(session, original) }.code)
        assertEquals(KeePassFailureCode.LOCKED, assertFailsWith<KeePassProviderException> { replace(session, original) }.code)
        assertEquals(count+1, source.writes); assertContentEquals(before, source.recoveries.last())
        val cold = open(source); assertEquals(1, cold.workspace().entries.size); cold.lock()
    }
    @Test fun lockingDuringNonCancellableSourceReadPreventsLateReplacement() = runBlocking {
        val source = source(4); val session = open(source); val original = seed(session); val before = source.bytes.copyOf(); val count = source.writes
        source.reading = CompletableDeferred(); source.release = CompletableDeferred()
        val job = async { runCatching { replace(session, original) } }
        source.reading!!.await(); session.lock(); source.release!!.complete(Unit)
        assertTrue(job.await().isFailure); assertEquals(count, source.writes); assertContentEquals(before, source.bytes)
    }
}
