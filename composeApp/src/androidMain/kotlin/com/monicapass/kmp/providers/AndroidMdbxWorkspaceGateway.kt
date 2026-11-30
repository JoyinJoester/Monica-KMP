package com.monicapass.kmp.providers

import android.net.Uri
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.mdbx.*
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.platform.AndroidKeystoreSecretStore
import com.monicapass.kmp.vault.SecureVaultService
import java.nio.file.*
import java.util.UUID
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Private complete MDBX working vaults. Selected SAF sources remain read-only;
 * export creates a new complete version instead of overwriting that source. */
class AndroidMdbxWorkspaceGateway(private val activity: ComponentActivity, private val files: ExchangeFileGateway,
    vault: SecureVaultService) : MdbxWorkspaceGateway {
    private val context = activity.applicationContext
    private val privateFiles = MdbxNativeRuntime.privateFilesDirectory(context)
    private val root = privateFiles.resolve("native-mdbx")
    private val access = NativeMdbxJournalAccess(vault, privateFiles, AndroidMdbxInstallationStore(context))
    private var selection: CancellableContinuation<Uri?>? = null
    private var export: CancellableContinuation<Uri?>? = null
    val isSelectionPending get() = selection != null || export != null
    val hasActiveSelection get() = selection?.isActive == true || export?.isActive == true
    init { MdbxNativeRuntime.initialize(context) }
    override val available get() = MdbxNativeRuntime.isAvailable
    override val remoteSyncAvailable get() = available
    override suspend fun saveDownloadedBootstrap(name: String, bytes: ByteArray): SavedMdbxConnection = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString(); Files.createDirectories(root)
        val directory = Files.createDirectory(root.resolve(id)); val output = directory.resolve("vault.mdbx")
        Files.newOutputStream(output, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { it.write(bytes) }
        SavedMdbxConnection("monica-mdbx:$id", name, privateWorkingCopy = true)
    }
    private val picker = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val pending = selection; selection = null
        if (pending?.isActive == true) pending.resume(uri)
    }
    private val exporter = activity.registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val pending = export; export = null
        if (pending?.isActive == true) pending.resume(uri)
    }
    override suspend fun choose(create: Boolean): SavedMdbxConnection? {
        check(available)
        if (create) return withContext(Dispatchers.IO) {
            val id = UUID.randomUUID().toString(); Files.createDirectories(root.resolve(id))
            SavedMdbxConnection("monica-mdbx:$id", "vault.mdbx", privateWorkingCopy = true)
        }
        val uri = withContext(Dispatchers.Main.immediate) { suspendCancellableCoroutine<Uri?> { pending ->
            check(!isSelectionPending); selection = pending
            try { picker.launch(arrayOf("application/octet-stream", "application/zip", "application/x-sqlite3")) }
            catch (failure: Exception) { selection = null; pending.resumeWithException(failure) }
        } } ?: return null
        return importSource(uri)
    }
    internal suspend fun importSource(uri: Uri): SavedMdbxConnection = withContext(Dispatchers.IO) {
        require(uri.scheme == "content" && uri.userInfo == null)
        val name = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }?.take(255) ?: "vault.mdbx"
        val id = UUID.randomUUID().toString(); val directory = root.resolve(id); Files.createDirectories(directory)
        val imported = directory.resolve("imported")
        context.contentResolver.openInputStream(uri).use { source ->
            requireNotNull(source)
            if (name.endsWith(".zip", true)) NativeMdbxPackage.unpack(source, imported)
            else {
                Files.createDirectory(imported)
                Files.newOutputStream(imported.resolve("vault.mdbx"), StandardOpenOption.CREATE_NEW).use { output ->
                    val buffer = ByteArray(64 * 1024); var total = 0L
                    while (true) { currentCoroutineContext().ensureActive(); val n = source.read(buffer); if (n < 0) break
                        total += n; require(total <= NativeMdbxPackage.MAX_BYTES); output.write(buffer, 0, n) }
                }
            }
        }
        // Source URI is an encrypted local connection property once accepted. No
        // provider permission or future writeback is required for the working copy.
        val hash = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(imported.resolve("vault.mdbx")).use { input ->
            val buffer = ByteArray(64 * 1024); while (true) { val n=input.read(buffer); if(n<0)break;hash.update(buffer,0,n) }
        }
        Files.write(directory.resolve("source.sha256"), hash.digest().joinToString("") { "%02x".format(it) }.toByteArray(Charsets.US_ASCII), StandardOpenOption.CREATE_NEW)
        SavedMdbxConnection("monica-mdbx:$id", name, externalSource = uri.toString(), privateWorkingCopy = true)
    }
    override suspend fun chooseKey(): ByteArray? = files.openBounded(listOf(ExchangeFileType("Key file", listOf("key", "keyx", "bin"))), 1024*1024)?.bytes
    override suspend fun chooseAttachment(): MdbxUpload? = files.openBounded(emptyList(), MdbxAttachmentLimits.MAX_BYTES.toInt())?.let {
        MdbxUpload(it.displayName, mdbxSelectedMimeType(it.bytes, it.mimeType, it.displayName), it.bytes)
    }
    override fun session(location: String): MdbxWorkspaceSession {
        val id = location.removePrefix("monica-mdbx:")
        require(location.startsWith("monica-mdbx:") && UUID.fromString(id).toString() == id)
        val directory = root.resolve(id); val path = directory.resolve("vault.mdbx")
        return object : NativeMdbxWorkspaceSession(path, access, ::exportPackage) {
            override fun recoverySource(): Path {
                if (!Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) return path
                val incoming = directory.resolve("imported/vault.mdbx")
                // A ZIP requires a verified restore of its manifest and blobs; never treat it as a raw file.
                if (!Files.notExists(incoming.resolveSibling("vault.mdbx.backup.json"), LinkOption.NOFOLLOW_LINKS))
                    throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
                return incoming
            }
            override suspend fun open(password: String, key: ByteArray?, create: Boolean, glitter: Boolean): MdbxRevision {
                if (!create && !Files.exists(path)) {
                    val incoming = directory.resolve("imported/vault.mdbx")
                    check(Files.isRegularFile(incoming, LinkOption.NOFOLLOW_LINKS))
                    val identity = access.identityForOpening() ?: return openRecoveryReader(password,key)
                    val staging = NativeMdbxSession(incoming, identity, journalFactory = access.journalFactory())
                    try {
                        val revision = staging.open(password, key)
                        staging.copyComplete(revision, path, Files.exists(incoming.resolveSibling("vault.mdbx.backup.json")))
                    } finally { staging.close() }
                }
                return super.open(password, key, create, glitter)
            }
        }
    }
    private suspend fun exportPackage(path: Path): String? {
        val uri = withContext(Dispatchers.Main.immediate) { suspendCancellableCoroutine<Uri?> { pending ->
            check(!isSelectionPending); export = pending
            try { exporter.launch("Monica-vault.mdbx.zip") }
            catch (failure: Exception) { export=null;pending.resumeWithException(failure) }
        } } ?: return null
        withContext(Dispatchers.IO) {
            context.contentResolver.openOutputStream(uri,"w").use { output ->
                requireNotNull(output)
                Files.newInputStream(path).use { input ->
                    val buffer=ByteArray(64*1024)
                    while(true){ currentCoroutineContext().ensureActive();val n=input.read(buffer);if(n<0)break;output.write(buffer,0,n) }
                }
                output.flush()
            }
        }
        return uri.toString()
    }
}
