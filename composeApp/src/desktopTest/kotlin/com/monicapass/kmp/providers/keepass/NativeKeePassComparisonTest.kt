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
import java.nio.file.Files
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

    @Test fun versionThreeKeepsItsFormatAndRejectsArgonBeforeWriting() = runTest {
        val original = KeePassDatabase.Ver3x.create("Root", Meta(name = "Synthetic"), auth(pass))
        val dir = Files.createTempDirectory("kp-security-v3-")
        val path = Files.write(dir.resolve("v3.kdbx"), encode(original))
        val session = JvmNativeKeePassSession(JvmLocalKeePassSource(path.toString()))
        val ws = session.open(KdbxCredentials(pass))
        val security = assertNotNull(ws.security)
        val settings = security.copy(rounds = 8000, cipher = KeePassCipher.TWOFISH)
        assertEquals(3, settings.version)
        assertFailsWith<KeePassProviderException> {
            session.updateSecurity(ws.revision, KdbxCredentials(pass), null,
                settings.copy(kdf = KeePassKdf.ARGON_ID, memoryBytes = 1048576, parallelism = 1, rounds = 2))
        }
        session.updateSecurity(ws.revision, KdbxCredentials(pass), KdbxCredentials(resultPass), settings)
        session.lock()
        assertEquals(settings, session.open(KdbxCredentials(resultPass)).security)
        session.lock()
    }

    @Test fun peerCommitFollowedByLocalBackupFailureReportsUncertaintyAndPreservesBothCopies() = runTest {
        val dir = Files.createTempDirectory("kp-sync-interrupted-")
        val a = dir.resolve("current.kdbx")
        val b = Files.createDirectory(dir.resolve("peer")).resolve("other.kdbx")
        val base = db()
        val first = encode(base)
        val second = encode(base.modifyContent { copy(group = group.copy(name = "Remote")) })
        Files.write(a, first)
        Files.write(b, second)
        val session = JvmNativeKeePassSession(JvmLocalKeePassSource(a.toString()))
        val ws = session.open(KdbxCredentials(pass))
        val review = compareNativeKeePass(session, ws.revision, "A", JvmLocalKeePassSource(b.toString()), "B", KdbxCredentials(pass))
        // Block only the second file's recovery directory, after the review was built.
        Files.createFile(dir.resolve(".monica-recovery"))
        val choices = review.plan.rows.associate { it.id to (it.defaultChoice ?: CompareChoice.LEFT) }
        assertEquals(KeePassFailureCode.WRITE_UNCERTAIN, assertFailsWith<KeePassProviderException> { review.synchronize(choices) }.code)
        assertContentEquals(first, Files.readAllBytes(a))
        assertContentEquals(second, Files.list(b.parent.resolve(".monica-recovery")).use { Files.readAllBytes(it.findFirst().get()) })
        assertEquals(KeePassFailureCode.CONFLICT, assertFailsWith<KeePassProviderException> { review.synchronize(choices) }.code)
        review.close()
        session.lock()
    }

    @Test fun localSecurityReauthenticatesAndRoundTripsCompositeAndStandaloneKeys() = runTest {
        val dir = Files.createTempDirectory("kp-security-")
        val path = Files.write(dir.resolve("fixture.kdbx"), encode(db()))
        val source = JvmLocalKeePassSource(path.toString())
        val session = JvmNativeKeePassSession(source)
        val original = session.open(KdbxCredentials(pass))
        val before = Files.readAllBytes(path)
        val initial = assertNotNull(original.security)
        val updated = initial.copy(cipher = KeePassCipher.CHACHA, kdf = KeePassKdf.ARGON_ID,
            rounds = 2, parallelism = 2, memoryBytes = 4L * 1024 * 1024)
        val file = ByteArray(32) { it.toByte() }
        val composite = KdbxCredentials(resultPass, file)
        assertEquals(KeePassFailureCode.INVALID_CREDENTIALS, assertFailsWith<KeePassProviderException> {
            session.updateSecurity(original.revision, KdbxCredentials("wrong"), composite, updated)
        }.code)
        assertFailsWith<KeePassProviderException> {
            session.updateSecurity(original.revision, KdbxCredentials(pass), composite, updated.copy(rounds = 33))
        }
        assertContentEquals(before, Files.readAllBytes(path))
        val after = session.updateSecurity(original.revision, KdbxCredentials(pass), composite, updated)
        assertEquals(updated.copy(hasKeyFile = true), after.security)
        assertContentEquals(before, Files.list(dir.resolve(".monica-recovery")).use { Files.readAllBytes(it.findFirst().get()) })
        session.lock()
        for (wrong in listOf(KdbxCredentials(pass), KdbxCredentials(resultPass), KdbxCredentials(resultPass, ByteArray(32)))) {
            assertFailsWith<KeePassProviderException> { session.open(wrong) }
        }
        val ws = session.open(composite)
        assertContentEquals(byteArrayOf(5, 9, 1), session.readAttachment(ws.entries.single().id, "sample.bin"))
        val alone = KdbxCredentials(keyFileBytes = file)
        session.updateSecurity(ws.revision, composite, alone, updated.copy(kdf = KeePassKdf.ARGON_D, cipher = KeePassCipher.TWOFISH))
        session.lock()
        val keyOnly = session.open(alone)
        assertFalse(assertNotNull(keyOnly.security).hasPassword)
        session.updateSecurity(keyOnly.revision, alone, KdbxCredentials(pass), initial)
        session.lock()
        assertEquals(initial, session.open(KdbxCredentials(pass)).security)
        session.lock()
    }

    @Test fun reviewedSyncKeepsKeysAndUnionsBothSidesWithHistoryAndBackups() = runTest {
        val dir = Files.createTempDirectory("kp-sync-")
        val base = db() as KeePassDatabase.Ver4x
        val left = Files.write(dir.resolve("a.kdbx"), encode(base))
        val right = Files.write(dir.resolve("b.kdbx"), encode(base.copy(credentials = auth(resultPass))))
        val session = JvmNativeKeePassSession(JvmLocalKeePassSource(left.toString()))
        val peer = JvmLocalKeePassSource(right.toString())
        val other = JvmNativeKeePassSession(peer)
        val a = session.open(KdbxCredentials(pass))
        val b = other.open(KdbxCredentials(resultPass))
        fun title(text: String) = NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", text, false)))
        val ws = session.createEntry(a.rootGroupId, title("only here"))
        other.createEntry(b.rootGroupId, title("only there"))
        other.updateEntry(b.entries.single().id, title("reviewed"))
        other.lock()
        suspend fun review() = compareNativeKeePass(session, ws.revision, "A", peer, "B", KdbxCredentials(resultPass))
        val stale = review()
        val leftBefore = Files.readAllBytes(left)
        val rightBefore = Files.readAllBytes(right)
        Files.write(right, rightBefore + 1.toByte())
        assertEquals(KeePassFailureCode.CONFLICT, assertFailsWith<KeePassProviderException> {
            stale.synchronize(stale.plan.rows.associate { it.id to (it.defaultChoice ?: CompareChoice.LEFT) })
        }.code)
        stale.close()
        assertContentEquals(leftBefore, Files.readAllBytes(left))
        Files.write(right, rightBefore)
        val review = review()
        assertTrue(review.canSynchronize)
        assertFailsWith<IllegalArgumentException> { review.synchronize(emptyMap()) }
        val choices = review.plan.rows.associate { it.id to (it.defaultChoice ?: CompareChoice.RIGHT) }
        val result = review.synchronize(choices)
        review.close()
        assertEquals(setOf("only here", "only there", "reviewed"), result.entries.map { it.title }.toSet())
        val id = b.entries.single().id
        assertTrue(result.entries.single { it.id == id }.historyCount > 0)
        assertContentEquals(byteArrayOf(5, 9, 1), session.readAttachment(id, "sample.bin"))
        val reopened = other.open(KdbxCredentials(resultPass))
        assertEquals(result.entries, reopened.entries)
        assertContentEquals(byteArrayOf(5, 9, 1), other.readAttachment(id, "sample.bin"))
        val backups = Files.list(dir.resolve(".monica-recovery")).use { stream -> stream.map { Files.readAllBytes(it) }.toList() }
        assertTrue(backups.any { it.contentEquals(leftBefore) } && backups.any { it.contentEquals(rightBefore) })
        session.lock(); other.lock()
        assertEquals(result.entries, session.open(KdbxCredentials(pass)).entries)
        session.lock()
    }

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
