package com.monicapass.kmp.providers

import com.monicapass.kmp.providers.backup.BackupPayloadStore
import com.monicapass.kmp.providers.webdav.WebDavClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardOpenOption.*

/** UUID-owned ciphertext files. Existing files and symbolic links are never replaced or followed. */
class JvmBackupPayloadStore(private val directory: File, private val maxFiles: Int = 4) : BackupPayloadStore {
    override val available = true
    override val cloudRecovery: BackupPayloadStore by lazy { JvmBackupPayloadStore(File(directory, "cloud-recovery"), 64) }
    override val maintenance: BackupPayloadStore by lazy { JvmBackupPayloadStore(File(directory, "maintenance"), 32) }
    override val steamReplacement: BackupPayloadStore by lazy {
        val dedicated = JvmBackupPayloadStore(File(directory, "steam-replacements"), 64)
        object : BackupPayloadStore by dedicated {
            override val steamReplacement: BackupPayloadStore get() = this
            override suspend fun create(id: String, encryptedBundle: ByteArray) {
                // Do not shadow a retained recovery point from earlier versions.
                check(!Files.exists(path(id), NOFOLLOW_LINKS))
                dedicated.create(id, encryptedBundle)
            }
            override suspend fun read(id: String): ByteArray = try { dedicated.read(id) }
                catch (_: java.nio.file.NoSuchFileException) { this@JvmBackupPayloadStore.read(id) }
            // Legacy copies are read in place and are never removed by this namespace.
        }
    }
    private fun path(id: String): java.nio.file.Path {
        require(id.matches(Regex("(?:[a-fA-F0-9]{32}|[a-fA-F0-9-]{36})")))
        val root = directory.toPath().toAbsolutePath().normalize()
        Files.createDirectories(root)
        var parent: java.nio.file.Path? = root
        while (parent != null) { check(!Files.isSymbolicLink(parent)); parent = parent.parent }
        check(root.toRealPath() == root) { "Backup storage must stay in its application directory" }
        return root.resolve("$id.pending").also { check(!Files.isSymbolicLink(it)) }
    }
    override suspend fun create(id: String, encryptedBundle: ByteArray): Unit = withContext(Dispatchers.IO) {
        require(encryptedBundle.size <= WebDavClient.DEFAULT_MAX_FILE_BYTES)
        val target = path(id)
        Files.list(target.parent).use { entries ->
            val owned = entries.iterator().asSequence().filter { it.fileName.toString().matches(Regex("(?:[a-fA-F0-9]{32}|[a-fA-F0-9-]{36})\\.pending")) }.toList()
            require(owned.all { Files.isRegularFile(it, NOFOLLOW_LINKS) && !Files.isSymbolicLink(it) })
            require(owned.size < maxFiles && owned.sumOf { Files.readAttributes(it, java.nio.file.attribute.BasicFileAttributes::class.java, NOFOLLOW_LINKS).size() } +
                encryptedBundle.size <= 256L * 1024 * 1024) { "Pending backup storage is full" }
        }
        FileChannel.open(target, CREATE_NEW, WRITE, NOFOLLOW_LINKS).use { channel ->
            val buffer = ByteBuffer.wrap(encryptedBundle)
            while (buffer.hasRemaining()) channel.write(buffer)
            channel.force(true)
        }
    }
    override suspend fun read(id: String): ByteArray = withContext(Dispatchers.IO) {
        FileChannel.open(path(id), READ, NOFOLLOW_LINKS).use { channel ->
            require(channel.size() in 1..WebDavClient.DEFAULT_MAX_FILE_BYTES.toLong())
            val bytes = ByteArray(channel.size().toInt())
            val buffer = ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) check(channel.read(buffer) >= 0) { "Incomplete pending backup" }
            bytes
        }
    }
    override suspend fun remove(id: String): Unit = withContext(Dispatchers.IO) { Files.deleteIfExists(path(id)); Unit }
}
