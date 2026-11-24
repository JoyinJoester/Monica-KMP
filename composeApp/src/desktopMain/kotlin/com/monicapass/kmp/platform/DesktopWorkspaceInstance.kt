package com.monicapass.kmp.platform

import java.io.File
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.BasicFileAttributes

/** Acquired before opening a vault. Lock is released by the OS after process termination. */
class DesktopWorkspaceInstance private constructor(
    private val channel: FileChannel,
    private val lock: FileLock,
    private val identity: Any,
) : AutoCloseable {
    private var closed = false
    override fun close() = synchronized(Companion) {
        if (closed) return@synchronized
        closed = true
        try { lock.release() } finally {
            try { channel.close() } finally { heldIdentities.remove(identity) }
        }
    }
    companion object {
        private val heldIdentities = mutableSetOf<Any>()

        @Synchronized
        fun acquire(directory: File): DesktopWorkspaceInstance? {
            check(directory.isDirectory || directory.mkdirs()) { "Cannot create application directory" }
            val path = directory.canonicalFile.toPath().resolve(".instance.lock")
            try { Files.createFile(path) } catch (_: FileAlreadyExistsException) { }
            val attributes = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
            check(attributes.isRegularFile) { "Application lock must be a regular file" }
            val identity = attributes.fileKey() ?: path.toRealPath()
            // POSIX locks belong to the process: closing a duplicate descriptor can
            // release another channel's existing lock. Reject duplicates before opening.
            if (!heldIdentities.add(identity)) return null
            var channel: FileChannel? = null
            try {
                channel = FileChannel.open(path, WRITE, NOFOLLOW_LINKS)
                val lock = try { channel.tryLock() } catch (_: OverlappingFileLockException) { null }
                if (lock != null) return DesktopWorkspaceInstance(channel, lock, identity)
                channel.close()
                heldIdentities.remove(identity)
                return null
            } catch (failure: Exception) {
                try { channel?.close() } finally { heldIdentities.remove(identity) }
                throw failure
            }
        }
    }
}
