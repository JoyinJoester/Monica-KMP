package com.monicapass.kmp.providers.keepass

import app.keemobile.kotpass.cryptography.EncryptedValue
import app.keemobile.kotpass.database.*
import app.keemobile.kotpass.database.header.KdfParameters
import app.keemobile.kotpass.database.modifiers.modifyBinaries
import app.keemobile.kotpass.database.modifiers.modifyContent
import app.keemobile.kotpass.models.*
import com.monicapass.kmp.exchange.KdbxCredentials
import kotlinx.coroutines.test.runTest
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.test.*

class NativeKeePassComparisonTest {
    private val pass = "synthetic-source"
    private val resultPass = "synthetic-result"
    private fun auth(pass: String) = Credentials.from(EncryptedValue.fromString(pass))
    private class Source(var bytes: ByteArray = byteArrayOf(), val editable: Boolean = false) : KeePassSource {
        var revision = 1
        override val writable get() = editable
        override suspend fun read() = KeePassSourceSnapshot(bytes.copyOf(), revision.toString())
        override suspend fun write(expectedRevision: String, previousBytes: ByteArray, newBytes: ByteArray, ensureActive: () -> Unit): String {
            check(editable && expectedRevision == revision.toString() && bytes.contentEquals(previousBytes))
            ensureActive(); bytes = newBytes.copyOf(); return (++revision).toString()
        }
        override suspend fun create(newBytes: ByteArray, ensureActive: () -> Unit): String {
            if (bytes.isNotEmpty()) throw KeePassProviderException(KeePassFailureCode.CONFLICT)
            ensureActive(); bytes = newBytes.copyOf(); return (++revision).toString()
        }
    }
    private fun db(): KeePassDatabase {
        val base = KeePassDatabase.Ver4x.create("Root", Meta(name = "Example"), auth(pass)).let {
            it.copy(header = it.header.copy(kdfParameters = KdfParameters.Aes(500UL, ByteArray(32) { 7 }.toByteString())))
        }
        val file = BinaryData.Uncompressed(true, byteArrayOf(5, 9, 1))
        val entry = Entry(UUID.randomUUID(), fields = EntryFields(mapOf("Title" to EntryValue.Plain("same"),
            "Password" to EntryValue.Encrypted(EncryptedValue.fromString("left")))),
            customData = mapOf("vendor" to CustomDataValue("retained", null)), binaries = listOf(BinaryReference(file.hash, "sample.bin")),
            autoType = AutoTypeData(true, items = listOf(AutoTypeItem("Window", ""), AutoTypeItem("", "{PASSWORD}"))))
        return base.modifyContent { copy(group = group.copy(entries = listOf(entry))) }.modifyBinaries { it + (file.hash to file) }
    }
    private fun encode(db: KeePassDatabase) = ByteArrayOutputStream().also { db.encode(it, NativeKeePassXmlParser(mutableSetOf())) }.toByteArray()

    @Test fun reviewedMergeCreatesVerifiedIndependentDatabaseWithHistoryAndNativeDependencies() = runTest {
        val a = db()
        val other = a.modifyContent { copy(group = group.copy(entries = group.entries.map { entry ->
            entry.copy(fields = EntryFields(entry.fields.toMap() + ("Password" to EntryValue.Encrypted(EncryptedValue.fromString("right")))))
        })) }
        val left = Source(encode(a)); val right = Source(encode(other)); val output = Source(editable = true)
        val l = left.bytes.copyOf(); val r = right.bytes.copyOf()
        val session = JvmNativeKeePassSession(left)
        val ws = session.open(KdbxCredentials(pass))
        val comparison = compareNativeKeePass(session, ws.revision, "left", right, "right", KdbxCredentials(pass))
        try {
            val row = comparison.plan.rows.single { it.kind == "entry" }
            assertTrue(comparison.plan.blockers.isEmpty())
            assertEquals(CompareChange.CHANGED, row.change)
            assertNull(row.defaultChoice)
            assertFalse(CompareChoice.BOTH in row.allowedChoices)
            assertFailsWith<IllegalArgumentException> { comparison.writeResult(output, emptyMap(), resultPass) }
            assertTrue(output.bytes.isEmpty())
            comparison.writeResult(output, mapOf(row.id to CompareChoice.RIGHT), resultPass)
            val merged = JvmNativeKeePassSession(output); val opened = merged.open(KdbxCredentials(resultPass))
            try {
                val id = opened.entries.single().id
                val current = merged.entry(id); val historical = merged.entry(id, 0)
                assertEquals("right", current.fields.single { it.name == "Password" }.value)
                assertEquals("left", historical.fields.single { it.name == "Password" }.value)
                assertTrue(current.fields.single { it.name == "Password" }.protected)
                assertEquals(2, current.options.autoType?.rules?.size)
                assertEquals(current.options.autoType, historical.options.autoType)
                assertContentEquals(byteArrayOf(5, 9, 1), merged.readAttachment(id, "sample.bin", 0))
                val decoded = KeePassDatabase.decode(output.bytes.inputStream(), auth(resultPass), contentParser = NativeKeePassXmlParser(mutableSetOf()))
                assertEquals("retained", decoded.content.group.entries.single().customData["vendor"]?.value)
            } finally { merged.lock() }
            assertContentEquals(l, left.bytes); assertContentEquals(r, right.bytes)
        } finally { comparison.close(); session.lock() }
    }

