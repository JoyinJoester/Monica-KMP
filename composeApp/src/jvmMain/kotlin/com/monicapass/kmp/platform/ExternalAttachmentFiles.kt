package com.monicapass.kmp.platform

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.file.StandardOpenOption
import java.util.UUID

/** Private, single-file leases. Unknown files and other active instances are never removed. */
internal class ExternalAttachmentFiles(cacheDirectory: File) {
    private val directory = File(cacheDirectory, "external-attachments").absoluteFile

    fun create(displayName: String): File = synchronized(active) {
        check(!Files.isSymbolicLink(directory.toPath()))
        check(directory.isDirectory || directory.mkdirs())
        removeOrphans()
        val lease = File(directory, UUID.randomUUID().toString())
        check(lease.mkdir())
        val extension = displayName.substringAfterLast('.', "").lowercase()
            .takeIf { it.matches(Regex("[a-z0-9]{1,12}")) } ?: "bin"
        val file = File(lease, "content.$extension")
        var channel: FileChannel? = null
        try {
            channel = FileChannel.open(File(lease, LOCK_NAME).toPath(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
            val lock = channel.lock()
            check(file.createNewFile())
            active[file.absolutePath] = HeldLock(channel, lock)
            file
        } catch (failure: Throwable) {
            channel?.close(); File(lease, LOCK_NAME).delete(); file.delete(); lease.delete()
            throw failure
        }
    }

    fun release(file: File) = synchronized(active) {
        val held = active.remove(file.absolutePath) ?: return@synchronized
        try {
            if (owned(file)) Files.deleteIfExists(file.toPath())
        } finally { held.close() }
        if (!file.exists()) {
            Files.deleteIfExists(File(file.parentFile, LOCK_NAME).toPath())
            Files.deleteIfExists(file.parentFile.toPath())
        }
    }

    fun removeOrphans() = synchronized(active) {
        if (Files.isSymbolicLink(directory.toPath())) return@synchronized
        directory.listFiles()?.filter { UUID_NAME.matches(it.name) && !Files.isSymbolicLink(it.toPath()) && it.isDirectory }
            ?.forEach { lease ->
                val children = lease.listFiles() ?: return@forEach
                val content = children.singleOrNull { FILE_NAME.matches(it.name) }
                val lockFile = File(lease, LOCK_NAME)
                if (children.size == 2 && content != null && owned(content) && content.absolutePath !in active &&
                    Files.isRegularFile(lockFile.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                    runCatching {
                        FileChannel.open(lockFile.toPath(), StandardOpenOption.WRITE).use { channel ->
                            val lock = channel.tryLock() ?: return@use
                            try { Files.deleteIfExists(content.toPath()) } finally { lock.release() }
                        }
                        if (!content.exists()) { Files.deleteIfExists(lockFile.toPath()); Files.deleteIfExists(lease.toPath()) }
                    }
                }
            }
    }

    private fun owned(file: File): Boolean = file.parentFile?.parentFile == directory &&
        UUID_NAME.matches(file.parentFile.name) && FILE_NAME.matches(file.name) &&
        !Files.isSymbolicLink(directory.toPath()) && !Files.isSymbolicLink(file.parentFile.toPath()) &&
        Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)

    private companion object {
        const val LOCK_NAME = "lease.lock"
        val active = mutableMapOf<String, HeldLock>()
        val UUID_NAME = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        val FILE_NAME = Regex("content\\.[a-z0-9]{1,12}")
    }

    private class HeldLock(val channel: FileChannel, val lock: FileLock) {
        fun close() { try { lock.release() } finally { channel.close() } }
    }
}
