package com.monicapass.kmp.vault

import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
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

    override suspend fun write(data: ByteArray) = commit(data, null)

    override suspend fun writeIfUnchanged(data: ByteArray, expected: ByteArray) = commit(data, expected)

    private suspend fun commit(data: ByteArray, expected: ByteArray?): Unit = withContext(Dispatchers.IO) {
        require(data.size <= MAX_VAULT_FILE_BYTES) { "Vault file exceeds the supported size" }
        val parent = checkNotNull(file.absoluteFile.parentFile) {
            "Vault file must have a parent directory"
        }
        check(parent.exists() || parent.mkdirs()) { "Cannot create vault directory: $parent" }
        // The lock must survive atomic replacement of the vault file. Never unlink it between writes.
        val guard = File(parent, "${file.name}.lock").toPath()
        FileChannel.open(guard, StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { channel ->
            channel.lock().use {
                if (expected != null) {
                    check(file.isFile && file.length() == expected.size.toLong()) { "Vault changed outside this session" }
                    val observed = file.readBytes()
                    try { check(observed.contentEquals(expected)) { "Vault changed outside this session" } }
                    finally { observed.fill(0) }
                }
                replace(parent, data)
            }
        }
    }

    private fun replace(parent: File, data: ByteArray) {
        // A previous interrupted commit may have left recovery material beside the vault.
        val temporary = Files.createTempFile(parent.toPath(), "vault-", ".tmp").toFile()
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
    }

    private companion object {
        const val MAX_VAULT_FILE_BYTES = 64L * 1024L * 1024L
    }
}
