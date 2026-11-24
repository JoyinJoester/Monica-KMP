package com.monicapass.kmp.platform

import java.io.File
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.WRITE

/** Acquired before opening a vault. Lock is released by the OS after process termination. */
class DesktopWorkspaceInstance private constructor(private val channel: FileChannel, private val lock: FileLock) : AutoCloseable {
    override fun close() { try { lock.release() } finally { channel.close() } }
    companion object {
        fun acquire(directory: File): DesktopWorkspaceInstance? {
            check(directory.isDirectory || directory.mkdirs()) { "Cannot create application directory" }
            val channel = FileChannel.open(directory.toPath().resolve(".instance.lock"), CREATE, WRITE)
            return try {
                val lock = try { channel.tryLock() } catch (_: OverlappingFileLockException) { null }
                if (lock == null) { channel.close(); null } else DesktopWorkspaceInstance(channel, lock)
            } catch (failure: Exception) { channel.close(); throw failure }
        }
    }
}
