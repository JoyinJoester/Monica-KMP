package com.monicapass.kmp.platform

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.monicapass.kmp.platform.DesktopAgentConnections.Event
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Device-local opt-in history. No query, URL, item, source, or stable client identifier. */
internal class AgentAudit(directory: File, private val store: SecureSecretStore = desktopSecureSecretStore(directory)) {
    private val alias = "monica.mcp.history.v1"
    private val mutex = Mutex()
    private val pending = ArrayDeque<Event>()
    private var writing = false
    var failed by mutableStateOf(false)
        private set
    var version by mutableIntStateOf(0)
        private set

    fun append(event: Event) {
        if (pending.size == LIMIT) pending.removeFirst()
        pending.addLast(event)
        if (writing) return
        writing = true
        CoroutineScope(DesktopCliUiDispatcher).launch {
            try {
                while (pending.isNotEmpty()) {
                    mutex.withLock {
                        val batch = pending.reversed()
                        val bytes = Json.encodeToString((batch + read()).distinctBy { it.eventId }.take(LIMIT)).encodeToByteArray()
                        try { store.put(alias, bytes) } finally { bytes.fill(0) }
                        // Only remove events confirmed by this write. New events and a queued clear may interleave.
                        val written = batch.mapTo(hashSetOf()) { it.eventId }
                        pending.removeAll { it.eventId in written }
                        failed = false
                        version++
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed = true }
            finally { writing = false }
        }
    }

    private suspend fun read(): List<Event> = store.withSecret(alias) { bytes ->
        if (bytes == null) emptyList() else Json.decodeFromString<List<Event>>(bytes.decodeToString()).take(LIMIT)
    }

    suspend fun history(): List<Event> = mutex.withLock { read() }

    suspend fun clear() {
        pending.clear()
        mutex.withLock {
            store.delete(alias)
            failed = false
            version++
        }
    }

    private companion object { const val LIMIT = 256 }
}
