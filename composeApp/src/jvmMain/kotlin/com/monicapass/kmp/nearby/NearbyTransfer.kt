package com.monicapass.kmp.nearby

import com.monicapass.kmp.domain.VaultAttachment
import java.io.File
import java.nio.file.Files
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

private val rtcJson = Json { encodeDefaults = true }
private val terminalPhases = setOf("completed", "failed", "cancelled")
private const val PAIRING = "pairing-only-v1"
private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

internal class NearbyTransfer(
    private val request: (ByteArray) -> String,
    private var root: File,
    private val loopback: Boolean,
    private var cache: NearbyCache?,
    private val onResumed: (Long) -> Unit,
    private val deviceName: String,
) {
    private val replicas = mutableSetOf<JsonElement>()
    private var session: JsonElement? = null
    private val incoming get() = File(root, "in")
    private val outgoing get() = cache?.outgoing ?: File(root, "out")
    private val journal get() = File(root, "journal")
    private var continueRtc = false
    private lateinit var replica: JsonElement

    private suspend fun call(operation: String, args: JsonObjectBuilder.() -> Unit = {}): JsonObject {
        currentCoroutineContext().ensureActive()
        val bytes = buildJsonObject {
            put("operation", operation)
            if (operation.startsWith("replica_") && operation != "replica_open") put("handle", replica)
            args()
        }.toString().encodeToByteArray()
        val responseText = try {
            require(bytes.size in 1..8 * 1024 * 1024)
            request(bytes)
        } finally { bytes.fill(0) }
        val response = Json.parseToJsonElement(responseText).jsonObject
        if (operation == "rtc_validate" && response["error"] == JsonPrimitive("invalid_request")) throw RtcUnavailable()
        check(response["ok"] == JsonPrimitive(true)) { response.text("error") }
        val data = response.getValue("data").jsonObject
        // Record ownership before observing cancellation. Android keeps the dispatcher alive.
        when (operation) {
            "start", "connect", "rtc_start", "rtc_test_ice" -> session = data.getValue("handle")
            "replica_open" -> replicas.add(data.getValue("handle"))
            "replica_close" -> replicas.remove(replica)
        }
        currentCoroutineContext().ensureActive()
        return data
    }

    // Desktop terminates its helper instead. An in-process client must drain the worker
    // before removing its files, including when a callback or the transfer was cancelled.
    suspend fun close() = withContext(NonCancellable) {
        try {
            session?.let { handle ->
                call("cancel") { put("handle", handle) }
                while (call("progress") { put("handle", handle) }.text("phase") !in terminalPhases) {
                    delay(25)
                }
                call("release") { put("handle", handle) }
                session = null
            }
        } finally {
            for (handle in replicas.toList()) {
                replica = handle
                call("replica_close")
            }
        }
    }

    private suspend fun discover(peer: NearbyPeer): String {
        while (true) {
            val found = call("discover") {
                putJsonArray("targets") { if (peer.address.isNotBlank()) add(peer.address) }
                put("multicast", !loopback)
            }.getValue("devices").jsonArray.map { it.jsonObject }.firstOrNull {
                it["trusted"] == JsonPrimitive(true) && it["device_id"] == JsonPrimitive(peer.remoteId) &&
                    it["session"] == JsonPrimitive(peer.pairId)
            }
            if (found != null) return "monica-lan:2:" + found.text("address") + ":" + found.text("port") + ":" + peer.key
            delay(250)
        }
    }

    suspend fun webRtc(rtc: RtcSession, storage: File, register: (NearbyPeer) -> Unit) {
        val options = rtc.options
        rtc.guard()
        val settings = if (options.iceTest) options.settings.iceOnly() else options.settings
        call("rtc_validate") { put("rtc", rtcJson.encodeToJsonElement(settings)) }
        if (options.iceTest) {
            val handle = call("rtc_test_ice") { put("rtc", rtcJson.encodeToJsonElement(settings)) }.getValue("handle")
            while (true) {
                delay(150)
                rtc.guard()
                when (call("progress") { put("handle", handle) }.text("phase")) {
                    "completed" -> return
                    "failed", "cancelled" -> error("ICE failed")
                }
            }
        }
        val base = root
        do {
            val snapshot = rtc.snapshot()
            val peer = snapshot.peer
            val mode = if (peer == null) NearbyMode.PAIR else options.direction
            cache = peer?.let { NearbyCache(it, storage) }
            root = Files.createTempDirectory(base.toPath(), "round-").toFile()
            continueRtc = false
            val useInvite = session == null && (peer == null || settings.mode == "manual")
            val delivered = exchange(mode, snapshot, if (useInvite) options.invitation else "", rtc.ui::display,
                { next ->
                    if (rtc.peer == null) register(next)
                    rtc.save(next)
                }, rtc::receive, rtc)
            call("replica_close")
            Files.walk(root.toPath()).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
            if (peer != null) {
                rtc.complete(if (delivered) snapshot.selected(mode) else emptyList())
                if (continueRtc) delay(maxOf(2, checkNotNull(rtc.peer).intervalSeconds) * 1000L)
            }
        } while (continueRtc)
    }

    suspend fun run(mode: NearbyMode, snapshot: NearbySnapshot, invitation: String,
        showCode: suspend (String) -> Unit, savePeer: suspend (NearbyPeer) -> Unit,
        receive: suspend (NearbyReceived) -> Unit): Boolean = exchange(mode, snapshot, invitation, showCode, savePeer,
            { rows -> receive(rows); emptyList() }, null)

    private suspend fun exchange(mode: NearbyMode, snapshot: NearbySnapshot, invitation: String,
        showCode: suspend (String) -> Unit, savePeer: suspend (NearbyPeer) -> Unit,
        receive: suspend (NearbyReceived) -> List<NearbyRecord>, rtc: RtcSession?): Boolean {
        val cache = this.cache
        val peer = snapshot.peer
        val pairing = mode == NearbyMode.PAIR
        require(pairing == (peer == null) && (peer == null || peer.rtc == (rtc != null)))
        val local = peer?.localId ?: UUID.randomUUID().toString()
        val sending = mode == NearbyMode.SEND || mode == NearbyMode.BOTH
        if (peer != null && peer.journal.isNotEmpty()) journal.writeBytes(Base64.getDecoder().decode(peer.journal))
        val key = Base64.getUrlEncoder().withoutPadding().encodeToString(
            java.security.SecureRandom().generateSeed(32))
        replica = call("replica_open") {
            put("path", journal.absolutePath)
            put("key", peer?.journalKey?.ifEmpty { key } ?: key)
            put("device_id", local)
        }.getValue("handle")
        val rows = snapshot.selected(mode)
        require(!snapshot.unavailable && (rtc != null || mode != NearbyMode.SEND || rows.isNotEmpty()))
        if (cache != null) call("resume_prune") { put("root", cache.incoming.absolutePath) }
        val fingerprint = peer?.let { NearbyFingerprint(it, mode) }
        val cached = if (rows.isNotEmpty() && peer?.checkpoint != null) {
            val retry = NearbyFingerprint(peer, mode)
            for (row in rows) retry.update(row.wireFor(peer))
            cache?.resume(peer.checkpoint, retry.finish())
        } else null
        if (sending && rows.isNotEmpty()) {
            require(rows.all { row ->
                (row.trash == null || row.id in peer!!.nativeSent) &&
                    (!row.expanded || peer!!.fullVault) && (row.login?.simpleNearbyLogin() ?: row.secure?.nearbyEligible() ?: true) &&
                    (!(row.imported || row.isDeleted) || row.id in peer!!.received)
            })
            if (cached == null) {
                call("replica_scan_begin") { putJsonArray("scopes") { add("local") } }
                var batch = mutableListOf<JsonObject>()
                var chars = 0
                suspend fun flush() {
                    call("replica_scan_delta") { put("entries", JsonArray(batch)) }
                    batch = mutableListOf()
                    chars = 0
                }
                for (row in rows) {
                    val wire = row.wireFor(checkNotNull(peer))
                    val size = checkNotNull(fingerprint).update(wire)
                    if (batch.isNotEmpty() && (chars + size > 2_000_000 || batch.size >= 128)) flush()
                    batch.add(wire)
                    chars += size
                }
                flush()
                call("replica_scan_end") { put("delta_only", true) }
                check(journal.length() in 1..16L * 1024 * 1024)
            }
        }
        val bundledAssets = rows.asSequence().flatMap { it.files.asSequence() }
            .map { checkNotNull(it.sha256Hex).lowercase() }.toSet()
        var requiredAssets = if (cached == null) emptySet() else checkNotNull(peer?.checkpoint).requiredAssets
        val bundle = if (mode == NearbyMode.RECEIVE) null else cached ?: run {
            if (cache != null) cache.clearOutgoing() else check(outgoing.mkdir())
            val result = call("replica_export") {
                put("path", File(outgoing, "changes.mdbxsync").absolutePath)
                if (sending) put(if (rows.isEmpty()) "empty_only" else "scanned_only", true)
                put("applied_only", true)
            }
            if (rows.isNotEmpty()) {
                // A native trash summary can reference only the recipient's previously verified bytes.
                requiredAssets = result.getValue("asset_ids").jsonArray.map { it.jsonPrimitive.content }.toSet() - bundledAssets
                writeAssets(rows, snapshot, result.text("content_key"))
                val checkpoint = NearbyCheckpoint(checkNotNull(fingerprint).finish(), result.text("revision"), result.text("content_key"),
                    System.currentTimeMillis(), checkNotNull(cache).hashes(), requiredAssets)
                savePeer(peer.copy(journal = Base64.getEncoder().encodeToString(journal.readBytes()),
                    nativeSent = if (peer.nativeSent.isEmpty()) emptySet() else peer.nativeSent -
                        rows.filter { it.trash == null }.map { it.id }.toSet(),
                    journalKey = peer.journalKey.ifEmpty { key }, checkpoint = checkpoint))
            }
            result
        }
        val revision = when {
            pairing -> PAIRING
            bundle != null -> bundle.text("revision")
            rtc != null -> "receive-only-v1"
            else -> "receive"
        }
        val link = when {
            rtc != null -> invitation
            peer == null -> invitation.trim().also { require(it.isEmpty() || it.startsWith("monica-lan:2:")) }
            local > peer.remoteId -> ""
            else -> discover(peer)
        }
        val request = System.currentTimeMillis()
        rtc?.guard()
        val operation = when {
            rtc != null -> if (session == null) "rtc_start" else "rtc_next"
            link.isBlank() -> "start"
            else -> "connect"
        }
        val start = call(operation) {
            if (rtc != null) {
                session?.let { put("handle", it) }
                put("rtc", rtcJson.encodeToJsonElement(rtc.options.settings))
                put("rtc_continuous", rtc.options.continuous && rtc.options.settings.mode == "manual")
                if (bundle == null) put("outgoing_directory", JsonNull)
            }
            if (cache != null) put("resume_root", cache.incoming.absolutePath)
            if (requiredAssets.isNotEmpty()) put("required_assets", Json.encodeToJsonElement(requiredAssets))
            if (bundledAssets.isNotEmpty() && bundledAssets.size <= 8_000) put("bundled_assets", Json.encodeToJsonElement(bundledAssets))
            if (mode == NearbyMode.BOTH || requiredAssets.isNotEmpty()) putJsonObject("received_inventory") {
                put("version", 1)
                put("records", Json.encodeToJsonElement(checkNotNull(peer).wireVersions))
                putJsonObject("aliases") {}
                put("assets", Json.encodeToJsonElement(snapshot.availableAssets.keys.toList()))
            }
            put("protocol", 2)
            put("name", deviceName)
            put("vault_id", "monica-passwords-v1")
            put("revision", "$revision:0::$request")
            put("content_key", bundle?.text("content_key").orEmpty())
            put("incoming_directory", incoming.absolutePath)
            if (bundle != null) put("outgoing_directory", outgoing.absolutePath)
            if (link.isNotBlank()) put("invitation", link)
            if (loopback) put("listen_address", "127.0.0.1")
            if (peer != null) {
                put("expected_device_id", peer.remoteId)
                if (rtc != null || link.isBlank()) put("trusted_key", peer.key)
            }
            putJsonObject("device") {
                if (cache != null) put("resume_sync", 1)
                if (mode == NearbyMode.BOTH || requiredAssets.isNotEmpty()) put("incremental_sync", 1)
                put("device_id", local)
                put("name", deviceName)
                put("pair_id", peer?.pairId.orEmpty())
                put("revision", revision)
                put("sync_request", if (rtc == null) request else 0L)
                if (rtc != null) {
                    put("interval_seconds", peer?.intervalSeconds ?: 0)
                    put("settings_version", peer?.settingsVersion ?: 0L)
                    put("settings_writer", peer?.settingsWriter.orEmpty())
                }
                put("content_type", "vault")
                put("vault_content_version", 2)
                put("sync_mode", when (mode) {
                    NearbyMode.PAIR, NearbyMode.BOTH -> "bidirectional"
                    NearbyMode.SEND -> "send_only"
                    NearbyMode.RECEIVE -> "receive_only"
                })
            }
        }
        val handle = start.getValue("handle")
        if (rtc == null && pairing && link.isBlank()) showCode(start.getValue("invitations").jsonArray.first().jsonPrimitive.content)
        var displayed = ""
        var answered = false
        var verified = false
        var applied = false
        var delivered = false
        while (true) {
            delay(100)
            val progress = call("progress") { put("handle", handle) }
            val phase = progress.text("phase")
            if (rtc != null) {
                rtc.guard()
                val code = if (!answered && phase in listOf("rtc_connecting", "rtc_answer"))
                    progress["rtc_code"]?.jsonPrimitive?.contentOrNull.orEmpty() else ""
                if (displayed != code) {
                    rtc.ui.display(code)
                    displayed = code
                }
                if (phase == "rtc_answer" && !answered) {
                    val answer = withTimeout(180_000) { rtc.ui.answer() }
                    require(answer.validRtcCode("A"))
                    rtc.guard()
                    call("rtc_answer") { put("handle", handle); put("code", answer) }
                    answered = true
                }
                if (phase == "rtc_verify" && !verified) {
                    val digits = progress.text("rtc_check")
                    check(pairing && digits.matches(Regex("[0-9]{6}")))
                    check(withTimeout(180_000) { rtc.ui.verify(digits) })
                    rtc.guard()
                    call("rtc_confirm") { put("handle", handle); put("digits", digits) }
                    verified = true
                }
            }
            when (phase) {
                "received" -> if (!applied) {
                    try {
                        val remote = progress.getValue("peer").jsonObject
                        check(remote.text("content_type") == "vault" && remote.text("vault_content_version") == "2")
                        if (rtc != null) check(remote.text("vault_id") == "monica-passwords-v1")
                        val secrets = remote.getValue("pairing").jsonObject
                        val remoteId = remote.text("device_id")
                        check(remoteId != local)
                        if (pairing) {
                            check((rtc == null || verified) && remote.text("revision") == PAIRING)
                            check(secrets.text("trusted_key").isNotBlank() && secrets.text("pair_id").isNotBlank())
                            savePeer(NearbyPeer(local, remoteId, remote.text("name"), secrets.text("pair_id"),
                                secrets.text("trusted_key"), if (rtc == null) progress.text("remote_address") else "",
                                rtc = rtc != null, database = rtc?.options?.database, fullVault = rtc?.options?.expanded == true))
                        } else {
                            check(remoteId == peer!!.remoteId)
                            if (rtc != null) check(remote.text("pair_id") == peer.pairId && remote.text("revision") != PAIRING)
                            delivered = sending && remote["send_content"] == JsonPrimitive(true)
                            if (remote["receive_content"] == JsonPrimitive(true)) {
                                check(mode != NearbyMode.SEND)
                                readBundle(secrets.text("content_key"), local, key, peer.fullVault, snapshot.availableAssets, rtc, receive)
                            } else check(sending)
                        }
                        rtc?.mergeSettings(remote)
                        rtc?.guard()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        call("acknowledge") { put("handle", handle); put("success", false) }
                        withTimeoutOrNull(10_000) {
                            while (call("progress") { put("handle", handle) }.text("phase") !in terminalPhases) delay(50)
                        }
                        throw failure
                    }
                    call("acknowledge") { put("handle", handle); put("success", true) }
                    applied = true
                }
                "rtc_ready" -> {
                    check(rtc != null && pairing && applied)
                    continueRtc = true
                    return false
                }
                "completed", "rtc_idle" -> {
                    continueRtc = phase == "rtc_idle"
                    check(applied || (rtc != null && !pairing && continueRtc))
                    val resumed = progress["resumed"]?.jsonPrimitive?.longOrNull ?: 0L
                    if (resumed > 0) onResumed(resumed)
                    if (delivered || sending && rows.isEmpty()) cache?.clearOutgoing()
                    return delivered
                }
                "failed", "cancelled" -> error(progress["error"]?.jsonPrimitive?.contentOrNull ?: "Transfer incomplete")
            }
        }
    }

    private suspend fun readBundle(key: String, local: String, journalKey: String, fullVault: Boolean,
        availableAssets: Map<String, VaultAttachment>, rtc: RtcSession?, receive: suspend (NearbyReceived) -> List<NearbyRecord>) {
        // Imported records must never implicitly join the next outgoing snapshot.
        val outgoingReplica = replica
        replica = call("replica_open") {
            put("path", File(root, "received-journal").absolutePath)
            put("key", journalKey)
            put("device_id", local)
        }.getValue("handle")
        call("replica_scan_begin") { putJsonArray("scopes") { add("local") } }
        call("replica_scan_end")
        val preview = call("replica_merge_preview") {
            put("path", File(incoming, "changes.mdbxsync").absolutePath)
            put("content_key", key)
        }
        // This replica is only a staging area. Deletions always require a separate
        // decision against the current local record in SecureVaultService.applyNearby.
        call("replica_merge") {
            put("review_revision", preview.getValue("review_revision"))
            put("path", File(incoming, "changes.mdbxsync").absolutePath)
            put("content_key", key)
            put("deletion_policy", "include")
        }
        val entries = mutableListOf<NearbyRecord>()
        val clocks = mutableMapOf<String, JsonObject>()
        val versions = mutableMapOf<String, String>()
        val deferred = mutableMapOf<String, String>()
        val extras = mutableMapOf<String, JsonObject>()
        var skipped = 0
        var cursor = ""
        do {
            val page = call("replica_pending") {
                put("after", cursor)
                put("include_version", true)
            }
            for (item in page.getValue("items").jsonArray) {
                val record = item.jsonObject.getValue("record").jsonObject
                val entry = try { record.toNearbyRecord(fullVault) } catch (_: IllegalArgumentException) { null }
                    catch (_: IllegalStateException) { null }
                    catch (_: NoSuchElementException) { null }
                if (entry == null) {
                    skipped++
                    if (rtc != null) deferred[record.text("id")] = item.jsonObject.text("wire_version")
                } else {
                    if (rtc != null) record.wireExtras()?.let { extras[entry.id] = it }
                    entries.add(entry)
                    clocks[entry.id] = record.getValue("clock").jsonObject
                    versions[entry.id] = item.jsonObject.text("wire_version")
                }
            }
            cursor = page["next_cursor"]?.jsonPrimitive?.contentOrNull.orEmpty()
        } while (cursor.isNotEmpty())
        val staged = replica
        replica = outgoingReplica
        val bindings = mutableMapOf<String, String>()
        for (batch in entries.chunked(256)) {
            val resolved = call("replica_resolve") {
                putJsonArray("ids") { batch.forEach { add(it.id.removePrefix("nearby-")) } }
                put("scope", "local")
            }
            for (item in resolved.getValue("items").jsonArray) {
                val row = item.jsonObject
                val id = row["local_id"]?.jsonPrimitive?.contentOrNull ?: continue
                bindings["nearby-" + row.text("id")] = id
            }
        }
        val offsets = if (entries.none { it.files.isNotEmpty() } || !incoming.resolve("assets.monica").isFile) emptyMap() else {
            val list = call("asset_list") { put("path", incoming.resolve("assets.monica").absolutePath) }
            buildMap<String, Long> {
                for (item in list.getValue("items").jsonArray) {
                    val block = item.jsonObject
                    require(put(block.text("id"), block.getValue("offset").jsonPrimitive.long) == null)
                }
            }
        }
        val received = NearbyReceived(entries.mapNotNull { it.login }, skipped, bindings, clocks, entries, versions,
            availableAssets.filterKeys { it !in offsets }, deferred, extras) { file ->
            readAsset(file, offsets.getValue(checkNotNull(file.sha256Hex)), key)
        }
        replica = staged
        val installed = receive(received)
        if (rtc != null) {
            // The vault owns durable bindings and pending reviews. Confirm only newly
            // persisted rows against this incoming replica, never queued or deferred rows.
            for (batch in installed.chunked(128)) {
                rtc.guard()
                call("replica_applied_batch") {
                    putJsonArray("items") {
                        for (row in batch) addJsonObject {
                            val wire = row.wire(null, fullVault)
                            val id = wire.getValue("global_id").jsonPrimitive.content
                            put("record_id", id)
                            put("clock", clocks.getValue("nearby-" + id))
                            for (field in listOf("local_id", "scope", "guard", "data")) put(field, wire.getValue(field))
                        }
                    }
                }
            }
        }
        call("replica_close")
        replica = outgoingReplica
    }

    private suspend fun writeAssets(rows: List<NearbyRecord>, snapshot: NearbySnapshot, key: String) {
        val sent = hashSetOf<String>()
        for (row in rows) for (file in row.files) {
            val hash = checkNotNull(file.sha256Hex).lowercase()
            if (!sent.add(hash)) continue
            val bytes = snapshot.readAsset(row, file)
            try {
                check(bytes.size.toLong() == file.sizeBytes && bytes.sha256Hex() == hash)
                var offset = 0
                var index = 0
                do {
                    val end = minOf(offset + 512 * 1024, bytes.size)
                    val chunk = bytes.copyOfRange(offset, end)
                    try {
                        call("asset_append") {
                            put("path", outgoing.resolve("assets.monica").absolutePath)
                            put("key", key)
                            put("id", hash)
                            put("index", index++)
                            put("final", end == bytes.size)
                            put("data", Base64.getEncoder().encodeToString(chunk))
                        }
                    } finally { chunk.fill(0) }
                    offset = end
                } while (offset < bytes.size)
            } finally { bytes.fill(0) }
        }
    }

    private suspend fun readAsset(file: VaultAttachment, start: Long, key: String): ByteArray {
        val bytes = ByteArray(file.sizeBytes.toInt())
        var offset = start
        var written = 0
        var index = 0
        try {
            while (true) {
                val block = call("asset_read") {
                    put("path", incoming.resolve("assets.monica").absolutePath)
                    put("key", key)
                    put("offset", offset)
                }
                check(block.text("id") == file.sha256Hex && block.getValue("index").jsonPrimitive.int == index++)
                offset = block.getValue("next").jsonPrimitive.long.also { check(it > offset) }
                val chunk = Base64.getDecoder().decode(block.text("data"))
                try {
                    chunk.copyInto(bytes, written)
                    written += chunk.size
                } finally { chunk.fill(0) }
                if (block.getValue("final").jsonPrimitive.boolean) break
                check(chunk.isNotEmpty() && written < bytes.size)
            }
            check(written == bytes.size && bytes.sha256Hex() == file.sha256Hex)
            return bytes
        } catch (error: Throwable) {
            bytes.fill(0)
            throw error
        }
    }
}
