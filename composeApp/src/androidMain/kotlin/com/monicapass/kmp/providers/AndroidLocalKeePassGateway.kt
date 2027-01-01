package com.monicapass.kmp.providers

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.monicapass.kmp.exchange.readExchangeBytes
import com.monicapass.kmp.mdbx.MdbxNativeRuntime
import com.monicapass.kmp.providers.keepass.*
import kotlinx.coroutines.*
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** SAF originals cannot promise conditional replacement. Editing is an explicit separate copy. */
class AndroidLocalKeePassGateway(private val activity: ComponentActivity) : LocalKeePassGateway {
    private val context = activity.applicationContext
    private val root by lazy { MdbxNativeRuntime.privateFilesDirectory(context).resolve("native-keepass").toFile() }
    override val available = true
    override val supportsEditableCopies = true
    private var pending: CancellableContinuation<Uri?>? = null
    val isSelectionPending get() = pending != null
    val hasActiveSelection get() = pending?.isActive == true
    private val picker = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val continuation = pending ?: return@registerForActivityResult
        pending = null
        if (!continuation.isActive) return@registerForActivityResult
        if (uri == null) continuation.resume(null)
        else try {
            require(uri.scheme == "content")
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            continuation.resume(uri)
        } catch (_: Exception) { continuation.resumeWithException(KeePassProviderException(KeePassFailureCode.IO_ERROR)) }
    }

    override suspend fun choose(create: Boolean): LocalKeePassSelection? {
        if (create) return withContext(Dispatchers.IO) { newSelection("vault.kdbx") }
        val uri = withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine<Uri?> { continuation ->
                check(pending == null) { "A document selection is already pending" }
                pending = continuation
                try { picker.launch(arrayOf("application/octet-stream", "application/x-keepass2")) }
                catch (failure: Exception) { pending = null; continuation.resumeWithException(failure) }
            }
        } ?: return null
        return withContext(Dispatchers.IO) {
            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }?.take(255) ?: "vault.kdbx"
            LocalKeePassSelection(name, uri.toString(), source(uri.toString()))
        }
    }

    override fun source(location: String): KeePassSource = if (location.startsWith("monica-kdbx:")) {
        JvmLocalKeePassSource(privateFile(location.removePrefix("monica-kdbx:")).absolutePath)
    } else {
        val uri = Uri.parse(location)
        require(uri.scheme == "content" && uri.userInfo == null && uri.fragment == null)
        object : KeePassSource {
            override val writable = false
            override suspend fun read(): KeePassSourceSnapshot = withContext(Dispatchers.IO) {
                check(context.checkUriPermission(uri, android.os.Process.myPid(), android.os.Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED)
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readExchangeBytes(MAX_BYTES) }
                    ?: throw KeePassProviderException(KeePassFailureCode.IO_ERROR)
                try {
                    currentCoroutineContext().ensureActive()
                    KeePassSourceSnapshot(bytes, MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) })
                } catch (failure: Throwable) { bytes.fill(0); throw failure }
            }
            override suspend fun write(expectedRevision: String, previousBytes: ByteArray, newBytes: ByteArray, ensureActive: () -> Unit): String =
                throw KeePassProviderException(KeePassFailureCode.READ_ONLY)
        }
    }

    override suspend fun copyForEditing(location: String): LocalKeePassSelection = withContext(Dispatchers.IO) {
        val snapshot = source(location).read()
        try {
            currentCoroutineContext().ensureActive()
            val selected = newSelection("vault-copy.kdbx")
            val operationContext = currentCoroutineContext()
            selected.source.create(snapshot.bytes) { operationContext.ensureActive() }
            selected
        } finally { snapshot.bytes.fill(0) }
    }

    private fun newSelection(name: String): LocalKeePassSelection {
        val id = UUID.randomUUID().toString()
        val file = privateFile(id)
        val owned = root.listFiles().orEmpty().filter { it.name.matches(Regex("[0-9a-f-]{36}\\.kdbx")) }
        require(owned.size < 16 && owned.sumOf { it.length() } < 256L * 1024 * 1024)
        check(!file.exists())
        return LocalKeePassSelection(name, "monica-kdbx:$id", JvmLocalKeePassSource(file.absolutePath))
    }

    private fun privateFile(id: String): File {
        require(UUID.fromString(id).toString() == id)
        check(root.mkdirs() || root.isDirectory)
        val target = File(root, "$id.kdbx")
        check(target.canonicalFile.parentFile == root.canonicalFile && root.canonicalFile == root.absoluteFile)
        check(!java.nio.file.Files.isSymbolicLink(target.toPath()))
        return target
    }

    companion object { const val MAX_BYTES = 64 * 1024 * 1024 }
}
