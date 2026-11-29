package com.monicapass.kmp.providers.backup

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.*

internal class AndroidFolderBackupGateway(activity: ComponentActivity) : FolderBackupGateway {
    private val context = activity.applicationContext
    private val resolver = context.contentResolver
    override val available = true
    private var pending: CancellableContinuation<FolderBackupTarget?>? = null
    val hasActiveSelection get() = pending?.isActive == true
    override suspend fun installation() = withContext(Dispatchers.IO) { folderInstallation(context.noBackupFilesDir) }
    private val picker = activity.registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val continuation = pending; pending = null
        if (continuation?.isActive == true) try {
            if (uri == null) continuation.resumeWith(Result.success(null)) else {
                require(uri.scheme == "content" && DocumentsContract.isTreeUri(uri))
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                continuation.resumeWith(Result.success(FolderBackupTarget(uri.toString(), DocumentsContract.getTreeDocumentId(uri))))
            }
        } catch (failure: Exception) { continuation.resumeWith(Result.failure(failure)) }
    }
    override suspend fun choose(): FolderBackupTarget? = withContext(Dispatchers.Main.immediate) {
        suspendCancellableCoroutine { continuation ->
            check(pending == null); pending = continuation
            try { picker.launch(null) } catch (e: Exception) { pending = null; continuation.resumeWith(Result.failure(e)) }
        }
    }
    private fun tree(target: FolderBackupTarget): Uri = Uri.parse(target.location).also { tree ->
        require(tree.scheme == "content" && DocumentsContract.isTreeUri(tree) &&
            resolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission && it.isWritePermission })
    }
    private fun lookup(tree: Uri, name: String): Uri? {
        require(folderBackupName.matches(name))
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return checkNotNull(resolver.query(children, arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE), null, null, null)).use { cursor ->
            var found: Uri? = null
            while (cursor.moveToNext()) if (cursor.getString(1) == name) {
                check(found == null && cursor.getString(2) != Document.MIME_TYPE_DIR)
                found = DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0))
            }
            found
        }
    }
    override suspend fun find(target: FolderBackupTarget, name: String) = withContext(Dispatchers.IO) { lookup(tree(target), name)?.toString() }
    override suspend fun create(target: FolderBackupTarget, name: String, bytes: ByteArray): String = withContext(Dispatchers.IO) {
        val tree = tree(target); check(lookup(tree, name) == null)
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val uri = checkNotNull(DocumentsContract.createDocument(resolver, parent, "application/octet-stream", name))
        check(lookup(tree, name) == uri)
        checkNotNull(resolver.openOutputStream(uri, "w")).use { it.write(bytes); it.flush() }
        uri.toString()
    }
    override suspend fun read(target: FolderBackupTarget, name: String, handle: String): ByteArray = withContext(Dispatchers.IO) {
        val doc = checkNotNull(lookup(tree(target), name)); check(doc.toString() == handle)
        checkNotNull(resolver.openInputStream(doc)).use { it.readFolderBackup() }
    }
    // A generic SAF document ID can be path-based. It has no revision-conditional delete.
    // Release a receipt only after its child is already absent; never delete a replacement document.
    override suspend fun prune(target: FolderBackupTarget, version: FolderBackupVersion) =
        find(target, version.name) == null
}
