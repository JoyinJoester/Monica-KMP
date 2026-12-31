package com.monicapass.kmp.providers.keepass

import app.keemobile.kotpass.cryptography.EncryptedValue
import app.keemobile.kotpass.database.*
import app.keemobile.kotpass.database.header.KdfParameters
import app.keemobile.kotpass.models.*
import com.monicapass.kmp.exchange.KdbxCredentials
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.test.*

class NativeKeePassReferenceSessionTest {
    private val password = "synthetic-reference-master"
    private val credentials get() = Credentials.from(EncryptedValue.fromString(password))
    private fun entry(title: String, password: String, vararg fields: Pair<String, String>) = Entry(UUID.randomUUID(),
        fields = EntryFields(linkedMapOf("Title" to EntryValue.Plain(title),
            "Password" to EntryValue.Encrypted(EncryptedValue.fromString(password))) +
            fields.associate { it.first to EntryValue.Plain(it.second) }))

    private fun database(major: Int, entries: List<Entry>): KeePassDatabase {
        val meta = Meta(name = "Synthetic references", maintenanceHistoryDays = UInt.MAX_VALUE, historyMaxItems = -1, historyMaxSize = -1)
        val base: KeePassDatabase = if (major == 3) KeePassDatabase.Ver3x.create("Root", meta, credentials)
            else KeePassDatabase.Ver4x.create("Root", meta, credentials).let {
                it.copy(header = it.header.copy(kdfParameters = KdfParameters.Aes(6000UL, ByteArray(32) { 9 }.toByteString())))
            }
        val content = base.content.copy(group = base.content.group.copy(entries = entries))
        return when (base) {
            is KeePassDatabase.Ver3x -> base.copy(content = content)
            is KeePassDatabase.Ver4x -> base.copy(content = content)
        }
    }
    private fun encode(db: KeePassDatabase) = ByteArrayOutputStream().also {
        db.encode(it, NativeKeePassXmlParser(mutableSetOf()))
    }.toByteArray()
    private fun decode(bytes: ByteArray) = KeePassDatabase.decode(bytes.inputStream(), credentials,
        contentParser = NativeKeePassXmlParser(mutableSetOf()))
    private class Source(var bytes: ByteArray) : KeePassSource {
        override val writable = true
        var writes = 0
        override suspend fun read() = KeePassSourceSnapshot(bytes.copyOf(), writes.toString())
        override suspend fun write(expectedRevision: String, previousBytes: ByteArray, newBytes: ByteArray, ensureActive: () -> Unit): String {
            check(expectedRevision == writes.toString() && previousBytes.contentEquals(bytes))
            ensureActive(); bytes = newBytes.copyOf(); return (++writes).toString()
        }
    }

    @Test fun encryptedKdbx3And4ResolveDisplayAndKeepRawFieldsOnNoopAndActualEdit() = runTest {
        for (major in listOf(3, 4)) {
            val target = entry("Shared target", " \t synthetic secret \r\n", "UserName" to "alice", "URL" to "https://example.invalid")
            val title = "{REF:T@I:${target.uuid}}"
            val expression = "{REF:P@I:${target.uuid}}"
            val consumer = entry(title, expression, "UserName" to "{REF:U@T:Shared}", "URL" to "{REF:A@T:Shared}")
            val source = Source(encode(database(major, listOf(target, consumer))))
            val before = source.bytes.copyOf()
            val session = JvmNativeKeePassSession(source)
            try {
                val workspace = session.open(KdbxCredentials(password))
                val summary = workspace.entries.single { it.id == consumer.uuid.toString() }
                assertEquals("Shared target", summary.title)
                assertEquals(title, summary.rawTitle)
                assertEquals("alice", summary.userName)
                assertEquals("https://example.invalid", summary.url)
                val detail = session.checkedEntry(summary.id, workspace.revision)
                val field = detail.fields.single { it.name == "Password" }
                assertEquals(expression, field.value)
                assertEquals(" \t synthetic secret \r\n", field.displayValue)
                assertTrue(field.protected)
                assertContentEquals(before, source.bytes)
                assertEquals(workspace.revision, session.updateEntry(summary.id, NativeKeePassEntryPatch(detail.fields)).revision)
                assertEquals(0, source.writes)
                assertContentEquals(before, source.bytes)
                session.updateEntry(summary.id, NativeKeePassEntryPatch(listOf(NativeKeePassField("Notes", "edit", false))))
                val saved = decode(source.bytes).content.group.entries.single { it.uuid == consumer.uuid }
                assertEquals(expression, saved.fields.getValue("Password").content)
                assertEquals(title, saved.fields.getValue("Title").content)
                assertEquals(expression, saved.history.single().fields.getValue("Password").content)
                assertEquals(target.fields.getValue("Password").content,
                    decode(source.bytes).content.group.entries.single { it.uuid == target.uuid }.fields.getValue("Password").content)
            } finally { session.lock() }
        }
    }

