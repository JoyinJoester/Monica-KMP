package com.monicapass.kmp.providers.keepass

import app.keemobile.kotpass.cryptography.EncryptedValue
import app.keemobile.kotpass.database.*
import app.keemobile.kotpass.database.header.KdfParameters
import app.keemobile.kotpass.database.modifiers.binaries
import app.keemobile.kotpass.database.modifiers.modifyBinaries
import app.keemobile.kotpass.models.*
import app.keemobile.kotpass.xml.XmlContentParser
import com.monicapass.kmp.exchange.KdbxCredentials
import kotlinx.coroutines.*
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.time.Instant
import java.util.UUID
import okio.ByteString.Companion.toByteString
import kotlin.test.*

class NativeKeePassProviderTest {
    @Test fun scopedLoginInspectionNeverFollowsReferencesOrReadsAnotherRevision() = runTest {
        for (major in listOf(3, 4)) {
            val source = MemorySource(encode(native(major)))
            val session = open(source)
            val initial = session.workspace()
            val root = initial.rootGroupId
            suspend fun add(title: String, password: String) = session.createEntry(root, NativeKeePassEntryPatch(listOf(
                NativeKeePassField("Title", title, false), NativeKeePassField("UserName", "local-$title", true),
                NativeKeePassField("Password", password, true), NativeKeePassField("Notes", "private-$title", true),
                NativeKeePassField("URL", "https://example.org", false),
            )))
            add("A", "short")
            add("B", "short")
            val ws = add("Reference", "{REF:P@T:A}")
            val ids = ws.entries.filter { it.reportEligible }.associate { it.rawTitle to it.id }
            assertEquals(setOf("A", "B", "Reference"), ids.keys)
            val both = setOf(ids.getValue("A"), ids.getValue("B"))
            val onlyA = setOf(ids.getValue("A"))
            val risks = session.passwordRisks(ws.revision, ids.values.toSet())
            assertEquals(both, risks.weak)
            assertEquals(both, risks.reused)
            assertTrue(session.passwordRisks(ws.revision, onlyA).reused.isEmpty())
            assertEquals(onlyA, session.privateMatches(ws.revision, both, "PRIVATE-A", true))
            assertEquals(onlyA, session.privateMatches(ws.revision, both, "local-a", false))
            assertTrue(session.privateMatches(ws.revision, onlyA, "private-B", true).isEmpty())
            code(KeePassFailureCode.CONFLICT) { session.passwordRisks(initial.revision, onlyA) }
            assertEquals(3, source.recoveries.size)
            session.lock()
        }
    }

    @Test fun expiredLoginsAreReportableWithoutMakingThemSearchOrFillCandidates() = runTest {
        for (major in listOf(3, 4)) {
            val session = open(MemorySource(encode(native(major))))
            val initial = session.workspace()
            assertFalse(initial.entries.single().reportEligible) // Custom command URL
            val expiry = "2025-01-01T00:00:00Z"
            val updated = session.createEntry(initial.rootGroupId, NativeKeePassEntryPatch(
                listOf(NativeKeePassField("Title", "Expired", false), NativeKeePassField("URL", "https://example.org", false)),
                options = NativeKeePassEntryOptions(expires = true, expiryUtc = expiry),
            ))
            val login = updated.entries.single { it.rawTitle == "Expired" }
            assertEquals(Instant.parse(expiry).toEpochMilli(), login.expiresAt)
            assertTrue(login.reportEligible)
            assertFalse(login.fillEligible)
            val changed = session.updateEntry(login.id, NativeKeePassEntryPatch(listOf(NativeKeePassField("MonicaItemType", "NOTE", false))))
            assertFalse(changed.entries.single { it.id == login.id }.reportEligible)
            session.lock()
        }
    }

    @Test fun professionalBatchIsOneRevisionAndProtectsTreeHistoryAndReferences() = runTest {
        for (major in listOf(3, 4)) {
            val source = MemorySource(encode(native(major)))
            val session = open(source)
            val initial = session.workspace()
            val root = initial.rootGroupId
            val item = initial.entries.single()
            val tagged = session.applyChange(initial.revision, KeePassChange.Tags(setOf(item.id), listOf("Work", "native"), false))
            assertEquals(1, tagged.entries.single().historyCount)
            assertEquals(listOf("project:internal", "native", "Work"), tagged.entries.single().tags)
            val copied = session.applyChange(tagged.revision, KeePassChange.Transfer(setOf(item.id), emptySet(), root, true))
            val copy = copied.entries.single { it.id != item.id }
            assertEquals(copy.id, session.entry(copy.id, 0).entry.id)
            assertEquals(session.entry(item.id).fields, session.entry(copy.id).fields)
            val ids = setOf(item.id, copy.id)
            val moved = session.applyChange(copied.revision, KeePassChange.Transfer(ids, emptySet(), root, false))
            assertEquals(3, source.writes)
            assertTrue(moved.entries.all { it.groupId == root })
            code(KeePassFailureCode.CONFLICT) { session.applyChange(tagged.revision, KeePassChange.TrimHistory(0)) }
            code(KeePassFailureCode.INVALID_OPERATION) {
                session.applyChange(moved.revision, KeePassChange.Transfer(emptySet(), setOf(item.groupId), item.groupId, false))
            }
            assertEquals(3, source.writes)
            val report = session.inspect(moved.revision)
            assertTrue(report.valid)
            assertEquals(4, report.iconReferences.values.single())
            assertEquals(KeePassBinaryUsage("original.bin", 4L, 4), report.attachments.single())
            val trimmed = session.applyChange(moved.revision, KeePassChange.TrimHistory(0))
            assertTrue(trimmed.entries.all { it.historyCount == 0 })
            assertEquals(2, session.inspect(trimmed.revision).attachments.single().references)
            assertEquals(4, source.recoveries.size)
            assertEquals(ids, open(source).workspace().entries.map { it.id }.toSet())
        }
    }

