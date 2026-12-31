package com.monicapass.kmp.mdbx

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardOpenOption.*
import java.security.MessageDigest
import java.util.Collections
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.serialization.json.*

/** Implemented with the application's existing vault crypto. No native
 * credential, draft, filename, attachment bytes or unkeyed digest is stored. */
interface NativeMdbxJournalCipher {
    suspend fun seal(scope: String, plaintext: ByteArray): ByteArray
    suspend fun open(scope: String, ciphertext: ByteArray): ByteArray
}

enum class NativeMdbxOperationStatus { PREPARED, EXECUTING, COMMITTED, NOT_APPLIED, UNKNOWN, ACKED }

data class NativeMdbxOperationRecord(
    val id: String,
    val vaultId: String,
    val sourceIdentity: String,
    val branchId: String,
    val frontier: Map<String, String>,
    val proof: String,
    val category: String,
    val subjects: List<String>,
    val recoveryPath: String,
    val owner: String,
    val status: NativeMdbxOperationStatus = NativeMdbxOperationStatus.PREPARED,
    val commitId: String? = null,
    val reviewed: Boolean = false,
) {
    val operationKind get() = "pc-journal-v2:$proof"
    override fun toString() = "NativeMdbxOperationRecord(<redacted>)"
}

/** One source's small encrypted identity journal. The lock file is permanent;
 * every read/transition/cleanup is serialized under the same OS file lock.
 * A missing/corrupt existing record never becomes an empty replacement. */
class NativeMdbxJournal(private val directory: Path, private val cipher: NativeMdbxJournalCipher) {
    internal var directorySyncObserver: ((Path) -> Unit)? = null
    internal var publicationBoundaryObserver: ((String, NativeMdbxOperationRecord) -> Unit)? = null
    internal var cleanupBoundaryObserver: ((String, NativeMdbxOperationRecord) -> Unit)? = null
    private val root = directory.toAbsolutePath().normalize()
    private val scope = "kmp-mdbx-journal-v1:" + digest(root.toString().toByteArray(Charsets.UTF_8))
    // Recovery repeatedly observes the same small journal while a lease is held.
    // The cache is lease-local and its fingerprint includes the encrypted bytes.
    // File metadata alone is insufficient because a replacement can preserve size
    // and timestamp while changing the authenticated record.
    private val decodedCache = mutableMapOf<Path, Pair<ByteArray, NativeMdbxOperationRecord>>()

    suspend fun <T> exclusive(action: suspend Access.() -> T): T = withContext(Dispatchers.IO) {
        var ancestor: Path? = root
        while (ancestor != null && !Files.exists(ancestor, NOFOLLOW_LINKS)) ancestor = ancestor.parent
        checkPath(requireNotNull(ancestor))
        NativeJournalDurability.ensureDirectories(root) { directorySyncObserver?.invoke(it) }
        checkPath(root)
        val lockFile = root.resolve("journal.lock")
        val identity = synchronized(heldIdentities) {
            try { Files.createFile(lockFile) } catch (_: java.nio.file.FileAlreadyExistsException) { }
            checkPath(lockFile)
            val attributes = Files.readAttributes(lockFile, java.nio.file.attribute.BasicFileAttributes::class.java, NOFOLLOW_LINKS)
            check(attributes.isRegularFile)
            val id = attributes.fileKey() ?: if (System.getProperty("os.name").startsWith("Windows")) windowsFileIdentity(lockFile)
                else error("Native journal requires a stable file identity")
            // POSIX closes on ANY duplicate descriptor may release this process's
            // existing advisory lock. Detect hardlink aliases before opening.
            check(heldIdentities.add(id)) { "Native operation journal is in use" }
            id
        }
        try {
            FileChannel.open(lockFile, WRITE, NOFOLLOW_LINKS).use { channel ->
                val lease = try { channel.tryLock() } catch (_: java.nio.channels.OverlappingFileLockException) { null }
                checkNotNull(lease) { "Native operation journal is in use" }
                lease.use {
                    val access = Access()
                    try { withContext(access.context) { access.action() } }
                    finally { access.active = false; decodedCache.clear() }
                }
            }
        } finally {
            synchronized(heldIdentities) { heldIdentities.remove(identity) }
        }
    }

