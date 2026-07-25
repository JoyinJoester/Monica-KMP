package com.monicapass.kmp.vault

import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class JvmFileVaultStorage(private val file: File) : VaultStorage {
    override suspend fun exists(): Boolean = withContext(Dispatchers.IO) {
        file.isFile
    }

    override suspend fun read(): ByteArray? = withContext(Dispatchers.IO) {
        if (!file.isFile) return@withContext null
        check(file.length() <= MAX_VAULT_FILE_BYTES) { "Vault file exceeds the supported size" }
        file.readBytes()
    }

    override suspend fun write(data: ByteArray): Unit = withContext(Dispatchers.IO) {
        require(data.size <= MAX_VAULT_FILE_BYTES) { "Vault file exceeds the supported size" }
        val parent = checkNotNull(file.absoluteFile.parentFile) {
            "Vault file must have a parent directory"
        }
        check(parent.exists() || parent.mkdirs()) { "Cannot create vault directory: $parent" }
        val temporary = File(parent, "${file.name}.tmp")
        try {
            FileOutputStream(temporary).use { output ->
                output.write(data)
                output.fd.sync()
            }
            try {
                Files.move(
                    temporary.toPath(),
                    file.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    temporary.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
        } finally {
            if (temporary.exists()) temporary.delete()
        }
        Unit
    }

    private companion object {
        const val MAX_VAULT_FILE_BYTES = 64L * 1024L * 1024L
    }
}
