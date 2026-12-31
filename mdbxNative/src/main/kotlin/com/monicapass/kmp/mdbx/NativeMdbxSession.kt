package com.monicapass.kmp.mdbx

import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import uniffi.mdbx_ffi.*
import kotlinx.serialization.json.*

enum class NativeMdbxFailure { LOCKED, CHANGED, MIGRATION_REQUIRED, UNSUPPORTED, POLICY, INVALID_PATH, RECOVERY, UNCERTAIN }
class NativeMdbxException(val reason: NativeMdbxFailure) : Exception(reason.name)

/** Immutable causal revision. Generated UniFFI records are mutable and never escape through it. */
class NativeMdbxRevision internal constructor(
    internal val owner: Any,
    internal val generation: Long,
    val vaultId: String,
    branches: List<MdbxBranchInfo>,
    val writeAllowed: Boolean = true,
) {
    private val saved = branches.map { it.copy() }
    /** Stable across reopening the same vault; names/titles and secrets are excluded. */
    val frontierProof: String by lazy {
        val vector = buildJsonArray {
            add(vaultId); for (branch in saved.sortedBy { it.branchId }) add(buildJsonArray { add(branch.branchId); add(branch.headCommitId) })
        }.toString()
        java.security.MessageDigest.getInstance("SHA-256").digest(vector.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
    internal fun branches() = saved.map { it.copy() }
    internal fun matches(branches: List<MdbxBranchInfo>) =
        saved.map { it.branchId to it.headCommitId }.toMap() == branches.map { it.branchId to it.headCommitId }.toMap()
    override fun toString() = "NativeMdbxRevision(<redacted>)"
}

data class NativeMdbxCollection(val id: String, val title: String, val parentId: String?, val deleted: Boolean, val writeAllowed: Boolean = true) {
    override fun toString() = "NativeMdbxCollection(<redacted>)"
}
data class NativeMdbxObject(val id: String, val collectionId: String, val type: String, val title: String,
    val schemaVersion: UInt, val head: String, val deleted: Boolean, val writeAllowed: Boolean = true) {
    override fun toString() = "NativeMdbxObject(<redacted>)"
}
data class NativeMdbxPage<T>(val items: List<T>, val cursor: String?, val revision: NativeMdbxRevision)
data class NativeMdbxTokenSummary(val item: NativeMdbxObject, val favorite: Boolean)
data class NativeMdbxAttachment(val id: String, val entryId: String, val collectionId: String, val name: String,
    val mimeType: String?, val size: ULong, val sha256: String)
data class NativeMdbxCommit(val id: String, val createdAt: String, val deviceId: String, val kind: String,
    val changes: List<NativeMdbxCommitChange>)
data class NativeMdbxCommitChange(val objectType: String, val objectId: String, val action: String, val fields: List<String>)
data class NativeMdbxSnapshot(val id: String, val name: String, val time: String, val bytes: ULong, val automatic: Boolean, val intact: Boolean)
data class NativeMdbxSnapshotNode(val id: String, val parentId: String?, val name: String, val path: String, val type: String, val status: String)
data class NativeMdbxSnapshotPreview(val id: String, val current: List<NativeMdbxSnapshotNode>, val saved: List<NativeMdbxSnapshotNode>)
enum class NativeMdbxSnapshotAction(val wire: String) { CREATE("create"), RESTORE("restore"), DELETE("delete") }
class NativeMdbxDisclosure internal constructor(val item: NativeMdbxObject, val payload: String,
    val attachments: List<NativeMdbxAttachment>) {
    override fun toString() = "NativeMdbxDisclosure(<redacted>)"
}
data class NativeMdbxWriteReceipt(val revision: NativeMdbxRevision, val recoveryPath: String, val commitId: String,
    val operationId: String? = null, val proof: String? = null, val noOp: Boolean = false) {
    override fun toString() = "NativeMdbxWriteReceipt(<redacted>)"
}

/** Native handles only; no mirrored plaintext vault, retained password, or implicit migration.
 * Call lock() on foreground loss. Revocation is synchronous; native handle retirement runs off UI.
 * A native transaction already entered before lock may finish; its result cannot be published.
 */
class NativeMdbxSession(path: Path, private val deviceId: String, private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val portableCredential: ((String, Boolean) -> String)? = null, private val journalFactory: ((String) -> NativeMdbxJournal)? = null, private val recoveryReader: Boolean = false,
    private val allowSealedUpgrade: Boolean = true) {
    private class Opened(val vault: MdbxVault, val identity: Any, val vaultId: String)
    private val target = path.toAbsolutePath().normalize()
    private val mutex = Mutex()
    private val publication = Any()
    private val generation = AtomicLong()
    private val owner = Any()
    private val retiredHandles = mutableListOf<Opened>()
    @Volatile private var opened: Opened? = null
    private var journalFailure = false
    private data class NewActionPermit(val revision: NativeMdbxRevision, val operations: Map<String, String>)
    @Volatile private var newActionPermit: NewActionPermit? = null
    internal var operationBoundaryObserver: ((String, NativeMdbxOperationRecord) -> Unit)? = null
    private val device get() = MdbxDeviceContext(MdbxDeviceAssurance.STANDARD, false, false, false)

    fun lock() {
        synchronized(publication) {
            newActionPermit = null
            generation.incrementAndGet()
            opened?.let(retiredHandles::add); opened = null
        }
        retirement.launch { drainRetired() }
    }

    private suspend fun drainRetired() = mutex.withLock {
        val retired = synchronized(publication) { retiredHandles.toList().also { retiredHandles.clear() } }
        retired.forEach { it.vault.close() }
    }

    /** Waits only for this session's handles, useful when closing a workspace or deleting test fixtures. */
    suspend fun close() {
        lock()
        withContext(NonCancellable + dispatcher) { drainRetired() }
    }

    suspend fun open(password: String, key: ByteArray? = null, downloadedDigest: String? = null): NativeMdbxRevision = initialize(password, key, false, false, downloadedDigest)
    suspend fun create(password: String, key: ByteArray? = null, glitter: Boolean = false): NativeMdbxRevision =
        initialize(password, key, true, glitter)

    private suspend fun initialize(password: String, key: ByteArray?, create: Boolean, glitter: Boolean, downloadedDigest: String? = null): NativeMdbxRevision {
        val token = synchronized(publication) {
            opened?.let(retiredHandles::add); opened = null
            generation.incrementAndGet()
        }
        retirement.launch { drainRetired() }
        val keyCopy = key?.copyOf()
        try {
            return withContext(dispatcher) {
                mutex.withLock {
                    val context = currentCoroutineContext()
                    fun guard() { context.ensureActive(); checkGeneration(token) }
                    guard(); confirmedTerminalIdentities.clear(); MdbxNativeRuntime.ensureLoaded(); checkPath(target.parent)
                    if (create) {
                        if (glitter && !MdbxNativeRuntime.allowGlitter) fail(NativeMdbxFailure.UNSUPPORTED)
                        if (Files.exists(target, NOFOLLOW_LINKS)) fail(NativeMdbxFailure.CHANGED)
                        require(password.isNotEmpty() && (!glitter || keyCopy != null && keyCopy.isNotEmpty()))
                    } else {
                        checkPath(target)
                        identity() // Reject hardlinked SQLite paths before opening a separate WAL.
                        val migration = inspectVaultMigration(target.toString())
                        if (!migration.initialized || migration.unknownCriticalExtensions) fail(NativeMdbxFailure.UNSUPPORTED)
                        if (migration.requiresUpgrade && (!allowSealedUpgrade || recoveryReader || downloadedDigest != null ||
                                migration.formatVersion != "MDBX-2" || migration.schemaVersion !in setOf(16u, 17u)))
                            fail(NativeMdbxFailure.MIGRATION_REQUIRED)
                        if (!kmpAllowsOpen(target.toString(), migration.requiresUpgrade, MdbxNativeRuntime.allowGlitter))
                            fail(NativeMdbxFailure.UNSUPPORTED)
                    }
                    val before = if (create) null else identity()
                    if (downloadedDigest != null) {
                        require(!create && downloadedDigest.matches(Regex("[0-9a-f]{64}")) && Files.size(target) in 1..(128L*1024*1024))
                        require(listOf("-wal", "-shm", "-journal").none { Files.exists(target.resolveSibling(target.fileName.toString() + it), NOFOLLOW_LINKS) })
                        val digest = java.security.MessageDigest.getInstance("SHA-256")
                        Files.newInputStream(target, NOFOLLOW_LINKS).use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) { val n = input.read(buffer); if (n == -1) break; guard(); digest.update(buffer, 0, n) }
                        }
                        require(digest.digest().joinToString("") { "%02x".format(it) } == downloadedDigest && identity() == before)
                    }
                    guard()
                    val vault = when {
                        recoveryReader -> {
                            require(!create && journalFactory == null && downloadedDigest == null)
                            openVaultRecoveryReader(target.toString(), password, keyCopy, device)
                        }
                        create && keyCopy != null -> createVaultWithPasswordSecurityKey(target.toString(), password, keyCopy, deviceId,
                            if (glitter) MdbxTigaMode.GLITTER else MdbxTigaMode.MULTI, device)
                        create -> createVault(target.toString(), password, deviceId)
                        keyCopy != null && password.isNotEmpty() -> openVaultWithPasswordSecurityKeyAndDeviceContext(target.toString(), password, keyCopy, deviceId, device)
                        keyCopy != null -> openVaultWithSecurityKey(target.toString(), keyCopy, deviceId)
                        else -> openVault(target.toString(), password, deviceId)
                    }
                    var retained = false
                    try {
                        guard()
                        val after = identity()
                        if (before != null && before != after) fail(NativeMdbxFailure.CHANGED)
                        val next = Opened(vault, after, vault.info().vaultId)
                        journalFailure = false
                        if (journalFactory != null) try {
                            journal(next).exclusive { recover(next) }; guard()
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { journalFailure = true }
                        val result = revision(next, token)
                        synchronized(publication) { guard(); opened = next; retained = true }
                        result
                    } finally { if (!retained) vault.close() }
                }
            }
        } catch (cancelled: CancellationException) {
            synchronized(publication) { if (generation.get() == token) lock() }
            throw cancelled
        } finally { keyCopy?.fill(0) }
    }

    suspend fun collections(cursor: String? = null, expected: NativeMdbxRevision? = null, deleted: Boolean = false): NativeMdbxPage<NativeMdbxCollection> =
        read(expected) { current, revision ->
            val page = if (deleted) current.vault.listDeletedCollectionSummaries(100u, cursor) else current.vault.listCollectionSummaries(100u, cursor)
            val writable = writePreviews(current.vault, page.items.map { MdbxTigaScope(MdbxTigaScopeType.PROJECT, it.collectionId) })
            NativeMdbxPage(page.items.mapIndexed { index, it -> NativeMdbxCollection(it.collectionId, it.title, it.groupId, it.deleted, writable[index]) }, page.nextCursor, revision)
        }

    suspend fun objects(collectionId: String, expected: NativeMdbxRevision, cursor: String? = null, deleted: Boolean = false): NativeMdbxPage<NativeMdbxObject> =
        read(expected) { current, revision ->
            val page = if (deleted) current.vault.listDeletedObjectSummaries(collectionId, null, 100u, cursor)
                else current.vault.listObjectSummaries(collectionId, null, 100u, cursor)
            objectPage(current.vault, page, revision)
        }

    suspend fun searchObjects(
        expected: NativeMdbxRevision, query: String, collectionId: String, type: String? = null,
        deleted: Boolean = false, cursor: String? = null,
    ): NativeMdbxPage<NativeMdbxObject> {
        require(query.isNotEmpty() && query.codePointCount(0, query.length) <= 256)
        var next = cursor
        val seen = hashSetOf<String>()
        while (true) {
            next?.let { if (!seen.add(it)) fail(NativeMdbxFailure.CHANGED) }
            val page = read(expected) { current, revision ->
                val matches = current.vault.searchObjectSummaries(query, collectionId, type, deleted, next)
                objectPage(current.vault, matches, revision)
            }
            if (page.items.isNotEmpty() || page.cursor == null) return page
            next = page.cursor
        }
    }

    private fun objectPage(vault: MdbxVault, page: MdbxObjectSummaryPage, revision: NativeMdbxRevision): NativeMdbxPage<NativeMdbxObject> {
        val writable = writePreviews(vault, page.items.map { MdbxTigaScope(MdbxTigaScopeType.ENTRY, it.objectId) })
        return NativeMdbxPage(page.items.mapIndexed { index, item -> summary(item, writable[index]) }, page.nextCursor, revision)
    }

    suspend fun objectSummary(id: String, expected: NativeMdbxRevision): NativeMdbxObject = read(expected) { current, _ ->
        summary(current.vault, current.vault.getObjectSummary(id) ?: fail(NativeMdbxFailure.CHANGED))
    }

    /** Copy is a separate native capability from displaying an already revealed value. */
    suspend fun clipboardTtlMillis(id: String, expected: NativeMdbxRevision): Long = read(expected) { current, _ ->
        val decision = current.vault.authorizeTigaOperation(MdbxTigaScope(MdbxTigaScopeType.ENTRY, id),
            MdbxTigaOperation.COPY_SECRET, device)
        if (decision.outcome !in setOf(MdbxAuthorizationOutcome.ALLOW, MdbxAuthorizationOutcome.ALLOW_WITH_CONSTRAINTS) ||
            decision.constraints.any { it.kind != MdbxAuthorizationConstraintKind.CLEAR_CLIPBOARD_AFTER_SECONDS })
            fail(NativeMdbxFailure.POLICY)
        val ttl = decision.constraints.singleOrNull()?.seconds ?: fail(NativeMdbxFailure.POLICY)
        if (ttl == 0u) fail(NativeMdbxFailure.POLICY)
        ttl.toLong() * 1000
    }

    suspend fun reveal(id: String, expected: NativeMdbxRevision, forExport: Boolean = false): NativeMdbxDisclosure =
        read(expected) { current, _ -> revealOpened(current, id, forExport) }

    /** Reveals a bounded batch under one session lock and one revision check.
     * Payloads are still authorized individually and are never persisted. */
    suspend fun revealBatch(ids: List<String>, expected: NativeMdbxRevision, forExport: Boolean = false): List<NativeMdbxDisclosure> {
        val saved = ids.toList()
        require(saved.size in 1..16 && saved.toSet().size == saved.size)
        return read(expected) { current, _ ->
            summaries(current.vault, saved).map { item -> revealOpened(current, item.id, forExport, item) }
        }
    }

    private fun revealOpened(current: Opened, id: String, forExport: Boolean, reviewed: NativeMdbxObject? = null): NativeMdbxDisclosure {
        if (forExport) {
            val authorization = current.vault.authorizeTigaOperation(MdbxTigaScope(MdbxTigaScopeType.ENTRY, id), MdbxTigaOperation.EXPORT_DATA, device)
            if (authorization.outcome !in setOf(MdbxAuthorizationOutcome.ALLOW, MdbxAuthorizationOutcome.ALLOW_WITH_CONSTRAINTS) ||
                authorization.constraints.isNotEmpty()) fail(NativeMdbxFailure.POLICY)
        }
        val item = reviewed ?: summary(current.vault, current.vault.getObjectSummary(id) ?: fail(NativeMdbxFailure.CHANGED))
        val result = current.vault.revealObjectWithDeviceContextAndLimits(id, device, MdbxObjectDisclosureLimits(4uL * 1024uL * 1024uL))
        val decision = result.authorization
        if (decision.outcome !in setOf(MdbxAuthorizationOutcome.ALLOW, MdbxAuthorizationOutcome.ALLOW_WITH_CONSTRAINTS) ||
            decision.constraints.any { it.kind != MdbxAuthorizationConstraintKind.NO_PLAINTEXT_PERSISTENCE }) fail(NativeMdbxFailure.POLICY)
        val record = result.`object` ?: fail(NativeMdbxFailure.POLICY)
        if (record.objectId != item.id || record.collectionId != item.collectionId || record.objectTypeId != item.type ||
            record.payloadSchemaVersion != item.schemaVersion) fail(NativeMdbxFailure.CHANGED)
        val attachments = mutableListOf<MdbxAttachmentSummary>()
        var cursor: String? = null
        val seen = mutableSetOf<String>()
        do {
            val page = current.vault.listAttachmentSummaries(item.collectionId, id, 100u, cursor)
            attachments += page.items
            if (attachments.size > 4096) fail(NativeMdbxFailure.UNSUPPORTED)
            cursor = page.nextCursor
            if (cursor != null && (page.items.isEmpty() || !seen.add(cursor))) fail(NativeMdbxFailure.CHANGED)
        } while (cursor != null)
        return NativeMdbxDisclosure(item, record.payloadJson, attachments.map {
            // The engine retains originalSize on replacement; storedSize is the
            // current authenticated plaintext length (ciphertext lives in chunks).
            NativeMdbxAttachment(it.attachmentId, id, item.collectionId, it.fileName, it.mediaType, it.storedSize, it.contentHash)
        })
    }

    suspend fun apiTokens(collectionId: String, expected: NativeMdbxRevision, cursor: String? = null, deleted: Boolean = false): NativeMdbxPage<NativeMdbxTokenSummary> =
        read(expected) { current, revision ->
            val page = if (deleted) current.vault.listDeletedObjectSummaries(collectionId, "api-token", 100u, cursor)
                else current.vault.listObjectSummaries(collectionId, "api-token", 100u, cursor)
            val writable = writePreviews(current.vault, page.items.map { MdbxTigaScope(MdbxTigaScopeType.ENTRY, it.objectId) })
            NativeMdbxPage(page.items.mapIndexed { index, it ->
                NativeMdbxTokenSummary(summary(it, writable[index]), NativeMdbxTokenMetadataStore.favoriteAssignments(current.vault, it.objectId, it.collectionId).isNotEmpty())
            }, page.nextCursor, revision)
        }

    suspend fun apiTokenSummaries(expected: NativeMdbxRevision, ids: List<String>): List<NativeMdbxTokenSummary> {
        val saved = ids.toList()
        require(saved.size in 1..32 && saved.toSet().size == saved.size)
        return read(expected) { current, _ ->
            summaries(current.vault, saved).map { item ->
                if (item.type != "api-token") fail(NativeMdbxFailure.CHANGED)
                NativeMdbxTokenSummary(item, NativeMdbxTokenMetadataStore.favoriteAssignments(current.vault, item.id, item.collectionId).isNotEmpty())
            }
        }
    }

    /** Bounded intent is copied before suspension; one guarded transaction and one recovery file. */
    suspend fun changeApiTokens(expected: NativeMdbxRevision, targets: List<NativeMdbxObject>, favorite: Boolean? = null, restore: Boolean? = null): NativeMdbxWriteReceipt {
        val saved = targets.toList()
        require(saved.size in 1..32 && saved.map { it.id }.toSet().size == saved.size && (favorite == null) != (restore == null))
        val commands = read(expected) { current, _ -> buildList {
            if (summaries(current.vault, saved.map { it.id }) != saved) fail(NativeMdbxFailure.CHANGED)
            for (target in saved) {
                if (target.type != "api-token") fail(NativeMdbxFailure.CHANGED)
                if (favorite != null) {
                    if (target.deleted) fail(NativeMdbxFailure.CHANGED)
                    addAll(NativeMdbxTokenMetadataStore.favoriteCommands(target.id, target.collectionId,
                        NativeMdbxTokenMetadataStore.favoriteAssignments(current.vault, target.id, target.collectionId), favorite))
                } else {
                    if (target.deleted != restore) fail(NativeMdbxFailure.CHANGED)
                    add(if (restore == true) MdbxWriteCommand.RestoreEntry(target.id, target.collectionId)
                        else MdbxWriteCommand.DeleteEntry(target.id, target.collectionId))
                }
            }
            if (size !in 1..128) fail(NativeMdbxFailure.UNSUPPORTED)
        } }
        return write(expected, commands)
    }

    suspend fun unlinkedLogin(id: String, expected: NativeMdbxRevision): Boolean =
        id in unlinkedLogins(listOf(id), expected)

    suspend fun unlinkedLogins(ids: List<String>, expected: NativeMdbxRevision): Set<String> {
        val saved = ids.toList()
        require(saved.size <= 128 && saved.toSet().size == saved.size)
        return read(expected) { current, _ -> current.vault.pcUnlinkedLogins(saved, null).toSet() }
    }

    suspend fun retireUnlinkedLogins(expected: NativeMdbxRevision, ids: List<String>, folder: String): NativeMdbxWriteReceipt {
        val saved = ids.toList()
        require(saved.size in 1..128 && saved.toSet().size == saved.size)
        read(expected) { current, _ ->
            if (current.vault.pcUnlinkedLogins(saved, folder) != saved) fail(NativeMdbxFailure.CHANGED)
        }
        return write(expected, saved.map { MdbxWriteCommand.DeleteEntry(it, folder) })
    }

    /** Same-file move only. Unknown links/labels and differing policies require whole-project handling. */
    suspend fun moveApiTokens(expected: NativeMdbxRevision, targets: List<NativeMdbxObject>, destination: String): NativeMdbxWriteReceipt {
        val saved = targets.toList()
        require(saved.size in 1..32 && saved.map { it.id }.toSet().size == saved.size)
        val moving = saved.filter { it.collectionId != destination }
        require(moving.isNotEmpty())
        val metadata = read(expected) { current, _ ->
            val folder = current.vault.getCollectionSummary(destination) ?: fail(NativeMdbxFailure.CHANGED)
            if (folder.deleted) fail(NativeMdbxFailure.CHANGED)
            val policy = current.vault.resolveTigaPolicy(MdbxTigaScope(MdbxTigaScopeType.PROJECT, destination))
            if (summaries(current.vault, moving.map { it.id }) != moving) fail(NativeMdbxFailure.CHANGED)
            moving.map { target ->
                if (target.deleted || target.type != "api-token" || target.schemaVersion != 1u)
                    fail(NativeMdbxFailure.CHANGED)
                if (current.vault.resolveTigaPolicy(MdbxTigaScope(MdbxTigaScopeType.ENTRY, target.id)) != policy)
                    fail(NativeMdbxFailure.POLICY)
                // These links need the later whole-item linkage workflow, never silently detach them.
                if (current.vault.listObjectRelationSummariesFrom(target.id, null, 1u, null).items.isNotEmpty() ||
                    current.vault.listObjectRelationSummariesTo(target.id, null, 1u, null).items.isNotEmpty())
                    fail(NativeMdbxFailure.UNSUPPORTED)
                var cursor: String? = null
                val seen = mutableSetOf<String>(); var count = 0
                do {
                    val page = current.vault.listObjectLabelAssignmentSummariesByObject(target.id, 100u, cursor)
                    count += page.items.size
                    if (count > 4096) fail(NativeMdbxFailure.UNSUPPORTED)
                    for (assignment in page.items.filterNot { it.deleted }) {
                        val label = current.vault.getObjectLabelSummary(assignment.labelId) ?: fail(NativeMdbxFailure.UNSUPPORTED)
                        if (label.deleted || label.collectionId != target.collectionId || label.payloadSchemaVersion != 1u ||
                            label.name !in setOf(NativeMdbxTokenMetadataStore.FIELDS, NativeMdbxTokenMetadataStore.FAVORITE))
                            fail(NativeMdbxFailure.UNSUPPORTED)
                    }
                    cursor = page.nextCursor
                    if (cursor != null && (page.items.isEmpty() || !seen.add(cursor))) fail(NativeMdbxFailure.CHANGED)
                } while (cursor != null)
                NativeMdbxTokenMetadataStore.read(current.vault, target.id, target.collectionId, device)
            }
        }
        val commands = mutableListOf<MdbxWriteCommand>()
        val assets = mutableListOf<MdbxAttachmentBatchCommand>()
        val buffers = mutableListOf<ByteArray>()
        var total = 0L
        try {
            for ((index, target) in moving.withIndex()) {
                val detail = reveal(target.id, expected)
                if (detail.item != target) fail(NativeMdbxFailure.CHANGED)
                if (detail.attachments.size > NativeMdbxAttachmentLimits.MAX_COUNT) fail(NativeMdbxFailure.UNSUPPORTED)
                val previous = metadata[index]
                // UUID references cannot be remapped safely in arbitrary future JSON, including escaped text.
                val forbidden = detail.attachments.map { it.id } + target.collectionId
                fun references(raw: String): Boolean {
                    fun visit(value: JsonElement, depth: Int = 0): Boolean = when {
                        depth > 16 -> true
                        value is JsonObject -> value.any { (key, element) -> forbidden.any(key::contains) || visit(element,depth+1) }
                        value is JsonArray -> value.any { visit(it,depth+1) }
                        value is JsonPrimitive -> value.isString && (forbidden.any(value.content::contains) ||
                            value.content.trimStart().takeIf { it.startsWith('{') || it.startsWith('[') }?.let { nested ->
                                runCatching { visit(Json.parseToJsonElement(nested),depth+1) }.getOrDefault(false)
                            } == true)
                        else -> false
                    }
                    return try { visit(Json.parseToJsonElement(raw)) } catch (_: Exception) { true }
                }
                if (references(detail.payload) || previous.payload?.let(::references) == true) fail(NativeMdbxFailure.UNSUPPORTED)
                previous.payload?.let { fields ->
                    val portable = try { NativeMdbxPortableTokenContent.decoded(fields) } catch (_: Exception) { fail(NativeMdbxFailure.UNSUPPORTED) }
                    if (portable.any { references(it.toString()) }) fail(NativeMdbxFailure.UNSUPPORTED)
                }
                if (previous.assignmentId != null) commands += MdbxWriteCommand.RemoveObjectLabelAssignment(previous.assignmentId)
                commands += previous.favorites.map { MdbxWriteCommand.RemoveObjectLabelAssignment(it) }
                commands += MdbxWriteCommand.MoveEntry(target.id, target.collectionId, destination)
                commands += NativeMdbxTokenMetadataStore.commands(target.id, destination, null,
                    previous.payload ?: "{\"schema\":\"monica.api-token.fields.v1\"}", previous.favorite)
                for (asset in detail.attachments) {
                    if (assets.size + 2 > NativeMdbxAttachmentLimits.MAX_COMMANDS ||
                        asset.size > NativeMdbxAttachmentLimits.MAX_BYTES.toULong() ||
                        total + asset.size.toLong() > NativeMdbxAttachmentLimits.MAX_BYTES) fail(NativeMdbxFailure.UNSUPPORTED)
                    val bytes = attachment(expected, asset); buffers += bytes; total += bytes.size
                    assets += MdbxAttachmentBatchCommand.Create(UUID.randomUUID().toString(), destination, target.id, asset.name, asset.mimeType, bytes)
                    assets += MdbxAttachmentBatchCommand.Delete(asset.id)
                }
            }
            if (commands.size !in 1..128) fail(NativeMdbxFailure.UNSUPPORTED)
            return write(expected, commands, assets)
        } finally { buffers.forEach { it.fill(0) } }
    }

    suspend fun history(expected: NativeMdbxRevision, cursor: String? = null): NativeMdbxPage<NativeMdbxCommit> =
        read(expected) { current, revision ->
            val page = current.vault.listCommitHistory(50u, cursor)
            NativeMdbxPage(page.items.map { commit -> NativeMdbxCommit(commit.commitId, commit.createdAt, commit.deviceId,
                commit.commitKind, commit.changes.map { NativeMdbxCommitChange(it.objectType, it.objectId, it.action, it.fields.toList()) }) },
                page.nextCursor, revision)
        }

    suspend fun apiTokenMetadata(id: String, expected: NativeMdbxRevision): NativeMdbxTokenMetadata = read(expected) { current, _ ->
        val item = current.vault.getObjectSummary(id) ?: fail(NativeMdbxFailure.CHANGED)
        if (item.objectTypeId != "api-token" || item.payloadSchemaVersion != 1u) fail(NativeMdbxFailure.UNSUPPORTED)
        NativeMdbxTokenMetadataStore.read(current.vault, id, item.collectionId, device)
    }

    suspend fun treeInfo(expected: NativeMdbxRevision, root: String, moving: Boolean): NativeTreeInfo =
        read(expected) { current, _ ->
            val image = NativeMdbxTree.capture(current.vault, device, root, false, moving, portableCredential)
            image.info
        }
    suspend fun checkTreeDestination(expected: NativeMdbxRevision, root: String, policy: String) =
        read(expected) { current, _ ->
            if (current.vault.getCollectionSummary(root) != null) fail(NativeMdbxFailure.CHANGED)
            if (NativeMdbxTree.policy(current.vault) != policy) fail(NativeMdbxFailure.POLICY)
        }
    suspend fun treeReceipt(expected: NativeMdbxRevision, operation: String): Boolean =
        read(expected) { current, _ -> current.vault.getOperationReceipt(operation)?.item?.operationId == operation }
    suspend fun installTree(expected: NativeMdbxRevision, source: NativeMdbxSession, from: NativeMdbxRevision,
        root: String, digest: String, operation: String): NativeMdbxWriteReceipt {
        if (expected.vaultId == from.vaultId) fail(NativeMdbxFailure.CHANGED)
        val image = source.read(from, rejected = { it.clear() }) { current, _ ->
            NativeMdbxTree.capture(current.vault, source.device, root, true, false, source.portableCredential)
        }
        try {
            checkTreeDestination(expected, root, image.info.policy)
            read(expected) { current, _ ->
                NativeMdbxTree.noOtherCredentials(current.vault, device, image.credentials, portableCredential, ignoreOwn = false)
                for (command in image.commands) {
                    val present = when (command) {
                        is MdbxWriteCommand.CreateProjectWithParent -> current.vault.getCollectionSummary(command.projectId) != null
                        is MdbxWriteCommand.CreateEntry -> current.vault.getObjectSummary(command.entryId) != null
                        is MdbxWriteCommand.CreateObjectLabel -> current.vault.getObjectLabelSummary(command.labelId) != null
                        // This native create also checks assignment UUID uniqueness in the destination transaction.
                        is MdbxWriteCommand.AssignObjectLabel -> false
                        else -> fail(NativeMdbxFailure.UNSUPPORTED)
                    }
                    if (present) fail(NativeMdbxFailure.CHANGED)
                }
                if (image.uploads.any { current.vault.getAttachment(it.attachmentId) != null }) fail(NativeMdbxFailure.CHANGED)
            }
            if (image.info.digest != digest) fail(NativeMdbxFailure.CHANGED)
            return write(expected, image.commands, image.uploads, operation)
        } finally { image.clear() }
    }
    suspend fun retireTree(expected: NativeMdbxRevision, root: String, digest: String, operation: String,
        target: NativeMdbxSession, to: NativeMdbxRevision): NativeMdbxWriteReceipt {
        if (expected.vaultId == to.vaultId) fail(NativeMdbxFailure.CHANGED)
        val source = read(expected) { current, _ -> NativeMdbxTree.capture(current.vault, device, root, false, true, portableCredential) }
        if (source.info.digest != digest) fail(NativeMdbxFailure.CHANGED)
        // One product transfer at a time; pin the destination handle throughout the reversible source transaction.
        return withContext(target.dispatcher) { target.mutex.withLock {
            val peer = target.opened ?: fail(NativeMdbxFailure.LOCKED)
            target.validate(peer, to, to.generation)
            if (NativeMdbxTree.capture(peer.vault, target.device, root, false, false, target.portableCredential).info != source.info) fail(NativeMdbxFailure.CHANGED)
            currentCoroutineContext().ensureActive()
            val result = write(expected, source.tombstones, source.attachmentTombstones, operationId = operation)
            target.validate(peer, to, to.generation)
            result
        } }
    }

    suspend fun attachment(expected: NativeMdbxRevision, attachment: NativeMdbxAttachment): ByteArray =
        read(expected, rejected = { it.fill(0) }) { current, _ ->
            require(attachment.size <= NativeMdbxAttachmentLimits.MAX_BYTES.toULong())
            val currentAttachment = current.vault.getAttachment(attachment.id) ?: fail(NativeMdbxFailure.CHANGED)
            if (currentAttachment.deleted || currentAttachment.entryId != attachment.entryId ||
                currentAttachment.projectId != attachment.collectionId || currentAttachment.fileName != attachment.name ||
                currentAttachment.mediaType != attachment.mimeType || currentAttachment.storedSize != attachment.size ||
                currentAttachment.contentHash != attachment.sha256) fail(NativeMdbxFailure.CHANGED)
            val bytes = current.vault.readAttachmentContent(attachment.id, NativeMdbxAttachmentLimits.MAX_BYTES.toULong())
            try {
                val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
                    .joinToString("") { "%02x".format(it) }
                if (bytes.size.toULong() != attachment.size || !digest.equals(attachment.sha256, true)) fail(NativeMdbxFailure.CHANGED)
                bytes
            } catch (error: Throwable) { bytes.fill(0); throw error }
        }

    /** Independent complete ciphertext copy; never a path-only connection backup. */
    suspend fun copyComplete(expected: NativeMdbxRevision, destination: Path, restoreManifest: Boolean = false) =
        read(expected) { current, _ ->
            checkPath(destination.toAbsolutePath().parent)
            if (Files.exists(destination, NOFOLLOW_LINKS)) fail(NativeMdbxFailure.CHANGED)
            val backup = if (restoreManifest) current.vault.restoreCompleteBackup(destination.toString())
                else current.vault.createBackup(destination.toString())
            check(backup.vaultId == current.vaultId && Files.size(destination).toULong() == backup.fileSizeBytes)
        }

    suspend fun snapshots(expected: NativeMdbxRevision, cursor: String? = null): NativeMdbxPage<NativeMdbxSnapshot> =
        read(expected) { current, revision ->
            val page = current.vault.listManagedSnapshots(50u, cursor)
            NativeMdbxPage(page.items.map { NativeMdbxSnapshot(it.snapshotId, it.name, it.createdAt,
                it.payloadBytes, it.kind == MdbxSnapshotKind.AUTOMATIC, it.integrityOk) }, page.nextCursor, revision)
        }

    suspend fun snapshotPreview(expected: NativeMdbxRevision, id: String): NativeMdbxSnapshotPreview =
        read(expected) { current, _ ->
            val result = current.vault.getSnapshotStructurePreview(id)
            if (result.snapshotId != id || result.currentNodes.size + result.snapshotNodes.size > 20_000)
                fail(NativeMdbxFailure.UNSUPPORTED)
            fun nodes(values: List<MdbxSnapshotStructureNode>) = values.map {
                NativeMdbxSnapshotNode(it.id, it.parentId, it.name, it.path, it.nodeType, it.status)
            }
            NativeMdbxSnapshotPreview(id, nodes(result.currentNodes), nodes(result.snapshotNodes))
        }

    suspend fun changeSnapshot(expected: NativeMdbxRevision, action: NativeMdbxSnapshotAction, value: String): NativeMdbxWriteReceipt {
        if (action == NativeMdbxSnapshotAction.CREATE) require(value.isNotBlank() && value.encodeToByteArray().size <= 256)
        else UUID.fromString(value)
        val operationId = UUID.randomUUID().toString()
        val token = generation.get()
        return withContext(dispatcher) { mutex.withLock {
            ensureActive(); checkGeneration(token)
            val current = opened ?: fail(NativeMdbxFailure.LOCKED)
            validate(current, expected, token)
            val nativeRevision = current.vault.getVaultRevision()
            val branch = nativeRevision.branches.single { it.branchName == "main" }.branchId
            val source = sourceIdentity(current)
            val proof = current.vault.kmpPreparePrivateSnapshot(nativeRevision, branch, operationId, source, action.wire, value, device)
            durableWrite(current, expected, token, operationId, proof, "snapshot-${action.wire}",
                if (action == NativeMdbxSnapshotAction.CREATE) emptyList() else listOf(value),
                duplicateRisk = action != NativeMdbxSnapshotAction.DELETE) {
                current.vault.executeKmpPrivateSnapshotReported(nativeRevision, branch, operationId,
                    "pc-journal-v2:$proof", source, action.wire, value, device)
            }
        } }
    }

    /** Commands are copied before suspension, so changing an editor cannot change an accepted intent. */
    suspend fun write(expected: NativeMdbxRevision, commands: List<MdbxWriteCommand>, attachments: List<MdbxAttachmentBatchCommand> = emptyList(),
        operationId: String = UUID.randomUUID().toString()): NativeMdbxWriteReceipt {
        require(UUID.fromString(operationId).toString() == operationId)
        val intent = commands.map(::copyCommand)
        require(intent.isNotEmpty() && intent.size <= 128)
        require(attachments.size <= NativeMdbxAttachmentLimits.MAX_COMMANDS)
        val total = attachments.sumOf { when (it) {
            is MdbxAttachmentBatchCommand.Create -> it.content.size.toLong()
            is MdbxAttachmentBatchCommand.Replace -> it.content.size.toLong()
            else -> 0L
        } }
        require(total <= NativeMdbxAttachmentLimits.MAX_BYTES)
        val attachmentIntent = attachments.map { when (it) {
            is MdbxAttachmentBatchCommand.Create -> it.copy(content = it.content.copyOf())
            is MdbxAttachmentBatchCommand.Replace -> it.copy(content = it.content.copyOf())
            is MdbxAttachmentBatchCommand.Rename -> it.copy()
            is MdbxAttachmentBatchCommand.Delete -> it.copy()
        } }
        val token = generation.get()
        try { return withContext(dispatcher) {
            mutex.withLock {
                ensureActive(); checkGeneration(token)
                val current = opened ?: fail(NativeMdbxFailure.LOCKED)
                validate(current, expected, token)
                val nativeRevision = current.vault.getVaultRevision()
                if (!expected.matches(nativeRevision.branches)) fail(NativeMdbxFailure.CHANGED)
                requireReadableWrites(current.vault, intent)
                if (attachmentIntent.isEmpty() && isNoOp(current, intent)) {
                    ensureActive(); validate(current, expected, token)
                    return@withLock NativeMdbxWriteReceipt(revision(current, token), "",
                        nativeRevision.branches.single { it.branchName == "main" }.headCommitId, noOp = true)
                }
                val limits = defaultCompositeWriteOperationLimits().copy(attachmentLimits = defaultAttachmentBatchLimits().copy(
                    maxCommands = NativeMdbxAttachmentLimits.MAX_COMMANDS.toULong(),
                    maxPlaintextBytesPerCommand = NativeMdbxAttachmentLimits.MAX_BYTES.toULong(), maxPlaintextBytes = NativeMdbxAttachmentLimits.MAX_BYTES.toULong()))
                val branch = nativeRevision.branches.single { it.branchName == "main" }.branchId
                val source = sourceIdentity(current)
                val proof = current.vault.kmpPreparePrivateOperation(nativeRevision, branch, operationId, source, intent, attachmentIntent, limits)
                durableWrite(current, expected, token, operationId, proof, "write", commandSubjects(intent),
                    duplicateRisk = intent.any { it is MdbxWriteCommand.CreateEntry || it is MdbxWriteCommand.CreateProject || it is MdbxWriteCommand.CreateProjectWithParent || it is MdbxWriteCommand.CreateObjectLabel } ||
                        attachmentIntent.any { it is MdbxAttachmentBatchCommand.Create }) {
                    current.vault.executeKmpPrivateNativeOperationReported(nativeRevision, branch, operationId,
                        "pc-journal-v2:$proof", source, intent, attachmentIntent, limits)
                }
            }
        } } finally {
            attachmentIntent.forEach { when (it) {
                is MdbxAttachmentBatchCommand.Create -> it.content.fill(0)
                is MdbxAttachmentBatchCommand.Replace -> it.content.fill(0)
                else -> Unit
            } }
        }
    }

    private fun sourceIdentity(current: Opened): String = NativeMdbxJournal.digest(
        (current.vaultId + "\u0000" + current.identity.toString()).toByteArray(Charsets.UTF_8))

    private fun journal(current: Opened): NativeMdbxJournal = journalFactory?.invoke(sourceIdentity(current)) ?: fail(NativeMdbxFailure.RECOVERY)

    suspend fun currentSourceIdentity(): String = read(null) { current, _ -> sourceIdentity(current) }

    suspend fun <T> withSyncCiphertext(expectedSource: String, action: suspend (NativeMdbxSyncScope) -> T): T {
        val token = generation.get()
        return withContext(dispatcher) { mutex.withLock {
            checkGeneration(token); val current = opened ?: fail(NativeMdbxFailure.LOCKED)
            checkIdentity(current)
            if (expectedSource != sourceIdentity(current) || journalFailure) fail(NativeMdbxFailure.RECOVERY)
            journal(current).exclusive {
                if (recover(current).isNotEmpty()) fail(NativeMdbxFailure.RECOVERY)
                val caller = currentCoroutineContext()
                fun checkSync() {
                    caller.ensureActive(); checkGeneration(token); checkIdentity(current)
                    val scope = MdbxTigaScope(MdbxTigaScopeType.VAULT, null)
                    val permission = current.vault.authorizeTigaOperation(scope, MdbxTigaOperation.SYNC_CIPHERTEXT, device)
                    if (current.vault.resolveTigaPolicy(scope).profile == MdbxTigaMode.GLITTER ||
                        permission.outcome !in setOf(MdbxAuthorizationOutcome.ALLOW, MdbxAuthorizationOutcome.ALLOW_WITH_CONSTRAINTS) ||
                        permission.constraints.isNotEmpty()) fail(NativeMdbxFailure.POLICY)
                }
                checkSync()
                val scope = NativeMdbxSyncScope(current.vault, ::checkSync)
                try { action(scope).also { checkSync() } } finally { scope.expire() }
            }
        } }
    }

    suspend fun pendingOperations(): List<NativeMdbxOperationRecord> {
        val token = generation.get()
        return withContext(dispatcher) { mutex.withLock {
            checkGeneration(token)
            val current = opened ?: fail(NativeMdbxFailure.LOCKED)
            checkIdentity(current)
            if (journalFailure) fail(NativeMdbxFailure.RECOVERY)
            val result = journal(current).exclusive { recover(current) }
            checkGeneration(token); checkIdentity(current); result
        } }
    }

    suspend fun acknowledgeOperation(id: String, proof: String, commit: String?) {
        val token = generation.get()
        withContext(dispatcher) { mutex.withLock {
            checkGeneration(token)
            val current = opened ?: fail(NativeMdbxFailure.LOCKED)
            if (journalFailure) fail(NativeMdbxFailure.RECOVERY)
            checkIdentity(current)
            journal(current).exclusive {
                val pending = records()
                val record = pending.singleOrNull { it.id == id }
                if (record != null) {
                    check(record.vaultId == current.vaultId && record.sourceIdentity == sourceIdentity(current))
                    check(record.proof == proof && record.commitId == commit && record.status in setOf(
                        NativeMdbxOperationStatus.COMMITTED, NativeMdbxOperationStatus.NOT_APPLIED, NativeMdbxOperationStatus.ACKED))
                    confirmedTerminalIdentities[id] = proof to commit
                    if (confirmedTerminalIdentities.size > 512) confirmedTerminalIdentities.remove(confirmedTerminalIdentities.keys.first())
                } else {
                    val receipt = current.vault.getOperationReceipt(id)
                    if (commit != null) {
                        check(receipt != null && receipt.item.operationId == id && receipt.item.commitId == commit &&
                            receipt.item.operationKind == "pc-journal-v2:$proof" &&
                            receipt.branchId == current.vault.listBranches().single { it.branchName == "main" }.branchId)
                    } else {
                        // Missing journal is not evidence of NotApplied. This only
                        // reconciles an exact terminal identity authenticated earlier
                        // in this live session, after its maintenance response was lost.
                        check(receipt == null && confirmedTerminalIdentities[id] == (proof to null))
                    }
                }
                val recovered = recover(current, pending)
                checkGeneration(token)
                if (recovered.any { it.id == id }) acknowledge(id, proof, commit)
                checkGeneration(token)
                current.vault.acknowledgePcRecoveryCheckpoint(
                    target.parent.resolve(".monica-mdbx-recovery").resolve(sourceIdentity(current)).resolve("$id.mdbx").toString(),
                    sourceIdentity(current), records().map { it.id })
                checkGeneration(token)
            }
        } }
    }

    private val confirmedTerminalIdentities = mutableMapOf<String, Pair<String, String?>>()

    /** Acquiring the shared source lease excludes live/late journaled executors.
     * UNKNOWN remains UNKNOWN; fresh observations authorize only existing objects. */
    suspend fun reviewUnknownOperation(id: String, proof: String): NativeMdbxRevision {
        val token = generation.get()
        return withContext(dispatcher) { mutex.withLock {
            checkGeneration(token)
            val current = opened ?: fail(NativeMdbxFailure.LOCKED)
            if (journalFailure) fail(NativeMdbxFailure.RECOVERY)
            checkIdentity(current)
            journal(current).exclusive {
                val record = recover(current).single { it.id == id && it.proof == proof }
                checkGeneration(token); checkIdentity(current)
                // Re-read native frontier only after obtaining source exclusivity.
                val fresh = revision(current, token)
                retainReviewedUnknown(record)
                checkGeneration(token); fresh
            }
        } }
    }

    /** Explicit duplicate-risk consent for one NEW action, never a replay of the
     * uncertain intent. Bound to the reviewed records, source and fresh frontier. */
    suspend fun authorizeNewAction(expected: NativeMdbxRevision, operations: Map<String, String>) {
        val token = generation.get()
        withContext(dispatcher) { mutex.withLock {
            val current = opened ?: fail(NativeMdbxFailure.LOCKED)
            if (journalFailure) fail(NativeMdbxFailure.RECOVERY)
            validate(current, expected, token)
            journal(current).exclusive {
                val unknown = recover(current).filter { it.status == NativeMdbxOperationStatus.UNKNOWN }
                check(unknown.isNotEmpty() && unknown.all { it.reviewed })
                check(unknown.associate { it.id to it.proof } == operations)
                validate(current, expected, token)
                newActionPermit = NewActionPermit(expected, operations.toMap())
            }
        } }
    }

    private suspend fun NativeMdbxJournal.Access.recover(
        current: Opened, observed: List<NativeMdbxOperationRecord>? = null,
    ): List<NativeMdbxOperationRecord> {
        val pending = observed ?: records()
        if (pending.isEmpty()) return pending
        val identity = sourceIdentity(current)
        if (pending.any { it.vaultId != current.vaultId || it.sourceIdentity != identity }) fail(NativeMdbxFailure.RECOVERY)
        val receipts = current.vault.pcOperationReceipts(pending.map { it.id })
        if (receipts.size != pending.size) fail(NativeMdbxFailure.RECOVERY)
        var changed = false
        for ((index, record) in pending.withIndex()) {
            val receipt = receipts[index]
            // The keyed proof binds the complete accepted frontier. Object edits
            // may use object-history parents rather than the last branch head;
            // requiring that head as a direct parent would reject valid receipts.
            if (receipt != null && (receipt.item.operationId != record.id || receipt.item.operationKind != record.operationKind ||
                    receipt.branchId != record.branchId)) fail(NativeMdbxFailure.RECOVERY)
            when (record.status) {
                NativeMdbxOperationStatus.PREPARED -> {
                    if (receipt != null) fail(NativeMdbxFailure.RECOVERY)
                    transition(record, record.copy(status = NativeMdbxOperationStatus.NOT_APPLIED))
                    changed = true
                }
                NativeMdbxOperationStatus.EXECUTING, NativeMdbxOperationStatus.UNKNOWN -> {
                    val next = if (receipt != null) record.copy(status = NativeMdbxOperationStatus.COMMITTED, commitId = receipt.item.commitId)
                        else record.copy(status = NativeMdbxOperationStatus.UNKNOWN)
                    if (next != record) {
                        transition(record, next)
                        changed = true
                    }
                }
                NativeMdbxOperationStatus.COMMITTED -> if (receipt?.item?.commitId != record.commitId) fail(NativeMdbxFailure.RECOVERY)
                NativeMdbxOperationStatus.NOT_APPLIED -> if (receipt != null) fail(NativeMdbxFailure.RECOVERY)
                NativeMdbxOperationStatus.ACKED -> {
                    if (record.commitId != receipt?.item?.commitId) fail(NativeMdbxFailure.RECOVERY)
                    cleanupAcknowledged(record.id)
                    changed = true
                }
            }
        }
        return if (changed) records() else pending
    }

    private suspend fun durableWrite(current: Opened, expected: NativeMdbxRevision, token: Long, operationId: String,
        proof: String, category: String, subjects: List<String>, duplicateRisk: Boolean, execute: () -> MdbxNativeWriteOutcome): NativeMdbxWriteReceipt {
        if (journalFailure) fail(NativeMdbxFailure.RECOVERY)
        return journal(current).exclusive {
            val pending = recover(current)
            val permit = newActionPermit
            newActionPermit = null
            val unknown = pending.filter { it.status == NativeMdbxOperationStatus.UNKNOWN }
            if (pending.any { !it.reviewed && it.status in NativeMdbxJournal.unresolved }) fail(NativeMdbxFailure.UNCERTAIN)
            if (duplicateRisk && unknown.isNotEmpty()) {
                if (permit == null || permit.operations != unknown.associate { it.id to it.proof }) fail(NativeMdbxFailure.UNCERTAIN)
                validate(current, permit.revision, token)
            }
            currentCoroutineContext().ensureActive(); validate(current, expected, token)
            val recoveryDir = target.parent.resolve(".monica-mdbx-recovery").resolve(sourceIdentity(current))
            NativeJournalDurability.ensureDirectories(recoveryDir)
            checkPath(recoveryDir)
            val backup = recoveryDir.resolve("$operationId.mdbx")
            val saved = current.vault.createPcRecoveryCheckpoint(backup.toString(), sourceIdentity(current))
            if (saved.vaultId != current.vaultId || Files.size(backup).toULong() != saved.fileSizeBytes) fail(NativeMdbxFailure.RECOVERY)
            currentCoroutineContext().ensureActive(); validate(current, expected, token)
            val branches = expected.branches()
            var record = NativeMdbxOperationRecord(operationId, current.vaultId, sourceIdentity(current),
                branches.single { it.branchName == "main" }.branchId, branches.associate { it.branchId to it.headCommitId },
                proof, category, subjects, backup.toString(), processIdentity)
            prepare(record)
            operationBoundaryObserver?.invoke("PREPARED", record)
            currentCoroutineContext().ensureActive(); validate(current, expected, token)
            val executing = record.copy(status = NativeMdbxOperationStatus.EXECUTING)
            transition(record, executing); record = executing
            operationBoundaryObserver?.invoke("EXECUTING", record)
            val result = withContext(NonCancellable) {
                try {
                    checkGeneration(token); checkIdentity(current)
                    val outcome = execute()
                    if (outcome is MdbxNativeWriteOutcome.Committed) operationBoundaryObserver?.invoke("NATIVE_COMMITTED", record)
                    val next = when (outcome) {
                        is MdbxNativeWriteOutcome.Committed -> record.copy(status = NativeMdbxOperationStatus.COMMITTED, commitId = outcome.result.operation.commitId)
                        is MdbxNativeWriteOutcome.NotApplied -> record.copy(status = NativeMdbxOperationStatus.NOT_APPLIED)
                        is MdbxNativeWriteOutcome.Unknown -> record.copy(status = NativeMdbxOperationStatus.UNKNOWN)
                    }
                    transition(record, next); record = next
                    operationBoundaryObserver?.invoke(record.status.name, record)
                    outcome
                } catch (failure: Throwable) {
                    // If local locking prevents sealing, durable EXECUTING is retained.
                    // Receipt inspection on the next authorized open resolves it.
                    runCatching { transition(record, record.copy(status = NativeMdbxOperationStatus.UNKNOWN)) }
                    lock()
                    throw failure
                }
            }
            when (result) {
                is MdbxNativeWriteOutcome.Committed -> {
                    currentCoroutineContext().ensureActive(); checkGeneration(token); checkIdentity(current)
                    NativeMdbxWriteReceipt(revision(current, token), backup.toString(), result.result.operation.commitId, operationId, proof)
                }
                is MdbxNativeWriteOutcome.NotApplied -> fail(if (result.code == MdbxNativeWriteFailureCode.REVISION_CONFLICT) NativeMdbxFailure.CHANGED else NativeMdbxFailure.POLICY)
                is MdbxNativeWriteOutcome.Unknown -> { lock(); fail(NativeMdbxFailure.UNCERTAIN) }
            }
        }
    }

    // Newly created folders inherit policy from the nearest existing parent (or the vault).
    // Check before preparing the journal so a rejected save never leaves a receipt or a new entry.
    private fun requireReadableWrites(vault: MdbxVault, commands: List<MdbxWriteCommand>) {
        val parents = mutableMapOf<String, String?>()
        val scopes = mutableSetOf<MdbxTigaScope>()
        for (command in commands) when (command) {
            is MdbxWriteCommand.CreateProject -> parents[command.projectId] = null
            is MdbxWriteCommand.CreateProjectWithParent -> parents[command.projectId] = command.parentProjectId
            else -> Unit
        }
        for (command in commands) when (command) {
            is MdbxWriteCommand.CreateEntry -> {
                var folder: String? = command.projectId
                var remaining = parents.size
                while (folder != null && folder in parents) {
                    if (remaining-- == 0) fail(NativeMdbxFailure.CHANGED)
                    folder = parents[folder]
                }
                scopes += if (folder == null) MdbxTigaScope(MdbxTigaScopeType.VAULT, null)
                    else MdbxTigaScope(MdbxTigaScopeType.PROJECT, folder)
            }
            is MdbxWriteCommand.UpdateEntry -> scopes += MdbxTigaScope(MdbxTigaScopeType.ENTRY, command.entryId)
            else -> Unit
        }
        if (scopes.isNotEmpty() && !vault.pcAuthorizeReadableWrites(scopes.toList(), device)) {
            fail(NativeMdbxFailure.POLICY)
        }
    }

    private fun isNoOp(current: Opened, commands: List<MdbxWriteCommand>): Boolean = commands.all { command -> when (command) {
        is MdbxWriteCommand.UpdateEntry -> {
            val summary = current.vault.getObjectSummary(command.entryId)
            if (summary == null || summary.deleted || summary.title != command.title || summary.collectionId != command.projectId || summary.objectTypeId != command.entryType) false
            else {
                val disclosed = current.vault.revealObjectWithDeviceContextAndLimits(command.entryId, device, MdbxObjectDisclosureLimits(4uL * 1024uL * 1024uL))
                val actual = disclosed.`object` ?: fail(NativeMdbxFailure.POLICY)
                Json.parseToJsonElement(actual.payloadJson) == Json.parseToJsonElement(command.payloadJson)
            }
        }
        is MdbxWriteCommand.RenameProject -> current.vault.getCollectionSummary(command.projectId)?.let { !it.deleted && it.title == command.title } == true
        is MdbxWriteCommand.MoveEntry -> command.projectId == command.targetProjectId
        else -> false
    } }

    private fun commandSubjects(commands: List<MdbxWriteCommand>) = commands.mapNotNull { command -> when (command) {
        is MdbxWriteCommand.CreateEntry -> command.entryId
        is MdbxWriteCommand.UpdateEntry -> command.entryId
        is MdbxWriteCommand.DeleteEntry -> command.entryId
        is MdbxWriteCommand.RestoreEntry -> command.entryId
        is MdbxWriteCommand.MoveEntry -> command.entryId
        is MdbxWriteCommand.CreateProject -> command.projectId
        is MdbxWriteCommand.CreateProjectWithParent -> command.projectId
        is MdbxWriteCommand.RenameProject -> command.projectId
        is MdbxWriteCommand.MoveProject -> command.projectId
        is MdbxWriteCommand.DeleteProject -> command.projectId
        is MdbxWriteCommand.RestoreProject -> command.projectId
        else -> null
    } }.distinct()

    private suspend fun <T> read(expected: NativeMdbxRevision?, rejected: (T) -> Unit = {}, action: (Opened, NativeMdbxRevision) -> T): T {
        val token = generation.get()
        return withContext(dispatcher) {
            mutex.withLock {
                ensureActive(); checkGeneration(token)
                val current = opened ?: fail(NativeMdbxFailure.LOCKED)
                val baseline = expected ?: revision(current, token)
                validate(current, baseline, token)
                val result = action(current, baseline)
                try { ensureActive(); validate(current, baseline, token); result }
                catch (error: Throwable) { rejected(result); throw error }
            }
        }
    }

    private fun revision(current: Opened, token: Long) = NativeMdbxRevision(owner, token, current.vaultId, current.vault.listBranches(),
        writePreviews(current.vault, listOf(MdbxTigaScope(MdbxTigaScopeType.VAULT, null))).single())
    private fun validate(current: Opened, revision: NativeMdbxRevision, token: Long) {
        checkGeneration(token)
        if (revision.owner !== owner || revision.generation != token || revision.vaultId != current.vaultId) fail(NativeMdbxFailure.CHANGED)
        checkIdentity(current)
        if (!revision.matches(current.vault.listBranches())) fail(NativeMdbxFailure.CHANGED)
    }
    private fun checkGeneration(token: Long) { if (generation.get() != token) fail(NativeMdbxFailure.LOCKED) }
    private fun checkIdentity(current: Opened) { if (identity() != current.identity) { lock(); fail(NativeMdbxFailure.CHANGED) } }
    private fun identity() = checkedFileIdentity(target)
    private fun writePreviews(vault: MdbxVault, scopes: List<MdbxTigaScope>): List<Boolean> {
        if (recoveryReader || scopes.isEmpty()) return List(scopes.size) { false }
        // The native guard deliberately caps one request to keep policy work bounded.
        // Chunking here preserves one session read while supporting large folders.
        return scopes.chunked(128).flatMap { batch ->
            vault.pcWritePreviews(batch).also { values ->
                if (values.size != batch.size) fail(NativeMdbxFailure.CHANGED)
            }
        }
    }

    private fun summaries(vault: MdbxVault, ids: List<String>): List<NativeMdbxObject> {
        val rows = vault.pcObjectSummaries(ids)
        if (rows.size != ids.size || rows.indices.any { rows[it]?.objectId != ids[it] }) fail(NativeMdbxFailure.CHANGED)
        val writable = writePreviews(vault, ids.map { MdbxTigaScope(MdbxTigaScopeType.ENTRY, it) })
        return rows.mapIndexed { index, item -> summary(checkNotNull(item), writable[index]) }
    }

    private fun summary(vault: MdbxVault, item: MdbxObjectSummary) =
        summary(item, writePreviews(vault, listOf(MdbxTigaScope(MdbxTigaScopeType.ENTRY, item.objectId))).single())

    private fun summary(item: MdbxObjectSummary, writable: Boolean) = NativeMdbxObject(item.objectId, item.collectionId, item.objectTypeId,
        item.title, item.payloadSchemaVersion, item.headCommitId, item.deleted,
        writable)

    private fun copyCommand(command: MdbxWriteCommand): MdbxWriteCommand = when (command) {
        is MdbxWriteCommand.CreateProject -> command.copy()
        is MdbxWriteCommand.CreateProjectWithParent -> command.copy()
        is MdbxWriteCommand.RenameProject -> command.copy()
        is MdbxWriteCommand.MoveProject -> command.copy()
        is MdbxWriteCommand.DeleteProject -> command.copy()
        is MdbxWriteCommand.RestoreProject -> command.copy()
        is MdbxWriteCommand.CreateEntry -> command.copy()
        is MdbxWriteCommand.UpdateEntry -> command.copy()
        is MdbxWriteCommand.DeleteEntry -> command.copy()
        is MdbxWriteCommand.RestoreEntry -> command.copy()
        is MdbxWriteCommand.MoveEntry -> command.copy()
        is MdbxWriteCommand.CreateObjectLabel -> command.copy()
        is MdbxWriteCommand.UpdateObjectLabel -> command.copy()
        is MdbxWriteCommand.AssignObjectLabel -> command.copy()
        is MdbxWriteCommand.RemoveObjectLabelAssignment -> command.copy()
        else -> fail(NativeMdbxFailure.UNSUPPORTED)
    }
    companion object {
        fun checkedFileIdentity(target: Path): Any {
            checkPath(target)
            val attrs = Files.readAttributes(target, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
            if (!attrs.isRegularFile) fail(NativeMdbxFailure.INVALID_PATH)
            // SQLite associates WAL/SHM and external blobs with the pathname. A hard
            // link to the DB alone must never become a second writable database.
            if (System.getProperty("os.name").startsWith("Windows")) return windowsFileIdentity(target, requireSingleLink = true)
            return try {
                if ((Files.getAttribute(target, "unix:nlink", NOFOLLOW_LINKS) as Number).toLong() != 1L) fail(NativeMdbxFailure.INVALID_PATH)
                attrs.fileKey() ?: listOf(Files.getAttribute(target, "unix:dev", NOFOLLOW_LINKS), Files.getAttribute(target, "unix:ino", NOFOLLOW_LINKS))
            } catch (_: Exception) { fail(NativeMdbxFailure.INVALID_PATH) }
        }
        private fun checkPath(path: Path) {
            var part: Path? = path
            while (part != null) {
                val attrs = Files.readAttributes(part, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
                if (attrs.isSymbolicLink || attrs.isOther) fail(NativeMdbxFailure.INVALID_PATH)
                part = part.parent
            }
        }

        private val processIdentity = UUID.randomUUID().toString()
        private val retirement = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
        private fun fail(reason: NativeMdbxFailure): Nothing = throw NativeMdbxException(reason)
    }
}
