package com.monicapass.kmp.sync

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class RemoteTransportTest {
    @Test
    fun plannerUsesThreeWayHashesForPullPushDeleteAndConflict() {
        val base = "base"
        assertIs<ReplicaSyncDecision.Pull>(
            ReplicaSyncPlanner.decide(
                ReplicaSyncState(version(base), version("remote", "etag-2"), base),
            ),
        )
        assertEquals(
            ReplicaSyncDecision.Push(RemoteWriteCondition.EtagMatches("etag-1")),
            ReplicaSyncPlanner.decide(
                ReplicaSyncState(version("local"), version(base, "etag-1"), base),
            ),
        )
        assertIs<ReplicaSyncDecision.DeleteLocal>(
            ReplicaSyncPlanner.decide(
                ReplicaSyncState(version(base), ReplicaVersion(false), base),
            ),
        )
        assertEquals(
            ReplicaSyncDecision.DeleteRemote(RemoteWriteCondition.EtagMatches("etag-1")),
            ReplicaSyncPlanner.decide(
                ReplicaSyncState(ReplicaVersion(false), version(base, "etag-1"), base),
            ),
        )
        assertIs<ReplicaSyncDecision.Conflict>(
            ReplicaSyncPlanner.decide(
                ReplicaSyncState(version("local"), version("remote", "etag-2"), base),
            ),
        )
    }

    @Test
    fun firstSynchronizationDoesNotOverwriteTwoExistingDifferentReplicas() {
        val decision = ReplicaSyncPlanner.decide(
            ReplicaSyncState(version("local"), version("remote", "etag")),
        )

        assertIs<ReplicaSyncDecision.Conflict>(decision)
    }

    @Test
    fun conditionalTransportClientPreservesConcurrentRemoteChange() = runTest {
        val transport = MemoryRemoteTransport("old".encodeToByteArray())
        val client = RemoteObjectClient(transport)
        val path = RemoteObjectPath("vaults/main.mkv")
        val initial = assertIs<RemoteReadResult.Found>(client.pullIfChanged(path, null))
        transport.forceWrite("concurrent".encodeToByteArray())

        val result = client.push(
            path = path,
            bytes = "local-update".encodeToByteArray(),
            knownRemoteEtag = initial.value.metadata.etag,
            remoteExists = true,
        )

        assertIs<RemoteWriteResult.Conflict>(result)
        assertContentEquals("concurrent".encodeToByteArray(), transport.bytes)
    }

    @Test
    fun ifNoneMatchAvoidsDownloadingUnchangedPayload() = runTest {
        val transport = MemoryRemoteTransport("payload".encodeToByteArray())
        val path = RemoteObjectPath("backup/monica.mkv")
        val first = assertIs<RemoteReadResult.Found>(transport.read(path))

        val second = transport.read(path, first.value.metadata.etag)

        assertIs<RemoteReadResult.NotModified>(second)
    }

    @Test
    fun remotePathRejectsParentTraversal() {
        assertFailsWith<IllegalArgumentException> { RemoteObjectPath("vaults/../secret") }
    }

    private fun version(hash: String, etag: String? = null) = ReplicaVersion(true, hash, etag)

    private class MemoryRemoteTransport(initial: ByteArray?) : RemoteObjectTransport {
        var bytes: ByteArray? = initial?.copyOf()
            private set
        private var revision = if (initial == null) 0 else 1

        override suspend fun read(path: RemoteObjectPath, ifNoneMatch: String?): RemoteReadResult {
            val value = bytes ?: return RemoteReadResult.Missing
            val metadata = metadata(value)
            return if (ifNoneMatch != null && ifNoneMatch == metadata.etag) {
                RemoteReadResult.NotModified(metadata)
            } else {
                RemoteReadResult.Found(RemoteObject(value.copyOf(), metadata))
            }
        }

        override suspend fun write(
            path: RemoteObjectPath,
            bytes: ByteArray,
            condition: RemoteWriteCondition,
        ): RemoteWriteResult {
            if (!conditionMatches(condition)) return RemoteWriteResult.Conflict(this.bytes?.let(::metadata))
            forceWrite(bytes)
            return RemoteWriteResult.Written(metadata(checkNotNull(this.bytes)))
        }

        override suspend fun delete(path: RemoteObjectPath, condition: RemoteWriteCondition): RemoteWriteResult {
            if (!conditionMatches(condition)) return RemoteWriteResult.Conflict(bytes?.let(::metadata))
            bytes = null
            revision += 1
            return RemoteWriteResult.Written(RemoteObjectMetadata("etag-$revision", 0))
        }

        fun forceWrite(value: ByteArray) {
            bytes = value.copyOf()
            revision += 1
        }

        private fun conditionMatches(condition: RemoteWriteCondition): Boolean = when (condition) {
            RemoteWriteCondition.Unconditional -> true
            RemoteWriteCondition.MustNotExist -> bytes == null
            is RemoteWriteCondition.EtagMatches -> bytes?.let(::metadata)?.etag == condition.etag
        }

        private fun metadata(value: ByteArray) = RemoteObjectMetadata(
            etag = "etag-$revision",
            sizeBytes = value.size.toLong(),
            contentHash = value.decodeToString(),
        )
    }
}
