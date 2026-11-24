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
) {
    private val saved = branches.map { it.copy() }
    internal fun branches() = saved.map { it.copy() }
    internal fun matches(branches: List<MdbxBranchInfo>) =
        saved.map { it.branchId to it.headCommitId }.toMap() == branches.map { it.branchId to it.headCommitId }.toMap()
    override fun toString() = "NativeMdbxRevision(<redacted>)"
}

data class NativeMdbxCollection(val id: String, val title: String, val parentId: String?, val deleted: Boolean) {
    override fun toString() = "NativeMdbxCollection(<redacted>)"
}
data class NativeMdbxObject(val id: String, val collectionId: String, val type: String, val title: String,
    val schemaVersion: UInt, val head: String, val deleted: Boolean) {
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
data class NativeMdbxWriteReceipt(val revision: NativeMdbxRevision, val recoveryPath: String, val commitId: String) {
    override fun toString() = "NativeMdbxWriteReceipt(<redacted>)"
}

/** Native handles only; no mirrored plaintext vault, retained password, or implicit migration.
 * Call lock() on foreground loss. Revocation is synchronous; native handle retirement runs off UI.
 * A native transaction already entered before lock may finish; its result cannot be published.
 */
class NativeMdbxSession(path: Path, private val deviceId: String, private val dispatcher: CoroutineDispatcher = Dispatchers.IO) {
    private class Opened(val vault: MdbxVault, val identity: Any, val vaultId: String)
    private val target = path.toAbsolutePath().normalize()
    private val mutex = Mutex()
    private val publication = Any()
    private val generation = AtomicLong()
    private val owner = Any()
    private val retiredHandles = mutableListOf<Opened>()
    @Volatile private var opened: Opened? = null
    private val device get() = MdbxDeviceContext(MdbxDeviceAssurance.STANDARD, false, false, false)

    fun lock() {
        synchronized(publication) {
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

    suspend fun open(password: String, key: ByteArray? = null): NativeMdbxRevision = initialize(password, key, false, false)
    suspend fun create(password: String, key: ByteArray? = null, glitter: Boolean = false): NativeMdbxRevision =
        initialize(password, key, true, glitter)

    private suspend fun initialize(password: String, key: ByteArray?, create: Boolean, glitter: Boolean): NativeMdbxRevision {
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
                    guard(); MdbxNativeRuntime.ensureLoaded(); checkPath(target.parent)
                    if (create) {
                        if (Files.exists(target, NOFOLLOW_LINKS)) fail(NativeMdbxFailure.CHANGED)
                        require(password.isNotEmpty() && (!glitter || keyCopy != null && keyCopy.isNotEmpty()))
                    } else {
                        checkPath(target)
                        val migration = inspectVaultMigration(target.toString())
                        if (!migration.initialized || migration.unknownCriticalExtensions) fail(NativeMdbxFailure.UNSUPPORTED)
                        if (migration.requiresUpgrade) fail(NativeMdbxFailure.MIGRATION_REQUIRED)
                    }
                    val before = if (create) null else identity()
                    guard()
                    val vault = when {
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
            NativeMdbxPage(page.items.map { NativeMdbxCollection(it.collectionId, it.title, it.groupId, it.deleted) }, page.nextCursor, revision)
        }

    suspend fun objects(collectionId: String, expected: NativeMdbxRevision, cursor: String? = null, deleted: Boolean = false): NativeMdbxPage<NativeMdbxObject> =
        read(expected) { current, revision ->
            val page = if (deleted) current.vault.listDeletedObjectSummaries(collectionId, null, 100u, cursor)
                else current.vault.listObjectSummaries(collectionId, null, 100u, cursor)
            NativeMdbxPage(page.items.map(::summary), page.nextCursor, revision)
        }

    suspend fun reveal(id: String, expected: NativeMdbxRevision, forExport: Boolean = false): NativeMdbxDisclosure = read(expected) { current, _ ->
        if (forExport) {
            val authorization = current.vault.authorizeTigaOperation(MdbxTigaScope(MdbxTigaScopeType.ENTRY, id), MdbxTigaOperation.EXPORT_DATA, device)
            if (authorization.outcome !in setOf(MdbxAuthorizationOutcome.ALLOW, MdbxAuthorizationOutcome.ALLOW_WITH_CONSTRAINTS) ||
                authorization.constraints.isNotEmpty()) fail(NativeMdbxFailure.POLICY)
        }
        val item = current.vault.getObjectSummary(id) ?: fail(NativeMdbxFailure.CHANGED)
        val result = current.vault.revealObjectWithDeviceContextAndLimits(id, device, MdbxObjectDisclosureLimits(4uL * 1024uL * 1024uL))
        val decision = result.authorization
        if (decision.outcome !in setOf(MdbxAuthorizationOutcome.ALLOW, MdbxAuthorizationOutcome.ALLOW_WITH_CONSTRAINTS) ||
            decision.constraints.any { it.kind != MdbxAuthorizationConstraintKind.NO_PLAINTEXT_PERSISTENCE }) fail(NativeMdbxFailure.POLICY)
        val record = result.`object` ?: fail(NativeMdbxFailure.POLICY)
        if (record.objectId != item.objectId || record.collectionId != item.collectionId || record.objectTypeId != item.objectTypeId ||
            record.payloadSchemaVersion != item.payloadSchemaVersion) fail(NativeMdbxFailure.CHANGED)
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
        NativeMdbxDisclosure(summary(item), record.payloadJson, attachments.map {
            NativeMdbxAttachment(it.attachmentId, id, item.collectionId, it.fileName, it.mediaType, it.originalSize, it.contentHash)
        })
    }

    suspend fun apiTokens(collectionId: String, expected: NativeMdbxRevision, cursor: String? = null, deleted: Boolean = false): NativeMdbxPage<NativeMdbxTokenSummary> =
        read(expected) { current, revision ->
            val page = if (deleted) current.vault.listDeletedObjectSummaries(collectionId, "api-token", 100u, cursor)
                else current.vault.listObjectSummaries(collectionId, "api-token", 100u, cursor)
            NativeMdbxPage(page.items.map {
                NativeMdbxTokenSummary(summary(it), NativeMdbxTokenMetadataStore.favoriteAssignments(current.vault, it.objectId, it.collectionId).isNotEmpty())
            }, page.nextCursor, revision)
        }

    suspend fun apiTokenSummaries(expected: NativeMdbxRevision, ids: List<String>): List<NativeMdbxTokenSummary> {
        val saved = ids.toList()
        require(saved.size in 1..32 && saved.toSet().size == saved.size)
        return read(expected) { current, _ -> saved.map { id ->
            val item = current.vault.getObjectSummary(id) ?: fail(NativeMdbxFailure.CHANGED)
            if (item.objectTypeId != "api-token") fail(NativeMdbxFailure.CHANGED)
            NativeMdbxTokenSummary(summary(item), NativeMdbxTokenMetadataStore.favoriteAssignments(current.vault, id, item.collectionId).isNotEmpty())
        } }
    }

    /** Bounded intent is copied before suspension; one guarded transaction and one recovery file. */
    suspend fun changeApiTokens(expected: NativeMdbxRevision, targets: List<NativeMdbxObject>, favorite: Boolean? = null, restore: Boolean? = null): NativeMdbxWriteReceipt {
        val saved = targets.toList()
        require(saved.size in 1..32 && saved.map { it.id }.toSet().size == saved.size && (favorite == null) != (restore == null))
        val commands = read(expected) { current, _ -> buildList {
            for (target in saved) {
                val actual = current.vault.getObjectSummary(target.id) ?: fail(NativeMdbxFailure.CHANGED)
                if (summary(actual) != target || actual.objectTypeId != "api-token") fail(NativeMdbxFailure.CHANGED)
                if (favorite != null) {
                    if (actual.deleted) fail(NativeMdbxFailure.CHANGED)
                    addAll(NativeMdbxTokenMetadataStore.favoriteCommands(target.id, target.collectionId,
                        NativeMdbxTokenMetadataStore.favoriteAssignments(current.vault, target.id, target.collectionId), favorite))
                } else {
                    if (actual.deleted != restore) fail(NativeMdbxFailure.CHANGED)
                    add(if (restore == true) MdbxWriteCommand.RestoreEntry(target.id, target.collectionId)
                        else MdbxWriteCommand.DeleteEntry(target.id, target.collectionId))
                }
            }
            if (size !in 1..128) fail(NativeMdbxFailure.UNSUPPORTED)
        } }
        return write(expected, commands)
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
            moving.map { target ->
                val actual = current.vault.getObjectSummary(target.id) ?: fail(NativeMdbxFailure.CHANGED)
                if (summary(actual) != target || actual.deleted || actual.objectTypeId != "api-token" || actual.payloadSchemaVersion != 1u)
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

    suspend fun attachment(expected: NativeMdbxRevision, attachment: NativeMdbxAttachment): ByteArray =
        read(expected, rejected = { it.fill(0) }) { current, _ ->
            require(attachment.size <= NativeMdbxAttachmentLimits.MAX_BYTES.toULong())
            val currentAttachment = current.vault.getAttachment(attachment.id) ?: fail(NativeMdbxFailure.CHANGED)
            if (currentAttachment.deleted || currentAttachment.entryId != attachment.entryId ||
                currentAttachment.projectId != attachment.collectionId || currentAttachment.fileName != attachment.name ||
                currentAttachment.mediaType != attachment.mimeType || currentAttachment.originalSize != attachment.size ||
                currentAttachment.contentHash != attachment.sha256) fail(NativeMdbxFailure.CHANGED)
            val bytes = current.vault.readAttachmentContent(attachment.id, NativeMdbxAttachmentLimits.MAX_BYTES.toULong())
            try {
                val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
                    .joinToString("") { "%02x".format(it) }
                if (bytes.size.toULong() != attachment.size || !digest.equals(attachment.sha256, true)) fail(NativeMdbxFailure.CHANGED)
                bytes
            } catch (error: Throwable) { bytes.fill(0); throw error }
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
        val token = generation.get()
        return withContext(dispatcher) {
            mutex.withLock {
                ensureActive(); checkGeneration(token)
                val current = opened ?: fail(NativeMdbxFailure.LOCKED)
                validate(current, expected, token)
                val recoveryDir = target.parent.resolve(".monica-mdbx-recovery")
                if (!Files.exists(recoveryDir, NOFOLLOW_LINKS)) Files.createDirectory(recoveryDir)
                checkPath(recoveryDir)
                val backup = recoveryDir.resolve("${UUID.randomUUID()}.mdbx")
                val saved = current.vault.createBackup(backup.toString())
                if (saved.vaultId != current.vaultId || Files.size(backup).toULong() != saved.fileSizeBytes) fail(NativeMdbxFailure.RECOVERY)
                ensureActive(); validate(current, expected, token)
                val commit = try {
                    current.vault.executePcGuardedSnapshot(current.vaultId, expected.branches(), action.wire, value, device)
                } catch (cancelled: CancellationException) { lock(); throw cancelled }
                catch (_: Exception) { lock(); fail(NativeMdbxFailure.UNCERTAIN) }
                ensureActive(); checkGeneration(token); checkIdentity(current)
                NativeMdbxWriteReceipt(revision(current, token), backup.toString(), commit)
            }
        }
    }

    /** Commands are copied before suspension, so changing an editor cannot change an accepted intent. */
    suspend fun write(expected: NativeMdbxRevision, commands: List<MdbxWriteCommand>, attachments: List<MdbxAttachmentBatchCommand> = emptyList()): NativeMdbxWriteReceipt {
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
                val recoveryDir = target.parent.resolve(".monica-mdbx-recovery")
                if (!Files.exists(recoveryDir, NOFOLLOW_LINKS)) Files.createDirectory(recoveryDir)
                checkPath(recoveryDir)
                val backup = recoveryDir.resolve("${UUID.randomUUID()}.mdbx")
                val saved = current.vault.createBackup(backup.toString())
                if (saved.vaultId != current.vaultId || Files.size(backup).toULong() != saved.fileSizeBytes) fail(NativeMdbxFailure.RECOVERY)
                ensureActive(); validate(current, expected, token)
                val result = try {
                    if (attachmentIntent.isEmpty()) current.vault.executeGuardedWriteOperation(current.vaultId, expected.branches(), UUID.randomUUID().toString(), intent)
                    else current.vault.executePcGuardedCompositeWrite(current.vaultId, expected.branches(), UUID.randomUUID().toString(), intent, attachmentIntent)
                } catch (cancelled: CancellationException) { lock(); throw cancelled }
                catch (_: Exception) { lock(); fail(NativeMdbxFailure.UNCERTAIN) }
                ensureActive(); checkGeneration(token); checkIdentity(current)
                NativeMdbxWriteReceipt(revision(current, token), backup.toString(), result.commitId)
            }
        } } finally {
            attachmentIntent.forEach { when (it) {
                is MdbxAttachmentBatchCommand.Create -> it.content.fill(0)
                is MdbxAttachmentBatchCommand.Replace -> it.content.fill(0)
                else -> Unit
            } }
        }
    }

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

    private fun revision(current: Opened, token: Long) = NativeMdbxRevision(owner, token, current.vaultId, current.vault.listBranches())
    private fun validate(current: Opened, revision: NativeMdbxRevision, token: Long) {
        checkGeneration(token)
        if (revision.owner !== owner || revision.generation != token || revision.vaultId != current.vaultId) fail(NativeMdbxFailure.CHANGED)
        checkIdentity(current)
        if (!revision.matches(current.vault.listBranches())) fail(NativeMdbxFailure.CHANGED)
    }
    private fun checkGeneration(token: Long) { if (generation.get() != token) fail(NativeMdbxFailure.LOCKED) }
    private fun checkIdentity(current: Opened) { if (identity() != current.identity) { lock(); fail(NativeMdbxFailure.CHANGED) } }
    private fun identity(): Any {
        checkPath(target)
        val attrs = Files.readAttributes(target, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
        if (!attrs.isRegularFile) fail(NativeMdbxFailure.INVALID_PATH)
        return attrs.fileKey() ?: if (System.getProperty("os.name").startsWith("Windows")) windowsFileIdentity(target)
        else try {
            listOf(Files.getAttribute(target, "unix:dev", NOFOLLOW_LINKS), Files.getAttribute(target, "unix:ino", NOFOLLOW_LINKS))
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
    private fun summary(item: MdbxObjectSummary) = NativeMdbxObject(item.objectId, item.collectionId, item.objectTypeId,
        item.title, item.payloadSchemaVersion, item.headCommitId, item.deleted)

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
        private val retirement = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
        private fun fail(reason: NativeMdbxFailure): Nothing = throw NativeMdbxException(reason)
    }
}
