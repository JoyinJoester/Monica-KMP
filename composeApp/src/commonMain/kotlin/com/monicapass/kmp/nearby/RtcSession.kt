package com.monicapass.kmp.nearby

import com.monicapass.kmp.sync.*
import com.monicapass.kmp.vault.SecureVaultService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable
internal data class RtcSettings(
    val mode: String = "manual",
    val endpoint: String = "",
    val username: String = "",
    val password: String = "",
    val stun: String = "",
    val turn: String = "",
    @SerialName("turn_user") val turnUser: String = "",
    @SerialName("turn_password") val turnPassword: String = "",
    @SerialName("relay_only") val relayOnly: Boolean = false,
    val poll: Int = 5,
) {
    fun iceOnly() = copy(mode = "manual", endpoint = "", username = "", password = "")
    override fun toString() = "RtcSettings(redacted)"
}

internal fun String.validRtcCode(kind: String) = length in 10..32768 && startsWith("MRTC1:$kind:") && all { it.code in 33..126 }

internal class RtcOptions(
    val settings: RtcSettings,
    val invitation: String = "",
    val direction: NearbyMode = NearbyMode.BOTH,
    val database: String? = null,
    val expanded: Boolean = false,
    val continuous: Boolean = false,
    val iceTest: Boolean = false,
)

internal interface RtcInteraction {
    suspend fun display(code: String) {}
    suspend fun answer(): String
    suspend fun verify(digits: String): Boolean
    suspend fun finished(added: Int, skipped: Int, pending: Int) {}
}

// Codes, credentials and trust keys never enter the scheduler or status store.
internal class RtcSession(
    val options: RtcOptions,
    val ui: RtcInteraction,
    private val vault: SecureVaultService,
    private val generation: Long,
    initial: NearbyPeer?,
    private val database: NearbyDatabase? = null,
    private val authorized: () -> Boolean,
    private val refresh: suspend () -> Unit = {},
) {
    val writer get() = vault.rtcWriter
    var peer = initial
        private set
    private var added = 0
    private var skipped = 0

    init {
        require(options.direction != NearbyMode.PAIR && initial?.rtc != false)
        require(options.database == null || options.database == database?.identity)
        if (initial != null) require(initial.database == options.database && initial.fullVault == options.expanded)
        if (options.invitation.isNotEmpty()) {
            require(initial == null || options.settings.mode == "manual")
            require(options.invitation.validRtcCode(if (initial == null) "P" else "T"))
        }
    }

    suspend fun guard() {
        currentCoroutineContext().ensureActive()
        if (!authorized() || generation != vault.sessionGeneration || !vault.isUnlocked) throw CancellationException()
    }

    suspend fun snapshot(): NearbySnapshot {
        guard()
        val current = peer ?: return NearbySnapshot(null, emptyList())
        val snapshot = vault.nearbySnapshot(generation, current.pairId, database)
        guard()
        check(snapshot.peer == current && !snapshot.unavailable)
        return snapshot
    }

    suspend fun save(next: NearbyPeer) {
        guard()
        check(next.rtc)
        vault.saveNearbyPeer(generation, peer, next, ::guard)
        peer = next
        guard()
    }

    suspend fun mergeSettings(remote: JsonObject) {
        val current = checkNotNull(peer)
        val version = remote["settings_version"]?.jsonPrimitive?.long ?: 0L
        val writer = remote["settings_writer"]?.jsonPrimitive?.content.orEmpty()
        if (version > current.settingsVersion || version == current.settingsVersion && writer > current.settingsWriter) {
            save(current.copy(intervalSeconds = remote.getValue("interval_seconds").jsonPrimitive.int,
                settingsVersion = version, settingsWriter = writer))
        }
    }

    suspend fun receive(incoming: NearbyReceived): List<NearbyRecord> {
        guard()
        val result = vault.receiveNearby(generation, checkNotNull(peer), incoming, database, ::guard)
        peer = result.peer
        added += result.added
        skipped += result.skipped
        guard()
        if (result.added > 0) refresh()
        return result.installed
    }

    suspend fun complete(sent: List<NearbyRecord>) {
        guard()
        if (sent.isNotEmpty()) peer = vault.confirmNearbyRecords(generation, checkNotNull(peer), sent, ::guard)
        guard()
        ui.finished(added, skipped, checkNotNull(peer).reviews.size)
    }
}

internal class RtcUnavailable : Exception()

internal class RtcExecutor(private val sync: NearbySync, private val session: RtcSession,
    private val now: () -> Long) : SyncExecutor {
    private var unavailable = false
    override fun canExecute(target: SyncTarget) = target is SyncTarget.WebRtcDevice

    override suspend fun execute(request: SyncRequest): SyncExecutionResult = try {
        session.writer.withLock {
            session.guard()
            do {
                sync.webRtc(session)
                session.guard()
                val repeat = session.options.continuous && !session.options.iceTest && session.options.settings.mode != "manual"
                if (!repeat) break
                delay(maxOf(30, checkNotNull(session.peer).intervalSeconds) * 1000L)
                session.guard()
            } while (true)
        }
        SyncExecutionResult.Success(now())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: LinkageError) {
        unavailable = true
        SyncExecutionResult.Failed(now(), SyncError(SyncErrorKind.VALIDATION_FAILED))
    } catch (failure: Exception) {
        unavailable = failure is RtcUnavailable
        SyncExecutionResult.Failed(now(), SyncError(SyncErrorKind.REMOTE_UNAVAILABLE))
    }

    suspend fun run() = coroutineScope {
        val target = SyncTarget.WebRtcDevice(session.options.database ?: "local", session.peer?.remoteId ?: "pair")
        val coordinator = DefaultSyncCoordinator(this, listOf(this@RtcExecutor), nowMillis = now)
        val request = SyncRequest("rtc-" + now(), target, SyncTrigger.MANUAL, now(), mode = SyncMode.FOREGROUND,
            requiresUnlockedTarget = true, networkPolicy = SyncNetworkPolicy.REQUIRED)
        check(coordinator.request(request) is SyncEnqueueResult.Accepted)
        val status = coordinator.observe(target).first { it != null && it.phase != SyncPhase.RUNNING && it.phase != SyncPhase.QUEUED }
        if (unavailable) throw RtcUnavailable()
        check(status?.phase == SyncPhase.SUCCESS)
    }
}