    @Test fun changedEitherSourceLockedSessionAndExistingDestinationNeverPublish() = runTest {
        val encrypted = encode(db())
        val left = Source(encrypted, true); val right = Source(encrypted, true); val output = Source(editable = true)
        val session = JvmNativeKeePassSession(left); val ws = session.open(KdbxCredentials(pass))
        val comparison = compareNativeKeePass(session, ws.revision, "left", right, "right", KdbxCredentials(pass))
        try {
            right.revision++
            assertEquals(KeePassFailureCode.CONFLICT, assertFailsWith<KeePassProviderException> { comparison.writeResult(output, emptyMap(), resultPass) }.code)
            right.revision--; left.revision++
            assertEquals(KeePassFailureCode.CONFLICT, assertFailsWith<KeePassProviderException> { comparison.writeResult(output, emptyMap(), resultPass) }.code)
            left.revision--
            assertEquals(KeePassFailureCode.CONFLICT, assertFailsWith<KeePassProviderException> { comparison.writeResult(left, emptyMap(), resultPass) }.code)
            session.lock()
            assertEquals(KeePassFailureCode.LOCKED, assertFailsWith<KeePassProviderException> { comparison.writeResult(output, emptyMap(), resultPass) }.code)
            assertTrue(output.bytes.isEmpty())
            assertContentEquals(encrypted, left.bytes)
        } finally { comparison.close(); session.lock() }
    }

    @Test fun groupPoliciesAndDatabasePropertiesRoundTripWithoutDiscardingNativeEntryData() = runTest {
        val source = Source(encode(db()), true)
        val session = JvmNativeKeePassSession(source)
        val old = session.open(KdbxCredentials(pass))
        val group = old.groups.single()
        val options = group.options.copy(autoType = NativeKeePassPolicy.DISABLED, searching = NativeKeePassPolicy.DISABLED,
            defaultSequence = "{USERNAME}{ENTER}", expires = true, expiryUtc = "2030-01-02T03:04:05Z")
        val changed = session.updateGroupOptions(group.id, "Renamed", "group description", options, old.revision)
        val meta = changed.databaseOptions.copy(name = "New name", defaultUser = "new-user", historyMaxItems = 17)
        assertEquals(KeePassFailureCode.CONFLICT, assertFailsWith<KeePassProviderException> {
            session.updateDatabaseOptions(meta, old.revision)
        }.code)
        session.updateDatabaseOptions(meta, changed.revision)
        session.lock()
        val opened = session.open(KdbxCredentials(pass))
        assertEquals(meta, opened.databaseOptions)
        assertEquals(options, opened.groups.single().options)
        assertFalse(opened.entries.single().fillEligible)
        val id = opened.entries.single().id
        assertContentEquals(byteArrayOf(5, 9, 1), session.readAttachment(id, "sample.bin"))
        assertEquals(2, session.entry(id).options.autoType?.rules?.size)
        session.lock()
    }

    @Test fun editingAutoTypeAndExpiryPreservesHistoricalRulesAndRejectsStaleDraft() = runTest {
        val left = Source(encode(db()), true); val session = JvmNativeKeePassSession(left)
        val ws = session.open(KdbxCredentials(pass)); val id = ws.entries.single().id
        val original = session.entry(id)
        val opts = original.options.copy(expires = true, expiryUtc = "2030-01-02T03:04:05Z", overrideUrl = "https://example.invalid/",
            autoType = original.options.autoType!!.copy(useClipboard = true, defaultSequence = "{USERNAME}{TAB}{PASSWORD}"))
        val patch = NativeKeePassEntryPatch(emptyList(), tags = listOf("updated"), options = opts, expectedRevision = ws.revision)
        session.updateEntry(id, patch)
        assertEquals(KeePassFailureCode.CONFLICT, assertFailsWith<KeePassProviderException> { session.updateEntry(id, patch) }.code)
        session.lock(); session.open(KdbxCredentials(pass))
        assertEquals(opts, session.entry(id).options); assertEquals(original.options, session.entry(id, 0).options)
        assertEquals(listOf("updated"), session.entry(id).tags)
        assertContentEquals(byteArrayOf(5, 9, 1), session.readAttachment(id, "sample.bin"))
        session.lock()
    }
}
