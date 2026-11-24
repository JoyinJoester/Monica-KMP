package com.monicapass.kmp.platform

import com.sun.jna.Platform
import com.sun.jna.platform.win32.Crypt32Util
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class WindowsDpapiSecretStore(
    private val directory: File = defaultDirectory(),
) : SecureSecretStore {
    override suspend fun put(alias: String, secret: ByteArray) {
        val owned = secret.copyOf()
        try { withContext(Dispatchers.IO) { putProtected(alias, owned) } }
        finally { owned.fill(0) }
    }

    private fun putProtected(alias: String, secret: ByteArray) {
        requireWindows()
        require(alias.isNotBlank()) { "Secret alias must not be blank" }
        require(secret.size <= MAX_SECRET_BYTES) { "Secret is too large" }
        directory.mkdirs()
        val target = fileFor(alias)
        check(!Files.exists(target.toPath(), NOFOLLOW_LINKS) || Files.isRegularFile(target.toPath(), NOFOLLOW_LINKS))
        val protected = Crypt32Util.cryptProtectData(secret)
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
        if (!Files.isRegularFile(target.toPath(), NOFOLLOW_LINKS)) return null
        require(target.length() <= MAX_PROTECTED_BYTES) { "Protected secret is too large" }
        val protected = Files.newInputStream(target.toPath(), StandardOpenOption.READ, NOFOLLOW_LINKS)
            .use { it.readNBytes(MAX_PROTECTED_BYTES + 1) }
        return try {
            require(protected.size <= MAX_PROTECTED_BYTES) { "Protected secret is too large" }
            Crypt32Util.cryptUnprotectData(protected)
        } finally {
            protected.fill(0)
        }
    }

    override suspend fun <T> withSecret(alias: String, action: suspend (ByteArray?) -> T): T =
        withContext(Dispatchers.IO) { super<SecureSecretStore>.withSecret(alias, action) }

    override suspend fun contains(alias: String): Boolean = withContext(Dispatchers.IO) {
        if (!Platform.isWindows()) return@withContext false
        Files.isRegularFile(fileFor(alias).toPath(), NOFOLLOW_LINKS)
    }

    override suspend fun delete(alias: String) = withContext(Dispatchers.IO) {
        if (!Platform.isWindows()) return@withContext
        Files.deleteIfExists(fileFor(alias).toPath())
        Unit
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
        const val MAX_SECRET_BYTES = 1_048_576
        const val MAX_PROTECTED_BYTES = MAX_SECRET_BYTES + 65_536
        fun defaultDirectory(): File {
            System.getProperty("monica.kmp.dataDir")?.takeIf(String::isNotBlank)?.let {
                return File(it, "secrets")
            }
            val base = System.getenv("APPDATA")?.takeIf(String::isNotBlank)?.let(::File)
                ?: File(System.getProperty("user.home"), ".monica-kmp")
            return File(base, "Monica Pass/secrets")
        }
    }
}
