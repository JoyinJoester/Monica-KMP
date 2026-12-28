package com.monicapass.kmp.nearby

import com.monicapass.kmp.domain.VaultEntry
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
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
                    try {
                        Transfer(process, root, loopback).run(mode, snapshot, invitation, showCode, savePeer, receive)
                    } finally {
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
        receive: suspend (NearbyReceived) -> Unit) {
        val peer = snapshot.peer
        val pairing = mode == NearbyMode.PAIR
        require(pairing == (peer == null))
        val local = peer?.localId ?: UUID.randomUUID().toString()
        val sending = mode == NearbyMode.SEND
        if (sending && peer!!.journal.isNotEmpty()) journal.writeBytes(Base64.getDecoder().decode(peer.journal))
        val key = Base64.getUrlEncoder().withoutPadding().encodeToString(
            java.security.SecureRandom().generateSeed(32))
        replica = call("replica_open") {
            put("path", journal.absolutePath)
            put("key", if (sending && peer!!.journalKey.isNotEmpty()) peer.journalKey else key)
            put("device_id", local)
        }.getValue("handle")
        if (sending) {
            require(snapshot.entries.isNotEmpty() && snapshot.entries.all { it.nearbyEligible() })
            call("replica_scan_begin") { putJsonArray("scopes") { add("local") } }
            snapshot.entries.chunked(32).forEach { batch ->
                call("replica_scan_batch") { putJsonArray("entries") { batch.forEach { add(it.wireRow()) } } }
            }
            call("replica_scan_end")
            check(journal.length() in 1..16L * 1024 * 1024)
            savePeer(peer!!.copy(journal = Base64.getEncoder().encodeToString(journal.readBytes()),
                journalKey = peer.journalKey.ifEmpty { key }))
        }
        val bundle = if (mode == NearbyMode.RECEIVE) null else call("replica_export") {
            check(outgoing.mkdir())
            put("path", File(outgoing, "changes.mdbxsync").absolutePath)
            put("live_only", true)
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
                    NearbyMode.PAIR -> "bidirectional"
                    NearbyMode.SEND -> "send_only"
                    NearbyMode.RECEIVE -> "receive_only"
                })
            }
        }
        val handle = start.getValue("handle")
        if (pairing && link.isBlank()) showCode(start.getValue("invitations").jsonArray.first().jsonPrimitive.content)
        var applied = false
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
                        if (!sending) receive(readBundle(secrets.text("content_key")))
                    }
                    call("acknowledge") { put("handle", handle); put("success", true) }
                    applied = true
                }
                "completed" -> { check(applied); return }
                "failed", "cancelled" -> error("Transfer incomplete")
            }
        }
    }

    private suspend fun readBundle(key: String): NearbyReceived {
        // The receive-only replica starts empty. Scan it before merging without tombstones.
        call("replica_scan_begin") { putJsonArray("scopes") { add("local") } }
        call("replica_scan_end")
        call("replica_merge") {
            put("path", File(incoming, "changes.mdbxsync").absolutePath)
            put("content_key", key)
            put("deletion_policy", "omit")
        }
        val entries = mutableListOf<VaultEntry>()
        var skipped = 0
        var cursor = ""
        do {
            val page = call("replica_pending") { put("after", cursor) }
            for (item in page.getValue("items").jsonArray) {
                val record = item.jsonObject.getValue("record").jsonObject
                val entry = record.toLogin()
                if (entry == null) skipped++ else entries.add(entry)
            }
            cursor = page["next_cursor"]?.jsonPrimitive?.contentOrNull.orEmpty()
        } while (cursor.isNotEmpty())
        return NearbyReceived(entries, skipped)
    }
}
