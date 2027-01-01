package com.monicapass.kmp.nearby

import java.io.File
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.*

internal suspend fun runRtcTransfer(
    request: (ByteArray) -> String,
    storage: File,
    running: ConcurrentHashMap<Pair<String, String>, Job>,
    session: RtcSession,
    name: String,
) {
    val job = currentCoroutineContext().job
    var registered: Pair<String, String>? = null
    fun register(peer: NearbyPeer) {
        val id = peer.localId to peer.pairId
        check(running.putIfAbsent(id, job) == null)
        registered = id
    }
    val root = Files.createTempDirectory(storage.toPath(), "rtc-").toFile()
    try {
        session.peer?.let(::register)
        val transfer = NearbyTransfer(request, root, false, null, {}, name)
        try {
            transfer.webRtc(session, storage, ::register)
        } finally {
            // A cancelled desktop helper may already be gone. Preserve cancellation.
            try { transfer.close() } catch (failure: java.io.IOException) {
                currentCoroutineContext().ensureActive()
                throw failure
            }
        }
    } finally {
        registered?.let { running.remove(it, job) }
        Files.walk(root.toPath()).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
    }
}
