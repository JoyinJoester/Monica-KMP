package com.monicapass.kmp.nearby

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.*

internal actual fun nearbySync(): NearbySync? {
    val root = System.getProperty("compose.application.resources.dir")?.let(::File) ?: return null
    val suffix = if (System.getProperty("os.name").startsWith("Windows")) ".exe" else ""
    val binary = File(root, "nearby/monica-lan-sync$suffix")
    if (!root.isAbsolute || !binary.isFile || !binary.canExecute() || Files.isSymbolicLink(binary.toPath()) ||
        binary.canonicalFile.parentFile.parentFile != root.canonicalFile) return null
    return DesktopNearbySync(binary)
}

/** One short-lived helper per transfer. Only encrypted bundles are written to disk. */
internal class DesktopNearbySync(private val binary: File, private val loopback: Boolean = false,
    private val onResumed: (Long) -> Unit = {}) : NearbySync {
    private companion object {
        val running = ConcurrentHashMap<Pair<String, String>, Job>()
    }

    override suspend fun revoke(peer: NearbyPeer) = withContext(Dispatchers.IO) {
        running[peer.localId to peer.pairId]?.cancelAndJoin()
        NearbyCache(peer, com.monicapass.kmp.platform.desktopAppDirectory()).revoke()
    }

    override suspend fun transfer(mode: NearbyMode, snapshot: NearbySnapshot, invitation: String,
        showCode: suspend (String) -> Unit, savePeer: suspend (NearbyPeer) -> Unit,
        receive: suspend (NearbyReceived) -> Unit) = withContext(Dispatchers.IO) {
        val id = snapshot.peer?.let { it.localId to it.pairId }
        val job = currentCoroutineContext().job
        if (id != null) check(running.putIfAbsent(id, job) == null)
        try {
            exchange(mode, snapshot, invitation, showCode, savePeer, receive)
        } finally {
            if (id != null) running.remove(id, job)
        }
    }

    private suspend fun exchange(mode: NearbyMode, snapshot: NearbySnapshot, invitation: String,
        showCode: suspend (String) -> Unit, savePeer: suspend (NearbyPeer) -> Unit,
        receive: suspend (NearbyReceived) -> Unit): Boolean {
        val cache = snapshot.peer?.let { NearbyCache(it, com.monicapass.kmp.platform.desktopAppDirectory()) }
        val root = cache?.transferDirectory() ?: Files.createTempDirectory("monica-transfer-").toFile()
        try {
            return withTimeout(180_000L) {
                val presence = snapshot.peer?.takeUnless { loopback }?.let { launch { announcePresence(it) } }
                try {
                    withHelper(root) { request ->
                        NearbyTransfer(request, root, loopback, cache, onResumed, "Monica Desktop")
                            .run(mode, snapshot, invitation, showCode, savePeer, receive)
                    }
                } finally { presence?.cancel() }
            }
        } finally {
            Files.walk(root.toPath()).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
        }
    }

    override suspend fun webRtc(session: RtcSession) = withContext(Dispatchers.IO) {
        val storage = com.monicapass.kmp.platform.desktopAppDirectory()
        Files.createDirectories(storage.toPath())
        withHelper(storage) { request ->
            runRtcTransfer(request, storage, running, session, "Monica Desktop")
        }
    }

    private suspend fun <T> withHelper(root: File, block: suspend ((ByteArray) -> String) -> T): T = coroutineScope {
        val process = ProcessBuilder(binary.absolutePath).directory(root).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val input = DataInputStream(process.inputStream)
        val output = DataOutputStream(process.outputStream)
        val guard = launch(start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { process.destroyForcibly() }
        }
        try {
            block { requestBytes ->
                output.writeInt(requestBytes.size)
                output.write(requestBytes)
                output.flush()
                val replyLength = input.readInt()
                require(replyLength in 1..8 * 1024 * 1024)
                val replyBytes = ByteArray(replyLength)
                try {
                    input.readFully(replyBytes)
                    replyBytes.decodeToString(throwOnInvalidSequence = true)
                } finally { replyBytes.fill(0) }
            }
        } catch (error: java.io.IOException) {
            currentCoroutineContext().ensureActive()
            throw error
        } finally {
            guard.cancel()
            process.destroyForcibly().waitFor()
            process.inputStream.close()
            try { process.outputStream.close() } catch (_: java.io.IOException) {
                // Windows may flush an interrupted request after the process has exited.
            }
        }
    }
}

// Android starts an automatic exchange only while a paired device is online.
// Send a hint to its last local address. Trust is checked by the transfer protocol.
private suspend fun announcePresence(peer: NearbyPeer) {
    val parts = peer.address.split('.')
    if (parts.size != 4) return
    val octets = parts.map { it.toIntOrNull()?.takeIf { value -> value in 0..255 }?.toByte() ?: return }
    val address = InetAddress.getByAddress(octets.toByteArray())
    if (!address.isSiteLocalAddress && !address.isLinkLocalAddress) return
    val bytes = "monica-presence/1 hello ${peer.localId}".toByteArray(Charsets.US_ASCII)
    val packet = DatagramPacket(bytes, bytes.size, address, 53319)
    try {
        DatagramSocket().use { socket ->
            while (currentCoroutineContext().isActive) {
                socket.send(packet)
                delay(15_000L)
            }
        }
    } catch (_: java.io.IOException) {
        // Manual discovery still works on networks that block presence hints.
    }
}
