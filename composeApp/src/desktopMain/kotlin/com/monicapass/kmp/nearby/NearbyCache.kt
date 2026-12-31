package com.monicapass.kmp.nearby

import com.monicapass.kmp.platform.desktopAppDirectory
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import kotlinx.serialization.json.*

internal fun ByteArray.sha256Hex() = MessageDigest.getInstance("SHA-256").digest(this).toHexString()

private fun File.checkedDirectory(): File {
    Files.createDirectories(toPath())
    check(!Files.isSymbolicLink(toPath()) && canonicalFile == absoluteFile)
    check(isDirectory)
    return this
}

internal class NearbyCache(peer: NearbyPeer) {
    private val namespace = listOf(peer.localId, peer.pairId, peer.database.orEmpty()).joinToString("|").encodeToByteArray().sha256Hex()
    private val dir = desktopAppDirectory().canonicalFile.resolve("nearby").checkedDirectory().resolve(namespace).checkedDirectory()
    val outgoing = dir.resolve("out").checkedDirectory()
    val incoming = dir.resolve("partials").checkedDirectory()

    // Rust publishes a verified partial with a hard link. Both paths must be on the same volume.
    fun transferDirectory() = Files.createTempDirectory(dir.toPath(), "transfer-").toFile()

    fun clearOutgoing() {
        for (name in listOf("changes.mdbxsync", "assets.monica")) Files.deleteIfExists(outgoing.resolve(name).toPath())
    }

    fun revoke() {
        clearOutgoing()
        incoming.listFiles()?.forEach { file ->
            if (file.name.matches(Regex("[0-9a-f]{64}-[0-9a-f]{64}[.]part")) &&
                file.isFile && !Files.isSymbolicLink(file.toPath())) Files.deleteIfExists(file.toPath())
        }
        incoming.delete()
        outgoing.delete()
        dir.delete()
    }

    fun hashes(): Map<String, String> = checkNotNull(outgoing.listFiles()).associate { file ->
        check(file.name in setOf("changes.mdbxsync", "assets.monica") && file.isFile && !Files.isSymbolicLink(file.toPath()))
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        file.name to digest.digest().toHexString()
    }

    fun resume(checkpoint: NearbyCheckpoint?, fingerprint: String): JsonObject? {
        if (checkpoint == null || checkpoint.fingerprint != fingerprint ||
            System.currentTimeMillis() - checkpoint.created !in 0L..600_000L ||
            checkpoint.hashes != hashes()) return null
        return buildJsonObject {
            put("revision", checkpoint.revision)
            put("content_key", checkpoint.key)
        }
    }
}

internal class NearbyFingerprint(peer: NearbyPeer, mode: NearbyMode) {
    private val digest = MessageDigest.getInstance("SHA-256")
    init { digest.update((mode.name + peer.fullVault + peer.database).encodeToByteArray()) }

    fun update(wire: JsonObject): Int {
        val encoded = wire.toString()
        val bytes = encoded.encodeToByteArray()
        try { digest.update(bytes) } finally { bytes.fill(0) }
        return encoded.length
    }

    fun finish() = digest.digest().toHexString()
}
