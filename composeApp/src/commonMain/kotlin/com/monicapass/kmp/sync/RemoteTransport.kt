package com.monicapass.kmp.sync

data class RemoteObjectPath(val value: String) {
    init {
        require(value.isNotBlank()) { "Remote object path cannot be blank" }
        require(!value.replace('\\', '/').split('/').any { it == ".." }) { "Remote object path cannot traverse parents" }
    }
}

data class RemoteObjectMetadata(
    val etag: String?,
    val sizeBytes: Long,
    val modifiedAtEpochMillis: Long? = null,
    val contentHash: String? = null,
) {
    init {
        require(sizeBytes >= 0) { "Remote object size cannot be negative" }
    }
}

data class RemoteObject(
    val bytes: ByteArray,
    val metadata: RemoteObjectMetadata,
)

sealed interface RemoteReadResult {
    data class Found(val value: RemoteObject) : RemoteReadResult
    data class NotModified(val metadata: RemoteObjectMetadata) : RemoteReadResult
    data object Missing : RemoteReadResult
}

sealed interface RemoteWriteCondition {
    data object Unconditional : RemoteWriteCondition
    data object MustNotExist : RemoteWriteCondition
    data class EtagMatches(val etag: String) : RemoteWriteCondition {
        init {
            require(etag.isNotBlank()) { "Conditional ETag cannot be blank" }
        }
    }
}

sealed interface RemoteWriteResult {
    data class Written(val metadata: RemoteObjectMetadata) : RemoteWriteResult
    data class Conflict(val current: RemoteObjectMetadata?) : RemoteWriteResult
}

interface RemoteObjectTransport {
    suspend fun read(path: RemoteObjectPath, ifNoneMatch: String? = null): RemoteReadResult
    suspend fun write(
        path: RemoteObjectPath,
        bytes: ByteArray,
        condition: RemoteWriteCondition,
    ): RemoteWriteResult
    suspend fun delete(path: RemoteObjectPath, condition: RemoteWriteCondition): RemoteWriteResult
}

data class ReplicaVersion(
    val exists: Boolean,
    val contentHash: String? = null,
    val etag: String? = null,
) {
    init {
        require(exists || contentHash == null) { "Missing replica cannot have a content hash" }
        require(exists || etag == null) { "Missing replica cannot have an ETag" }
    }
}

data class ReplicaSyncState(
    val local: ReplicaVersion,
    val remote: ReplicaVersion,
    val lastSynchronizedContentHash: String? = null,
)

sealed interface ReplicaSyncDecision {
    data object NoChange : ReplicaSyncDecision
    data class Pull(val expectedRemoteEtag: String?) : ReplicaSyncDecision
    data class Push(val condition: RemoteWriteCondition) : ReplicaSyncDecision
    data class DeleteLocal(val expectedRemoteEtag: String?) : ReplicaSyncDecision
    data class DeleteRemote(val condition: RemoteWriteCondition) : ReplicaSyncDecision
    data class Conflict(
        val localContentHash: String?,
        val remoteContentHash: String?,
        val lastSynchronizedContentHash: String?,
    ) : ReplicaSyncDecision
}

object ReplicaSyncPlanner {
    fun decide(state: ReplicaSyncState): ReplicaSyncDecision {
        val local = state.local
        val remote = state.remote
        val base = state.lastSynchronizedContentHash
        if (local.exists && remote.exists && local.contentHash == remote.contentHash) {
            return ReplicaSyncDecision.NoChange
        }
        if (base == null) {
            return when {
                local.exists && !remote.exists -> ReplicaSyncDecision.Push(RemoteWriteCondition.MustNotExist)
                !local.exists && remote.exists -> ReplicaSyncDecision.Pull(remote.etag)
                !local.exists && !remote.exists -> ReplicaSyncDecision.NoChange
                else -> ReplicaSyncDecision.Conflict(local.contentHash, remote.contentHash, null)
            }
        }
        val localUnchanged = local.exists && local.contentHash == base
        val remoteUnchanged = remote.exists && remote.contentHash == base
        return when {
            localUnchanged && !remote.exists -> ReplicaSyncDecision.DeleteLocal(remote.etag)
            remoteUnchanged && !local.exists -> ReplicaSyncDecision.DeleteRemote(remote.writeCondition())
            localUnchanged && remote.exists -> ReplicaSyncDecision.Pull(remote.etag)
            remoteUnchanged && local.exists -> ReplicaSyncDecision.Push(remote.writeCondition())
            !local.exists && !remote.exists -> ReplicaSyncDecision.NoChange
            else -> ReplicaSyncDecision.Conflict(local.contentHash, remote.contentHash, base)
        }
    }

    private fun ReplicaVersion.writeCondition(): RemoteWriteCondition =
        etag?.let(RemoteWriteCondition::EtagMatches) ?: RemoteWriteCondition.Unconditional
}

class RemoteObjectClient(
    private val transport: RemoteObjectTransport,
) {
    suspend fun pullIfChanged(path: RemoteObjectPath, knownEtag: String?): RemoteReadResult =
        transport.read(path, knownEtag)

    suspend fun push(
        path: RemoteObjectPath,
        bytes: ByteArray,
        knownRemoteEtag: String?,
        remoteExists: Boolean,
    ): RemoteWriteResult {
        val condition = when {
            knownRemoteEtag != null -> RemoteWriteCondition.EtagMatches(knownRemoteEtag)
            remoteExists -> RemoteWriteCondition.Unconditional
            else -> RemoteWriteCondition.MustNotExist
        }
        return transport.write(path, bytes, condition)
    }
}
