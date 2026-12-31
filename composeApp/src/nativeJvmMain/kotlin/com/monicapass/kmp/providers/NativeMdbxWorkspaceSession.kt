package com.monicapass.kmp.providers
import com.monicapass.kmp.mdbx.*
import com.monicapass.kmp.providers.mdbx.*
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlinx.coroutines.*
import uniffi.mdbx_ffi.MdbxWriteCommand
private class Revision(val native: NativeMdbxRevision) : MdbxRevision { override val writeAllowed get() = native.writeAllowed; override val frontierProof get() = native.frontierProof; override val vaultIdentity get() = native.vaultId }
private fun MdbxRevision.native() = (this as? Revision)?.native ?: throw MdbxWorkspaceException(MdbxProblem.CHANGED)
open class NativeMdbxWorkspaceSession(private val path: Path, private val access: NativeMdbxJournalAccess, private val exporter: (suspend (Path) -> String?)? = null) : MdbxWorkspaceSession {
    private lateinit var native: NativeMdbxSession
    private var incomingBootstrap: String? = null
    final override var readOnlyRecovery = false
        private set
    override val remoteSyncAvailable get() = !readOnlyRecovery
    override suspend fun checkDownloadedBootstrap(digest: String) = withContext(Dispatchers.IO) {
        require(!::native.isInitialized && digest.matches(Regex("[0-9a-f]{64}")) &&
            Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS) && path.toRealPath() == path.toAbsolutePath().normalize())
        incomingBootstrap = digest
    }
    override suspend fun registerDownloadedRemote(account: SavedWebDavConnection, path: String): Unit = call {
        com.monicapass.kmp.providers.mdbx.sync.nativeRemoteSync(native, access, account, path, checkNotNull(incomingBootstrap), registrationOnly = true)
        incomingBootstrap = null
    }
    override suspend fun reviewRemote(account: SavedWebDavConnection, path: String) = call {
        checkNotNull(com.monicapass.kmp.providers.mdbx.sync.nativeRemoteSync(native, access, account, path, reviewOnly = true).status)
    }
    override suspend fun synchronizeRemote(account: SavedWebDavConnection, path: String) = call {
        com.monicapass.kmp.providers.mdbx.sync.nativeRemoteSync(native, access, account, path, incomingBootstrap)
            .also { incomingBootstrap = null }
    }
    override suspend fun synchronizeOneDrive(drive: com.monicapass.kmp.providers.cloud.CloudDrive, path: String,
        registrationOnly: Boolean, reviewOnly: Boolean) = call {
        com.monicapass.kmp.providers.mdbx.sync.nativeObjectSync(native, access, drive.accountIdentity,
            "OneDrive", path, incomingBootstrap, registrationOnly, reviewOnly) { OneDriveMdbxClient(drive) }
            .also { if (!reviewOnly) incomingBootstrap = null }
    }
    override val completeBackupAvailable get() = !readOnlyRecovery && exporter != null
    override suspend fun exportComplete(expected: MdbxRevision): String? = call {
        val transport = exporter ?: throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
        val directory = withContext(Dispatchers.IO) { Files.createTempDirectory(path.parent, ".mdbx-export-") }
        try {
            native.copyComplete(expected.native(), directory.resolve("vault.mdbx"))
            val archive = directory.resolve("vault.mdbx.zip")
            withContext(Dispatchers.IO) { NativeMdbxPackage.pack(directory.resolve("vault.mdbx"), archive) }
            currentCoroutineContext().ensureActive()
            transport(archive)
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                Files.walk(directory).use { files -> files.sorted(Comparator.reverseOrder()).forEach(Files::delete) }
            }
        }
    }
    override val durableOperations = true
    override suspend fun treeInfo(expected: MdbxRevision, root: String, moving: Boolean): MdbxTreeInfo = call {
        native.treeInfo(expected.native(), root, moving).let { MdbxTreeInfo(it.digest, it.policy, it.folders, it.items, it.files, it.bytes) }
    }
    override suspend fun checkTreeDestination(expected: MdbxRevision, root: String, policy: String) = call {
        native.checkTreeDestination(expected.native(), root, policy)
    }
    override suspend fun treeReceipt(expected: MdbxRevision, operation: String): Boolean = call {
        native.treeReceipt(expected.native(), operation)
    }
    override suspend fun installTree(expected: MdbxRevision, source: MdbxWorkspaceSession, from: MdbxRevision, plan: MdbxTreeIntent) = call {
        val donor = (source as? NativeMdbxWorkspaceSession)?.takeUnless { it.readOnlyRecovery }?.native ?: throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
        saved(native.installTree(expected.native(), donor, from.native(), plan.root, plan.info.digest, plan.installId))
    }
    override suspend fun retireTree(expected: MdbxRevision, target: MdbxWorkspaceSession, to: MdbxRevision, plan: MdbxTreeIntent) = call {
        val destination = (target as? NativeMdbxWorkspaceSession)?.takeUnless { it.readOnlyRecovery }?.native ?: throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
        saved(native.retireTree(expected.native(), plan.root, plan.info.digest, plan.retireId, destination, to.native()))
    }
    protected open val allowSealedUpgrade = true
    protected open fun recoverySource(): Path = path

    final override suspend fun openRecoveryReader(password: String, key: ByteArray?): MdbxRevision = call(read = true) {
        if (::native.isInitialized) native.close()
        check(incomingBootstrap == null)
        readOnlyRecovery = true
        native = NativeMdbxSession(recoverySource(), "read-only-recovery", recoveryReader = true)
        Revision(native.open(password,key))
    }
    override suspend fun sourceIdentity() = call(read = true) { native.currentSourceIdentity() }
    override suspend fun open(password: String, key: ByteArray?, create: Boolean, glitter: Boolean): MdbxRevision = call(read = true) {
        if (::native.isInitialized) native.close()
        val journals = access.journalFactory()
        val id = if (create || incomingBootstrap != null) access.deviceId() else access.identityForOpening()
        readOnlyRecovery = id == null
        native = if (id != null) NativeMdbxSession(path, id, journalFactory = journals, portableCredential = ::nativePortableCredential,
            allowSealedUpgrade = allowSealedUpgrade)
            else NativeMdbxSession(path, "read-only-recovery", recoveryReader = true)
        val bootstrap = incomingBootstrap
        require(bootstrap == null || !create)
        Revision(if (create) native.create(password, key, glitter) else native.open(password, key, bootstrap))
    }
    override suspend fun pendingOperations() = call { native.pendingOperations().map {
        MdbxPendingOperation(it.id, it.proof, it.commitId, it.status.name, it.recoveryPath, it.reviewed)
    } }
    override suspend fun acknowledgeOperation(operation: MdbxPendingOperation) = call { native.acknowledgeOperation(operation.id, operation.proof, operation.commitId) }
    override suspend fun reviewUnknownOperation(operation: MdbxPendingOperation): MdbxRevision = call { Revision(native.reviewUnknownOperation(operation.id, operation.proof)) }
    override suspend fun authorizeNewAction(expected: MdbxRevision, operations: List<MdbxPendingOperation>) = call {
        native.authorizeNewAction(expected.native(), operations.associate { it.id to it.proof })
    }
    private fun saved(result: NativeMdbxWriteReceipt) = MdbxWriteResult(Revision(result.revision), result.recoveryPath,
        result.operationId?.let { MdbxPendingOperation(it, requireNotNull(result.proof), result.commitId, "COMMITTED", result.recoveryPath) }, result.noOp)
    override suspend fun folders(cursor: String?, expected: MdbxRevision?, deleted: Boolean) = call(read = true) {
        val page = native.collections(cursor, expected?.native(), deleted)
        MdbxPage(page.items.map { MdbxFolder(it.id, it.title, it.parentId, it.deleted, it.writeAllowed) }, page.cursor, Revision(page.revision))
    }
    override suspend fun items(folder: String, expected: MdbxRevision, cursor: String?, deleted: Boolean) = call(read = true) {
        val page = native.objects(folder, expected.native(), cursor, deleted)
        MdbxPage(page.items.map(::item), page.cursor, Revision(page.revision))
    }
    override suspend fun searchItems(expected: MdbxRevision, query: String, folder: String, type: String?, deleted: Boolean, cursor: String?) = call(read = true) {
        val page = native.searchObjects(expected.native(), query, folder, type, deleted, cursor)
        MdbxPage(page.items.map(::item), page.cursor, Revision(page.revision))
    }
    override suspend fun apiTokens(folder: String, expected: MdbxRevision, cursor: String?, deleted: Boolean) = call(read = true) {
        val page = native.apiTokens(folder, expected.native(), cursor, deleted)
        MdbxPage(page.items.map { item(it.item).copy(favorite = it.favorite) }, page.cursor, Revision(page.revision))
    }
    override suspend fun saveLoginProject(expected: MdbxRevision, group: String, original: List<MdbxDetail>,
        edited: List<MdbxLoginDraft>): MdbxWriteResult = call {
        val rows = readLoginProject(expected, group)
        if (rows.size != original.size || rows.indices.any { rows[it].item != original[it].item || rows[it].payload != original[it].payload ||
                rows[it].attachments != original[it].attachments }) throw MdbxWorkspaceException(MdbxProblem.CHANGED)
        validateProjectRows(rows, edited)
        val commands = rows.mapIndexedNotNull { index, row ->
            val draft = edited[index]; val before = MdbxLoginPayload.decode(row)
            if (before == draft) null else MdbxWriteCommand.UpdateEntry(row.item.id, row.item.folderId, row.item.type,
                draft.title, MdbxLoginPayload.encode(row, draft))
        }
        if (commands.isEmpty()) MdbxWriteResult(expected, "", noOp = true) else saved(native.write(expected.native(), commands))
    }
    override suspend fun changeApiTokens(expected: MdbxRevision, targets: List<MdbxItem>, favorite: Boolean?, restore: Boolean?) = call {
        val saved = targets.toList()
        val summaries = native.apiTokenSummaries(expected.native(), saved.map { it.id })
        if (summaries.map { item(it.item).copy(favorite = it.favorite) } != saved) throw MdbxWorkspaceException(MdbxProblem.CHANGED)
        val result = native.changeApiTokens(expected.native(), summaries.map { it.item }, favorite, restore)
        saved(result)
    }
    override suspend fun moveApiTokens(expected: MdbxRevision, targets: List<MdbxItem>, destination: String) = call {
        val saved = targets.toList()
        val summaries = native.apiTokenSummaries(expected.native(), saved.map { it.id })
        if (summaries.map { item(it.item).copy(favorite = it.favorite) } != saved) throw MdbxWorkspaceException(MdbxProblem.CHANGED)
        val result = native.moveApiTokens(expected.native(), summaries.map { it.item }, destination)
        saved(result)
    }
    override suspend fun clipboardTtlMillis(id: String, expected: MdbxRevision): Long = call(read = true) {
        native.clipboardTtlMillis(id, expected.native())
    }
    override suspend fun reveal(id: String, expected: MdbxRevision) = call(read = true) {
        val detail = native.reveal(id, expected.native())
        val metadata = if (detail.item.type == "api-token" && detail.item.schemaVersion == 1u) native.apiTokenMetadata(id, expected.native()) else null
        MdbxDetail(item(detail.item), detail.payload, detail.attachments.map {
            require(it.size <= Long.MAX_VALUE.toULong())
            MdbxAttachment(it.id, it.entryId, it.collectionId, it.name, it.mimeType, it.size.toLong(), it.sha256)
        }, metadata?.let { MdbxTokenMetadata(it.payload ?: MdbxApiTokenMetadata.empty(), it.favorite) })
    }
    override suspend fun unlinkedLogin(id: String, expected: MdbxRevision) = call(read = true) { native.unlinkedLogin(id, expected.native()) }
    override suspend fun unlinkedLogins(ids: List<String>, expected: MdbxRevision) =
        call(read = true) { native.unlinkedLogins(ids, expected.native()) }
    override suspend fun retireLogins(ids: Set<String>, folder: String, expected: MdbxRevision) = call {
        require(durableOperations && ids.size in 1..128)
        saved(native.retireUnlinkedLogins(expected.native(), ids.toList(), folder))
    }
    override suspend fun exportItem(id: String, expected: MdbxRevision) = call {
        toDetail(native.reveal(id, expected.native(), forExport = true))
    }
    override suspend fun exportItems(ids: List<String>, expected: MdbxRevision) = call {
        native.revealBatch(ids, expected.native(), forExport = true).map(::toDetail)
    }
    private fun toDetail(detail: NativeMdbxDisclosure) = MdbxDetail(item(detail.item), detail.payload, detail.attachments.map {
        require(it.size <= Long.MAX_VALUE.toULong())
        MdbxAttachment(it.id, it.entryId, it.collectionId, it.name, it.mimeType, it.size.toLong(), it.sha256)
    })

    override suspend fun write(expected: MdbxRevision, change: MdbxChange) = writeBatch(expected, listOf(change))

    override suspend fun writeBatch(expected: MdbxRevision, changes: List<MdbxChange>) = call {
        val savedChanges = changes.toList()
        require(savedChanges.size in 1..128)
        // Only independent new records and their parent folders can be coalesced.
        // Existing objects retain their individual review and revision boundaries.
        if (savedChanges.size > 1) require(savedChanges.all { change ->
            when (change) {
                is MdbxChange.Folder -> change.id == null && change.action == MdbxFolderAction.SAVE && change.createId != null
                is MdbxChange.Entry -> change.id == null && change.createId != null && change.type != "api-token"
                else -> false
            }
        })
        val commands = mutableListOf<MdbxWriteCommand>()
        val assets = mutableListOf<uniffi.mdbx_ffi.MdbxAttachmentBatchCommand>()
        for (change in savedChanges) prepareChange(expected, change, commands, assets)
        saved(native.write(expected.native(), commands, assets))
    }

    private suspend fun prepareChange(
        expected: MdbxRevision, change: MdbxChange, commands: MutableList<MdbxWriteCommand>,
        assets: MutableList<uniffi.mdbx_ffi.MdbxAttachmentBatchCommand>,
    ) {
        val reviewedItem = when (change) {
            is MdbxChange.Trash -> change.item
            is MdbxChange.Move -> change.item
            else -> null
        }
        if (reviewedItem != null) {
            val actual = item(native.objectSummary(reviewedItem.id, expected.native()))
            if (actual != reviewedItem.copy(favorite = false) || actual.deleted != (change is MdbxChange.Trash && change.restore))
                throw MdbxWorkspaceException(MdbxProblem.CHANGED)
            if (!actual.knownSchema()) throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
        }
        val entryChange = change as? MdbxChange.Entry
        entryChange?.createId?.let { require(entryChange.id == null && UUID.fromString(it).toString() == it) }
        val entryId = entryChange?.id ?: entryChange?.createId ?: UUID.randomUUID().toString()
        val metadataCommands = if (change is MdbxChange.Entry && change.type == "api-token") {
            val metadata = change.tokenMetadata ?: throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
            require(MdbxApiTokenPayload.isValidStorageName(change.title) && MdbxApiTokenPayload.isValidForStorage(change.payload))
            require(MdbxApiTokenMetadata.valid(metadata.payload))
            val token = MdbxApiTokenPayload.text(MdbxApiTokenPayload.decode(change.payload), "token")
            require(token.length < 16 || !change.title.contains(token))
            val previous = change.id?.let {
                val original = native.reveal(it, expected.native())
                require(MdbxApiTokenPayload.decode(original.payload) != null)
                native.apiTokenMetadata(it, expected.native())
            }
            NativeMdbxTokenMetadataStore.commands(entryId, change.folder, previous, metadata.payload, metadata.favorite)
        } else {
            require(change !is MdbxChange.Entry || change.tokenMetadata == null)
            emptyList()
        }
        val attachments = if (change is MdbxChange.Entry) {
            require(change.title.isNotBlank() && change.title.length <= 512)
            require(change.payload.encodeToByteArray().size <= 1024 * 1024)
            require(kotlinx.serialization.json.Json.parseToJsonElement(change.payload) is kotlinx.serialization.json.JsonObject)
            val old = change.id?.let { native.reveal(it, expected.native()) }
            require(old == null || old.item.schemaVersion == 1u && old.item.collectionId == change.folder && old.item.type == change.type)
            val candidate = MdbxDetail(MdbxItem(entryId, change.folder, change.type, change.title, 1u, false), change.payload)
            if (!candidate.editablePayload() || old != null && !MdbxDetail(item(old.item), old.payload).editablePayload())
                throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
            val existing = old?.attachments.orEmpty()
            require(change.removed.all { id -> existing.any { it.id == id } })
            if (change.type == "api-token" && change.removed.isNotEmpty()) {
                val previous = change.id?.let { native.apiTokenMetadata(it, expected.native()).payload } ?: MdbxApiTokenMetadata.empty()
                require(existing.filter { it.id in change.removed }.all {
                    !MdbxApiTokenMetadata.referencesAttachment(previous ?: MdbxApiTokenMetadata.empty(), it.name) &&
                        !MdbxApiTokenMetadata.referencesAttachment(change.tokenMetadata!!.payload, it.name)
                })
            }
            require(existing.size - change.removed.size + change.uploads.size <= MdbxAttachmentLimits.MAX_COUNT)
            require(change.uploads.sumOf { it.bytes.size.toLong() } <= MdbxAttachmentLimits.MAX_BYTES)
            change.uploads.map { upload ->
                require(upload.name.isNotBlank() && upload.name.length <= 512)
                uniffi.mdbx_ffi.MdbxAttachmentBatchCommand.Create(UUID.randomUUID().toString(), change.folder,
                    entryId, upload.name, upload.mimeType, upload.bytes)
            } + change.removed.map { uniffi.mdbx_ffi.MdbxAttachmentBatchCommand.Delete(it) }
        } else emptyList()
        val command = when (change) {
            is MdbxChange.Folder -> when (change.action) {
                MdbxFolderAction.SAVE -> {
                    require(change.title.isNotBlank() && change.title.length <= 512)
                    if (change.id == null) {
                        val id = change.createId ?: UUID.randomUUID().toString()
                        require(UUID.fromString(id).toString() == id)
                        MdbxWriteCommand.CreateProjectWithParent(id, change.title, change.parent)
                    }
                    else MdbxWriteCommand.RenameProject(change.id, change.title)
                }
                MdbxFolderAction.MOVE -> MdbxWriteCommand.MoveProject(requireNotNull(change.id), change.parent)
                MdbxFolderAction.TRASH -> MdbxWriteCommand.DeleteProject(requireNotNull(change.id))
                MdbxFolderAction.RESTORE -> MdbxWriteCommand.RestoreProject(requireNotNull(change.id), change.parent)
            }
            is MdbxChange.Entry -> {
                val payload = if (change.type == "api-token") MdbxApiTokenPayload.forStorage(change.payload, change.title) else change.payload
                if (change.id == null) MdbxWriteCommand.CreateEntry(entryId, change.folder, change.type, change.title, payload)
                else MdbxWriteCommand.UpdateEntry(change.id, change.folder, change.type, change.title, payload)
            }
            is MdbxChange.Trash -> if (change.restore) MdbxWriteCommand.RestoreEntry(change.item.id, change.item.folderId)
                else MdbxWriteCommand.DeleteEntry(change.item.id, change.item.folderId)
            is MdbxChange.Move -> MdbxWriteCommand.MoveEntry(change.item.id, change.item.folderId, change.folder)
        }
        if (change is MdbxChange.Entry && change.type == "api-token") {
            val previous = change.id?.let { native.apiTokenMetadata(it, expected.native()).payload } ?: MdbxApiTokenMetadata.empty()
            val retained = change.id?.let { native.reveal(it, expected.native()).attachments }.orEmpty().filterNot { it.id in change.removed }
            val content = com.monicapass.kmp.ui.providers.MdbxTokenContent
            val descriptors = retained.map { file ->
                com.monicapass.kmp.domain.VaultAttachment(file.id, com.monicapass.kmp.domain.VaultAttachment.SOURCE_LOCAL,
                    file.name, file.mimeType ?: "application/octet-stream", file.size.toLong(), file.sha256,
                    createdAtEpochMillis = 0, updatedAtEpochMillis = 0)
            } + change.uploads.mapIndexed { index, upload -> content.attachment(upload, "upload-$index") }
            content.validateChange(previous ?: MdbxApiTokenMetadata.empty(), change.tokenMetadata!!.payload, descriptors).forEach { required ->
                retained.singleOrNull { it.id == required.id }?.let { descriptor ->
                    val bytes = native.attachment(expected.native(), descriptor)
                    try { require(bytes.size.toLong() == required.sizeBytes && content.digest(bytes) == required.sha256Hex) }
                    finally { bytes.fill(0) }
                }
            }
        }
        commands += command
        commands += metadataCommands
        assets += attachments
    }
    override suspend fun history(expected: MdbxRevision, cursor: String?) = call(read = true) {
        val page = native.history(expected.native(), cursor)
        MdbxPage(page.items.map { MdbxCommit(it.id, it.createdAt, it.deviceId, it.kind,
            it.changes.map { change -> MdbxCommitChange(change.objectType, change.objectId, change.action, change.fields) }) }, page.cursor, Revision(page.revision))
    }
    override suspend fun attachment(expected: MdbxRevision, attachment: MdbxAttachment) = call {
        native.attachment(expected.native(), NativeMdbxAttachment(attachment.id, attachment.entryId, attachment.folderId,
            attachment.name, attachment.mimeType, attachment.size.toULong(), attachment.sha256))
    }
    override suspend fun snapshots(expected: MdbxRevision, cursor: String?) = call {
        val page = native.snapshots(expected.native(), cursor)
        MdbxPage(page.items.map { MdbxSnapshot(it.id, it.name, it.time, it.automatic, it.intact) }, page.cursor, Revision(page.revision))
    }
    override suspend fun snapshotPreview(expected: MdbxRevision, id: String) = call {
        val preview = native.snapshotPreview(expected.native(), id)
        fun nodes(items: List<NativeMdbxSnapshotNode>) = items.map { MdbxSnapshotNode(it.id, it.name, it.path, it.type, it.status, it.parentId) }
        MdbxSnapshotPreview(preview.id, nodes(preview.current), nodes(preview.saved))
    }
    override suspend fun changeSnapshot(expected: MdbxRevision, action: MdbxSnapshotAction, value: String) = call {
        val result = native.changeSnapshot(expected.native(), NativeMdbxSnapshotAction.valueOf(action.name), value)
        saved(result)
    }
    override fun lock() { if (::native.isInitialized) native.lock() }
    internal suspend fun closeAndWait() { if (::native.isInitialized) native.close() }
    private fun item(item: NativeMdbxObject) = MdbxItem(item.id, item.collectionId, item.type, item.title, item.schemaVersion, item.deleted, writeAllowed = item.writeAllowed)
    // New operations are denied in recovery unless explicitly reviewed as read-only.
    private suspend fun <T> call(read: Boolean = false, block: suspend () -> T): T = try {
        if (readOnlyRecovery && !read) throw MdbxWorkspaceException(MdbxProblem.RECOVERY)
        block()
    }
    catch (failure: com.monicapass.kmp.providers.mdbx.sync.UnconfirmedUpload) {
        throw MdbxSyncException(MdbxSyncStatus.UNCONFIRMED, failure.retryAfterMillis)
    }
    catch (error: NativeMdbxException) { throw MdbxWorkspaceException(when (error.reason) {
        NativeMdbxFailure.LOCKED -> MdbxProblem.LOCKED
        NativeMdbxFailure.CHANGED -> MdbxProblem.CHANGED
        NativeMdbxFailure.MIGRATION_REQUIRED -> MdbxProblem.MIGRATION_REQUIRED
        NativeMdbxFailure.POLICY -> MdbxProblem.POLICY
        NativeMdbxFailure.UNSUPPORTED -> MdbxProblem.UNSUPPORTED
        NativeMdbxFailure.RECOVERY -> MdbxProblem.RECOVERY
        NativeMdbxFailure.UNCERTAIN -> MdbxProblem.UNCERTAIN
        NativeMdbxFailure.INVALID_PATH -> MdbxProblem.FAILED
    }) }
}
