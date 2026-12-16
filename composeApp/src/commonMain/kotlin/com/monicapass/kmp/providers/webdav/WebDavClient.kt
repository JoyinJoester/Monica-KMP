package com.monicapass.kmp.providers.webdav

import com.monicapass.kmp.vault.AttachmentBlobCodec
import com.monicapass.kmp.vault.VaultBackupBundleCodec
import com.monicapass.kmp.vault.VaultFileCodec
import kotlinx.serialization.Serializable

/** Store only inside the encrypted vault. HTTP and certificate trust are explicit user choices. */
@Serializable
data class WebDavAccount(
    val endpoint: String,
    val username: String,
    val password: String,
    val allowInsecureHttp: Boolean = false,
    val trustedCertificateSha256: String? = null,
) {
    override fun toString(): String = "WebDavAccount(credentials=redacted)"
}

/** Decoded, relative path. URL encoding belongs to the transport, never to the caller. */
@Serializable
data class WebDavPath(val value: String = "") {
    init {
        require(value.length <= 4096 && '\\' !in value && value.none { it.code < 32 || it.code == 127 }) { "Invalid WebDAV path" }
        require(value.isEmpty() || value.split('/').all { it.isNotEmpty() && it != "." && it != ".." }) { "Invalid WebDAV path" }
    }
    val name: String get() = value.substringAfterLast('/')
    val parent: WebDavPath get() = WebDavPath(value.substringBeforeLast('/', ""))
    fun child(name: String): WebDavPath {
        require(name.isNotBlank() && '/' !in name) { "Invalid WebDAV file name" }
        return WebDavPath(if (value.isEmpty()) name else "$value/$name")
    }
    companion object { val Root = WebDavPath() }
}

@Serializable
data class WebDavEntry(
    val path: WebDavPath,
    val name: String,
    val directory: Boolean,
    val sizeBytes: Long? = null,
    val etag: String? = null,
    val modifiedAtEpochMillis: Long? = null,
)

@Serializable
data class WebDavRevision(val etag: String?, val sha256: String, val sizeBytes: Long) {
    init {
        require(sha256.length == 64 && sha256.all { it in '0'..'9' || it in 'a'..'f' } && sizeBytes >= 0) { "Invalid WebDAV revision" }
    }
    val canReplace: Boolean get() = etag != null && etag.length in 2..512 && etag.startsWith('"') && etag.endsWith('"') &&
        etag.substring(1, etag.length - 1).all { it == '!' || it in '#'..'~' || it.code in 128..255 }
}

data class WebDavRead(val bytes: ByteArray, val revision: WebDavRevision) {
    override fun toString(): String = "WebDavRead(sizeBytes=${bytes.size})"
}

enum class WebDavErrorKind {
    INVALID_CONFIGURATION, NETWORK, AUTH_REQUIRED, NOT_FOUND, CONFLICT, TOO_LARGE, INVALID_RESPONSE,
    UNSAFE_TARGET, UNSUPPORTED_REVISION, RATE_LIMITED, CERTIFICATE_UNTRUSTED,
}

open class WebDavException(
    val kind: WebDavErrorKind,
    message: String,
    val httpStatus: Int? = null,
    val retryAfterMillis: Long? = null,
) : Exception(message)

class UntrustedWebDavCertificate(val host: String, val fingerprintSha256: String) :
    WebDavException(WebDavErrorKind.CERTIFICATE_UNTRUSTED, "WebDAV server certificate is not trusted")

sealed interface WebDavWriteResult {
    data class Written(val revision: WebDavRevision) : WebDavWriteResult
    data object Conflict : WebDavWriteResult
    /** Preserve the pending operation and verify the remote object; never retry as a new create. */
    data class Uncertain(val reason: WebDavErrorKind, val httpStatus: Int? = null, val retryAfterMillis: Long? = null) : WebDavWriteResult
}

