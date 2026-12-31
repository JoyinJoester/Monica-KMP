package com.monicapass.kmp.nearby

import com.monicapass.kmp.domain.VaultAttachment
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.file.Files
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

internal actual fun nearbySync(): NearbySync? {
    val root = System.getProperty("compose.application.resources.dir")?.let(::File) ?: return null
    val suffix = if (System.getProperty("os.name").startsWith("Windows")) ".exe" else ""
    val binary = File(root, "nearby/monica-lan-sync$suffix")
    if (!root.isAbsolute || !binary.isFile || !binary.canExecute() || Files.isSymbolicLink(binary.toPath()) ||
        binary.canonicalFile.parentFile.parentFile != root.canonicalFile) return null
    return DesktopNearbySync(binary)
}

private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content
private const val PAIRING = "pairing-only-v1"

/** One short-lived helper per transfer. Only encrypted bundles are written to disk. */
internal class DesktopNearbySync(private val binary: File, private val loopback: Boolean = false,
    private val onResumed: (Long) -> Unit = {}) : NearbySync {
    private companion object {
        val running = ConcurrentHashMap<Pair<String, String>, Job>()
    }

    override suspend fun revoke(peer: NearbyPeer) = withContext(Dispatchers.IO) {
        running[peer.localId to peer.pairId]?.cancelAndJoin()
        NearbyCache(peer).revoke()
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
        val cache = snapshot.peer?.let(::NearbyCache)
        val root = cache?.transferDirectory() ?: Files.createTempDirectory("monica-transfer-").toFile()
        try {
            val process = ProcessBuilder(binary.absolutePath).directory(root).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            try {
                return withTimeout(180_000L) {
                    val guard = launch(start = CoroutineStart.UNDISPATCHED) {
                        try { awaitCancellation() } finally { process.destroyForcibly() }
                    }
                    val presence = snapshot.peer?.takeUnless { loopback }?.let { peer ->
                        launch { announcePresence(peer) }
                    }
                    try {
                        Transfer(process, root, loopback, cache, onResumed).run(mode, snapshot, invitation, showCode, savePeer, receive)
                    } catch (error: java.io.IOException) {
                        // Cancellation terminates the helper and can interrupt a blocking pipe read.
                        currentCoroutineContext().ensureActive()
                        throw error
                    } finally {
                        presence?.cancel()
                        guard.cancel()
                    }
                }
            } finally {
                process.destroyForcibly().waitFor()
                process.inputStream.close()
                try {
                    process.outputStream.close()
                } catch (_: java.io.IOException) {
                    // Windows may flush an interrupted request to the already terminated helper.
                }
            }
        } finally {
            Files.walk(root.toPath()).use { files -> files.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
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

private class Transfer(process: Process, private val root: File, private val loopback: Boolean, private val cache: NearbyCache?,
    private val onResumed: (Long) -> Unit) {
    private val input = DataInputStream(process.inputStream)
    private val output = DataOutputStream(process.outputStream)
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
        try {
            require(bytes.size in 1..8 * 1024 * 1024)
            output.writeInt(bytes.size)
            output.write(bytes)
            output.flush()
        } finally { bytes.fill(0) }
        val length = input.readInt()
        require(length in 1..8 * 1024 * 1024)
        val reply = ByteArray(length)
        return try {
            input.readFully(reply)
            currentCoroutineContext().ensureActive()
            val response = Json.parseToJsonElement(reply.decodeToString(throwOnInvalidSequence = true)).jsonObject
            check(response["ok"] == JsonPrimitive(true)) { response.text("error") }
            response.getValue("data").jsonObject
        } finally { reply.fill(0) }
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
            put("name", "Monica Desktop")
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
                put("name", "Monica Desktop")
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
