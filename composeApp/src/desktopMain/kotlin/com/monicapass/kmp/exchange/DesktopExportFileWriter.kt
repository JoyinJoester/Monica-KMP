package com.monicapass.kmp.exchange

import com.sun.jna.Platform
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.Win32Exception
import com.sun.jna.platform.win32.WinDef.DWORD
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.WRITE
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** Publishes a complete new export. Existing targets are never removed or replaced. */
internal class DesktopExportFileWriter(
    private val publish: (Path, Path) -> Unit = ::publishNewDesktopExport,
    private val beforePublish: suspend () -> Unit = {},
) {
    /** The producer opens output only after authenticating its source; publish once complete. */
    suspend fun writeVerified(target: Path, requireCurrent: () -> Unit,
        produce: suspend (() -> java.io.OutputStream) -> Boolean): Boolean = withContext(Dispatchers.IO) {
        val destination = target.toAbsolutePath().normalize()
        if (Files.exists(destination, NOFOLLOW_LINKS)) throw FileAlreadyExistsException(destination.toString())
        var temporary: Path? = null
        try {
            requireCurrent()
            val complete = produce {
                requireCurrent()
                check(temporary == null)
                val path = Files.createTempFile(requireNotNull(destination.parent), ".monica-export-", ".tmp")
                temporary = path
                val channel = FileChannel.open(path, WRITE)
                object : java.io.FilterOutputStream(java.nio.channels.Channels.newOutputStream(channel)) {
                    override fun write(bytes: ByteArray, offset: Int, length: Int) = out.write(bytes, offset, length)
                    override fun close() { try { channel.force(true) } finally { super.close() } }
                }
            }
            if (!complete) return@withContext false
            beforePublish(); coroutineContext.ensureActive(); requireCurrent()
            publish(requireNotNull(temporary), destination)
            true
        } finally { temporary?.let(Files::deleteIfExists) }
    }

    suspend fun write(target: Path, bytes: ByteArray) = withContext(Dispatchers.IO) {
        val destination = target.toAbsolutePath().normalize()
        if (Files.exists(destination, NOFOLLOW_LINKS)) throw FileAlreadyExistsException(destination.toString())
        val parent = requireNotNull(destination.parent)
        // The picker selects an existing directory. Do not create directories on its behalf.
        val temporary = Files.createTempFile(parent, ".monica-export-", ".tmp")
        try {
            FileChannel.open(temporary, WRITE).use { channel ->
                var offset = 0
                while (offset < bytes.size) {
                    coroutineContext.ensureActive()
                    val buffer = ByteBuffer.wrap(bytes, offset, minOf(1024 * 1024, bytes.size - offset))
                    while (buffer.hasRemaining()) channel.write(buffer)
                    offset = buffer.position()
                }
                channel.force(true)
            }
            beforePublish()
            coroutineContext.ensureActive()
            publish(temporary, destination)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }
}

internal fun publishNewDesktopExport(temporary: Path, destination: Path) {
    if (Platform.isWindows()) {
        // MoveFileEx without REPLACE_EXISTING rejects a target created after the picker closed.
        // Both paths are in the same directory; no cross-volume copy fallback is permitted.
        if (!Kernel32.INSTANCE.MoveFileEx(windowsExportPath(temporary), windowsExportPath(destination), DWORD(8L))) {
            val error = Kernel32.INSTANCE.GetLastError()
            if (error == 80 || error == 183) throw FileAlreadyExistsException(destination.toString())
            throw Win32Exception(error)
        }
    } else {
        // A new hard link publishes without a check-then-rename overwrite race.
        // Unsupported filesystems fail without replacing an existing destination.
        Files.createLink(destination, temporary)
    }
}

private fun windowsExportPath(path: Path): String {
    val absolute = path.toAbsolutePath().normalize().toString()
    return if (absolute.startsWith("\\\\")) "\\\\?\\UNC\\" + absolute.removePrefix("\\\\")
        else "\\\\?\\" + absolute
}
