package com.monicapass.kmp.nearby

import com.monicapass.kmp.domain.VaultEntry
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.file.Files
import java.util.Base64
import java.util.UUID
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
internal class DesktopNearbySync(private val binary: File, private val loopback: Boolean = false) : NearbySync {
    override suspend fun transfer(mode: NearbyMode, snapshot: NearbySnapshot, invitation: String,
        showCode: suspend (String) -> Unit, savePeer: suspend (NearbyPeer) -> Unit,
        receive: suspend (NearbyReceived) -> Unit) = withContext(Dispatchers.IO) {
        val root = Files.createTempDirectory("monica-transfer-").toFile()
        try {
            val process = ProcessBuilder(binary.absolutePath).directory(root).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            try {
                withTimeout(180_000L) {
                    val guard = launch(start = CoroutineStart.UNDISPATCHED) {
                        try { awaitCancellation() } finally { process.destroyForcibly() }
                    }
                    val presence = snapshot.peer?.takeUnless { loopback }?.let { peer ->
                        launch { announcePresence(peer) }
                    }
                    try {
                        Transfer(process, root, loopback).run(mode, snapshot, invitation, showCode, savePeer, receive)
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
                process.outputStream.close()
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

private class Transfer(process: Process, private val root: File, private val loopback: Boolean) {
    private val input = DataInputStream(process.inputStream)
    private val output = DataOutputStream(process.outputStream)
    private val incoming = File(root, "in")
    private val outgoing = File(root, "out")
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
        require(mode != NearbyMode.SEND || snapshot.entries.isNotEmpty())
        val rows = snapshot.outgoing(mode)
        if (sending && rows.isNotEmpty()) {
            require(snapshot.entries.all { it.nearbyEligible() })
            require(snapshot.returning.all { it.simpleNearbyLogin() && it.id in peer!!.received && it.id.startsWith("nearby-") })
            check(rows.none { it.isDeleted && it.id !in peer!!.received })
            call("replica_scan_begin") { putJsonArray("scopes") { add("local") } }
            rows.chunked(32).forEach { batch ->
                call("replica_scan_delta") {
                    putJsonArray("entries") { batch.forEach { add(it.wireRow(peer!!.clocks[it.id])) } }
                }
            }
            call("replica_scan_end") { put("delta_only", true) }
            check(journal.length() in 1..16L * 1024 * 1024)
            savePeer(peer!!.copy(journal = Base64.getEncoder().encodeToString(journal.readBytes()),
                journalKey = peer.journalKey.ifEmpty { key }))
        }
        val bundle = if (mode == NearbyMode.RECEIVE) null else call("replica_export") {
            check(outgoing.mkdir())
            put("path", File(outgoing, "changes.mdbxsync").absolutePath)
            if (sending) put(if (rows.isEmpty()) "empty_only" else "scanned_only", true)
            put("applied_only", true)
        }
        val revision = if (pairing) PAIRING else bundle?.text("revision") ?: "receive"
        val link = when {
            peer == null -> invitation.trim().also { require(it.isEmpty() || it.startsWith("monica-lan:2:")) }
            local > peer.remoteId -> ""
            else -> discover(peer)
        }
        val request = System.currentTimeMillis()
        val start = call(if (link.isBlank()) "start" else "connect") {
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
                            receive(readBundle(secrets.text("content_key"), local, key))
                        } else check(sending)
                    }
                    call("acknowledge") { put("handle", handle); put("success", true) }
                    applied = true
                }
                "completed" -> { check(applied); return delivered }
                "failed", "cancelled" -> error("Transfer incomplete")
            }
        }
    }

    private suspend fun readBundle(key: String, local: String, journalKey: String): NearbyReceived {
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
        val entries = mutableListOf<VaultEntry>()
        val clocks = mutableMapOf<String, JsonObject>()
        var skipped = 0
        var cursor = ""
        do {
            val page = call("replica_pending") { put("after", cursor) }
            for (item in page.getValue("items").jsonArray) {
                val record = item.jsonObject.getValue("record").jsonObject
                val entry = record.toLogin()
                if (entry == null) skipped++ else {
                    entries.add(entry)
                    clocks[entry.id] = record.getValue("clock").jsonObject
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
        return NearbyReceived(entries, skipped, bindings, clocks)
    }
}
