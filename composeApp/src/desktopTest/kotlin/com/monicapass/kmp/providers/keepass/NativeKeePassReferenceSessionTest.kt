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

    @Test fun indexedChangesShareUntouchedBranchesAndFollowShiftedSiblings() {
        val moved = Group(UUID.randomUUID(), "Move")
        val target = Group(UUID.randomUUID(), "Target")
        val branch = Group(UUID.randomUUID(), "Branch", groups = listOf(target))
        val untouched = Group(UUID.randomUUID(), "Other")
        val root = Group(UUID.randomUUID(), "Root", groups = listOf(moved, branch, untouched))
        val index = NativeKeePassFieldProjection(root, null)
        assertSame(branch, index.parentOf(target.uuid))
        val without = index.changeGroup(root, root.uuid) { it.copy(groups = it.groups.drop(1)) }
        val changed = index.changeGroup(without, target.uuid) { it.copy(groups = listOf(moved)) }
        assertSame(untouched, changed.groups.last())
        assertSame(moved, changed.groups.first().groups.single().groups.single())
        assertTrue(target.groups.isEmpty())
        assertEquals(3, root.groups.size)
    }

    @Test fun nestedMoveRecycleAndBatchRetirementRebuildTheIndexAfterEverySave() = runTest {
        val items = List(3) { entry("Item-$it", "test") }
        val leaf = Group(UUID.randomUUID(), "Leaf", entries = items)
        val sibling = Group(UUID.randomUUID(), "Destination")
        val db = database(4, emptyList()) as KeePassDatabase.Ver4x
        val root = db.content.group.copy(groups = listOf(leaf, sibling))
        val source = Source(encode(db.copy(content = db.content.copy(group = root))))
        val session = JvmNativeKeePassSession(source)
        val ids = items.map { it.uuid.toString() }
        val from = leaf.uuid.toString()
        val to = sibling.uuid.toString()
        try {
            val opened = session.open(KdbxCredentials(password))
            assertSame(opened, session.workspace())
            val moved = session.moveGroup(from, to)
            assertEquals(to, moved.groups.single { it.id == from }.parentId)
            assertEquals(KeePassFailureCode.INVALID_OPERATION, assertFailsWith<KeePassProviderException> {
                session.moveGroup(to, from)
            }.code)
            assertEquals(1, source.writes)
            val retired = session.retireLogins(linkedSetOf(ids[2], ids[0]), from, moved.revision)
            assertEquals(2, source.writes)
            assertEquals(listOf(ids[2], ids[0]), retired.entries.filter { it.recycled }.map { it.id })
            assertFalse(session.entry(ids[1]).entry.recycled)
            val trashed = session.trashGroup(to)
            assertTrue(trashed.entries.all { it.recycled })
            assertTrue(session.entry(ids[1]).entry.recycled)
            val restored = session.restoreEntry(ids[0])
            assertEquals(opened.rootGroupId, restored.entries.single { it.id == ids[0] }.groupId)
            session.restoreGroup(to)
            assertFalse(session.entry(ids[1]).entry.recycled)
            session.moveEntry(ids[0], from)
            session.restoreEntry(ids[2], from)
            session.lock()
            val reopened = session.open(KdbxCredentials(password))
            assertEquals(3, reopened.entries.size)
            assertTrue(reopened.entries.all { it.groupId == from && !it.recycled })
            assertEquals(to, reopened.groups.single { it.id == from }.parentId)
        } finally { session.lock() }
    }

    @Test fun longHistoryIsPagedByNativeIndexAndRevokedOnEditLockAndReopen() = runTest {
        val current = entry("Current", "test")
        val id = current.uuid.toString()
        fun fixture(prefix: String): ByteArray {
            val history = List(23) { index ->
                entry("$prefix-$index", "test").copy(uuid = current.uuid, times = null)
            }
            return encode(database(4, listOf(current.copy(history = history))))
        }
        val source = Source(fixture("before"))
        val session = JvmNativeKeePassSession(source)
        try {
            val revision = session.open(KdbxCredentials(password)).revision
            val detail = session.entry(id)
            assertEquals(23, detail.entry.historyCount)
            assertTrue(detail.historyVersions.isEmpty())
            assertEquals((22 downTo 13).toList(), session.historyPage(id, 0, revision).map { it.index })
            assertEquals(listOf(2, 1, 0), session.historyPage(id, 2, revision).map { it.index })
            assertEquals(KeePassFailureCode.NOT_FOUND, assertFailsWith<KeePassProviderException> {
                session.historyPage(id, Int.MAX_VALUE, revision)
            }.code)
            val version = session.historyPage(id, 1, revision).first()
            assertEquals("before-12", session.checkedHistoryEntry(id, version.index, revision).entry.title)
            val saved = session.deleteHistory(id, version.index, revision)
            assertEquals(KeePassFailureCode.CONFLICT, assertFailsWith<KeePassProviderException> {
                session.historyPage(id, 1, revision)
            }.code)
            assertEquals("before-11", session.historyPage(id, 1, saved.revision).first().title)
            session.lock()
            assertEquals(KeePassFailureCode.LOCKED, assertFailsWith<KeePassProviderException> {
                session.historyPage(id, 0, saved.revision)
            }.code)
            source.bytes = fixture("after")
            val replacement = session.open(KdbxCredentials(password))
            assertEquals(saved.revision, replacement.revision)
            assertEquals("after-22", session.historyPage(id, 0, replacement.revision).first().title)
        } finally { session.lock() }
    }
}