    @Test fun historyOnlyReferencesUseCurrentTargetsNeverOldSnapshotsWithSameUuid() = runTest {
        val target = entry("Current source", "current-secret").let { it.copy(history = listOf(it.copy(
            fields = EntryFields.of("Title" to EntryValue.Plain("Current source"), "Password" to EntryValue.Plain("old-secret"))))) }
        val expression = "{REF:P@I:${target.uuid}}"
        val consumer = entry("Current consumer", "literal").let { it.copy(history = listOf(it.copy(
            fields = EntryFields.of("Title" to EntryValue.Plain("Saved consumer"), "Password" to EntryValue.Plain(expression))))) }
        val source = Source(encode(database(4, listOf(target, consumer))))
        val session = JvmNativeKeePassSession(source)
        try {
            val workspace = session.open(KdbxCredentials(password))
            val historical = session.checkedHistoryEntry(consumer.uuid.toString(), 0, workspace.revision)
            assertEquals("current-secret", historical.fields.single { it.name == "Password" }.displayValue)
            assertFalse(historical.entry.writable)
            assertEquals(expression, historical.fields.single { it.name == "Password" }.value)
            session.updateEntry(target.uuid.toString(), NativeKeePassEntryPatch(listOf(NativeKeePassField("Password", "new-current", true))))
            val refreshed = session.checkedHistoryEntry(consumer.uuid.toString(), 0, session.workspace().revision)
            assertEquals("new-current", refreshed.fields.single { it.name == "Password" }.displayValue)
            assertEquals(1, decode(source.bytes).content.group.entries.single { it.uuid == consumer.uuid }.history.size)
        } finally { session.lock() }
    }

    @Test fun reopenWithIdenticalUuidsReplacesGroupAndProtectedReferenceTargets() = runTest {
        val target = entry("Target", "first")
        val consumer = entry("Consumer", "{REF:P@I:${target.uuid}}")
        val groupId = UUID.randomUUID()
        fun fixture(name: String): ByteArray {
            val db = database(4, listOf(consumer)) as KeePassDatabase.Ver4x
            val replacement = entry("Target", name).copy(uuid = target.uuid)
            val group = Group(groupId, name, entries = listOf(replacement))
            return encode(db.copy(content = db.content.copy(group = db.content.group.copy(groups = listOf(group)))))
        }
        val source = Source(fixture("first"))
        val session = JvmNativeKeePassSession(source)
        val id = consumer.uuid.toString()
        try {
            for (name in listOf("first", "second")) {
                if (name == "second") source.bytes = fixture(name)
                val workspace = session.open(KdbxCredentials(password))
                assertEquals(name, workspace.groups.single { it.id == groupId.toString() }.name)
                val fields = session.checkedEntry(id, workspace.revision).fields
                assertEquals(name, fields.single { it.name == "Password" }.displayValue)
                session.lock()
                assertEquals(KeePassFailureCode.LOCKED, assertFailsWith<KeePassProviderException> { session.entry(id) }.code)
            }
        } finally { session.lock() }
    }

    @Test fun missingCycleAndExactLocalCustomNamesRemainNativeExpressions() = runTest {
        val a = entry("A", "{REF:P@T:B}", "Upper" to "value", "upper" to "lower", "Notes" to "{S:Upper}/{S:upper}/{UUID}")
        val b = entry("B", "{REF:P@T:A}")
        val missing = entry("Missing", "{REF:P@I:00000000000000000000000000000000}")
        val source = Source(encode(database(4, listOf(a, b, missing))))
        val session = JvmNativeKeePassSession(source)
        try {
            session.open(KdbxCredentials(password))
            val detail = session.entry(a.uuid.toString())
            assertTrue(detail.fields.single { it.name == "Password" }.displayValue.startsWith("{REF:"))
            assertEquals("value/lower/${a.uuid.toString().replace("-", "").uppercase()}", detail.fields.single { it.name == "Notes" }.displayValue)
            val field = session.entry(missing.uuid.toString()).fields.single { it.name == "Password" }
            assertEquals(field.value, field.displayValue)
            assertEquals(0, source.writes)
        } finally { session.lock() }
    }

    @Test fun delayedReferenceReadIsRevokedBeforePublishingAfterLock() = runTest {
        val target = entry("Target", "synthetic-secret")
        val consumer = entry("Consumer", "{REF:P@I:${target.uuid}}")
        val source = Source(encode(database(4, listOf(target, consumer))))
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var block = false
        val adapter = object : KeePassSource by source {
            override suspend fun read(): KeePassSourceSnapshot {
                if (block) { entered.complete(Unit); release.await() }
                return source.read()
            }
        }
        val session = JvmNativeKeePassSession(adapter)
        val workspace = session.open(KdbxCredentials(password))
        block = true
        val operation = async(Dispatchers.Default) {
            try { session.checkedEntry(consumer.uuid.toString(), workspace.revision); null }
            catch (e: KeePassProviderException) { e.code }
        }
        entered.await(); session.lock(); release.complete(Unit)
        assertEquals(KeePassFailureCode.LOCKED, operation.await())
        assertEquals(0, source.writes)
    }
}
