package com.monicapass.kmp.platform

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal const val UNTIL_REVOKED = -1

internal class AgentRequestFailure(val code: String) : SecurityException()

// Only the fingerprint is stored. The configuration identifier is independent of process IDs and handles.
internal fun profileFingerprint(id: UUID): String = MessageDigest.getInstance("SHA-256")
    .digest(id.toString().encodeToByteArray()).joinToString("") { "%02x".format(it) }

@Serializable
internal data class AgentPairing(
    val fingerprint: String,
    val sources: Map<String, String>,
    val prefix: String?,
    val allowOpen: Boolean,
    val paused: Boolean = false,
) {
    override fun toString() = "AgentPairing(<redacted>)"
}

/** UI dispatcher. The vault holds a random namespace, the device holds the approved scopes. */
internal class AgentPairings(private val bridge: DesktopLoginBridge) {
    private val store = desktopSecureSecretStore(bridge.directory)
    private val mutex = Mutex()
    private var generation = 0L
    private var loaded: String? = null
    var entries by mutableStateOf(emptyList<AgentPairing>())
        private set
    var failed by mutableStateOf(false)
        private set
    var updating by mutableStateOf(false)
        private set

    fun reset() {
        generation++
        loaded = null
        entries = emptyList()
        failed = false
    }

    private suspend fun access(change: ((List<AgentPairing>) -> List<AgentPairing>)?) {
        val app = checkNotNull(bridge.state())
        val epoch = generation
        val session = app.desktopSessionVersion
        fun current() = epoch == generation && bridge.state() === app && app.isUnlocked && app.desktopSessionVersion == session
        mutex.withLock {
            check(current())
            val policy = app.agentReadPolicy
            if (change == null && policy.pairingScope == null) return
            updating = true
            try {
                val scope = policy.pairingScope ?: UUID.randomUUID().toString()
                val alias = "monica.mcp.pairs." + UUID.fromString(scope)
                val before = if (loaded == scope) entries else store.withSecret(alias) { bytes ->
                    if (bytes == null) emptyList() else Json.decodeFromString<List<AgentPairing>>(bytes.decodeToString())
                }
                check(current() && app.agentReadPolicy == policy && before.size <= 16)
                val after = change?.invoke(before) ?: before
                require(after.size <= 16 && after.distinctBy { it.fingerprint }.size == after.size)
                if (after != before) {
                    if (policy.pairingScope == null) {
                        app.saveAgentReadPolicy(policy, policy.copy(pairingScope = scope))
                        check(current() && app.agentReadPolicy.pairingScope == scope)
                    }
                    val bytes = Json.encodeToString(after).encodeToByteArray()
                    try { store.put(alias, bytes) } finally { bytes.fill(0) }
                }
                check(current() && app.agentReadPolicy.pairingScope == scope)
                loaded = scope
                entries = after
                failed = false
            } catch (e: Exception) {
                if (current()) {
                    failed = true
                    loaded = null
                }
                throw e
            } finally { updating = false }
        }
    }

    suspend fun load() {
        if (loaded != bridge.state()?.agentReadPolicy?.pairingScope || failed || updating) access(null)
    }

    suspend fun update(change: (List<AgentPairing>) -> List<AgentPairing>) = access(change)

    suspend fun refresh() {
        try { load() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* The panel displays failed reads without replacing the stored data. */ }
    }
}
