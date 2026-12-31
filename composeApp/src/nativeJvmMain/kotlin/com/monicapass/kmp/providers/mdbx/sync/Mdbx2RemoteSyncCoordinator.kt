package com.monicapass.kmp.providers.mdbx.sync

import com.monicapass.kmp.providers.providerSha256
import com.monicapass.kmp.providers.mdbx.MdbxSyncException
import com.monicapass.kmp.providers.mdbx.MdbxSyncStatus
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Shared transport coordinator for the Rust-owned incremental sync protocol.
 *
 * It never writes engine tables. Checkpoints advance only after immutable
 * remote publication or an atomic Rust apply has completed.
 */
internal class Mdbx2RemoteSyncCoordinator(
    private val rootDirectory: File,
    private val sessions: Mdbx2SyncSessionProvider,
    private val stateStore: MdbxSyncStateStore,
    private val nowMillis: () -> Long = System::currentTimeMillis
) {
    private val pendingDirectory = File(rootDirectory, "pending")
    private val incomingDirectory = File(rootDirectory, "incoming")
    private val blobDirectory = File(rootDirectory, "blob-transfer")
    private val sidecarStore = MdbxSyncSidecarStore(rootDirectory)
    private val locks = ConcurrentHashMap<Long, Mutex>()

    /**
     * Downloads the immutable bootstrap into [destination] and publishes it
     * atomically. State is intentionally registered separately, after the
     * caller has created the local database row and verified its credentials.
     */
    suspend fun downloadBootstrapTo(
        remoteVaultPath: String,
        transport: MdbxRemoteTransport,
        destination: File
    ): Long = withContext(Dispatchers.IO) {
        // Per-vault operations are serialized by [lock] once a database id
        // exists. Bootstrap download happens before that row exists.
        ensureLocalDirectories()
        transport.testConnection()
        val normalizedPath = MdbxRemoteSyncPaths.normalizePath(remoteVaultPath)
        val parent = destination.parentFile
            ?: throw IOException("MDBX2 bootstrap destination has no parent")
        check(parent.exists() || parent.mkdirs()) {
            "Cannot create MDBX2 bootstrap destination directory"
        }
        val temporary = File.createTempFile("bootstrap-download-", ".mdbx", parent)
        try {
            transport.readTo(normalizedPath, temporary)
            require(temporary.isFile && temporary.length() > 0L) {
                "MDBX2 remote bootstrap is empty"
            }
            atomicReplace(temporary, destination)
            destination.length()
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    suspend fun publishBootstrap(
        databaseId: Long,
        remoteVaultPath: String,
        transport: MdbxRemoteTransport
    ): Mdbx2RemoteBootstrapResult = lock(databaseId) {
        sessions.withSession(databaseId) { engine ->
            transport.testConnection()
            ensureLocalDirectories()
            val previous = stateStore.read(databaseId)
            require(previous.exportCheckpoint == null && previous.bootstrapCheckpoint == null)
            val pending = previous.pendingBootstrap ?: run {
                val file = File(rootDirectory, "bootstrap-$databaseId-${UUID.randomUUID()}.mdbx")
                check(!file.exists())
                val snapshot = engine.createBootstrap(file)
                require(snapshot.vaultId == engine.vaultId && file.length() == snapshot.fileSizeBytes.toLong())
                MdbxPendingBootstrap(file.name, MdbxRemoteSyncPaths.sha256Hex(file), file.length(), snapshot.vaultId, snapshot.checkpoint).also {
                    stateStore.write(databaseId, previous.copy(pendingBootstrap = it))
                }
            }
            val bootstrapFile = pendingBootstrapFile(databaseId, engine, pending)
            var done = false
            try {
                val bootstrap = Mdbx2BootstrapInfo(pending.vaultId, pending.checkpoint, pending.size.toULong())
                require(bootstrap.vaultId == engine.vaultId) { "MDBX2 bootstrap vault identity mismatch" }
                ensureRemoteParent(transport, remoteVaultPath)
                transport.writeFrom(
                    path = MdbxRemoteSyncPaths.normalizePath(remoteVaultPath),
                    source = bootstrapFile,
                    mode = MdbxRemoteWriteMode.CREATE_ONLY
                )
                transport.ensureDirectory(MdbxRemoteSyncPaths.streamsRoot(remoteVaultPath))
                transport.ensureDirectory(MdbxRemoteSyncPaths.blobsRoot(remoteVaultPath))
                initializeSidecar(databaseId, engine, remoteVaultPath)
                stateStore.write(
                    databaseId,
                    MdbxSyncStateSnapshot(
                        vaultId = engine.vaultId,
                        bootstrapCheckpoint = bootstrap.checkpoint,
                        bootstrapSha256 = pending.sha256,
                        exportCheckpoint = bootstrap.checkpoint,
                        syncedCommitInventory = bootstrap.checkpoint.commitInventory
                    )
                )
                done = true
                Mdbx2RemoteBootstrapResult(
                    vaultId = engine.vaultId,
                    checkpoint = bootstrap.checkpoint,
                    fileSizeBytes = bootstrap.fileSizeBytes
                )
            } finally {
                if (done) bootstrapFile.delete()
            }
        }
    }

    private fun pendingBootstrapFile(databaseId: Long, engine: Mdbx2SyncEngine, pending: MdbxPendingBootstrap): File {
        require(pending.vaultId == engine.vaultId && pending.name.matches(Regex("bootstrap-$databaseId-[a-f0-9-]{36}\\.mdbx")))
        val file = File(rootDirectory, pending.name)
        if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) || file.length() != pending.size) {
            throw MdbxSyncException(MdbxSyncStatus.BLOCKED)
        }
        if (MdbxRemoteSyncPaths.sha256Hex(file) != pending.sha256) throw MdbxSyncException(MdbxSyncStatus.CONFLICT)
        return file
    }

    suspend fun registerDownloadedBootstrap(
        databaseId: Long,
        remoteVaultPath: String,
        bootstrapSha256: String? = null
    ): MdbxSyncStateSnapshot =
        lock(databaseId) {
            sessions.withSession(databaseId) { engine ->
                val checkpoint = engine.checkpoint()
                MdbxSyncStateSnapshot(
                    vaultId = engine.vaultId,
                    bootstrapCheckpoint = checkpoint,
                    bootstrapSha256 = bootstrapSha256,
                    exportCheckpoint = checkpoint,
                    syncedCommitInventory = checkpoint.commitInventory
                ).also {
                    stateStore.write(databaseId, it)
                    initializeSidecar(databaseId, engine, remoteVaultPath)
                }
            }
        }

    suspend fun clearLocalState(databaseId: Long) = lock(databaseId) {
        stateStore.delete(databaseId)
        val sidecar = sidecarFile(databaseId)
        if (sidecar.exists() && !sidecar.delete()) {
            throw IOException("Cannot delete MDBX2 sync sidecar")
        }
        listOf(pendingDirectory, incomingDirectory, blobDirectory).forEach { directory ->
            directory.listFiles()?.forEach { file ->
                if (file.name.startsWith("segment-$databaseId-") ||
                    file.name.startsWith("segment-receive-$databaseId-") ||
                    file.name.startsWith("blob-upload-$databaseId-") ||
                    file.name.startsWith("blob-download-$databaseId-") ||
                    file.name.startsWith("blob-verify-$databaseId-")) {
                    file.delete()
                }
            }
        }
    }

    suspend fun synchronize(
        databaseId: Long,
        remoteVaultPath: String,
        transport: MdbxRemoteTransport
    ): Mdbx2RemoteSyncReport = lock(databaseId) {
        sessions.withSession(databaseId) { engine ->
            transport.testConnection()
            ensureLocalDirectories()
            var state = stateStore.read(databaseId)
            require(state.vaultId == engine.vaultId) {
                "MDBX2 remote sync state belongs to another vault"
            }
            require(state.bootstrapCheckpoint != null && state.exportCheckpoint != null) {
                "MDBX2 remote sync bootstrap state is missing"
            }
            // A bootstrap or an interrupted receive can leave referenced Blobs
            // absent locally. Repair them before publishing: a subsequent local
            // edit must not prevent reaching the download that makes upload safe.
            val recoveredBlobs = downloadMissingBlobs(
                databaseId, remoteVaultPath, transport, engine, state
            )
            state = recoveredBlobs.state
            var report = Mdbx2RemoteSyncReport()
            val publication = publishLocalSegments(
                databaseId = databaseId,
                remoteVaultPath = remoteVaultPath,
                transport = transport,
                engine = engine,
                initialState = state
            )
            state = publication.state
            report = report.copy(
                uploadedSegments = publication.uploadedSegments,
                uploadedBlobs = publication.uploadedBlobs
            )

            val receive = receiveRemoteSegments(
                databaseId = databaseId,
                remoteVaultPath = remoteVaultPath,
                transport = transport,
                engine = engine,
                initialState = state
            )
            // Network waits allow local reads/edits to append new commits. Only the
            // published segments and safe remote applies may advance this cursor.
            val completed = receive.state.copy(syncedCommitInventory = receive.syncedCommitInventory)
            if (completed != state) stateStore.write(databaseId, completed)
            state = completed
            report.copy(
                vaultId = engine.vaultId,
                publishedCheckpoint = state.exportCheckpoint,
                syncedCommitInventory = receive.syncedCommitInventory,
                downloadedSegments = receive.downloadedSegments,
                downloadedBlobs = recoveredBlobs.downloadedBlobs + receive.downloadedBlobs,
                appliedCommits = receive.appliedCommits,
                skippedCommits = receive.skippedCommits,
                conflicts = receive.conflicts,
                blockedStreams = receive.blockedStreams
            )
        }
    }

    // Read only. Neither receipts nor cursors are acknowledged until a normal sync.
    suspend fun review(databaseId: Long, route: String, transport: MdbxWebDavTransport): MdbxSyncStatus = lock(databaseId) {
        sessions.withSession(databaseId) { engine ->
            val state = stateStore.read(databaseId)
            val base = state.exportCheckpoint
            if (base == null) {
                val pending = state.pendingBootstrap
                if (pending == null) {
                    return@withSession if (transport.stat(route) == null) MdbxSyncStatus.LOCAL_SAVED else MdbxSyncStatus.CONFLICT
                }
                pendingBootstrapFile(databaseId, engine, pending)
                return@withSession if (transport.verifyObject(route, pending.sha256, pending.size) == null) {
                    MdbxSyncStatus.UNCONFIRMED
                } else MdbxSyncStatus.VERIFIED
            }
            require(state.vaultId == engine.vaultId)
            if (state.bootstrapSha256 != null && transport.verifyObject(route, state.bootstrapSha256) == null) {
                return@withSession MdbxSyncStatus.BLOCKED
            }
            val pending = state.pendingSegment
            if (pending != null) {
                val (file, info) = restorePendingSegment(engine, pending, base)
                val remote = MdbxRemoteSyncPaths.segmentPath(route, info.sourceDeviceId, info.transferId,
                    info.segmentIndex, info.payloadSha256Hex)
                if (transport.stat(remote)?.isDirectory == true) throw MdbxSyncException(MdbxSyncStatus.CONFLICT)
                if (transport.verifyObject(remote, MdbxRemoteSyncPaths.sha256Hex(file), file.length()) == null) {
                    return@withSession MdbxSyncStatus.UNCONFIRMED
                }
            }
            val localChanges = engine.checkpoint().commitInventory != (state.syncedCommitInventory ?: base.commitInventory)
            val missing = hasMissingRemoteBlob(engine, route, transport, localChanges && pending == null)
            if (missing) return@withSession MdbxSyncStatus.MISSING_BLOB

            var incoming = false
            for (listing in listRemoteStreams(route, transport, engine, state, reviewOnly = true)) {
                listing.problem?.let { return@withSession it }
                val expected = listing.known?.nextSequence ?: 0L
                val unseen = listing.files.filter { it.sequence >= expected }
                if (unseen.withIndex().any { (index, file) -> file.sequence != expected + index } ||
                    listing.known?.blockedReason?.startsWith("waiting for ") == true ||
                    unseen.isEmpty() && listing.known?.blockedReason?.startsWith("missing segment ") == true
                ) return@withSession MdbxSyncStatus.BLOCKED
                if (unseen.isNotEmpty()) incoming = true
            }
            when {
                pending != null -> MdbxSyncStatus.VERIFIED
                localChanges -> MdbxSyncStatus.LOCAL_SAVED
                incoming -> MdbxSyncStatus.PENDING
                else -> MdbxSyncStatus.VERIFIED
            }
        }
    }

    private suspend fun hasMissingRemoteBlob(
        engine: Mdbx2SyncEngine,
        route: String,
        transport: MdbxWebDavTransport,
        unpublished: Boolean
    ): Boolean {
        var cursor: String? = null
        do {
            val page = engine.listBlobReferences(cursor, BLOB_PAGE_SIZE)
            for (blob in page.items) {
                val size = blob.totalSize
                val path = MdbxRemoteSyncPaths.blobPath(route, blob.blobId)
                if (transport.verifyObject(path, blob.blobId, size?.toLong()) != null) continue
                // A new attachment can exist only on this device until its first publication.
                if (!unpublished || size == null || blob.availability != Mdbx2BlobAvailability.AVAILABLE ||
                    !engine.hasBlob(blob.blobId, size)) return true
            }
            cursor = page.nextCursor
        } while (cursor != null)
        return false
    }

    private suspend fun publishLocalSegments(
        databaseId: Long,
        remoteVaultPath: String,
        transport: MdbxRemoteTransport,
        engine: Mdbx2SyncEngine,
        initialState: MdbxSyncStateSnapshot
    ): PublicationResult {
        var state = initialState
        var uploadedSegments = 0
        var uploadedBlobs = 0
        val verifiedBlobs = mutableMapOf<String, ULong>()
        repeat(MAX_SEGMENTS_PER_SYNC) {
            val current = engine.checkpoint()
            val base = state.exportCheckpoint
                ?: throw IllegalStateException("MDBX2 export checkpoint is missing")
            if (current == base && state.pendingSegment == null) {
                // The portable base contains references only. A first publication or a
                // missing remote block can require an upload even with no new commits.
                if (uploadedSegments == 0) {
                    uploadedBlobs += uploadReferencedBlobs(databaseId, remoteVaultPath, transport, engine,
                        state.generationId ?: INITIAL_GENERATION_ID, verifiedBlobs)
                }
                return PublicationResult(state, uploadedSegments, uploadedBlobs)
            }

            val (pendingFile, info) = restoreOrCreatePendingSegment(
                databaseId = databaseId,
                engine = engine,
                state = state,
                base = base
            )
            if (state.pendingSegment == null) {
                state = state.copy(pendingSegment = info.toPendingState(pendingFile))
                stateStore.write(databaseId, state)
            }

            uploadedBlobs += uploadReferencedBlobs(
                databaseId = databaseId,
                remoteVaultPath = remoteVaultPath,
                transport = transport,
                engine = engine,
                generationId = info.transferId,
                verifiedThisSync = verifiedBlobs
            )
            val published = if (info.commitCount > 0u || info.deltaCount > 0u) {
                val remotePath = MdbxRemoteSyncPaths.segmentPath(
                    remoteVaultPath = remoteVaultPath,
                    deviceId = info.sourceDeviceId,
                    generationId = info.transferId,
                    sequence = info.segmentIndex,
                    digestHex = info.payloadSha256Hex
                )
                transport.ensureDirectory(parentPath(remotePath))
                transport.writeFrom(remotePath, pendingFile, MdbxRemoteWriteMode.CREATE_ONLY)
            } else null
            state = state.copy(
                generationId = info.transferId,
                exportCheckpoint = info.result,
                syncedCommitInventory = info.result.commitInventory,
                exportResume = info.nextResume,
                pendingSegment = null
            )
            if (published != null) {
                uploadedSegments += 1
                // A successfully published local segment is already present
                // locally. Acknowledge its contiguous stream, but still receive
                // unknown historical streams after reopening a bootstrap.
                val streamId = "${info.sourceDeviceId}/${info.transferId}"
                val previous = state.remoteStreams.firstOrNull { it.streamId == streamId }
                if ((previous == null && info.segmentIndex == 0u) ||
                    (previous != null && previous.nextSequence == info.segmentIndex.toLong() &&
                        previous.checkpoint == info.base && previous.blockedReason == null)
                ) {
                    state = state.withRemoteStream(MdbxRemoteStreamState(
                        streamId = streamId,
                        generationId = info.transferId,
                        nextSequence = info.segmentIndex.toLong() + 1,
                        checkpoint = info.result,
                        resume = info.nextResume,
                        lastAppliedDigestHex = info.payloadSha256Hex,
                        lastAppliedVersionSha256 = published.versionDigest()
                    ))
                }
            }
            stateStore.write(databaseId, state)
            pendingFile.delete()
        }
        throw IOException("MDBX2 generated too many incremental segments in one synchronization")
    }

    private suspend fun restoreOrCreatePendingSegment(
        databaseId: Long,
        engine: Mdbx2SyncEngine,
        state: MdbxSyncStateSnapshot,
        base: MdbxSyncCheckpointState
    ): Pair<File, Mdbx2SegmentInfo> {
        state.pendingSegment?.let { return restorePendingSegment(engine, it, base) }
        val destination = File(
            pendingDirectory,
            "segment-$databaseId-${UUID.randomUUID()}.mdbxsync"
        )
        val info = engine.exportSegment(
            destination = destination,
            base = base,
            resume = state.exportResume,
            pageSize = SEGMENT_PAGE_SIZE
        )
        return destination to info
    }

    private suspend fun uploadReferencedBlobs(
        databaseId: Long,
        remoteVaultPath: String,
        transport: MdbxRemoteTransport,
        engine: Mdbx2SyncEngine,
        generationId: String,
        verifiedThisSync: MutableMap<String, ULong>
    ): Int {
        val normalizedRemotePath = MdbxRemoteSyncPaths.normalizePath(remoteVaultPath)
        var sidecar = loadSidecar(databaseId, engine, normalizedRemotePath, generationId)
        var cursor: String? = null
        var uploaded = 0
        do {
            val page = engine.listBlobReferences(cursor, BLOB_PAGE_SIZE)
            page.items.forEach { reference ->
                val totalSize = reference.totalSize
                    ?: throw IOException("MDBX2 Blob ${reference.blobId} has no size")
                if (reference.availability != Mdbx2BlobAvailability.AVAILABLE) {
                    throw MdbxSyncException(MdbxSyncStatus.MISSING_BLOB)
                }
                if (verifiedThisSync[reference.blobId] == totalSize) return@forEach
                val remotePath = MdbxRemoteSyncPaths.blobPath(remoteVaultPath, reference.blobId)
                val existing = transport.stat(remotePath)
                if (existing != null) {
                    if (existing.isDirectory ||
                        existing.sizeBytes?.let { it != totalSize.toLong() } == true
                    ) {
                        throw MdbxSyncException(MdbxSyncStatus.CONFLICT)
                    }
                    val cached = sidecar.blobs.firstOrNull { blob ->
                        blob.blobId == reference.blobId &&
                            blob.totalSize == totalSize.toLong() &&
                            blob.uploaded
                    }
                    val version = existing.versionDigest()
                    if (version != null && cached?.versionSha256 == version) {
                        verifiedThisSync[reference.blobId] = totalSize
                        return@forEach
                    }
                    val verification = File.createTempFile("blob-verify-$databaseId-", ".bin", blobDirectory)
                    try {
                        transport.readTo(remotePath, verification)
                        if (verification.length() != totalSize.toLong() ||
                            MdbxRemoteSyncPaths.sha256Hex(verification) != reference.blobId
                        ) throw MdbxSyncException(MdbxSyncStatus.CONFLICT)
                        sidecar = sidecar.withVerifiedBlob(
                            blobId = reference.blobId,
                            totalSize = totalSize.toLong(),
                            downloaded = false,
                            versionSha256 = version
                        )
                        sidecarStore.write(sidecarFile(databaseId), sidecar)
                        verifiedThisSync[reference.blobId] = totalSize
                        return@forEach
                    } finally {
                        verification.delete()
                    }
                }
                val temporary = File.createTempFile("blob-upload-$databaseId-", ".bin", blobDirectory)
                try {
                    writeLocalBlobToFile(engine, reference.blobId, totalSize, temporary)
                    transport.ensureDirectory(parentPath(remotePath))
                    val uploadedFile = transport.writeFrom(remotePath, temporary, MdbxRemoteWriteMode.CREATE_ONLY)
                    sidecar = sidecar.withVerifiedBlob(
                        blobId = reference.blobId,
                        totalSize = totalSize.toLong(),
                        downloaded = false,
                        versionSha256 = uploadedFile.versionDigest()
                    )
                    sidecarStore.write(sidecarFile(databaseId), sidecar)
                    verifiedThisSync[reference.blobId] = totalSize
                    uploaded += 1
                } finally {
                    temporary.delete()
                }
            }
            cursor = page.nextCursor
        } while (cursor != null)
        return uploaded
    }

    private suspend fun writeLocalBlobToFile(
        engine: Mdbx2SyncEngine,
        blobId: String,
        totalSize: ULong,
        destination: File
    ) {
        engine.withBlobTransfer { local ->
            destination.outputStream().buffered().use { output ->
                var offset = 0uL
                while (offset < totalSize) {
                    val chunk = local.readBlobChunk(
                        blobId = blobId,
                        totalSize = totalSize,
                        offset = offset,
                        maxBytes = BLOB_CHUNK_SIZE
                    )
                    require(chunk.blobId == blobId && chunk.totalSize == totalSize && chunk.offset == offset)
                    require(chunk.ciphertext.isNotEmpty()) { "MDBX2 returned an empty Blob chunk" }
                    output.write(chunk.ciphertext)
                    offset += chunk.ciphertext.size.toULong()
                    require(chunk.isLast == (offset == totalSize)) { "MDBX2 Blob chunk boundary mismatch" }
                }
            }
        }
        require(destination.length() == totalSize.toLong()) { "MDBX2 Blob export size mismatch" }
        require(MdbxRemoteSyncPaths.sha256Hex(destination) == blobId) {
            "MDBX2 Blob export digest mismatch"
        }
    }

    private suspend fun receiveRemoteSegments(
        databaseId: Long,
        remoteVaultPath: String,
        transport: MdbxRemoteTransport,
        engine: Mdbx2SyncEngine,
        initialState: MdbxSyncStateSnapshot
    ): ReceiveResult {
        val listings = listRemoteStreams(remoteVaultPath, transport, engine, initialState, reviewOnly = false)
        var state = initialState
        var syncedCommitInventory = initialState.syncedCommitInventory
            ?: requireNotNull(initialState.exportCheckpoint).commitInventory
        var downloadedSegments = 0
        var downloadedBlobs = 0
        var appliedCommits = 0
        var skippedCommits = 0
        var conflicts = 0
        var remaining = linkedMapOf<String, List<RemoteSegmentDescriptor>>()
        val streams = initialState.remoteStreams.associateBy { it.streamId }.toMutableMap()
        for ((known, files, problem) in listings) {
            if (problem != null) {
                // Never pick an arbitrary winner when two names claim the same sequence.
                val stream = known ?: files.first().initialStreamState(initialState.bootstrapCheckpoint)
                val reason = if (problem == MdbxSyncStatus.CONFLICT) {
                    conflicts++
                    CONFLICTING_SEGMENT
                } else MISSING_TIP
                streams[stream.streamId] = stream.copy(blockedReason = reason)
                continue
            }
            if (known != null) {
                val resolved = known.blockedReason == MISSING_TIP || known.blockedReason?.startsWith(CONFLICTING_SEGMENT) == true
                streams[known.streamId] = if (resolved) known.copy(blockedReason = null) else known
            }
            if (files.isNotEmpty()) remaining[files.first().streamKey] = files
        }

        state = state.copy(remoteStreams = streams.values.sortedBy { it.streamId })
        var appliedRevision = 0
        val downloaded = mutableMapOf<String, CachedRemoteSegment>()
        try {
            // Retry dependency-blocked streams only after another apply made
            // progress. Transfers from different devices/generations are not
            // ordered by ancestry, and a fixed pass count can strand valid data.
            while (remaining.isNotEmpty()) {
                var progressed = false
                val deferred = linkedMapOf<String, List<RemoteSegmentDescriptor>>()
                for ((streamKey, ordered) in remaining) {
                    var stream = state.remoteStreams.firstOrNull { it.streamId == streamKey }
                    for (descriptor in ordered) {
                        val expectedSequence = stream?.nextSequence ?: 0L
                        if (descriptor.sequence < expectedSequence) continue
                        if (descriptor.sequence > expectedSequence) {
                            stream = (stream ?: descriptor.initialStreamState(initialState.bootstrapCheckpoint)).copy(
                                blockedReason = "missing segment $expectedSequence"
                            )
                            state = state.withRemoteStream(stream)
                            stateStore.write(databaseId, state)
                            break
                        }
                        val cached = downloaded[descriptor.path] ?: run {
                            val temporary = File.createTempFile("segment-receive-$databaseId-", ".mdbxsync", incomingDirectory)
                            try {
                                val info = readSegment(transport, engine, descriptor, temporary)
                                downloadedSegments += 1
                                CachedRemoteSegment(temporary, info).also { downloaded[descriptor.path] = it }
                            } catch (error: Throwable) {
                                temporary.delete()
                                throw error
                            }
                        }
                        if (cached.attemptedAtRevision == appliedRevision) {
                            deferred[streamKey] = ordered
                            break
                        }
                        cached.attemptedAtRevision = appliedRevision
                        val info = cached.info
                        // A stream previously discovered with a sequence gap has no
                        // authenticated starting checkpoint until segment zero arrives.
                        val currentStream = stream?.takeIf { it.nextSequence > 0L }
                            ?: descriptor.initialStreamState(info.base)
                        val apply = engine.applySegment(
                            source = cached.file,
                            expectedBase = currentStream.checkpoint,
                            expectedResume = currentStream.resume
                        )
                        if (apply.missingParentCount > 0u || apply.missingStateDependencies) {
                            stream = currentStream.copy(
                                blockedReason = if (apply.missingStateDependencies) {
                                    "waiting for referenced state from another stream (foreign key constraint)"
                                } else {
                                    "waiting for ${apply.missingParentCount} parent commit(s)"
                                }
                            )
                            state = state.withRemoteStream(stream)
                            stateStore.write(databaseId, state)
                            deferred[streamKey] = ordered
                            break
                        }
                        appliedCommits += apply.appliedCommits.toInt()
                        skippedCommits += apply.skippedCommits.toInt()
                        conflicts += apply.conflictCount.toInt()
                        // Remote commits are already synchronized when only local audit
                        // deltas arrived during the download. A concurrent edit must still
                        // prevent advancing the user-visible synchronized commit head.
                        if (syncedCommitInventory == apply.localCheckpointBefore.commitInventory) {
                            syncedCommitInventory = apply.localCheckpointAfter.commitInventory
                        }
                        // Preserve the full transport cursor whenever any local delta,
                        // including an audit record, still needs uploading.
                        if (state.exportCheckpoint == apply.localCheckpointBefore) {
                            state = state.copy(exportCheckpoint = apply.localCheckpointAfter)
                            stateStore.write(databaseId, state)
                        }
                        val nextStream = currentStream.copy(
                            nextSequence = descriptor.sequence + 1,
                            checkpoint = apply.result,
                            resume = apply.nextResume,
                            lastAppliedDigestHex = descriptor.digestHex,
                            lastAppliedVersionSha256 = descriptor.remote.versionDigest(),
                            blockedReason = null
                        )
                        // Do not acknowledge the remote cursor until every
                        // Blob referenced by the applied segment is present.
                        // If Blob transfer is interrupted, the old cursor
                        // causes an idempotent re-apply and resumes the same
                        // durable Blob transfer on the next run.
                        val blobResult = downloadMissingBlobs(
                            databaseId,
                            remoteVaultPath,
                            transport,
                            engine,
                            state
                        )
                        state = blobResult.state.withRemoteStream(nextStream)
                        stateStore.write(databaseId, state)
                        downloadedBlobs += blobResult.downloadedBlobs
                        stream = nextStream
                        progressed = true
                        appliedRevision += 1
                        downloaded.remove(descriptor.path)
                        cached.file.delete()
                    }
                }
                if (!progressed) break
                remaining = deferred
            }
        } finally {
            downloaded.values.forEach { it.file.delete() }
        }
        return ReceiveResult(
            state = state,
            syncedCommitInventory = syncedCommitInventory,
            downloadedSegments = downloadedSegments,
            downloadedBlobs = downloadedBlobs,
            appliedCommits = appliedCommits,
            skippedCommits = skippedCommits,
            conflicts = conflicts,
            blockedStreams = state.remoteStreams.count { it.blockedReason != null }
        )
    }

    private suspend fun downloadMissingBlobs(
        databaseId: Long,
        remoteVaultPath: String,
        transport: MdbxRemoteTransport,
        engine: Mdbx2SyncEngine,
        initialState: MdbxSyncStateSnapshot
    ): BlobDownloadResult {
        var state = initialState
        var cursor: String? = null
        var downloaded = 0
        do {
            val page = engine.listBlobReferences(cursor, BLOB_PAGE_SIZE)
            page.items.forEach { reference ->
                val localSize = reference.totalSize
                if (reference.availability == Mdbx2BlobAvailability.AVAILABLE &&
                    localSize != null &&
                    engine.hasBlob(reference.blobId, localSize)
                ) {
                    // Finalization may have succeeded just before checkpoint persistence failed.
                    if (state.blobTransfers.any { it.blobId == reference.blobId && it.direction == DIRECTION_DOWNLOAD }) {
                        state = state.removeBlobTransfer(reference.blobId, DIRECTION_DOWNLOAD)
                        stateStore.write(databaseId, state)
                    }
                    return@forEach
                }
                val remotePath = MdbxRemoteSyncPaths.blobPath(remoteVaultPath, reference.blobId)
                val remote = transport.stat(remotePath)
                    ?: throw MdbxSyncException(MdbxSyncStatus.MISSING_BLOB)
                if (remote.isDirectory) throw MdbxSyncException(MdbxSyncStatus.CONFLICT)
                val remoteSize = remote.sizeBytes
                    ?: throw IOException("MDBX2 remote Blob has no bounded size: ${reference.blobId}")
                require(remoteSize in 1..MAX_REMOTE_BLOB_BYTES) {
                    "MDBX2 remote Blob exceeds the transfer limit"
                }
                if (localSize != null && remoteSize != localSize.toLong()) throw MdbxSyncException(MdbxSyncStatus.CONFLICT)
                val totalSize = remoteSize.toULong()
                val temporary = File.createTempFile("blob-download-$databaseId-", ".bin", blobDirectory)
                try {
                    transport.readTo(remotePath, temporary)
                    if (temporary.length() != totalSize.toLong()) throw MdbxSyncException(MdbxSyncStatus.CONFLICT)
                    if (MdbxRemoteSyncPaths.sha256Hex(temporary) != reference.blobId) throw MdbxSyncException(MdbxSyncStatus.CONFLICT)
                    val existingTransfer = state.blobTransfers.firstOrNull {
                        it.blobId == reference.blobId && it.direction == DIRECTION_DOWNLOAD
                    }
                    val ownerId = existingTransfer?.ownerId ?: "desktop-$databaseId-" + UUID.randomUUID()
                    val resume = existingTransfer?.takeIf {
                        it.totalSize == remoteSize && it.nextOffset in 1L until remoteSize &&
                            it.nextOffset % BLOB_CHUNK_SIZE.toLong() == 0L
                    }
                    engine.withBlobTransfer { local ->
                        fun acquire() = local.acquireBlobLease(reference.blobId, ownerId,
                            nowMillis() / 1000L, BLOB_LEASE_TTL_SECONDS)
                        acquire()
                        try {
                            // The native abort requires ownership and releases the lease.
                            // Reset only this verified ciphertext's incomplete staging file.
                            if (resume == null) {
                                local.abortBlobTransfer(reference.blobId, ownerId)
                                acquire()
                            }
                            var offset = resume?.nextOffset ?: 0L
                            var restarted = false
                            RandomAccessFile(temporary, "r").use { input ->
                                input.seek(offset)
                                while (offset < remoteSize) {
                                    val count = minOf(BLOB_CHUNK_SIZE.toLong(), remoteSize - offset).toInt()
                                    val bytes = ByteArray(count)
                                    input.readFully(bytes)
                                    val nextOffset = offset + count
                                    try {
                                        local.writeBlobChunk(reference.blobId, totalSize, offset.toULong(), bytes,
                                            finalize = nextOffset == remoteSize)
                                    } catch (error: MissingBlobStaging) {
                                        if (offset == 0L || restarted) throw error
                                        restarted = true
                                        // A restored checkpoint can outlive its partial file. Retry once
                                        // from the verified download without advancing a remote cursor.
                                        local.abortBlobTransfer(reference.blobId, ownerId)
                                        acquire()
                                        offset = 0L
                                        input.seek(0L)
                                        continue
                                    }
                                    offset = nextOffset
                                    if (offset < remoteSize) {
                                        state = state.withBlobTransfer(MdbxBlobTransferState(
                                            reference.blobId, remoteSize, ownerId, offset, DIRECTION_DOWNLOAD, nowMillis()
                                        ))
                                        stateStore.write(databaseId, state)
                                    }
                                }
                            }
                            require(local.hasBlob(reference.blobId, totalSize)) { "MDBX2 Blob transfer did not finalize" }
                        } finally {
                            runCatching { local.releaseBlobLease(reference.blobId, ownerId) }
                        }
                    }
                    val sidecar = loadSidecar(
                        databaseId = databaseId,
                        engine = engine,
                        remoteVaultPath = remoteVaultPath,
                        generationId = state.generationId ?: INITIAL_GENERATION_ID
                    ).withVerifiedBlob(
                        blobId = reference.blobId,
                        totalSize = totalSize.toLong(),
                        downloaded = true,
                        versionSha256 = remote.versionDigest()
                    )
                    sidecarStore.write(sidecarFile(databaseId), sidecar)
                    state = state.removeBlobTransfer(reference.blobId, DIRECTION_DOWNLOAD)
                    stateStore.write(databaseId, state)
                    downloaded += 1
                } finally {
                    temporary.delete()
                }
            }
            cursor = page.nextCursor
        } while (cursor != null)
        return BlobDownloadResult(state, downloaded)
    }

    private suspend fun readSegment(
        transport: MdbxRemoteTransport,
        engine: Mdbx2SyncEngine,
        descriptor: RemoteSegmentDescriptor,
        file: File
    ): Mdbx2SegmentInfo {
        transport.readTo(descriptor.path, file)
        val info = engine.inspectSegment(file)
        if (info.vaultId != engine.vaultId || info.sourceDeviceId != descriptor.deviceId ||
            info.transferId != descriptor.generationId || info.segmentIndex.toLong() != descriptor.sequence ||
            !info.payloadSha256Hex.equals(descriptor.digestHex, ignoreCase = true)
        ) throw MdbxSyncException(MdbxSyncStatus.CONFLICT)
        return info
    }

    private suspend fun listRemoteStreams(
        route: String,
        transport: MdbxRemoteTransport,
        engine: Mdbx2SyncEngine,
        state: MdbxSyncStateSnapshot,
        reviewOnly: Boolean
    ): List<StreamListing> {
        val known = state.remoteStreams.associateBy { it.streamId }
        val listed = listRemoteSegments(route, transport, known.mapValues { it.value.nextSequence }).groupBy { it.streamKey }
        return (known.keys + listed.keys).sorted().map { key ->
            val stream = known[key]
            val files = listed[key].orEmpty().sortedBy { it.sequence }
            if (files.zipWithNext().any { (a, b) -> a.sequence == b.sequence }) {
                return@map StreamListing(stream, files, MdbxSyncStatus.CONFLICT)
            }
            val digest = stream?.lastAppliedDigestHex ?: return@map StreamListing(stream, files, null)
            val last = files.firstOrNull { it.sequence == stream.nextSequence - 1 }
                ?: return@map StreamListing(stream, files, MdbxSyncStatus.BLOCKED)
            if (!digest.equals(last.digestHex, ignoreCase = true)) {
                return@map StreamListing(stream, files, MdbxSyncStatus.CONFLICT)
            }
            val version = last.remote.versionDigest()
            if (reviewOnly || version == null || version != stream.lastAppliedVersionSha256) {
                val file = File.createTempFile("check-segment-", SEGMENT_SUFFIX, rootDirectory)
                try {
                    val info = readSegment(transport, engine, last, file)
                    if (info.result != stream.checkpoint) return@map StreamListing(stream, files, MdbxSyncStatus.CONFLICT)
                } finally { file.delete() }
            }
            StreamListing(stream.copy(lastAppliedVersionSha256 = version), files, null)
        }
    }

    private suspend fun listRemoteSegments(
        remoteVaultPath: String,
        transport: MdbxRemoteTransport,
        nextSequence: Map<String, Long>
    ): List<RemoteSegmentDescriptor> {
        val streamsRoot = MdbxRemoteSyncPaths.streamsRoot(remoteVaultPath)
        return buildList {
            transport.list(streamsRoot).filter(MdbxRemoteObject::isDirectory).forEach { device ->
                transport.list(device.path).filter(MdbxRemoteObject::isDirectory).forEach { generation ->
                    // Retain the last applied segment to detect a changed digest, plus every unseen segment.
                    val streamKey = device.path.substringAfterLast('/') + "/" + generation.path.substringAfterLast('/')
                    val firstRelevant = (nextSequence[streamKey] ?: 0L).coerceAtLeast(1L) - 1
                    transport.list("${generation.path}/$SEGMENTS_DIRECTORY")
                        .asSequence()
                        .filterNot(MdbxRemoteObject::isDirectory)
                        .mapNotNull { remote -> parseSegmentDescriptor(device, generation, remote) }
                        .filter { it.sequence >= firstRelevant }
                        .forEach(::add)
                }
            }
        }
    }

    private fun parseSegmentDescriptor(
        device: MdbxRemoteObject,
        generation: MdbxRemoteObject,
        remote: MdbxRemoteObject
    ): RemoteSegmentDescriptor? {
        val name = remote.path.substringAfterLast('/')
        val sequence = MdbxRemoteSyncPaths.segmentSequence(name) ?: return null
        val digest = name.substringAfter('-').removeSuffix(SEGMENT_SUFFIX)
        return RemoteSegmentDescriptor(
            deviceId = device.path.substringAfterLast('/'),
            generationId = generation.path.substringAfterLast('/'),
            sequence = sequence,
            remote = remote,
            digestHex = digest
        )
    }

    private fun Mdbx2SegmentInfo.toPendingState(file: File): MdbxPendingSegmentState =
        MdbxPendingSegmentState(
            path = file.absolutePath,
            streamId = "$sourceDeviceId/$transferId",
            streamSequence = segmentIndex.toLong(),
            vaultId = vaultId,
            sourceDeviceId = sourceDeviceId,
            transferId = transferId,
            segmentIndex = segmentIndex,
            isLast = isLast,
            base = base,
            result = result,
            nextResume = nextResume,
            payloadSha256Hex = payloadSha256Hex,
            fileSizeBytes = fileSizeBytes.toLong()
        )

    private fun MdbxSyncStateSnapshot.withRemoteStream(
        stream: MdbxRemoteStreamState
    ): MdbxSyncStateSnapshot = copy(
        remoteStreams = (remoteStreams.filterNot { it.streamId == stream.streamId } + stream)
            .sortedBy(MdbxRemoteStreamState::streamId)
    )

    private fun MdbxSyncStateSnapshot.withBlobTransfer(
        transfer: MdbxBlobTransferState
    ): MdbxSyncStateSnapshot = copy(
        blobTransfers = blobTransfers.filterNot {
            it.blobId == transfer.blobId && it.direction == transfer.direction
        } + transfer
    )

    private fun MdbxSyncStateSnapshot.removeBlobTransfer(
        blobId: String,
        direction: String
    ): MdbxSyncStateSnapshot = copy(
        blobTransfers = blobTransfers.filterNot { it.blobId == blobId && it.direction == direction }
    )

    private fun RemoteSegmentDescriptor.initialStreamState(
        checkpoint: MdbxSyncCheckpointState? = null
    ): MdbxRemoteStreamState = MdbxRemoteStreamState(
        streamId = streamKey,
        generationId = generationId,
        nextSequence = 0L,
        checkpoint = checkpoint
            ?: throw IllegalStateException("MDBX2 stream checkpoint is not initialized")
    )

    private suspend fun restorePendingSegment(
        engine: Mdbx2SyncEngine,
        pending: MdbxPendingSegmentState,
        base: MdbxSyncCheckpointState
    ): Pair<File, Mdbx2SegmentInfo> {
        val file = File(pending.path)
        require(Files.isDirectory(pendingDirectory.toPath(), LinkOption.NOFOLLOW_LINKS) &&
            file.canonicalFile.parentFile == pendingDirectory.canonicalFile)
        if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) || file.length() != pending.fileSizeBytes) {
            throw MdbxSyncException(MdbxSyncStatus.BLOCKED)
        }
        val info = engine.inspectSegment(file)
        if (info.vaultId != engine.vaultId || info.base != base || info.toPendingState(file) != pending) {
            throw MdbxSyncException(MdbxSyncStatus.CONFLICT)
        }
        return file to info
    }

    private fun ensureLocalDirectories() {
        listOf(rootDirectory, pendingDirectory, incomingDirectory, blobDirectory).forEach { directory ->
            check(directory.exists() || directory.mkdirs()) { "Cannot create MDBX2 sync directory" }
        }
    }

    private suspend fun initializeSidecar(
        databaseId: Long,
        engine: Mdbx2SyncEngine,
        remoteVaultPath: String
    ) {
        val normalizedRemotePath = MdbxRemoteSyncPaths.normalizePath(remoteVaultPath)
        sidecarStore.write(
            sidecarFile(databaseId),
            MdbxSyncSidecarManifest(
                vaultId = engine.vaultId,
                generationId = INITIAL_GENERATION_ID,
                streamId = engine.deviceId,
                remoteVaultPath = normalizedRemotePath
            )
        )
    }

    private suspend fun loadSidecar(
        databaseId: Long,
        engine: Mdbx2SyncEngine,
        remoteVaultPath: String,
        generationId: String
    ): MdbxSyncSidecarManifest {
        val current = sidecarStore.read(sidecarFile(databaseId))
        require(current == null || current.vaultId == engine.vaultId) {
            "MDBX2 sync sidecar belongs to another vault"
        }
        val normalizedRemotePath = MdbxRemoteSyncPaths.normalizePath(remoteVaultPath)
        val base = current?.takeIf { it.remoteVaultPath == normalizedRemotePath }
        return (base ?: MdbxSyncSidecarManifest(
            vaultId = engine.vaultId,
            generationId = generationId,
            streamId = engine.deviceId,
            remoteVaultPath = normalizedRemotePath
        )).copy(
            generationId = generationId,
            streamId = engine.deviceId,
            remoteVaultPath = normalizedRemotePath
        )
    }

    private suspend fun MdbxRemoteObject.versionDigest(): String? {
        val token = versionToken?.takeUnless { it.isBlank() || it.startsWith("W/") } ?: return null
        return providerSha256(token.encodeToByteArray())
    }

    private fun MdbxSyncSidecarManifest.withVerifiedBlob(
        blobId: String,
        totalSize: Long,
        downloaded: Boolean,
        versionSha256: String?
    ): MdbxSyncSidecarManifest {
        val previous = blobs.firstOrNull { it.blobId == blobId }
        val next = MdbxSyncSidecarBlob(
            blobId = blobId,
            totalSize = totalSize,
            uploaded = true,
            downloaded = downloaded || previous?.downloaded == true,
            versionSha256 = versionSha256
        )
        return copy(
            blobs = (blobs.filterNot { it.blobId == blobId } + next)
                .sortedBy(MdbxSyncSidecarBlob::blobId)
        )
    }

    private fun sidecarFile(databaseId: Long): File =
        File(rootDirectory, "sync-state-$databaseId.json")

    private fun atomicReplace(source: File, destination: File) {
        try {
            java.nio.file.Files.move(
                source.toPath(),
                destination.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: Exception) {
            if (!source.renameTo(destination)) {
                throw IOException("Cannot publish MDBX2 bootstrap")
            }
        }
    }

    private suspend fun ensureRemoteParent(
        transport: MdbxRemoteTransport,
        path: String
    ) {
        val parent = parentPath(MdbxRemoteSyncPaths.normalizePath(path))
        if (parent.isNotBlank()) transport.ensureDirectory(parent)
    }

    private fun parentPath(path: String): String = path.substringBeforeLast('/', "")

    private suspend fun <T> lock(databaseId: Long, block: suspend () -> T): T =
        locks.getOrPut(databaseId) { Mutex() }.withLock { block() }

    private data class PublicationResult(
        val state: MdbxSyncStateSnapshot,
        val uploadedSegments: Int,
        val uploadedBlobs: Int
    )

    private data class ReceiveResult(
        val state: MdbxSyncStateSnapshot,
        val syncedCommitInventory: String,
        val downloadedSegments: Int,
        val downloadedBlobs: Int,
        val appliedCommits: Int,
        val skippedCommits: Int,
        val conflicts: Int,
        val blockedStreams: Int
    )

    private data class BlobDownloadResult(
        val state: MdbxSyncStateSnapshot,
        val downloadedBlobs: Int
    )

    private data class RemoteSegmentDescriptor(
        val deviceId: String,
        val generationId: String,
        val sequence: Long,
        val remote: MdbxRemoteObject,
        val digestHex: String
    ) {
        val path: String get() = remote.path
        val streamKey: String get() = "$deviceId/$generationId"
    }

    private data class StreamListing(
        val known: MdbxRemoteStreamState?,
        val files: List<RemoteSegmentDescriptor>,
        val problem: MdbxSyncStatus?
    )

    private data class CachedRemoteSegment(
        val file: File,
        val info: Mdbx2SegmentInfo,
        var attemptedAtRevision: Int = -1
    )

    companion object {
        private const val SEGMENT_SUFFIX = ".mdbxsync"
        private const val SEGMENTS_DIRECTORY = "segments"
        private const val CONFLICTING_SEGMENT = "conflicting digest for segment"
        private const val MISSING_TIP = "missing last applied segment"
        private const val DIRECTION_DOWNLOAD = "download"
        private const val INITIAL_GENERATION_ID = "bootstrap"
        private const val MAX_SEGMENTS_PER_SYNC = 10_000
        private const val BLOB_LEASE_TTL_SECONDS = 15 * 60L
        private const val MAX_REMOTE_BLOB_BYTES = 64L * 1024L * 1024L + 128L * 1024L
        private val SEGMENT_PAGE_SIZE = 128u
        private val BLOB_PAGE_SIZE = 256u
        private val BLOB_CHUNK_SIZE = 512u * 1024u
    }
}

internal data class Mdbx2RemoteBootstrapResult(
    val vaultId: String,
    val checkpoint: MdbxSyncCheckpointState,
    val fileSizeBytes: ULong
)

internal data class Mdbx2RemoteSyncReport(
    val vaultId: String? = null,
    val publishedCheckpoint: MdbxSyncCheckpointState? = null,
    // May include received commits while the transport cursor retains local audit deltas.
    val syncedCommitInventory: String? = null,
    val uploadedSegments: Int = 0,
    val downloadedSegments: Int = 0,
    val uploadedBlobs: Int = 0,
    val downloadedBlobs: Int = 0,
    val appliedCommits: Int = 0,
    val skippedCommits: Int = 0,
    val conflicts: Int = 0,
    val blockedStreams: Int = 0
)
