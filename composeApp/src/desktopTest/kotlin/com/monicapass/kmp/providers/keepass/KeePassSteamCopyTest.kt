package com.monicapass.kmp.providers.keepass

import app.keemobile.kotpass.cryptography.EncryptedValue
import app.keemobile.kotpass.database.*
import app.keemobile.kotpass.database.header.KdfParameters
import app.keemobile.kotpass.models.*
import com.monicapass.kmp.exchange.*
import kotlinx.coroutines.*
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayOutputStream
import kotlin.test.*

class KeePassSteamCopyTest {
    private val password = "synthetic-native-master"
    private val raw = """{"steamid":"76561198000000001","account_name":"synthetic","shared_secret":"AQIDBAUGBwgJCgsMDQ4PEBESExQ=","vendor":{"large":9007199254740993}}"""
    private fun payload() = SteamMaFileParser.parse(raw.encodeToByteArray(), "synthetic.maFile")
    private fun encrypted(major: Int): ByteArray {
        val credentials = Credentials.from(EncryptedValue.fromString(password))
        val db = if (major == 3) KeePassDatabase.Ver3x.create("Root", Meta(name = "Synthetic"), credentials)
        else KeePassDatabase.Ver4x.create("Root", Meta(name = "Synthetic"), credentials).let {
            it.copy(header = it.header.copy(kdfParameters = KdfParameters.Aes(6000UL, ByteArray(32) { 7 }.toByteString())))
        }
        return ByteArrayOutputStream().also { db.encode(it) }.toByteArray()
    }
    private class Source(var bytes: ByteArray, override val writable: Boolean = true) : KeePassSource {
        var revision = "0"; var writes = 0; var fail = false; var uncertain = false
        var reading: CompletableDeferred<Unit>? = null
        var release: CompletableDeferred<Unit>? = null
        val recoveries = mutableListOf<ByteArray>()
        override suspend fun read(): KeePassSourceSnapshot {
            reading?.complete(Unit)
            release?.let { withContext(NonCancellable) { it.await() } }
            return KeePassSourceSnapshot(bytes.copyOf(), revision)
        }
        override suspend fun write(expectedRevision: String, previousBytes: ByteArray, newBytes: ByteArray, ensureActive: () -> Unit): String {
            ensureActive()
            if (revision != expectedRevision || !bytes.contentEquals(previousBytes)) throw KeePassProviderException(KeePassFailureCode.CONFLICT)
            if (fail) throw KeePassProviderException(KeePassFailureCode.IO_ERROR)
            recoveries += bytes.copyOf(); writes++; bytes = newBytes.copyOf(); revision = writes.toString()
            if (uncertain) throw KeePassProviderException(KeePassFailureCode.WRITE_UNCERTAIN)
            return revision
        }
    }
    private suspend fun open(source: Source) = JvmNativeKeePassSession(source).also { it.open(KdbxCredentials(password)) }
    private suspend fun copy(session: NativeKeePassSession, bytes: ByteArray = raw.encodeToByteArray()): NativeKeePassWorkspace {
        val view = session.workspace()
        return session.createEntryWithAttachment(view.rootGroupId, KeePassSteamPayload.patch(payload()), "synthetic.maFile", bytes, view.revision)
    }
    @Test fun firstPersistedVersionContainsMarkedEntryAndAttachmentInKdbx3And4() = runBlocking {
        for (major in listOf(3, 4)) {
            val original = encrypted(major); val source = Source(original.copyOf()); val session = open(source)
            val bytes = raw.encodeToByteArray()
            val result = copy(session, bytes)
            assertEquals(raw, bytes.decodeToString()); bytes.fill(0)
            assertEquals(1, source.writes); assertContentEquals(original, source.recoveries.single())
            assertFalse(source.bytes.decodeToString().contains("shared_secret"))
            val detail = session.entry(result.entries.single().id)
            assertEquals(0, detail.entry.historyCount)
            assertEquals(KeePassSteamPayload.MARKER_VALUE, detail.fields.single { it.name == "Monica.Type" }.value)
            assertTrue(detail.fields.single { it.name == "Password" }.protected)
            val read = session.checkedEntryWithAttachment(detail.entry.id, result.revision, "synthetic.maFile", KeePassSteamPayload.MAX_BYTES)
            assertEquals(raw, read.bytes.decodeToString()); assertTrue(KeePassSteamPayload.decode(read).rawJson.contains("9007199254740993")); read.bytes.fill(0)
            session.lock()
            val cold = open(source); val coldView = cold.workspace()
            val coldBytes = cold.readAttachment(coldView.entries.single().id, "synthetic.maFile")
            assertEquals(raw, coldBytes.decodeToString()); coldBytes.fill(0); cold.lock()
            val recovery = open(Source(source.recoveries.single().copyOf()))
            assertTrue(recovery.workspace().entries.isEmpty()); recovery.lock()
        }
    }
    @Test fun failedSingleSaveLeavesNoEntryOrAttachmentInMemoryOrColdSource() = runBlocking {
        val source = Source(encrypted(4)); val original = source.bytes.copyOf(); val session = open(source)
        source.fail = true
        assertEquals(KeePassFailureCode.IO_ERROR, assertFailsWith<KeePassProviderException> { copy(session) }.code)
        assertContentEquals(original, source.bytes); assertEquals(0, source.writes); assertTrue(session.workspace().entries.isEmpty())
        session.lock(); val cold = open(source); assertTrue(cold.workspace().entries.isEmpty()); cold.lock()
    }
    @Test fun copyRejectsStaleRevisionAndChangedCiphertextWithFixedRevision() = runBlocking {
        for (fixedRevision in listOf(false, true)) {
            val source = Source(encrypted(4)); val session = open(source)
            if (fixedRevision) source.bytes = encrypted(4) else source.revision = "external"
            assertEquals(KeePassFailureCode.CONFLICT, assertFailsWith<KeePassProviderException> { copy(session) }.code)
            assertEquals(0, source.writes); assertTrue(session.workspace().entries.isEmpty()); session.lock()
        }
    }
    @Test fun repeatedCopyCreatesIndependentEntryWithoutReplacingOriginal() = runBlocking {
        val source = Source(encrypted(4)); val session = open(source)
        val first = copy(session); val original = session.entry(first.entries.single().id)
        val second = copy(session)
        assertEquals(2, source.writes); assertEquals(2, second.entries.size)
        val retained = session.entry(original.entry.id)
        assertEquals(second.revision, retained.sourceRevision)
        assertNotEquals(original.sourceRevision, retained.sourceRevision)
        assertEquals(original.copy(sourceRevision = second.revision), retained)
        assertEquals(2, second.entries.map { it.id }.distinct().size); session.lock()
    }
    @Test fun copyingRetainsUnrelatedProtectedFieldsAttachmentsTagsAndHistory() = runBlocking {
        val source = Source(encrypted(4)); val session = open(source); val root = session.workspace().rootGroupId
        val created = session.createEntry(root, NativeKeePassEntryPatch(listOf(
            NativeKeePassField("Title", "Unrelated native project", false), NativeKeePassField("Password", "original secret", true),
            NativeKeePassField("Plugin property", "  preserved\t", true)), tags = listOf("original", "plugin")))
        val id = created.entries.single().id
        session.addAttachment(id, "unrelated.bin", byteArrayOf(1, 3, 7, 9))
        session.updateEntry(id, NativeKeePassEntryPatch(listOf(NativeKeePassField("Notes", "History version", false))))
        val original = session.entry(id); assertEquals(2, original.entry.historyCount)
        val history = session.entry(id, 0); copy(session)
        val revision = session.workspace().revision
        assertNotEquals(original.sourceRevision, revision)
        assertEquals(original.copy(sourceRevision = revision), session.entry(id))
        assertEquals(history.copy(sourceRevision = revision), session.entry(id, 0))
        session.lock(); val cold = open(source)
        assertEquals(original.copy(sourceRevision = revision), cold.entry(id))
        assertEquals(history.copy(sourceRevision = revision), cold.entry(id, 0))
        assertContentEquals(byteArrayOf(1, 3, 7, 9), cold.readAttachment(id, "unrelated.bin")); cold.lock()
    }
    @Test fun capturedAttachmentBytesSurviveCallerWipeDuringSlowSourceRead() = runBlocking {
        val source = Source(encrypted(4)); val session = open(source)
        source.reading = CompletableDeferred(); source.release = CompletableDeferred()
        val bytes = raw.encodeToByteArray(); val result = async { copy(session, bytes) }
        withTimeout(10_000) { source.reading!!.await() }; bytes.fill(0); source.release!!.complete(Unit)
        val view = result.await(); val persisted = session.readAttachment(view.entries.single().id, "synthetic.maFile")
        assertEquals(raw, persisted.decodeToString()); persisted.fill(0); session.lock()
    }
    @Test fun uncertainSaveRevokesSessionAndCannotAutomaticallyCreateDuplicate() = runBlocking {
        val source = Source(encrypted(4)); val session = open(source); source.uncertain = true
        assertEquals(KeePassFailureCode.WRITE_UNCERTAIN, assertFailsWith<KeePassProviderException> { copy(session) }.code)
        assertEquals(KeePassFailureCode.LOCKED, assertFailsWith<KeePassProviderException> { copy(session) }.code)
        assertEquals(1, source.writes); val cold = open(source); assertEquals(1, cold.workspace().entries.size); cold.lock()
    }
    @Test fun ordinaryKdbx3AttachmentSavePreservesEncryptedSourceAndColdBytes() = runBlocking {
        val source = Source(encrypted(3)); val session = open(source); val root = session.workspace().rootGroupId
        val created = session.createEntry(root, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "KDBX3 native", false))))
        val id = created.entries.single().id; session.addAttachment(id, "native.bin", byteArrayOf(2, 4, 8))
        assertEquals(2, source.writes); session.lock(); val cold = open(source)
        assertContentEquals(byteArrayOf(2, 4, 8), cold.readAttachment(id, "native.bin")); cold.lock()
    }
    @Test fun checkedReadAcceptsExactOneMiBAndRejectsOneByteOver() = runBlocking {
        for (size in listOf(KeePassSteamPayload.MAX_BYTES, KeePassSteamPayload.MAX_BYTES + 1)) {
            val source = Source(encrypted(4)); val session = open(source)
            val bytes = raw.padEnd(size, ' ').encodeToByteArray(); val view = copy(session, bytes); bytes.fill(0)
            if (size == KeePassSteamPayload.MAX_BYTES) {
                val read = session.checkedEntryWithAttachment(view.entries.single().id, view.revision, "synthetic.maFile", KeePassSteamPayload.MAX_BYTES)
                assertEquals(size, read.bytes.size); assertEquals(payload().steamId, KeePassSteamPayload.decode(read).steamId); read.bytes.fill(0)
            } else assertEquals(KeePassFailureCode.RESOURCE_LIMIT, assertFailsWith<KeePassProviderException> {
                session.checkedEntryWithAttachment(view.entries.single().id, view.revision, "synthetic.maFile", KeePassSteamPayload.MAX_BYTES)
            }.code)
            session.lock()
        }
    }
    @Test fun revokedSlowSourceCannotPersistOrPublishCopy() = runBlocking {
        val source = Source(encrypted(4)); val session = open(source)
        source.reading = CompletableDeferred(); source.release = CompletableDeferred()
        val result = async { runCatching { copy(session) } }
        source.reading!!.await(); session.lock(); source.release!!.complete(Unit)
        assertTrue(result.await().isFailure); assertEquals(0, source.writes)
        val cold = open(source); assertTrue(cold.workspace().entries.isEmpty()); cold.lock()
    }
    @Test fun readOnlyAndRecycledTargetsCannotReceiveCopy() = runBlocking {
        val readonly = open(Source(encrypted(4), writable = false))
        assertEquals(KeePassFailureCode.READ_ONLY, assertFailsWith<KeePassProviderException> { copy(readonly) }.code); readonly.lock()
        val source = Source(encrypted(4)); val session = open(source); val view = session.workspace()
        val groupView = session.createGroup(view.rootGroupId, "Deleted")
        val group = groupView.groups.single { it.name == "Deleted" }
        val recycled = session.trashGroup(group.id); val before = source.bytes.copyOf()
        assertFailsWith<KeePassProviderException> { session.createEntryWithAttachment(group.id, KeePassSteamPayload.patch(payload()), "synthetic.maFile", raw.encodeToByteArray(), recycled.revision) }
        assertContentEquals(before, source.bytes); session.lock()
    }
    @Test fun contractRejectsPendingConflictingMarkersAmbiguousFilesAndTrash() = runBlocking {
        val session = open(Source(encrypted(4))); val view = copy(session); val detail = session.entry(view.entries.single().id)
        assertTrue(KeePassSteamPayload.isReadable(detail))
        val marker = detail.fields.single { it.name == "Monica.Type" }
        val invalid = listOf(detail.copy(fields = detail.fields - marker + marker.copy(value = "steam_mafile_pending_v1")),
            detail.copy(fields = detail.fields + marker.copy(name = " monica.type ")),
            detail.copy(attachments = detail.attachments + detail.attachments.single().copy(name = "other.maFile")),
            detail.copy(entry = detail.entry.copy(recycled = true)), detail.copy(attachments = emptyList()))
        invalid.forEach { assertFalse(KeePassSteamPayload.isReadable(it)) }
        assertFails { KeePassSteamPayload.decode(NativeKeePassAttachmentRead(detail, "broken".encodeToByteArray())) }
        assertEquals("a_b.maFile", KeePassSteamPayload.fileName(payload().copy(accountName = "a/b"))); session.lock()
    }
}
