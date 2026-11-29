package com.monicapass.kmp.providers.backup

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.UUID

internal fun folderInstallation(privateDirectory: File): String {
    Files.createDirectories(privateDirectory.toPath())
    val path = File(privateDirectory, "folder-backup-installation").toPath()
    try { Files.write(path, UUID.randomUUID().toString().encodeToByteArray(), StandardOpenOption.CREATE_NEW) }
    catch (_: java.nio.file.FileAlreadyExistsException) { /* reuse exact installation */ }
    require(Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS) && Files.size(path) == 36L)
    return UUID.fromString(Files.readAllBytes(path).decodeToString()).toString()
}

internal fun InputStream.readFolderBackup(limit: Int = FOLDER_BACKUP_LIMIT): ByteArray {
    val output = java.io.ByteArrayOutputStream(); val buf = ByteArray(64 * 1024)
    try {
        while (true) {
            val n = read(buf); if (n < 0) break
            require(n > 0 && output.size() <= limit - n); output.write(buf, 0, n)
        }
        return output.toByteArray()
    } finally { buf.fill(0) }
}
