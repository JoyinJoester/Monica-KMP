package com.monicapass.kmp.nearby

import android.content.Context
import android.net.wifi.WifiManager
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import java.io.File
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

internal object AndroidNearbyRuntime {
    @Volatile
    private var instance: AndroidNearbySync? = null

    fun initialize(context: Context) {
        if (instance != null) return
        synchronized(this) {
            if (instance == null) {
                instance = AndroidNearbySync(context.applicationContext)
            }
        }
    }

    fun sync(): NearbySync? = instance
}

private interface AndroidNearbyNative : Library {
    fun monica_nearby_request(request: Pointer): Pointer?
    fun monica_nearby_free(response: Pointer?)

    companion object {
        @Volatile
        private var loaded: AndroidNearbyNative? = null

        fun load(): AndroidNearbyNative = loaded ?: synchronized(this) {
            loaded ?: Native.load("monica_lan_sync", AndroidNearbyNative::class.java).also { loaded = it }
        }
    }
}

private class AndroidNearbySync(private val context: Context) : NearbySync {
    private val root = context.filesDir
    private val running = ConcurrentHashMap<Pair<String, String>, Job>()

    override suspend fun revoke(peer: NearbyPeer) = withContext(Dispatchers.IO) {
        running[peer.localId to peer.pairId]?.cancelAndJoin()
        NearbyCache(peer, root).revoke()
    }

    override suspend fun webRtc(session: RtcSession) = withContext(Dispatchers.IO) {
        runRtcTransfer(::request, root, running, session, "Monica Android")
    }

    override suspend fun transfer(
        mode: NearbyMode,
        snapshot: NearbySnapshot,
        invitation: String,
        showCode: suspend (String) -> Unit,
        savePeer: suspend (NearbyPeer) -> Unit,
        receive: suspend (NearbyReceived) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        val id = snapshot.peer?.let { it.localId to it.pairId }
        val job = currentCoroutineContext().job
        if (id != null) check(running.putIfAbsent(id, job) == null)
        try {
            val cache = snapshot.peer?.let { NearbyCache(it, root) }
            Files.createDirectories(root.toPath())
            val transferRoot = cache?.transferDirectory() ?: Files.createTempDirectory(root.toPath(), "pair-").toFile()
            // Android filters multicast by default. Only the listening peer needs to
            // receive discovery probes, and unicast remains available without Wi-Fi.
            val multicast = if (snapshot.peer?.let { it.localId > it.remoteId } == true) {
                runCatching {
                    context.getSystemService(WifiManager::class.java)
                        ?.createMulticastLock("monica-nearby")?.apply { acquire() }
                }.getOrNull()
            } else null
            try {
                withTimeout(180_000L) {
                    val transfer = NearbyTransfer(
                        request = ::request,
                        root = transferRoot,
                        loopback = false,
                        cache = cache,
                        onResumed = {},
                        deviceName = "Monica Android",
                    )
                    try {
                        transfer.run(mode, snapshot, invitation, showCode, savePeer, receive)
                    } finally {
                        transfer.close()
                    }
                }
            } finally {
                if (multicast?.isHeld == true) multicast.release()
                Files.walk(transferRoot.toPath()).use { paths ->
                    paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists)
                }
            }
        } finally {
            if (id != null) running.remove(id, job)
        }
    }

    private fun request(requestBytes: ByteArray): String {
        val native = AndroidNearbyNative.load()
        val requestMemory = Memory((requestBytes.size + 1).toLong())
        try {
            requestMemory.write(0, requestBytes, 0, requestBytes.size)
            requestMemory.setByte(requestBytes.size.toLong(), 0)
            val response = native.monica_nearby_request(requestMemory) ?: error("Nearby dispatcher failed")
            try {
                return response.getString(0, "UTF-8")
            } finally {
                native.monica_nearby_free(response)
            }
        } finally {
            requestMemory.clear(requestBytes.size + 1L)
            requestMemory.close()
        }
    }
}

internal actual fun nearbySync(): NearbySync? = AndroidNearbyRuntime.sync()
