package com.monicapass.kmp.providers.backup

import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinBase
import com.sun.jna.platform.win32.WinNT.HANDLE
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import java.io.File
import java.nio.file.*
import java.security.MessageDigest
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import kotlinx.coroutines.*

internal class DesktopFolderBackupGateway(private val appDir: File) : FolderBackupGateway {
    override val available = true
    override suspend fun installation() = withContext(Dispatchers.IO) { folderInstallation(appDir) }
    override suspend fun choose(): FolderBackupTarget? = suspendCancellableCoroutine { continuation ->
        SwingUtilities.invokeLater {
            if (!continuation.isActive) return@invokeLater
            try {
                val picker = JFileChooser().apply { fileSelectionMode = JFileChooser.DIRECTORIES_ONLY }
                val selection = if (picker.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                    val path = picker.selectedFile.toPath().toRealPath()
                    FolderBackupTarget(path.toString(), path.toString())
                } else null
                if (continuation.isActive) continuation.resumeWith(Result.success(selection))
            } catch (e: Exception) { if (continuation.isActive) continuation.resumeWith(Result.failure(e)) }
        }
    }
    private fun child(target: FolderBackupTarget, name: String): Path {
        require(folderBackupName.matches(name))
        val root = Path.of(target.location)
        require(root.isAbsolute && root == root.toRealPath() && Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS))
        return root.resolve(name)
    }
    override suspend fun create(target: FolderBackupTarget, name: String, bytes: ByteArray): String = withContext(Dispatchers.IO) {
        val file = child(target, name)
        java.nio.channels.FileChannel.open(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS).use {
            val buffer = java.nio.ByteBuffer.wrap(bytes); while (buffer.hasRemaining()) it.write(buffer); it.force(true)
        }
        name
    }
    override suspend fun find(target: FolderBackupTarget, name: String): String? = withContext(Dispatchers.IO) {
        name.takeIf { Files.isRegularFile(child(target, name), LinkOption.NOFOLLOW_LINKS) }
    }
    override suspend fun read(target: FolderBackupTarget, name: String, handle: String) = withContext(Dispatchers.IO) {
        require(handle == name); val file = child(target, name)
        require(Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && Files.size(file) in 1..FOLDER_BACKUP_LIMIT.toLong())
        Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS).use { it.readFolderBackup() }
    }
    private interface DispositionApi : StdCallLibrary {
        fun SetFileInformationByHandle(handle: HANDLE, informationClass: Int, data: Pointer, size: Int): Boolean
    }
    private val disposition by lazy { Native.load("kernel32", DispositionApi::class.java) }
    override suspend fun prune(target: FolderBackupTarget, version: FolderBackupVersion) = withContext(Dispatchers.IO) {
        require(version.handle == version.name); val path = child(target, version.name)
        if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) return@withContext true
        if (!com.sun.jna.Platform.isWindows() || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) return@withContext false
        val win = Kernel32.INSTANCE
        // Request DELETE and deny sharing for writers/deleters. Read and unlink through this very handle.
        val h = win.CreateFile(path.toString(), 0x80000000.toInt() or 0x10000, 1, null, 3, 0x00200000, null)
        if (h == WinBase.INVALID_HANDLE_VALUE) return@withContext false
        try {
            val digest = MessageDigest.getInstance("SHA-256"); val buf = ByteArray(64 * 1024)
            val n = IntByReference(); var total = 0L
            while (true) {
                if (!win.ReadFile(h, buf, buf.size, n, null)) return@withContext false
                if (n.value == 0) break
                total += n.value; if (total > FOLDER_BACKUP_LIMIT) return@withContext false
                digest.update(buf, 0, n.value)
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != version.hash) return@withContext false
            Memory(1).use { flag -> flag.setByte(0, 1); disposition.SetFileInformationByHandle(h, 4, flag, 1) }
        } finally { win.CloseHandle(h) }
    }
}
