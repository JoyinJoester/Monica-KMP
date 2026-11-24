package com.monicapass.kmp.providers

import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.exchange.ExchangeFileType
import com.monicapass.kmp.mdbx.*
import com.monicapass.kmp.providers.mdbx.*
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.UUID
import kotlinx.coroutines.*
import uniffi.mdbx_ffi.MdbxWriteCommand

class DesktopMdbxWorkspaceGateway(private val files: DesktopExchangeFileGateway) : MdbxWorkspaceGateway {
    override val available = System.getProperty("os.name").startsWith("Windows") && System.getProperty("os.arch") in setOf("amd64", "x86_64")
    override suspend fun choose(create: Boolean): SavedMdbxConnection? {
        val selected = files.chooseFile(create, if (create) "vault.mdbx" else null, listOf(ExchangeFileType("MDBX", listOf("mdbx")))) ?: return null
        val file = if (create && !selected.name.endsWith(".mdbx", true)) java.io.File(selected.parentFile, selected.name + ".mdbx") else selected
        return SavedMdbxConnection(file.absolutePath, file.name)
    }
    override suspend fun chooseKey(): ByteArray? {
        val file = files.chooseFile(false, null, listOf(ExchangeFileType("Key file", listOf("key", "keyx", "bin")))) ?: return null
        return withContext(Dispatchers.IO) {
            val path = file.toPath()
            require(Files.isRegularFile(path, NOFOLLOW_LINKS))
            Files.newInputStream(path, NOFOLLOW_LINKS).use { input ->
                input.readNBytes(1024 * 1024 + 1).also { require(it.size in 1..1024 * 1024 && input.read() == -1) }
            }
        }
    }
    override suspend fun chooseAttachment(): MdbxUpload? {
        val picked = files.openBounded(emptyList(), MdbxAttachmentLimits.MAX_BYTES.toInt()) ?: return null
        return MdbxUpload(picked.displayName, java.net.URLConnection.guessContentTypeFromName(picked.displayName), picked.bytes)
    }
    override fun session(location: String): MdbxWorkspaceSession = DesktopMdbxWorkspaceSession(NativeMdbxSession(Path.of(location), "monica-pc-${UUID.randomUUID()}"))
}

private class Revision(val native: NativeMdbxRevision) : MdbxRevision
private fun MdbxRevision.native() = (this as? Revision)?.native ?: throw MdbxWorkspaceException(MdbxProblem.CHANGED)
private class DesktopMdbxWorkspaceSession(private val native: NativeMdbxSession) : MdbxWorkspaceSession {
    override suspend fun open(password: String, key: ByteArray?, create: Boolean, glitter: Boolean) = call {
        Revision(if (create) native.create(password, key, glitter) else native.open(password, key))
    }
    override suspend fun folders(cursor: String?, expected: MdbxRevision?, deleted: Boolean) = call {
        val page = native.collections(cursor, expected?.native(), deleted)
        MdbxPage(page.items.map { MdbxFolder(it.id, it.title, it.parentId, it.deleted) }, page.cursor, Revision(page.revision))
    }
    override suspend fun items(folder: String, expected: MdbxRevision, cursor: String?, deleted: Boolean) = call {
        val page = native.objects(folder, expected.native(), cursor, deleted)
        MdbxPage(page.items.map(::item), page.cursor, Revision(page.revision))
    }
    override suspend fun apiTokens(folder: String, expected: MdbxRevision, cursor: String?, deleted: Boolean) = call {
        val page = native.apiTokens(folder, expected.native(), cursor, deleted)
        MdbxPage(page.items.map { item(it.item).copy(favorite = it.favorite) }, page.cursor, Revision(page.revision))
    }
    override suspend fun changeApiTokens(expected: MdbxRevision, targets: List<MdbxItem>, favorite: Boolean?, restore: Boolean?) = call {
        val saved = targets.toList()
        val summaries = native.apiTokenSummaries(expected.native(), saved.map { it.id })
        if (summaries.map { item(it.item).copy(favorite = it.favorite) } != saved) throw MdbxWorkspaceException(MdbxProblem.CHANGED)
        val result = native.changeApiTokens(expected.native(), summaries.map { it.item }, favorite, restore)
        MdbxWriteResult(Revision(result.revision), result.recoveryPath)
    }
    override suspend fun moveApiTokens(expected: MdbxRevision, targets: List<MdbxItem>, destination: String) = call {
        val saved = targets.toList()
        val summaries = native.apiTokenSummaries(expected.native(), saved.map { it.id })
        if (summaries.map { item(it.item).copy(favorite = it.favorite) } != saved) throw MdbxWorkspaceException(MdbxProblem.CHANGED)
        val result = native.moveApiTokens(expected.native(), summaries.map { it.item }, destination)
        MdbxWriteResult(Revision(result.revision), result.recoveryPath)
    }
    override suspend fun reveal(id: String, expected: MdbxRevision) = call {
        val detail = native.reveal(id, expected.native())
        val metadata = if (detail.item.type == "api-token" && detail.item.schemaVersion == 1u) native.apiTokenMetadata(id, expected.native()) else null
        MdbxDetail(item(detail.item), detail.payload, detail.attachments.map {
            require(it.size <= Long.MAX_VALUE.toULong())
            MdbxAttachment(it.id, it.entryId, it.collectionId, it.name, it.mimeType, it.size.toLong(), it.sha256)
        }, metadata?.let { MdbxTokenMetadata(it.payload ?: MdbxApiTokenMetadata.empty(), it.favorite) })
    }
    override suspend fun exportItem(id: String, expected: MdbxRevision) = call {
        val detail = native.reveal(id, expected.native(), forExport = true)
        MdbxDetail(item(detail.item), detail.payload, detail.attachments.map {
            require(it.size <= Long.MAX_VALUE.toULong())
            MdbxAttachment(it.id, it.entryId, it.collectionId, it.name, it.mimeType, it.size.toLong(), it.sha256)
        })
    }
    override suspend fun write(expected: MdbxRevision, change: MdbxChange) = call {
        val entryId = (change as? MdbxChange.Entry)?.id ?: UUID.randomUUID().toString()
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
            is MdbxChange.Folder -> if (change.id == null) MdbxWriteCommand.CreateProjectWithParent(UUID.randomUUID().toString(), change.title, change.parent)
                else MdbxWriteCommand.RenameProject(change.id, change.title)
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
        val result = native.write(expected.native(), listOf(command) + metadataCommands, attachments)
        MdbxWriteResult(Revision(result.revision), result.recoveryPath)
    }
    override suspend fun history(expected: MdbxRevision, cursor: String?) = call {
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
        MdbxWriteResult(Revision(result.revision), result.recoveryPath)
    }
    override fun lock() = native.lock()
    private fun item(item: NativeMdbxObject) = MdbxItem(item.id, item.collectionId, item.type, item.title, item.schemaVersion, item.deleted)
    private suspend fun <T> call(block: suspend () -> T): T = try { block() }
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
