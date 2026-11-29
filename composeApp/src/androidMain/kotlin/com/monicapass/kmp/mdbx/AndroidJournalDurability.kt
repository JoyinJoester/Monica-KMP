package com.monicapass.kmp.mdbx

import android.system.Os
import android.system.OsConstants
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

internal object NativeJournalDurability {
    fun ensureDirectories(root: Path, beforeDirectorySync: (Path) -> Unit = {}) {
        val trusted = MdbxNativeRuntime.durableStorageRoot
        require(root.normalize().startsWith(trusted))
        val missing = mutableListOf<Path>()
        var path = root
        while (!Files.exists(path, NOFOLLOW_LINKS)) { missing.add(path); path = requireNotNull(path.parent) }
        for (directory in missing.asReversed()) {
            try { Files.createDirectory(directory) } catch (_: java.nio.file.FileAlreadyExistsException) {
                check(Files.isDirectory(directory, NOFOLLOW_LINKS))
            }
        }
        // Existing names may be left by a failed earlier mkdir/fsync. Reconfirm
        // the full namespace below Android's system-created application root.
        val ancestors = generateSequence(root) { it.parent }.takeWhile { it != trusted }.toList()
        for (directory in (ancestors + listOf(trusted)).asReversed()) {
            beforeDirectorySync(directory)
            syncDirectory(directory)
        }
    }
    fun move(source: Path, target: Path, beforeNamespaceSync: () -> Unit = {}) {
        require(source.parent == target.parent)
        Files.move(source, target, ATOMIC_MOVE, REPLACE_EXISTING)
        beforeNamespaceSync()
        syncDirectory(target.parent)
    }
    fun syncDirectory(directory: Path) {
        val descriptor = Os.open(directory.toString(), OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW, 0)
        try { check(OsConstants.S_ISDIR(Os.fstat(descriptor).st_mode)); Os.fsync(descriptor) } finally { Os.close(descriptor) }
    }
}

// Android file identities use the shared POSIX path. Windows is never a fallback.
internal fun windowsFileIdentity(path: Path, requireSingleLink: Boolean = false): String =
    throw NativeMdbxException(NativeMdbxFailure.INVALID_PATH)