/** Cancellation propagates; callers must retain a pending-write marker once a mutation starts. */
interface WebDavClient {
    /** Release this client's owned calls and networking threads when its workspace/run ends. */
    fun close() = Unit
    suspend fun list(directory: WebDavPath = WebDavPath.Root): List<WebDavEntry>
    suspend fun read(file: WebDavPath, maxBytes: Int = DEFAULT_MAX_FILE_BYTES): WebDavRead
    suspend fun createDirectory(directory: WebDavPath)
    suspend fun create(file: WebDavPath, bytes: ByteArray): WebDavWriteResult
    suspend fun replace(file: WebDavPath, bytes: ByteArray, expected: WebDavRevision): WebDavWriteResult
    suspend fun remove(file: WebDavPath, expected: WebDavRevision): WebDavWriteResult
    suspend fun move(source: WebDavPath, destination: WebDavPath, expected: WebDavRevision): WebDavWriteResult

    companion object { const val DEFAULT_MAX_FILE_BYTES = 128 * 1024 * 1024 }
}

expect fun createWebDavClient(account: WebDavAccount): WebDavClient

/** Accepts the encrypted containers produced by SecureVaultService; restore authenticates their contents. */
class WebDavEncryptedBackups(private val client: WebDavClient, private val directory: WebDavPath) {
    suspend fun list(): List<WebDavEntry> = client.list(directory).filter { !it.directory && it.path.name.endsWith(".mkv-backup") }
    suspend fun upload(name: String, encryptedVaultBundle: ByteArray): WebDavWriteResult {
        require(name.endsWith(".mkv-backup")) { "An encrypted vault backup is required" }
        require(encryptedVaultBundle.size <= WebDavClient.DEFAULT_MAX_FILE_BYTES) { "WebDAV backup exceeds size limit" }
        validateEncryptedBundle(encryptedVaultBundle)
        return client.create(directory.child(name), encryptedVaultBundle)
    }
    suspend fun download(file: WebDavEntry): WebDavRead {
        require(!file.directory && file.path.parent == directory && file.path.name.endsWith(".mkv-backup")) { "Invalid backup selection" }
        return client.read(file.path)
    }

    private fun validateEncryptedBundle(bytes: ByteArray) {
        val bundle = try { VaultBackupBundleCodec.decode(bytes) }
        catch (_: Exception) { throw IllegalArgumentException("An encrypted vault backup is required") }
            ?: throw IllegalArgumentException("An encrypted vault backup is required")
        try {
            val vault = VaultFileCodec.decode(bundle.vaultBytes)
            try {
                require(vault.wrappedKey.ciphertext.size == 48 && vault.encryptedSnapshot.ciphertext.size >= 16)
            } finally {
                vault.salt.fill(0)
                vault.wrappedKey.nonce.fill(0); vault.wrappedKey.ciphertext.fill(0)
                vault.encryptedSnapshot.nonce.fill(0); vault.encryptedSnapshot.ciphertext.fill(0)
                vault.questionRecovery?.let { it.salt.fill(0); it.wrappedKey.nonce.fill(0); it.wrappedKey.ciphertext.fill(0) }
            }
            bundle.attachmentBlobs.values.forEach { blob ->
                val attachment = AttachmentBlobCodec.decode(blob)
                try {
                    require(attachment.wrappedKey.ciphertext.size == 48 &&
                        attachment.encryptedContent.ciphertext.size.toLong() == attachment.plaintextSize.toLong() + 16)
                } finally {
                    attachment.sha256.fill(0)
                    attachment.wrappedKey.nonce.fill(0); attachment.wrappedKey.ciphertext.fill(0)
                    attachment.encryptedContent.nonce.fill(0); attachment.encryptedContent.ciphertext.fill(0)
                }
            }
        } catch (_: Exception) { throw IllegalArgumentException("An encrypted vault backup is required") }
        finally { bundle.vaultBytes.fill(0); bundle.attachmentBlobs.values.forEach { it.fill(0) } }
    }
}
