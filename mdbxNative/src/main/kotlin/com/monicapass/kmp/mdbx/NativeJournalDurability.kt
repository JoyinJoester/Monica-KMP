package com.monicapass.kmp.mdbx

import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE
import java.util.UUID
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinDef.DWORD

/** Namespace persistence is separate from fsync of the encrypted record.
 * Windows uses same-directory NTFS MoveFileExW + WRITE_THROUGH (no copy fallback)
 * and FlushFileBuffers via FileChannel.force. Unix fsyncs each new parent and
 * the containing directory after rename. Unsupported barriers fail closed.
 * These OS contracts are not a claim of tested physical power-loss recovery. */
internal object NativeJournalDurability {
    private val windows get() = System.getProperty("os.name").startsWith("Windows")

    fun ensureDirectories(root: Path, beforeDirectorySync: (Path) -> Unit = {}) {
        val missing = mutableListOf<Path>()
        var path = root
        while (!Files.exists(path, NOFOLLOW_LINKS)) { missing.add(path); path = requireNotNull(path.parent) }
        requireSupported(path)
        for (directory in missing.asReversed()) {
            if (windows) {
                val temporary = directory.parent.resolve(".journal-directory-${UUID.randomUUID()}")
                Files.createDirectory(temporary)
                try { windowsMove(temporary, directory, false) }
                catch (failure: Exception) {
                    // A concurrent creator may have published the same empty root.
                    if (!Files.isDirectory(directory, NOFOLLOW_LINKS)) throw failure
                    Files.delete(temporary)
                }
            } else {
                try { Files.createDirectory(directory) } catch (_: java.nio.file.FileAlreadyExistsException) {
                    check(Files.isDirectory(directory, NOFOLLOW_LINKS))
                }
            }
        }
        // Existence alone is not proof that a prior mkdir's parent barrier
        // succeeded. Reconfirm every ancestor from the filesystem root.
        for (directory in generateSequence(root) { it.parent }.toList().asReversed()) {
            beforeDirectorySync(directory)
            syncDirectory(directory)
        }
    }

    fun move(source: Path, target: Path, beforeNamespaceSync: () -> Unit = {}) {
        require(source.parent == target.parent)
        requireSupported(target.parent)
        if (windows) {
            beforeNamespaceSync()
            windowsMove(source, target, true)
            FileChannel.open(target, WRITE, NOFOLLOW_LINKS).use { it.force(true) }
        } else {
            Files.move(source, target, ATOMIC_MOVE, REPLACE_EXISTING)
            beforeNamespaceSync()
            syncDirectory(target.parent)
        }
    }

    fun syncDirectory(directory: Path) {
        requireSupported(directory)
        if (!windows) FileChannel.open(directory, READ, NOFOLLOW_LINKS).use { it.force(true) }
        // Windows publishes directory entries through write-through rename.
        // Final tombstone deletion may reappear after system failure; its durable
        // ACKED contents make startup cleanup idempotent and safe.
    }

    private fun requireSupported(path: Path) {
        if (windows) check(Kernel32.INSTANCE.GetDriveType(path.root.toString()) == 3 && Files.getFileStore(path).type().equals("NTFS", ignoreCase = true)) {
            "Durable native operation journals require local NTFS storage on Windows"
        }
    }

    private fun windowsMove(source: Path, target: Path, replace: Boolean) {
        val flags = 0x8 or if (replace) 0x1 else 0 // WRITE_THROUGH | REPLACE_EXISTING
        check(Kernel32.INSTANCE.MoveFileEx(source.windowsApiPath(), target.windowsApiPath(), DWORD(flags.toLong()))) {
            "Native journal durable rename failed: ${Kernel32.INSTANCE.GetLastError()}"
        }
    }
}