    /** A lease cannot be used outside its structured coroutine scope or after
     * release. Calls within that scope are serialized, including child jobs. */
    inner class Access internal constructor() {
        internal val context = LeaseContext()
        internal var active = true
        private val operations = Mutex()
        private suspend fun <T> checked(block: suspend () -> T): T = operations.withLock {
            check(active && currentCoroutineContext()[LeaseContext] === context) { "Native journal lease expired" }
            block()
        }
        suspend fun records() = checked { this@NativeMdbxJournal.records() }
        suspend fun prepare(record: NativeMdbxOperationRecord) = checked { this@NativeMdbxJournal.prepare(record) }
        suspend fun transition(expected: NativeMdbxOperationRecord, next: NativeMdbxOperationRecord) = checked { this@NativeMdbxJournal.transition(expected, next) }
        suspend fun retainReviewedUnknown(expected: NativeMdbxOperationRecord) = checked { this@NativeMdbxJournal.retainReviewedUnknown(expected) }
        suspend fun acknowledge(id: String, proof: String, commitId: String?) = checked { this@NativeMdbxJournal.acknowledge(id, proof, commitId) }
        suspend fun cleanupAcknowledged(id: String) = checked { this@NativeMdbxJournal.cleanupAcknowledged(id) }
    }

    internal class LeaseContext : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<LeaseContext>
    }

    private suspend fun records(): List<NativeMdbxOperationRecord> {
        checkPath(root)
        val paths = Files.list(root).use { stream -> stream.iterator().asSequence().filter {
            it.fileName.toString().endsWith(".record") || it.fileName.toString().endsWith(".acked")
        }.take(MAX_RECORDS + 1).toList() }.sortedBy { it.fileName.toString() }
        require(paths.size <= MAX_RECORDS)
        val loaded = paths.map { read(it) }.also { require(it.map { record -> record.id }.distinct().size == it.size) }
        decodedCache.keys.retainAll(paths.toSet())
        return loaded
    }

    private suspend fun prepare(record: NativeMdbxOperationRecord) {
        validate(record)
        check(record.status == NativeMdbxOperationStatus.PREPARED && record.commitId == null && !record.reviewed)
        val existing = records()
        check(existing.size < MAX_RECORDS)
        check(existing.none { it.id == record.id })
        check(existing.none { !it.reviewed && it.status in unresolved }) { "Native operation requires review" }
        check(!Files.exists(path(record.id), NOFOLLOW_LINKS))
        publish(record)
    }

    private suspend fun transition(expected: NativeMdbxOperationRecord, next: NativeMdbxOperationRecord) {
        validate(next)
        check(read(path(expected.id)) == expected) { "Native operation record changed" }
        check(next.copy(status = expected.status, commitId = expected.commitId, reviewed = expected.reviewed) == expected)
        val allowed = when (expected.status) {
            NativeMdbxOperationStatus.PREPARED -> setOf(NativeMdbxOperationStatus.EXECUTING, NativeMdbxOperationStatus.NOT_APPLIED)
            NativeMdbxOperationStatus.EXECUTING, NativeMdbxOperationStatus.UNKNOWN -> setOf(NativeMdbxOperationStatus.COMMITTED, NativeMdbxOperationStatus.NOT_APPLIED, NativeMdbxOperationStatus.UNKNOWN)
            NativeMdbxOperationStatus.COMMITTED, NativeMdbxOperationStatus.NOT_APPLIED -> setOf(NativeMdbxOperationStatus.ACKED)
            NativeMdbxOperationStatus.ACKED -> setOf(NativeMdbxOperationStatus.ACKED)
        }
        check(next.status in allowed)
        check(!next.reviewed || expected.reviewed) { "Review requires a separate checked transition" }
        publish(next)
    }

    /** Caller has retired/excluded the old worker and reread exact source and
     * native receipt. This retains UNKNOWN, never acknowledges or replays it. */
    private suspend fun retainReviewedUnknown(expected: NativeMdbxOperationRecord) {
        check(expected.status == NativeMdbxOperationStatus.UNKNOWN)
        check(read(path(expected.id)) == expected)
        publish(expected.copy(reviewed = true))
    }

    private suspend fun acknowledge(id: String, proof: String, commitId: String?) {
        val record = read(path(id))
        check(record.proof == proof && record.commitId == commitId)
        check(record.status in setOf(NativeMdbxOperationStatus.COMMITTED, NativeMdbxOperationStatus.NOT_APPLIED, NativeMdbxOperationStatus.ACKED))
        if (record.status != NativeMdbxOperationStatus.ACKED) transition(record, record.copy(status = NativeMdbxOperationStatus.ACKED))
        cleanupBoundaryObserver?.invoke("ACKED", record.copy(status = NativeMdbxOperationStatus.ACKED))
        cleanupAcknowledged(id)
    }

    private suspend fun cleanupAcknowledged(id: String) {
        val original = path(id)
        val tombstone = root.resolve("$id.acked")
        val record = read(if (Files.exists(original, NOFOLLOW_LINKS)) original else tombstone)
        check(record.status == NativeMdbxOperationStatus.ACKED)
        // Minimal journal has no secret payload/chunks. Pending temp state is
        // removed only after durable ACKED; independent backups are untouched.
        val temporary = root.resolve("$id.next")
        if (Files.exists(temporary, NOFOLLOW_LINKS)) { checkPath(temporary); Files.delete(temporary) }
        NativeJournalDurability.syncDirectory(root)
        cleanupBoundaryObserver?.invoke("CLEANUP", record)
        if (Files.exists(original, NOFOLLOW_LINKS)) NativeJournalDurability.move(original, tombstone)
        Files.delete(tombstone)
        decodedCache.remove(original)
        decodedCache.remove(tombstone)
        NativeJournalDurability.syncDirectory(root)
    }

    private fun path(id: String): Path {
        require(UUID.fromString(id).toString() == id)
        return root.resolve("$id.record")
    }

    private suspend fun read(file: Path): NativeMdbxOperationRecord {
        checkPath(file)
        require(Files.isRegularFile(file, NOFOLLOW_LINKS))
        val id = file.fileName.toString().removeSuffix(".record").removeSuffix(".acked")
        path(id)
        val encoded = boundedRead(file)
        val fingerprint: ByteArray
        val plaintext = try {
            fingerprint = MessageDigest.getInstance("SHA-256").digest(encoded)
            decodedCache[file]?.takeIf { it.first.contentEquals(fingerprint) }?.let { return it.second }
            cipher.open("$scope:$id:identity", encoded)
        } finally { encoded.fill(0) }
        val record = try {
            require(plaintext.size <= MAX_BYTES)
            decode(Json.parseToJsonElement(plaintext.toString(Charsets.UTF_8)).jsonObject).also {
                validate(it); check(it.id == id)
                if (file.toString().endsWith(".acked")) check(it.status == NativeMdbxOperationStatus.ACKED)
            }
        } finally { plaintext.fill(0) }
        decodedCache[file] = fingerprint to record
        return record
    }

    private suspend fun publish(record: NativeMdbxOperationRecord) {
        val target = path(record.id)
        decodedCache.remove(target)
        val plaintext = encode(record).toString().toByteArray(Charsets.UTF_8)
        val encrypted = try { require(plaintext.size <= MAX_BYTES); cipher.seal("$scope:${record.id}:identity", plaintext) } finally { plaintext.fill(0) }
        try {
            require(encrypted.size <= MAX_BYTES)
            val temporary = root.resolve("${record.id}.next")
            if (Files.exists(temporary, NOFOLLOW_LINKS)) checkPath(temporary)
            FileChannel.open(temporary, CREATE, TRUNCATE_EXISTING, WRITE, NOFOLLOW_LINKS).use { channel ->
                val buffer = ByteBuffer.wrap(encrypted)
                while (buffer.hasRemaining()) check(channel.write(buffer) > 0)
                channel.force(true)
            }
            publicationBoundaryObserver?.invoke("FILE_SYNCED", record)
            if (Files.exists(target, NOFOLLOW_LINKS)) checkPath(target)
            // Failure is preserved. No weaker non-atomic replacement fallback.
            NativeJournalDurability.move(temporary, target) {
                publicationBoundaryObserver?.invoke("BEFORE_NAMESPACE_SYNC", record)
            }
            publicationBoundaryObserver?.invoke("PUBLISHED", record)
            val saved = boundedRead(target)
            try { check(saved.contentEquals(encrypted)) } finally { saved.fill(0) }
        } finally { encrypted.fill(0) }
    }

    private fun boundedRead(path: Path): ByteArray = FileChannel.open(path, READ, NOFOLLOW_LINKS).use { channel ->
        val size = channel.size()
        require(size in 1..MAX_BYTES.toLong())
        val bytes = ByteArray(size.toInt())
        try {
            val buffer = ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) check(channel.read(buffer) > 0)
            check(channel.size() == size)
            bytes
        }
        catch (failure: Throwable) { bytes.fill(0); throw failure }
    }

    private fun validate(record: NativeMdbxOperationRecord) {
        path(record.id); UUID.fromString(record.vaultId); UUID.fromString(record.branchId)
        require(record.frontier.size in 1..256 && record.branchId in record.frontier)
        record.frontier.forEach { (id, head) -> UUID.fromString(id); UUID.fromString(head) }
        require(record.sourceIdentity.length in 1..4096 && record.recoveryPath.length in 1..4096 && record.owner.length in 1..256)
        require(record.proof.matches(Regex("[a-f0-9]{64}")))
        require(record.category in setOf("write", "snapshot-create", "snapshot-restore", "snapshot-delete"))
        require(record.subjects.size <= 512); record.subjects.forEach(UUID::fromString)
        record.commitId?.let(UUID::fromString)
        require(record.status != NativeMdbxOperationStatus.COMMITTED || record.commitId != null)
        require(record.status != NativeMdbxOperationStatus.NOT_APPLIED || record.commitId == null)
    }

    private fun encode(r: NativeMdbxOperationRecord) = buildJsonObject {
        put("version", 1); put("id", r.id); put("vault", r.vaultId); put("source", r.sourceIdentity); put("branch", r.branchId)
        put("frontier", JsonObject(r.frontier.mapValues { JsonPrimitive(it.value) }))
        put("proof", r.proof); put("category", r.category); put("subjects", JsonArray(r.subjects.map(::JsonPrimitive)))
        put("recovery", r.recoveryPath); put("owner", r.owner); put("status", r.status.name)
        put("commit", r.commitId?.let(::JsonPrimitive) ?: JsonNull); put("reviewed", r.reviewed)
    }

    private fun decode(j: JsonObject): NativeMdbxOperationRecord {
        require(j.keys == setOf("version","id","vault","source","branch","frontier","proof","category","subjects","recovery","owner","status","commit","reviewed"))
        require(j.getValue("version").jsonPrimitive.int == 1)
        fun value(key: String) = j.getValue(key).jsonPrimitive.content
        return NativeMdbxOperationRecord(value("id"), value("vault"), value("source"), value("branch"),
            Collections.unmodifiableMap(j.getValue("frontier").jsonObject.mapValues { it.value.jsonPrimitive.content }), value("proof"), value("category"),
            Collections.unmodifiableList(j.getValue("subjects").jsonArray.map { it.jsonPrimitive.content }), value("recovery"), value("owner"),
            NativeMdbxOperationStatus.valueOf(value("status")), j.getValue("commit").jsonPrimitive.contentOrNull,
            j.getValue("reviewed").jsonPrimitive.boolean)
    }

    companion object {
        private val heldIdentities = mutableSetOf<Any>()
        private const val MAX_RECORDS = 128
        private const val MAX_BYTES = 64 * 1024
        val unresolved = setOf(NativeMdbxOperationStatus.PREPARED, NativeMdbxOperationStatus.EXECUTING, NativeMdbxOperationStatus.UNKNOWN)
        fun digest(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        private fun checkPath(path: Path) {
            var item: Path? = path
            while (item != null) {
                val attributes = Files.readAttributes(item, java.nio.file.attribute.BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                check(!attributes.isSymbolicLink && !attributes.isOther)
                item = item.parent
            }
        }
    }
}
