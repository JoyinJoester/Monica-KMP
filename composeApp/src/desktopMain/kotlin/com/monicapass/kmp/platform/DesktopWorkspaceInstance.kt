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
        private const val SHOW_REQUEST = ".show-main-window"

        /** The only message is a request to show the existing window. No launch arguments are forwarded. */
        internal fun requestShow(directory: File, timeoutMillis: Long = 2500): Boolean = runCatching {
            val signal = directory.canonicalFile.toPath().resolve(SHOW_REQUEST)
            try { Files.createFile(signal) } catch (_: FileAlreadyExistsException) {
                if (!Files.isRegularFile(signal, NOFOLLOW_LINKS)) return false
            }
            val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
            while (Files.exists(signal, NOFOLLOW_LINKS) && System.nanoTime() < deadline) Thread.sleep(40)
            !Files.exists(signal, NOFOLLOW_LINKS)
        }.getOrDefault(false)

        internal fun listenForShow(directory: File, show: () -> Unit): AutoCloseable =
            listenForShow(directory, DesktopShowGate(), show)

        internal fun listenForShow(directory: File, gate: DesktopShowGate, show: () -> Unit): AutoCloseable {
            val path = directory.canonicalFile.toPath()
            val signal = path.resolve(SHOW_REQUEST)
            val watch = path.fileSystem.newWatchService()
            try {
                path.register(watch, java.nio.file.StandardWatchEventKinds.ENTRY_CREATE)
            } catch (failure: Exception) { watch.close(); throw failure }
            fun consume() {
                if (Files.isRegularFile(signal, NOFOLLOW_LINKS)) gate.consume {
                    val consumed = Files.deleteIfExists(signal)
                    if (consumed) show()
                    consumed
                }
            }
            kotlin.concurrent.thread(isDaemon = true, name = "Monica window activation") {
                try {
                    consume() // A second launch may have arrived while Compose was starting.
                    while (true) {
                        val key = watch.take()
                        key.pollEvents()
                        consume()
                        if (!key.reset()) break
                    }
                } catch (_: java.nio.file.ClosedWatchServiceException) { }
            }
            return AutoCloseable { watch.close() }
        }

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

/** A request arriving during handoff either cancels it or remains on disk for the new owner. */
internal class DesktopShowGate {
    @Volatile var revision = 0L
        private set
    private var retired = false

    @Synchronized fun consume(show: () -> Boolean) {
        if (!retired && show()) revision++
    }

    @Synchronized fun retire(expected: Long, commit: () -> Unit): Boolean {
        if (retired || revision != expected) return false
        commit()
        retired = true
        return true
    }
}