    @Test fun copiedSubtreesHaveFreshIdentitiesAndCannotBeMovedIntoDescendants() = runTest {
        val source = MemorySource(encode(native()))
        val session = open(source)
        val initial = session.workspace()
        val folder = initial.entries.single().groupId
        val ws = session.createGroup(folder, "Nested")
        val nested = ws.groups.single { it.name == "Nested" }.id
        val action = KeePassChange.Transfer(emptySet(), setOf(folder), nested, false)
        code(KeePassFailureCode.INVALID_OPERATION) { session.applyChange(ws.revision, action) }
        val copied = session.applyChange(ws.revision, action.copy(destination = ws.rootGroupId, copy = true))
        assertEquals(5, copied.groups.map { it.id }.distinct().size)
        assertEquals(2, copied.entries.map { it.id }.distinct().size)
        val other = copied.entries.single { it.groupId != folder }.groupId
        val moved = session.applyChange(copied.revision, action.copy(destination = other))
        assertEquals(other, moved.groups.single { it.id == folder }.parentId)
        assertEquals(folder, moved.groups.single { it.id == nested }.parentId)
    }

    @Test fun iconImportReplaceAndCleanupIncludeHistoricalReferences() = runTest {
        val bytes = ByteArrayOutputStream().also {
            javax.imageio.ImageIO.write(java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_ARGB), "png", it)
        }.toByteArray()
        for (major in listOf(3, 4)) {
            val source = MemorySource(encode(native(major)))
            val session = open(source)
            val ws = session.workspace()
            val used = ws.customIcons.keys.single()
            val original = session.entry(ws.entries.single().id)
            val edited = session.updateEntry(original.entry.id, NativeKeePassEntryPatch(emptyList(), options = original.options.copy(customIconId = null)))
            assertEquals(1, session.inspect(edited.revision).iconReferences[used])
            code(KeePassFailureCode.INVALID_OPERATION) { session.applyChange(edited.revision, KeePassChange.RemoveIcons(setOf(used))) }
            code(KeePassFailureCode.INVALID_OPERATION) { session.applyChange(edited.revision, KeePassChange.Icon(null, "bad", byteArrayOf(1))) }
            val replaced = session.applyChange(edited.revision, KeePassChange.Icon(used, "new.png", bytes))
            assertContentEquals(bytes, session.icon(replaced.revision, used))
            val added = session.applyChange(replaced.revision, KeePassChange.Icon(null, "extra.png", bytes))
            val extra = (added.customIcons.keys - used).single()
            val cleaned = session.applyChange(added.revision, KeePassChange.RemoveIcons(setOf(extra)))
            assertEquals(setOf(used), cleaned.customIcons.keys)
            assertEquals(used, session.entry(original.entry.id, 0).options.customIconId)
        }
    }

    @Test fun filteredResultsCombineRegexTagsFieldsAndExpirationWithoutReturningRecycledItems() {
        val first = NativeKeePassEntry("1", "g", "Work", "Jane", "example.org", false, 0, true,
            tags = listOf("Office", "A"), expiresAt = 1)
        val list = listOf(first, first.copy(id = "2", tags = listOf("A"), expiresAt = null),
            first.copy(id = "3", recycled = true), first.copy(id = "4", searchable = false))
        val filter = KeePassFilter("^ja.e$", KeePassFieldFilter.USERNAME, regex = true, tags = listOf("office", "A"))
        assertEquals(listOf(first), filterKeePassEntries(list, filter))
        assertEquals(2, filterKeePassEntries(list, filter.copy(allTags = false))?.size)
        assertEquals(0, filterKeePassEntries(list, filter.copy(field = KeePassFieldFilter.TITLE))?.size)
        assertEquals(0, filterKeePassEntries(list, filter.copy(expiry = KeePassExpiry.ACTIVE))?.size)
        assertEquals(listOf(first), filterKeePassEntries(list, filter.copy(expiry = KeePassExpiry.EXPIRED)))
        assertNull(filterKeePassEntries(list, filter.copy(query = "[")))
    }

    @Test fun chunkedAttachmentStopsOnLockAndErasesItsTransferBuffer() = runTest {
        val source = MemorySource(encode(native()))
        val session = open(source)
        val id = session.workspace().entries.single().id
        val data = kotlin.random.Random(2).nextBytes(1024 * 1024 + 17)
        val ws = session.addAttachment(id, "big.bin", data)
        var offset = 0
        var buffer: ByteArray? = null
        session.streamAttachment(id, "big.bin", null, ws.revision) { bytes, count ->
            assertTrue(count <= 32768)
            if (buffer != null) assertSame(buffer, bytes)
            buffer = bytes
            assertEquals(-1, java.util.Arrays.mismatch(data, offset, offset + count, bytes, 0, count))
            offset += count
        }
        assertEquals(data.size, offset)
        assertTrue(checkNotNull(buffer).all { it == 0.toByte() })
        var chunks = 0
        code(KeePassFailureCode.LOCKED) {
            session.streamAttachment(id, "big.bin", null, ws.revision) { _, _ -> chunks++; session.lock() }
        }
        assertEquals(1, chunks)
    }

    @Test fun eventBackupVerifiesEncryptedBytesAndRefusesWritesAfterBackupFailure() = runTest {
        val dir = Files.createTempDirectory("kp-automation-")
        val target = dir.resolve("work.kdbx")
        val destination = Files.createDirectory(dir.resolve("backups"))
        val original = encode(native())
        Files.write(target, original)
        val events = mutableListOf<KeePassEvent>()
        val source = JvmLocalKeePassSource(target.toString(), extensions = listOf({ events.add(it) }))
        val session = open(source)
        val ws = session.workspace()
        source.backup = KeePassBackup(destination.toString(), onOpen = true, beforeWrite = true)
        source.trigger(KeePassEvent.OPENED, ws.revision) {}
        source.trigger(KeePassEvent.MANUAL, ws.revision) {}
        val saved = session.createGroup(ws.rootGroupId, "Work")
        assertEquals(listOf(KeePassEvent.OPENED, KeePassEvent.MANUAL, KeePassEvent.BEFORE_WRITE), events)
        val files = Files.list(destination).use { it.toList() }
        assertEquals(3, files.size)
        files.forEach { assertContentEquals(original, Files.readAllBytes(it)) }
        val before = Files.readAllBytes(target)
        source.backup = KeePassBackup(dir.resolve("missing").toString(), beforeWrite = true)
        assertFailsWith<KeePassProviderException> { session.createGroup(saved.rootGroupId, "Blocked") }
        assertContentEquals(before, Files.readAllBytes(target))
        assertEquals(saved.revision, session.workspace().revision)
    }

    @Test fun streamingWriterPreservesMultipleBlocksAndBoundsCompressedAttachmentReads() {
        val bytes = kotlin.random.Random(1).nextBytes(2 * 1024 * 1024 + 17)
        val binary = BinaryData.Uncompressed(true, bytes)
        val compressed = binary.toCompressed()
        assertEquals(bytes.size, compressed.boundedSize(bytes.size))
        val failure = assertFailsWith<KeePassProviderException> { compressed.boundedSize(bytes.size - 1) }
        assertEquals(KeePassFailureCode.RESOURCE_LIMIT, failure.code)
        for (compression in app.keemobile.kotpass.database.header.DatabaseHeader.Compression.entries) {
            val original = native() as KeePassDatabase.Ver4x
            val db = original.copy(header = original.header.copy(compression = compression))
                .modifyBinaries { it + (binary.hash to binary) }
            val reopened = decode(db.encodeNative())
            assertContentEquals(bytes, reopened.binaries.getValue(binary.hash).rawContent)
            assertEquals(firstEntry(original).fields["Password"]?.content, firstEntry(reopened).fields["Password"]?.content)
        }
    }

    @Test fun unchangedAttachmentReplacementKeepsCiphertextAndHistoryUntouched() = runTest {
        val source = MemorySource(encode(native()))
        val session = open(source)
        val workspace = session.workspace()
        val id = workspace.entries.single().id
        val attachment = session.entry(id).attachments.single()
        val before = source.bytes.copyOf()
        session.replaceAttachment(id, attachment.name, attachment.hash, byteArrayOf(1, 3, 7, 9), workspace.revision)
        assertEquals(0, source.writes)
        assertContentEquals(before, source.bytes)
        assertEquals(0, session.entry(id).entry.historyCount)
        session.lock()
    }

    @Test fun lockAndCancellationDuringHistoryRevalidationNeverReachWrite() = runTest {
        for (lock in listOf(true, false)) {
            val source = MemorySource(encode(native()))
            var blocked = false
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val adapter = object : KeePassSource by source {
                override suspend fun read(): KeePassSourceSnapshot {
                    if (blocked) { entered.complete(Unit); release.await() }
                    return source.read()
                }
            }
            val session = open(adapter)
            val id = session.workspace().entries.single().id
            session.updateEntry(id, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "Changed", false))))
            val revision = session.workspace().revision
            blocked = true
            val operation = async(Dispatchers.Default) {
                try { session.restoreHistory(id, 0, revision); null }
                catch (e: KeePassProviderException) { e.code }
                catch (_: CancellationException) { null }
            }
            entered.await()
            if (lock) session.lock() else operation.cancel()
            release.complete(Unit)
            if (lock) assertEquals(KeePassFailureCode.LOCKED, operation.await()) else operation.join()
            assertEquals(1, source.writes)
            session.lock()
        }
    }

    @Test fun reviewedHistoryRestoresNativeMetadataAndDeletesOnlyOriginalIndex() = runTest {
        val source = MemorySource(encode(native()))
        val originalBytes = source.bytes.copyOf()
        val original = firstEntry(decode(source.bytes))
        val id = original.uuid.toString()
        val session = open(source)
        session.updateEntry(id, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "Changed", false))))
        val review = session.entry(id)
        assertEquals(session.workspace().revision, review.sourceRevision)
        assertEquals(listOf(0), review.historyVersions.map { it.index })
        assertEquals(original.fields.size, review.historyVersions.single().fieldCount)
        val preview = session.checkedHistoryEntry(id, 0, review.sourceRevision)
        assertFalse(preview.entry.writable)
        assertEquals(original.fields["Title"]?.content, preview.entry.title)
        session.restoreHistory(id, 0, review.sourceRevision)
        val restored = firstEntry(decode(source.bytes))
        assertEquals(original.customData, restored.customData)
        assertEquals(original.autoType, restored.autoType)
        assertEquals(original.previousParentGroup, restored.previousParentGroup)
        assertEquals(original.qualityCheck, restored.qualityCheck)
        assertEquals(original.binaries, restored.binaries)
        assertEquals(original.fields.map { (k, v) -> Triple(k, v is EntryValue.Encrypted, v.content) },
            restored.fields.map { (k, v) -> Triple(k, v is EntryValue.Encrypted, v.content) })
        assertEquals("Changed", restored.history.last().fields["Title"]?.content)
        assertContentEquals(byteArrayOf(1, 3, 7, 9), session.readAttachment(id, "original.bin"))
        val revision = session.workspace().revision
        code(KeePassFailureCode.CONFLICT) { session.deleteHistory(id, 0, review.sourceRevision) }
        assertEquals(2, source.writes)
        session.deleteHistory(id, 0, revision)
        val deleted = firstEntry(decode(source.bytes))
        assertEquals(restored.times, deleted.times)
        assertEquals(restored.fields.map { (k, v) -> Triple(k, v is EntryValue.Encrypted, v.content) },
            deleted.fields.map { (k, v) -> Triple(k, v is EntryValue.Encrypted, v.content) })
        assertEquals(listOf("Changed"), deleted.history.map { it.fields["Title"]?.content })
        assertContentEquals(originalBytes, source.recoveries.first())
        session.lock()
        code(KeePassFailureCode.LOCKED) { session.restoreHistory(id, 0, revision) }
    }

    @Test fun historyReviewRefusesChangedCiphertextEvenWithSameAdapterRevision() = runTest {
        val source = MemorySource(encode(native()))
        val session = open(source)
        val id = session.workspace().entries.single().id
        session.updateEntry(id, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "Changed", false))))
        val revision = session.workspace().revision
        source.bytes = source.bytes.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        code(KeePassFailureCode.CONFLICT) { session.checkedHistoryEntry(id, 0, revision) }
        code(KeePassFailureCode.CONFLICT) { session.restoreHistory(id, 0, revision) }
        code(KeePassFailureCode.CONFLICT) { session.deleteHistory(id, 0, revision) }
        assertEquals(1, source.writes)
        session.lock()
    }

    @Test fun unchangedProtectedFieldsAndReorderedPatchDoNotWriteOrCreateHistory() = runTest {
        for (major in listOf(3, 4)) {
            val source = MemorySource(encode(native(major)))
            val session = open(source)
            val workspace = session.workspace()
            val id = workspace.entries.single().id
            val before = source.bytes.copyOf()
            val fields = session.entry(id).fields.reversed()
            repeat(2) {
                assertEquals(workspace.revision, session.updateEntry(id, NativeKeePassEntryPatch(fields)).revision)
            }
            assertEquals(0, source.writes)
            assertEquals(0, session.entry(id).entry.historyCount)
            assertContentEquals(before, source.bytes)
            session.lock()
        }
    }

    @Test fun searchSelectionRechecksCiphertextEvenWhenAdapterRevisionIsUnchanged() = runTest {
        val source = MemorySource(encode(native(4)))
        val session = open(source)
        val workspace = session.workspace()
        val id = workspace.entries.first { !it.recycled }.id
        assertEquals(id, session.checkedEntry(id, workspace.revision).entry.id)
        source.bytes = source.bytes.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        code(KeePassFailureCode.CONFLICT) { session.checkedEntry(id, workspace.revision) }
        assertEquals(0, source.writes)
        session.lock()
        code(KeePassFailureCode.LOCKED) { session.checkedEntry(id, workspace.revision) }
    }

    private val password = "synthetic-kdbx-password"
    private val credentials get() = Credentials.from(EncryptedValue.fromString(password))
    private class MemorySource(var bytes: ByteArray, override val writable: Boolean = true) : KeePassSource {
        var version = 0
        var writes = 0
        val recoveries = mutableListOf<ByteArray>()
        override suspend fun read() = KeePassSourceSnapshot(bytes.copyOf(), version.toString())
        override suspend fun write(expectedRevision: String, previousBytes: ByteArray, newBytes: ByteArray, ensureActive: () -> Unit): String {
            if (version.toString() != expectedRevision || !bytes.contentEquals(previousBytes)) failure(KeePassFailureCode.CONFLICT)
            recoveries += previousBytes.copyOf()
            ensureActive()
            writes++
            bytes = newBytes.copyOf()
            return (++version).toString()
        }
        override suspend fun create(newBytes: ByteArray, ensureActive: () -> Unit): String {
            if (bytes.isNotEmpty()) failure(KeePassFailureCode.CONFLICT)
            ensureActive(); bytes = newBytes.copyOf(); return (++version).toString()
        }
    }
    private fun native(major: Int = 4): KeePassDatabase {
        val base: KeePassDatabase = if (major == 3) KeePassDatabase.Ver3x.create("Root", Meta(name = "Synthetic"), credentials)
            else KeePassDatabase.Ver4x.create("Root", Meta(name = "Synthetic"), credentials).let {
                it.copy(header = it.header.copy(kdfParameters = KdfParameters.Aes(6000UL, ByteArray(32) { 7 }.toByteString())))
            }
        val icon = UUID.randomUUID()
        val binary = BinaryData.Uncompressed(true, byteArrayOf(1, 3, 7, 9))
        val entry = Entry(
            uuid = UUID.randomUUID(),
            fields = EntryFields(linkedMapOf(
                "Title" to EntryValue.Plain("Native title"),
                "UserName" to EntryValue.Plain("original-user"),
                "Password" to EntryValue.Encrypted(EncryptedValue.fromString("  secret\r\n \t")),
                "Native plugin field" to EntryValue.Encrypted(EncryptedValue.fromString(" \t ")),
            )),
            customIconUuid = icon, foregroundColor = "#AABBCC", backgroundColor = "#112233", overrideUrl = "cmd://synthetic", tags = listOf("project:internal", "native"),
            binaries = listOf(BinaryReference(binary.hash, "original.bin")),
            autoType = AutoTypeData(enabled = true), customData = mapOf("entry-plugin" to CustomDataValue(" retained ", null)),
            qualityCheck = false,
        )
        val content = base.content.copy(
            meta = base.content.meta.copy(customData = mapOf("plugin" to CustomDataValue(" native metadata ", null)), customIcons = mapOf(icon to CustomIcon(byteArrayOf(6, 8), "native icon", Instant.parse("2026-11-17T00:00:00Z")))),
            group = base.content.group.copy(groups = listOf(Group(UUID.randomUUID(), "Original group", entries = listOf(entry)))),
            deletedObjects = listOf(DeletedObject(UUID.randomUUID(), Instant.parse("2025-01-01T00:00:00Z"))),
        )
        val changed = when (base) {
            is KeePassDatabase.Ver3x -> base.copy(content = content)
            is KeePassDatabase.Ver4x -> base.copy(content = content)
        }
        return changed.modifyBinaries { it + (binary.hash to binary) }
    }
    private fun encode(db: KeePassDatabase, inject: ((String) -> String)? = null): ByteArray {
        val parser = NativeKeePassXmlParser(mutableSetOf())
        val selected = if (inject == null) parser else object : XmlContentParser by parser {
            override fun marshalContent(context: XmlContext.Encode, content: DatabaseContent, pretty: Boolean): String = inject(parser.marshalContent(context, content, pretty))
        }
        return ByteArrayOutputStream().also { db.encode(it, selected) }.toByteArray()
    }
    private fun decode(bytes: ByteArray): KeePassDatabase = KeePassDatabase.decode(bytes.inputStream(), credentials, contentParser = NativeKeePassXmlParser(mutableSetOf()))
    private fun firstEntry(db: KeePassDatabase) = db.content.group.groups.first().entries.single()
    private suspend fun open(source: KeePassSource) = JvmNativeKeePassSession(source).also { it.open(KdbxCredentials(password)) }
    private suspend fun code(expected: KeePassFailureCode, block: suspend () -> Unit) {
        val error = try { block(); fail("Expected provider failure") } catch (e: KeePassProviderException) { e }
        assertEquals(expected, error.code)
    }

    @Test fun nativeV3AndV4EditsRetainMetadataProtectedWhitespaceIconsAutotypeAndBinaries() = runTest {
        for (major in listOf(3, 4)) {
            val originalBytes = encode(native(major))
            val source = MemorySource(originalBytes)
            val baseline = decode(source.bytes)
            val original = firstEntry(baseline)
            val session = open(source)
            assertTrue(session.workspace().writable)
            val result = session.updateEntry(original.uuid.toString(), NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "Changed", false))))
            assertEquals(1, source.writes)
            assertTrue(result.writable)
            val actual = decode(source.bytes)
            val entry = firstEntry(actual)
            assertEquals(original.uuid, entry.uuid)
            assertEquals(original.customData, entry.customData)
            assertEquals(original.autoType, entry.autoType)
            assertEquals(original.customIconUuid, entry.customIconUuid)
            assertEquals(original.foregroundColor, entry.foregroundColor)
            assertEquals(original.backgroundColor, entry.backgroundColor)
            assertEquals(original.overrideUrl, entry.overrideUrl)
            assertEquals(listOf("project:internal", "native"), entry.tags)
            assertEquals("  secret\r\n \t", entry.fields["Password"]?.content)
            assertEquals(" \t ", entry.fields["Native plugin field"]?.content)
            assertIs<EntryValue.Encrypted>(entry.fields["Native plugin field"])
            assertEquals("Native title", entry.history.single().fields["Title"]?.content)
            assertEquals(baseline.content.meta.customIcons, actual.content.meta.customIcons)
            assertEquals(baseline.content.meta.customData, actual.content.meta.customData)
            assertEquals(baseline.content.deletedObjects, actual.content.deletedObjects)
            assertContentEquals(byteArrayOf(1, 3, 7, 9), session.readAttachment(original.uuid.toString(), "original.bin"))
            assertContentEquals(encode(baseline).let { decode(it).binaries.values.first().getContent() }, actual.binaries.values.first().getContent())
            assertContentEquals(originalBytes, source.recoveries.single())
            session.lock()
        }
    }

    @Test fun compositeKeyFileIsRequiredAndNativeCredentialModeIsRetained() = runTest {
        val key = ByteArray(32) { it.toByte() }
        val db = native() as KeePassDatabase.Ver4x
        val originalKey = key.copyOf()
        val composite = db.copy(credentials = Credentials.from(EncryptedValue.fromString(password), key.copyOf()))
        val source = MemorySource(encode(composite))
        val session = JvmNativeKeePassSession(source)
        code(KeePassFailureCode.INVALID_CREDENTIALS) { session.open(KdbxCredentials(password)) }
        code(KeePassFailureCode.INVALID_CREDENTIALS) { session.open(KdbxCredentials(password, ByteArray(32) { 33 })) }
        val workspace = session.open(KdbxCredentials(password, key))
        assertContentEquals(originalKey, key)
        session.updateEntry(workspace.entries.single().id, NativeKeePassEntryPatch(listOf(NativeKeePassField("UserName", "composite", false))))
        val reopened = JvmNativeKeePassSession(source)
        assertEquals("composite", reopened.open(KdbxCredentials(password, key)).entries.single().userName)
        assertEquals("composite", reopened.open(KdbxCredentials(password, key)).entries.single().userName)
        assertContentEquals(originalKey, key)
        code(KeePassFailureCode.INVALID_CREDENTIALS) { reopened.open(KdbxCredentials(password)) }
    }

    @Test fun groupEntryTrashRestoreAttachmentsAndHistoryUseStableNativeIds() = runTest {
        val source = MemorySource(encode(native()))
        val session = open(source)
        val original = session.workspace().entries.single()
        val created = session.createGroup(session.workspace().rootGroupId, "Desktop group")
        val target = created.groups.single { it.name == "Desktop group" }.id
        session.moveEntry(original.id, target)
        session.updateEntry(original.id, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "new title", false))))
        session.addAttachment(original.id, "desktop.txt", "synthetic attachment".toByteArray())
        assertContentEquals("synthetic attachment".toByteArray(), session.readAttachment(original.id, "desktop.txt"))
        session.removeAttachment(original.id, "desktop.txt")
        assertContentEquals("synthetic attachment".toByteArray(), session.readAttachment(original.id, "desktop.txt", 2))
        session.trashEntry(original.id)
        assertTrue(session.workspace().entries.single().recycled)
        session.restoreEntry(original.id)
        assertEquals(target, session.workspace().entries.single().groupId)
        session.restoreHistory(original.id, 0, session.workspace().revision)
        assertEquals("Native title", session.entry(original.id).entry.title)
        session.trashGroup(target)
        assertTrue(session.workspace().groups.single { it.id == target }.recycled)
        session.restoreGroup(target)
        assertFalse(session.workspace().entries.single().recycled)
        session.lock()
        val reopened = open(source)
        assertEquals(original.id, reopened.workspace().entries.single().id)
        assertEquals("Native title", reopened.workspace().entries.single().title)
        assertTrue(source.recoveries.isNotEmpty())
    }

    @Test fun unknownMetadataAndDuplicateFieldsRemainReadOnlyAndDoNotRewriteOriginalBytes() = runTest {
        val injections: List<(String) -> String> = listOf(
            { it.replace("</Entry>", "<PluginPayload>extension</PluginPayload></Entry>") },
            { it.replace("</Meta>", "<MasterKeyChangeForceOnce>True</MasterKeyChangeForceOnce></Meta>") },
            { it.replace("</Entry>", "<String><Key>Title</Key><Value>Duplicate</Value></String></Entry>") },
            { it.replace("</Meta>", "<PluginPayload Protected=\"False\">native extension</PluginPayload></Meta>") },
        )
        for (inject in injections) {
            val bytes = encode(native(), inject)
            val source = MemorySource(bytes)
            val session = open(source)
            assertFalse(session.workspace().writable)
            assertTrue(session.workspace().readOnlyReasons.isNotEmpty())
            code(KeePassFailureCode.READ_ONLY) { session.updateEntry(session.workspace().entries.single().id, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "blocked", false)))) }
            assertEquals(0, source.writes)
            assertContentEquals(bytes, source.bytes)
        }
    }

    @Test fun historyHeavyDatabaseCanExceedHalfAMillionXmlNodesAcrossEntries() = runTest {
        // 3,000 entries x 6 versions x (9 field triples + UUID + Entry) > 500,000 nodes.
        val fields = (1..9).joinToString("") { "<String><Key>Field$it</Key><Value>value$it</Value></String>" }
        val bytes = encode(native()) { template ->
            val extra = buildString {
                repeat(3_000) { index ->
                    val id = java.nio.ByteBuffer.allocate(16).putLong(1L).putLong(index.toLong()).array()
                    val body = "<UUID>" + java.util.Base64.getEncoder().encodeToString(id) + "</UUID>" + fields
                    append("<Entry>").append(body).append("<History>")
                    repeat(5) { append("<Entry>").append(body).append("</Entry>") }
                    append("</History></Entry>")
                }
            }
            template.replaceFirst("</Group>", extra + "</Group>")
        }
        val session = JvmNativeKeePassSession(MemorySource(bytes))
        try {
            val workspace = session.open(KdbxCredentials(password))
            assertTrue(workspace.writable)
            assertEquals(3_001, workspace.entries.size)
            val last = workspace.entries.last()
            assertEquals(5, last.historyCount)
            assertEquals("value9", session.entry(last.id, 4).fields.single { it.name == "Field9" }.value)
        } finally { session.lock() }
    }

    @Test fun deepXmlLimitsAndInvalidFilesAreDistinctFromWrongCredentials() = runTest {
        val deep = encode(native()) { template ->
            template.replace("<Root>", "<Root>" + "<Nested>".repeat(100) + "</Nested>".repeat(100))
        }
        code(KeePassFailureCode.RESOURCE_LIMIT) { open(MemorySource(deep)) }
        code(KeePassFailureCode.INVALID_FORMAT) { open(MemorySource(ByteArray(8))) }
        code(KeePassFailureCode.INVALID_CREDENTIALS) {
            JvmNativeKeePassSession(MemorySource(encode(native()))).open(KdbxCredentials("incorrect"))
        }
    }

    @Test fun highKdfCostsAreRejectedBeforeKeyDerivation() {
        val encoded = encode(native(3))
        // Header transform-rounds is authenticated later; the preflight must reject its cost now.
        var offset = 12
        while (encoded[offset].toInt() != 6) offset += 3 + ((encoded[offset + 1].toInt() and 255) or ((encoded[offset + 2].toInt() and 255) shl 8))
        for (index in 0..7) encoded[offset + 3 + index] = 0x7f
        val error = assertFailsWith<KeePassProviderException> { KeePassCompatibility(encoded) }
        assertEquals(KeePassFailureCode.RESOURCE_LIMIT, error.code)
    }

    @Test fun externalRevisionConflictInvalidatesSessionAndPreservesChangedSource() = runTest {
        val source = MemorySource(encode(native()))
        val session = open(source)
        val id = session.workspace().entries.single().id
        source.version++
        val external = source.bytes.copyOf()
        code(KeePassFailureCode.CONFLICT) { session.updateEntry(id, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "stale", false)))) }
        assertEquals(0, source.writes)
        assertContentEquals(external, source.bytes)
        code(KeePassFailureCode.LOCKED) { session.workspace() }
    }

    @Test fun synchronousLockRejectsLateOpenWithoutPublishingRecords() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val original = encode(native())
        val source = object : KeePassSource {
            override val writable = false
            override suspend fun read(): KeePassSourceSnapshot { started.complete(Unit); release.await(); return KeePassSourceSnapshot(original, "version") }
            override suspend fun write(expectedRevision: String, previousBytes: ByteArray, newBytes: ByteArray, ensureActive: () -> Unit): String = error("No write")
        }
        val session = JvmNativeKeePassSession(source)
        val job = async { runCatching { session.open(KdbxCredentials(password)) } }
        started.await()
        session.lock()
        release.complete(Unit)
        assertEquals(KeePassFailureCode.LOCKED, assertIs<KeePassProviderException>(job.await().exceptionOrNull()).code)
        code(KeePassFailureCode.LOCKED) { session.workspace() }
    }

    @Test fun lockDuringSourceBackupChecksGuardBeforeActualWrite() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val memory = MemorySource(encode(native()))
        val source = object : KeePassSource by memory {
            override suspend fun write(expectedRevision: String, previousBytes: ByteArray, newBytes: ByteArray, ensureActive: () -> Unit): String {
                entered.complete(Unit); release.await()
                return memory.write(expectedRevision, previousBytes, newBytes, ensureActive)
            }
        }
        val session = open(source)
        val id = session.workspace().entries.single().id
        val job = async { runCatching { session.updateEntry(id, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "late", false)))) } }
        entered.await(); session.lock(); release.complete(Unit)
        assertEquals(KeePassFailureCode.LOCKED, assertIs<KeePassProviderException>(job.await().exceptionOrNull()).code)
        assertEquals(0, memory.writes)
    }

    @Test fun groupCyclesAndExistingAttachmentNamesAreRejectedWithoutWriting() = runTest {
        val source = MemorySource(encode(native()))
        val session = open(source)
        val group = session.workspace().groups.single { it.parentId != null }
        val created = session.createGroup(group.id, "Nested")
        val nested = created.groups.single { it.name == "Nested" }
        val before = source.writes
        code(KeePassFailureCode.INVALID_OPERATION) { session.moveGroup(group.id, nested.id) }
        code(KeePassFailureCode.INVALID_OPERATION) { session.addAttachment(session.workspace().entries.single().id, "original.bin", byteArrayOf(1)) }
        assertEquals(before, source.writes)
    }

    @Test fun localFileWritesKeepVerifiedEncryptedRecoveryAndRejectStaleRevisions() = runTest {
        val directory = Files.createTempDirectory("monica-native-kdbx-")
        try {
            val path = directory.resolve("synthetic.kdbx")
            val original = encode(native())
            Files.write(path, original)
            val source = JvmLocalKeePassSource(path.toString())
            val snapshot = source.read()
            val session = open(source)
            session.updateEntry(session.workspace().entries.single().id, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "local", false))))
            val backups = Files.list(directory.resolve(".monica-recovery")).use { it.toList() }
            assertEquals(1, backups.size)
            assertContentEquals(original, Files.readAllBytes(backups.single()))
            assertEquals("local", open(source).workspace().entries.single().title)
            code(KeePassFailureCode.CONFLICT) { source.write(snapshot.revision, original, original) {} }
        } finally { directory.toFile().deleteRecursively() }
    }

    @Test fun createRefusesExistingLocalFileAndCompositeNewDatabaseReopens() = runTest {
        val directory = Files.createTempDirectory("monica-create-kdbx-")
        try {
            val source = JvmLocalKeePassSource(directory.resolve("new.kdbx").toString())
            val key = ByteArray(32) { 19 }
            val originalKey = key.copyOf()
            val session = JvmNativeKeePassSession(source)
            val workspace = session.create("New native", KdbxCredentials(password, key))
            assertEquals("New native", workspace.name)
            session.createEntry(workspace.rootGroupId, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "Created", false), NativeKeePassField("Password", "native password", true))))
            val reopened = JvmNativeKeePassSession(source)
            assertEquals("Created", reopened.open(KdbxCredentials(password, key)).entries.single().title)
            assertContentEquals(originalKey, key)
            code(KeePassFailureCode.CONFLICT) { reopened.create("Existing", KdbxCredentials(password)) }
        } finally { directory.toFile().deleteRecursively() }
    }

    @Test fun keyFileOnlyOpenAndSaveNeverMutatesReusableRawKeyFile() = runTest {
        val key = ByteArray(32) { (it + 10).toByte() }
        val expected = key.copyOf()
        val base = native() as KeePassDatabase.Ver4x
        val source = MemorySource(encode(base.copy(credentials = Credentials.from(key.copyOf()))))
        val session = JvmNativeKeePassSession(source)
        val workspace = session.open(KdbxCredentials(keyFileBytes = key))
        assertContentEquals(expected, key)
        session.updateEntry(workspace.entries.single().id, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "key-only", false))))
        session.lock()
        assertEquals("key-only", session.open(KdbxCredentials(keyFileBytes = key)).entries.single().title)
        assertContentEquals(expected, key)
        code(KeePassFailureCode.INVALID_CREDENTIALS) { session.open(KdbxCredentials(password)) }
    }

    @Test fun localSaveRejectsHardLinkContentChangeEvenWithRestoredMtimeAndSize() = runTest {
        val directory = Files.createTempDirectory("monica-kdbx-hardlink-")
        try {
            val target = directory.resolve("source.kdbx")
            val alias = directory.resolve("alias.kdbx")
            val original = encode(native())
            Files.write(target, original)
            Files.createLink(alias, target)
            val source = JvmLocalKeePassSource(target.toString())
            val snapshot = source.read()
            val modified = original.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
            val timestamp = Files.getLastModifiedTime(target)
            Files.write(alias, modified)
            Files.setLastModifiedTime(alias, timestamp)
            code(KeePassFailureCode.CONFLICT) { source.write(snapshot.revision, original, original) {} }
            assertContentEquals(modified, Files.readAllBytes(target))
            assertContentEquals(modified, Files.readAllBytes(alias))
            assertFalse(Files.exists(directory.resolve(".monica-recovery")))
        } finally { directory.toFile().deleteRecursively() }
    }

    @Test fun targetReplacedDuringSaveGuardIsPreservedAndPreparedRecoveryRemainsValid() = runTest {
        val directory = Files.createTempDirectory("monica-kdbx-swap-")
        try {
            val target = directory.resolve("source.kdbx")
            val replacement = directory.resolve("external.kdbx")
            val original = encode(native())
            val external = encode(native())
            Files.write(target, original)
            Files.write(replacement, external)
            val source = JvmLocalKeePassSource(target.toString())
            val snapshot = source.read()
            var guards = 0
            code(KeePassFailureCode.CONFLICT) {
                source.write(snapshot.revision, original, original) {
                    if (++guards == 1) Files.move(replacement, target, java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                }
            }
            assertContentEquals(external, Files.readAllBytes(target))
            val backups = Files.list(directory.resolve(".monica-recovery")).use { it.toList() }
            assertEquals(1, backups.size)
            assertContentEquals(original, Files.readAllBytes(backups.single()))
            assertFalse(Files.list(directory).use { stream -> stream.anyMatch { it.fileName.toString().endsWith(".tmp") } })
        } finally { directory.toFile().deleteRecursively() }
    }

    @Test fun localWriteGuardCancellationLeavesOriginalAndVerifiedRecovery() = runTest {
        val directory = Files.createTempDirectory("monica-kdbx-cancel-")
        try {
            val target = directory.resolve("source.kdbx")
            val original = encode(native())
            Files.write(target, original)
            val source = JvmLocalKeePassSource(target.toString())
            val snapshot = source.read()
            try {
                source.write(snapshot.revision, original, original) { throw CancellationException("synthetic cancellation") }
                fail("Expected cancellation")
            } catch (_: CancellationException) { }
            assertContentEquals(original, Files.readAllBytes(target))
            val backups = Files.list(directory.resolve(".monica-recovery")).use { it.toList() }
            assertContentEquals(original, Files.readAllBytes(backups.single()))
        } finally { directory.toFile().deleteRecursively() }
    }

    @Test fun localSourceRejectsRealWindowsDirectoryJunctionOrSymbolicLink() = runTest {
        val directory = Files.createTempDirectory("monica-kdbx-reparse-")
        val alias = directory.resolve("junction")
        try {
            val outside = Files.createDirectory(directory.resolve("separate"))
            val target = outside.resolve("source.kdbx")
            val original = encode(native())
            Files.write(target, original)
            if (System.getProperty("os.name").startsWith("Windows", true)) {
                val process = ProcessBuilder("cmd.exe", "/c", "mklink", "/J", alias.toString(), outside.toString()).redirectErrorStream(true).start()
                process.inputStream.readBytes()
                assertEquals(0, process.waitFor(), "Synthetic NTFS junction must be created for this test")
            } else Files.createSymbolicLink(alias, outside)
            val source = JvmLocalKeePassSource(alias.resolve("source.kdbx").toString())
            code(KeePassFailureCode.INVALID_OPERATION) { source.read() }
            code(KeePassFailureCode.INVALID_OPERATION) { source.create(original) {} }
            assertContentEquals(original, Files.readAllBytes(target))
        } finally {
            Files.deleteIfExists(alias)
            directory.toFile().deleteRecursively()
        }
    }

    @Test fun sourceOpenAndCreateFailuresRetainOriginalAdapterExceptionIdentity() = runTest {
        class SyntheticTlsOrAuthFailure : Exception("synthetic source classification")
        val failure = SyntheticTlsOrAuthFailure()
        val source = object : KeePassSource {
            override val writable = true
            override suspend fun read(): KeePassSourceSnapshot = throw failure
            override suspend fun create(newBytes: ByteArray, ensureActive: () -> Unit): String = throw failure
            override suspend fun write(expectedRevision: String, previousBytes: ByteArray, newBytes: ByteArray, ensureActive: () -> Unit): String = throw failure
        }
        val session = JvmNativeKeePassSession(source)
        val openError = runCatching { session.open(KdbxCredentials(password)) }.exceptionOrNull()
        assertIs<SyntheticTlsOrAuthFailure>(openError)
        // Coroutine stack recovery may copy an exception but retains its original cause.
        assertTrue(generateSequence<Throwable>(openError) { it.cause }.any { it === failure })
        code(KeePassFailureCode.LOCKED) { session.workspace() }
        val createError = runCatching { session.create("Synthetic", KdbxCredentials(password)) }.exceptionOrNull()
        assertIs<SyntheticTlsOrAuthFailure>(createError)
        assertTrue(generateSequence<Throwable>(createError) { it.cause }.any { it === failure })
        code(KeePassFailureCode.LOCKED) { session.workspace() }
    }

    @Test fun nativeFormatFailuresRemainTypedSeparatelyFromSourceFailures() = runTest {
        val source = MemorySource(ByteArray(16) { 44 })
        code(KeePassFailureCode.INVALID_FORMAT) { JvmNativeKeePassSession(source).open(KdbxCredentials(password)) }
    }
}
