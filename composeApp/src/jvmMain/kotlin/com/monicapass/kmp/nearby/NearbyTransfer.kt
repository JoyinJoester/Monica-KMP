package com.monicapass.kmp.nearby

import com.monicapass.kmp.domain.VaultAttachment
import java.io.File
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

private val terminalPhases = setOf("completed", "failed", "cancelled")
private const val PAIRING = "pairing-only-v1"
private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

internal class NearbyTransfer(
    private val request: (ByteArray) -> String,
    private val root: File,
    private val loopback: Boolean,
    private val cache: NearbyCache?,
    private val onResumed: (Long) -> Unit,
    private val deviceName: String,
) {
    private val replicas = mutableSetOf<JsonElement>()
    private var session: JsonElement? = null
    private val incoming = File(root, "in")
    private val outgoing = cache?.outgoing ?: File(root, "out")
    private val journal = File(root, "journal")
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
        check(response["ok"] == JsonPrimitive(true)) { response.text("error") }
        val data = response.getValue("data").jsonObject
        // Record ownership before observing cancellation. Android keeps the dispatcher alive.
        when (operation) {
            "start", "connect" -> session = data.getValue("handle")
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

    suspend fun run(mode: NearbyMode, snapshot: NearbySnapshot, invitation: String,
        showCode: suspend (String) -> Unit, savePeer: suspend (NearbyPeer) -> Unit,
        receive: suspend (NearbyReceived) -> Unit): Boolean {
        val peer = snapshot.peer
        val pairing = mode == NearbyMode.PAIR
        require(pairing == (peer == null))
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
        require(!snapshot.unavailable && (mode != NearbyMode.SEND || rows.isNotEmpty()))
        if (cache != null) call("resume_prune") { put("root", cache.incoming.absolutePath) }
        val fingerprint = peer?.let { NearbyFingerprint(it, mode) }
        val cached = if (rows.isNotEmpty() && peer?.checkpoint != null) {
            val retry = NearbyFingerprint(peer, mode)
            for (row in rows) retry.update(row.wire(peer.clocks[row.id], peer.fullVault))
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
                    val wire = row.wire(peer!!.clocks[row.id], peer.fullVault)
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
                savePeer(peer!!.copy(journal = Base64.getEncoder().encodeToString(journal.readBytes()),
                    nativeSent = if (peer.nativeSent.isEmpty()) emptySet() else peer.nativeSent -
                        rows.filter { it.trash == null }.map { it.id }.toSet(),
                    journalKey = peer.journalKey.ifEmpty { key }, checkpoint = checkpoint))
            }
            result
        }
        val revision = if (pairing) PAIRING else bundle?.text("revision") ?: "receive"
        val link = when {
            peer == null -> invitation.trim().also { require(it.isEmpty() || it.startsWith("monica-lan:2:")) }
            local > peer.remoteId -> ""
            else -> discover(peer)
        }
        val request = System.currentTimeMillis()
        val start = call(if (link.isBlank()) "start" else "connect") {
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
                if (link.isBlank()) put("trusted_key", peer.key)
            }
            putJsonObject("device") {
                if (cache != null) put("resume_sync", 1)
                if (mode == NearbyMode.BOTH || requiredAssets.isNotEmpty()) put("incremental_sync", 1)
                put("device_id", local)
                put("name", deviceName)
                put("pair_id", peer?.pairId.orEmpty())
                put("revision", revision)
                put("sync_request", request)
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
        if (pairing && link.isBlank()) showCode(start.getValue("invitations").jsonArray.first().jsonPrimitive.content)
        var applied = false
        var delivered = false
        while (true) {
            delay(100)
            val progress = call("progress") { put("handle", handle) }
            when (progress.text("phase")) {
                "received" -> if (!applied) {
                    val remote = progress.getValue("peer").jsonObject
                    check(remote.text("content_type") == "vault" && remote.text("vault_content_version") == "2")
                    val secrets = remote.getValue("pairing").jsonObject
                    val remoteId = remote.text("device_id")
                    check(remoteId != local)
                    if (pairing) {
                        check(remote.text("revision") == PAIRING && secrets.text("trusted_key").isNotBlank())
                        savePeer(NearbyPeer(local, remoteId, remote.text("name"), secrets.text("pair_id"),
                            secrets.text("trusted_key"), progress.text("remote_address")))
                    } else {
                        check(remoteId == peer!!.remoteId)
                        delivered = sending && remote["send_content"] == JsonPrimitive(true)
                        if (remote["receive_content"] == JsonPrimitive(true)) {
                            check(mode != NearbyMode.SEND)
                            receive(readBundle(secrets.text("content_key"), local, key, peer.fullVault, snapshot.availableAssets))
                        } else check(sending)
                    }
                    call("acknowledge") { put("handle", handle); put("success", true) }
                    applied = true
                }
                "completed" -> {
                    check(applied)
                    val resumed = progress["resumed"]?.jsonPrimitive?.longOrNull ?: 0L
                    if (resumed > 0) onResumed(resumed)
                    if (delivered || sending && rows.isEmpty()) cache?.clearOutgoing()
                    return delivered
                }
                "failed", "cancelled" -> error("Transfer incomplete")
            }
        }
    }

    private suspend fun readBundle(key: String, local: String, journalKey: String, fullVault: Boolean,
        availableAssets: Map<String, VaultAttachment>): NearbyReceived {
        // Imported records must never implicitly join the next outgoing snapshot.
        val outgoingReplica = replica
        replica = call("replica_open") {
            put("path", File(root, "received-journal").absolutePath)
            put("key", journalKey)
            put("device_id", local)
        }.getValue("handle")
        call("replica_scan_begin") { putJsonArray("scopes") { add("local") } }
        call("replica_scan_end")
        call("replica_merge") {
            put("path", File(incoming, "changes.mdbxsync").absolutePath)
            put("content_key", key)
            put("deletion_policy", "include")
        }
        val entries = mutableListOf<NearbyRecord>()
        val clocks = mutableMapOf<String, JsonObject>()
        val versions = mutableMapOf<String, String>()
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
                if (entry == null) skipped++ else {
                    entries.add(entry)
                    clocks[entry.id] = record.getValue("clock").jsonObject
                    versions[entry.id] = item.jsonObject.text("wire_version")
                }
            }
            cursor = page["next_cursor"]?.jsonPrimitive?.contentOrNull.orEmpty()
        } while (cursor.isNotEmpty())
        call("replica_close")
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
        return NearbyReceived(entries.mapNotNull { it.login }, skipped, bindings, clocks, entries, versions,
            availableAssets.filterKeys { it !in offsets }) { file ->
            readAsset(file, offsets.getValue(checkNotNull(file.sha256Hex)), key)
        }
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
