package com.monicapass.kmp.platform

import com.sun.jna.Platform
import com.sun.jna.platform.win32.Crypt32Util
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

class WindowsDpapiSecretStore(
    private val directory: File = defaultDirectory(),
) : SecureSecretStore {
    override suspend fun put(alias: String, secret: ByteArray) {
        requireWindows()
        require(alias.isNotBlank()) { "Secret alias must not be blank" }
        directory.mkdirs()
        val protected = Crypt32Util.cryptProtectData(secret)
        val target = fileFor(alias)
        val temporary = File(target.parentFile, ".${target.name}.${System.nanoTime()}.tmp")
        try {
            Files.write(temporary.toPath(), protected)
            try {
                Files.move(
                    temporary.toPath(),
                    target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            protected.fill(0)
            Files.deleteIfExists(temporary.toPath())
        }
    }

    override suspend fun get(alias: String): ByteArray? {
        requireWindows()
        val target = fileFor(alias)
        if (!target.isFile) return null
        val protected = Files.readAllBytes(target.toPath())
        return try {
            Crypt32Util.cryptUnprotectData(protected)
        } finally {
            protected.fill(0)
        }
    }

    override suspend fun contains(alias: String): Boolean {
        if (!Platform.isWindows()) return false
        return fileFor(alias).isFile
    }

    override suspend fun delete(alias: String) {
        if (!Platform.isWindows()) return
        Files.deleteIfExists(fileFor(alias).toPath())
    }

    private fun fileFor(alias: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(alias.encodeToByteArray())
        val fileName = digest.joinToString("") { "%02x".format(it) } + ".dpapi"
        return File(directory, fileName)
    }

    private fun requireWindows() {
        check(Platform.isWindows()) { "Windows DPAPI is unavailable on this platform" }
    }

    private companion object {
        fun defaultDirectory(): File {
            val base = System.getenv("APPDATA")?.takeIf(String::isNotBlank)?.let(::File)
                ?: File(System.getProperty("user.home"), ".monica-kmp")
            return File(base, "Monica Pass/secrets")
        }
    }
}
