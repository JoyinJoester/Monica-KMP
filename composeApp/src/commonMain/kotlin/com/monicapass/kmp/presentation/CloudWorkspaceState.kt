package com.monicapass.kmp.presentation

import androidx.compose.runtime.*
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.providers.backup.BackupPayloadStore
import com.monicapass.kmp.providers.cloud.*
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.vault.SecureVaultService
import kotlinx.coroutines.*
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

data class CloudAccountView(val identity: String, val provider: CloudProvider, val email: String, val name: String) {
    override fun toString() = "CloudAccountView(<redacted>)"
}
enum class CloudUiProblem { CONFIGURATION, AUTHENTICATION, NETWORK, UNSUPPORTED, CONFLICT, UNCERTAIN, INVALID_NAME, ACCOUNT_CHANGED, KDBX_RESOURCE_LIMIT, KDBX_INVALID_FORMAT }
data class CloudFolderReview(val intent: PendingCloudFolder, val matches: List<CloudFileMetadata>) {
    override fun toString() = "CloudFolderReview(<redacted>)"
}

/** UI receives summaries only; authorization, native reads and mutations own revocable jobs. */
class CloudWorkspaceState(
    private val vault: SecureVaultService,
    private val scope: CoroutineScope,
    private val gateway: CloudGateway,
    private val files: ExchangeFileGateway,
    private val payloads: BackupPayloadStore,
    private val now: () -> Long,
    private val nativeFactory: (KeePassSource) -> NativeKeePassSession = ::createNativeKeePassSession,
    private val onNativeOpened: (CloudFileMetadata, NativeKeePassSession, NativeKeePassWorkspace) -> Unit = { _, session, _ -> session.lock() },
    private val onConnectionsChanged: (com.monicapass.kmp.providers.ProviderConnections) -> Unit = {},
) {
    val available get() = gateway.available
    fun configured(provider: CloudProvider) = gateway.configured(provider)
    var visible by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var authenticating by mutableStateOf(false); private set
    var libraries by mutableStateOf<List<CloudLibraryView>>(emptyList()); private set
    var transientOpening by mutableStateOf<CloudFileMetadata?>(null); private set
    var savedOpening by mutableStateOf<CloudLibraryOpen?>(null); private set
    var forgettingLibrary by mutableStateOf<CloudLibraryView?>(null); private set
    var accounts by mutableStateOf<List<CloudAccountView>>(emptyList()); private set
    var activeAccount by mutableStateOf<CloudAccountView?>(null); private set
    var path by mutableStateOf<List<CloudFileMetadata>>(emptyList()); private set
    var entries by mutableStateOf<List<CloudFileMetadata>>(emptyList()); private set
    var selection by mutableStateOf<CloudFileKey?>(null); private set
    var query by mutableStateOf(""); private set
    var pendingFolders by mutableStateOf<List<PendingCloudFolder>>(emptyList()); private set
    var folderReview by mutableStateOf<CloudFolderReview?>(null); private set
    var problem by mutableStateOf<CloudUiProblem?>(null); private set
    var openedRevision by mutableStateOf(0L); private set
    private var revision = 0L
    private var job: Job? = null
    private var candidate: NativeKeePassSession? = null
    private var focused = true
    private var drive: CloudDrive? = null
    val folder get() = path.lastOrNull()
    val displayed get() = entries.filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }
    val selected get() = displayed.singleOrNull { it.key == selection }
    val pendingHere get() = pendingFolders.singleOrNull { it.parent == folder?.key }
    val canCreateFolder get() = !busy && folder != null && pendingHere == null && focused

    fun show() {
        if (!available || !vault.isUnlocked) return
        hide(); visible = true; focused = true
        run { owner, generation -> load(owner, generation) }
    }

    fun cancel() {
        revision++; job?.cancel(); job = null; candidate?.lock(); candidate = null
        busy = false; authenticating = false; savedOpening = null; transientOpening = null
    }

    fun hide() {
        cancel(); visible = false; accounts = emptyList(); activeAccount = null; path = emptyList(); entries = emptyList()
        libraries = emptyList(); savedOpening = null; transientOpening = null; forgettingLibrary = null
        selection = null; query = ""; pendingFolders = emptyList(); folderReview = null; problem = null; drive = null
    }
    fun lock() = hide()
    fun updateFocused(value: Boolean) {
        if (focused == value) return
        focused = value
        if (!value && !authenticating) { cancel(); entries = emptyList(); selection = null; folderReview = null }
        if (value && visible && !busy) refresh()
    }
    fun releaseView() { if (visible) updateFocused(false) }

    fun updateQuery(value: String) {
        if (busy) return
        query = value.take(1024)
        if (displayed.none { it.key == selection }) selection = null
    }
    fun select(key: CloudFileKey) { if (!busy && focused && displayed.any { it.key == key }) selection = key }

    private fun current(owner: Long, generation: Long) = visible && revision == owner && vault.isUnlocked && vault.sessionGeneration == generation
    private fun check(owner: Long, generation: Long) {
        if (!current(owner, generation) || !focused && !authenticating) throw CancellationException("Cloud page revoked")
    }
    private suspend fun account(identity: String, owner: Long, generation: Long): SavedCloudAccount {
        currentCoroutineContext().ensureActive(); check(owner, generation)
        val value = vault.getProviderConnections().cloudAccounts.singleOrNull { it.identity == identity }
            ?: throw CloudFileException(CloudFileFailure.IDENTITY)
        check(owner, generation); return value
    }
    private suspend fun load(owner: Long, generation: Long) {
        val connections = vault.getProviderConnections(); check(owner, generation)
        accounts = connections.cloudAccounts.map { CloudAccountView(it.identity, it.provider, it.email, it.displayName) }
        libraries = connections.cloudLibraries.map { value -> libraryView(value, connections.cloudAccounts.any { it.identity == value.key.accountIdentity }) }
        pendingFolders = connections.pendingCloudFolders.values.toList()
        onConnectionsChanged(connections)
    }
    private fun run(auth: Boolean = false, action: suspend (Long, Long) -> Unit) {
        if (!visible || busy || !vault.isUnlocked || !focused && !auth) return
        val owner = ++revision; val generation = vault.sessionGeneration
        busy = true; authenticating = auth; problem = null
        job = scope.launch {
            try { action(owner, generation); check(owner, generation) }
            catch (_: CancellationException) { /* Revoked owners never publish or clear a successor's state. */ }
            catch (failure: Exception) {
                if (current(owner, generation)) problem = when (failure) {
                    is CloudAuthException -> when (failure.failure) {
                        CloudAuthFailure.CONFIGURATION -> CloudUiProblem.CONFIGURATION
                        CloudAuthFailure.AUTHENTICATION, CloudAuthFailure.IDENTITY, CloudAuthFailure.DENIED -> CloudUiProblem.AUTHENTICATION
                        else -> CloudUiProblem.NETWORK
                    }
                    is CloudFileException -> when (failure.failure) {
                        CloudFileFailure.IDENTITY -> CloudUiProblem.ACCOUNT_CHANGED
                        CloudFileFailure.AUTHENTICATION -> CloudUiProblem.AUTHENTICATION
                        CloudFileFailure.WRITE_UNCERTAIN -> CloudUiProblem.UNCERTAIN
                        CloudFileFailure.CONFLICT -> CloudUiProblem.CONFLICT
                        CloudFileFailure.UNSUPPORTED, CloudFileFailure.PROTOCOL, CloudFileFailure.RESOURCE_LIMIT -> CloudUiProblem.UNSUPPORTED
                        else -> CloudUiProblem.NETWORK
                    }
                    is KeePassProviderException -> when (failure.code) {
                        KeePassFailureCode.INVALID_CREDENTIALS -> CloudUiProblem.AUTHENTICATION
                        KeePassFailureCode.RESOURCE_LIMIT -> CloudUiProblem.KDBX_RESOURCE_LIMIT
                        KeePassFailureCode.INVALID_FORMAT -> CloudUiProblem.KDBX_INVALID_FORMAT
                        KeePassFailureCode.CONFLICT -> CloudUiProblem.CONFLICT
                        else -> CloudUiProblem.UNSUPPORTED
                    }
                    else -> CloudUiProblem.NETWORK
                }
            } finally { if (revision == owner) { busy = false; authenticating = false; job = null } }
        }
    }

    fun signIn(provider: CloudProvider, existing: CloudAccountView? = null) = run(auth = true) { owner, generation ->
        val baseline = vault.getProviderConnections().cloudAccounts; check(owner, generation)
        val expected = existing?.let { account(it.identity, owner, generation) }
        val result = gateway.signIn(provider, expected)
        check(owner, generation)
        if (result.provider != provider || expected != null && result.identity != expected.identity) throw CloudFileException(CloudFileFailure.IDENTITY)
        vault.saveCloudAccount(result, baseline.singleOrNull { it.identity == result.identity }, generation)
        check(owner, generation); load(owner, generation)
    }

    fun disconnect(value: CloudAccountView) = run { owner, generation ->
        val saved = account(value.identity, owner, generation)
        vault.removeCloudAccount(saved, generation); check(owner, generation)
        if (activeAccount?.identity == value.identity) { activeAccount = null; path = emptyList(); entries = emptyList(); drive = null; selection = null }
        load(owner, generation)
    }

    fun browse(value: CloudAccountView) = run { owner, generation ->
        val saved = account(value.identity, owner, generation)
        val client = gateway.drive(saved)
        if (client.accountIdentity != saved.identity) throw CloudFileException(CloudFileFailure.IDENTITY)
        val root = client.root(); check(owner, generation)
        val rows = client.list(root.key); check(owner, generation)
        activeAccount = value; drive = client; path = listOf(root); entries = rows; query = ""; selection = null; folderReview = null
        load(owner, generation)
    }

    fun navigate(value: CloudFileMetadata) {
        val client = drive ?: return
        if (value.kind != CloudFileKind.FOLDER || value !in entries && value !in path) return
        run { owner, generation ->
            account(value.key.accountIdentity, owner, generation)
            val rows = client.list(value.key); check(owner, generation)
            val index = path.indexOfFirst { it.key == value.key }
            path = if (index >= 0) path.take(index + 1) else path + value
            entries = rows; query = ""; selection = null; folderReview = null; load(owner, generation)
        }
    }
    fun back() {
        if (busy) { cancel(); return }
        if (path.size > 1) navigate(path[path.lastIndex - 1])
        else if (activeAccount != null) { activeAccount = null; path = emptyList(); entries = emptyList(); selection = null; drive = null; query = "" }
        else hide()
    }
    fun refresh() {
        val client = drive; val folder = folder
        run { owner, generation ->
            if (client != null && folder != null) {
                account(folder.key.accountIdentity, owner, generation)
                val rows = client.list(folder.key); check(owner, generation)
                entries = rows
                if (displayed.none { it.key == selection }) selection = null
            }
            load(owner, generation)
        }
    }

    fun createFolder(name: String) {
        val client = drive ?: return; val parent = folder?.key ?: return
        if (!canCreateFolder) return
        if (!validCloudFolderName(name)) { problem = CloudUiProblem.INVALID_NAME; return }
        run { owner, generation ->
            account(parent.accountIdentity, owner, generation)
            val intent = PendingCloudFolder(vault.createEntryId(), parent, name, now())
            vault.beginCloudFolder(intent, generation); check(owner, generation)
            pendingFolders = pendingFolders + intent
            // From this point cancellation preserves a durable intent for explicit inspection.
            val created = client.createFolder(parent, name); check(owner, generation)
            val verified = client.stat(created.key); check(owner, generation)
            if (verified.key != created.key || verified.kind != CloudFileKind.FOLDER || verified.name != name) throw CloudFileException(CloudFileFailure.WRITE_UNCERTAIN)
            vault.finishCloudFolder(intent, generation); load(owner, generation)
            val rows = client.list(parent); check(owner, generation); entries = rows; openedRevision++
        }
    }

    fun inspectFolder(intent: PendingCloudFolder) {
        val client = drive ?: return
        if (intent !in pendingFolders || intent.parent.accountIdentity != activeAccount?.identity) return
        run { owner, generation ->
            val rows = client.list(intent.parent); check(owner, generation)
            val currentIntent = vault.getProviderConnections().pendingCloudFolders[intent.id]
            if (currentIntent != intent) throw CloudFileException(CloudFileFailure.CONFLICT)
            folderReview = CloudFolderReview(intent, rows.filter { it.kind == CloudFileKind.FOLDER && it.name == intent.name })
        }
    }
    fun closeFolderReview() { if (!busy) folderReview = null }
    fun acknowledgeFolder(review: CloudFolderReview) {
        val client = drive ?: return
        if (folderReview != review) return
        run { owner, generation ->
            val matches = client.list(review.intent.parent).filter { it.kind == CloudFileKind.FOLDER && it.name == review.intent.name }; check(owner, generation)
            if (matches != review.matches) throw CloudFileException(CloudFileFailure.CONFLICT)
            vault.finishCloudFolder(review.intent, generation); load(owner, generation)
            folderReview = null
        }
    }

    fun chooseKeyFile(onSelected: (ExchangeFile) -> Unit) = run { owner, generation ->
        val file = files.openBounded(listOf(ExchangeFileType("KeePass key file", listOf("key", "keyx", "xml"))), 4 * 1024 * 1024) ?: return@run
        try { check(owner, generation); onSelected(file) } catch (failure: Exception) { file.bytes.fill(0); throw failure }
    }

    private fun libraryView(value: SavedCloudLibrary, hasAccount: Boolean = true) = CloudLibraryView(value.key, value.name, value.description,
        hasAccount, value.password != null, value.keyFileBase64 != null, value.revision)

    private suspend fun library(key: CloudFileKey, owner: Long, generation: Long): SavedCloudLibrary {
        check(owner, generation)
        val value = vault.getProviderConnections().cloudLibraries.singleOrNull { it.key == key }
            ?: throw CloudFileException(CloudFileFailure.CONFLICT)
        check(owner, generation); return value
    }

    fun showFile(key: CloudFileKey) {
        if (!available || !vault.isUnlocked) return
        hide(); visible = true; focused = true
        run { owner, generation ->
            load(owner, generation)
            val savedAccount = account(key.accountIdentity, owner, generation)
            val file = gateway.drive(savedAccount).stat(key); check(owner, generation)
            if (file.key != key || file.kind != CloudFileKind.FILE || !file.name.endsWith(".kdbx", ignoreCase = true)) throw CloudFileException(CloudFileFailure.UNSUPPORTED)
            transientOpening = file
        }
    }
    fun closeTransientOpening(cancelOperation: Boolean = true) { if (cancelOperation) cancel(); transientOpening = null }
    fun showLibrary(key: CloudFileKey, forceCredentials: Boolean = false) {
        if (!available || !vault.isUnlocked) return
        hide(); visible = true; focused = true
        run { owner, generation -> load(owner, generation); prepareSaved(key, forceCredentials, owner, generation) }
    }
    fun openSaved(value: CloudLibraryView, forceCredentials: Boolean = false) {
        if (value !in libraries) return
        run { owner, generation -> prepareSaved(value.key, forceCredentials, owner, generation) }
    }
    private suspend fun prepareSaved(key: CloudFileKey, forceCredentials: Boolean, owner: Long, generation: Long) {
        val expected = library(key, owner, generation)
        val savedAccount = account(key.accountIdentity, owner, generation)
        val file = gateway.drive(savedAccount).stat(key); check(owner, generation)
        if (file.key != key || file.kind != CloudFileKind.FILE || !file.name.endsWith(".kdbx", ignoreCase = true)) throw CloudFileException(CloudFileFailure.UNSUPPORTED)
        if (library(key, owner, generation) != expected) throw CloudFileException(CloudFileFailure.CONFLICT)
        val view = libraryView(expected)
        val request = CloudLibraryOpen(file, view, expected.passwordRequired && expected.password == null, expected.keyFileRequired && expected.keyFileBase64 == null)
        if (forceCredentials || request.needsPassword || request.needsKeyFile) savedOpening = request
        else openRemembered(file, expected, null, null, null, owner, generation)
    }
    fun closeSavedOpening(cancelOperation: Boolean = true) { if (cancelOperation) cancel(); savedOpening = null }
    fun showForgetLibrary(key: CloudFileKey) {
        if (!available || !vault.isUnlocked) return
        hide(); visible = true; focused = true
        run { owner, generation -> load(owner, generation); forgettingLibrary = libraryView(library(key, owner, generation), accounts.any { it.identity == key.accountIdentity }) }
    }
    fun askForgetLibrary(value: CloudLibraryView) { if (!busy && value in libraries) forgettingLibrary = value }
    fun closeForgetLibrary() { if (!busy) forgettingLibrary = null }
    fun forgetLibrary(value: CloudLibraryView) {
        if (forgettingLibrary != value) return
        run { owner, generation ->
            val expected = library(value.key, owner, generation)
            if (expected.revision != value.revision) throw CloudFileException(CloudFileFailure.CONFLICT)
            vault.removeCloudLibrary(expected, generation); check(owner, generation); load(owner, generation); forgettingLibrary = null
        }
    }

    fun unlockSaved(request: CloudLibraryOpen, password: String?, keyFile: ByteArray? = null, options: CloudLibraryOptions? = null) {
        if (!visible || !focused || !vault.isUnlocked || busy || savedOpening != request || request.needsPassword && password.isNullOrEmpty() || request.needsKeyFile && keyFile == null) { keyFile?.fill(0); return }
        run { owner, generation ->
            try {
                val expected = library(request.file.key, owner, generation)
                if (expected.revision != request.library.revision) throw CloudFileException(CloudFileFailure.CONFLICT)
                openRemembered(request.file, expected, password, keyFile, options, owner, generation)
            } finally { keyFile?.fill(0) }
        }
        job?.invokeOnCompletion { keyFile?.fill(0) }
    }
    @OptIn(ExperimentalEncodingApi::class)
    private suspend fun openRemembered(file: CloudFileMetadata, expected: SavedCloudLibrary, password: String?, suppliedKey: ByteArray?, options: CloudLibraryOptions?, owner: Long, generation: Long) {
        var decoded: ByteArray? = null
        try {
            if (suppliedKey == null && expected.keyFileBase64 != null) decoded = Base64.decode(expected.keyFileBase64)
            val key = suppliedKey ?: decoded
            if (expected.keyFileRequired && key == null) throw CloudFileException(CloudFileFailure.UNSUPPORTED)
            val effectivePassword = password ?: expected.password ?: if (!expected.passwordRequired) "" else throw CloudFileException(CloudFileFailure.AUTHENTICATION)
            openFile(file, effectivePassword, key, expected, options, owner, generation)
        } finally { decoded?.fill(0) }
    }

    fun openNative(value: CloudFileMetadata, password: String, keyFile: ByteArray? = null, options: CloudLibraryOptions? = null) {
        if (!visible || !focused || !vault.isUnlocked || busy || value !in displayed && value != transientOpening || value.kind != CloudFileKind.FILE || !value.name.endsWith(".kdbx", ignoreCase = true)) { keyFile?.fill(0); return }
        run { owner, generation ->
            try {
                val expected = vault.getProviderConnections().cloudLibraries.singleOrNull { it.key == value.key }; check(owner, generation)
                openFile(value, password, keyFile, expected, options, owner, generation)
            } finally { keyFile?.fill(0) }
        }
        job?.invokeOnCompletion { keyFile?.fill(0) }
    }
    @OptIn(ExperimentalEncodingApi::class)
    private suspend fun openFile(value: CloudFileMetadata, password: String, keyFile: ByteArray?, expected: SavedCloudLibrary?, options: CloudLibraryOptions?, owner: Long, generation: Long) {
        var accepted = false
        var native: NativeKeePassSession? = null
        try {
            val savedAccount = account(value.key.accountIdentity, owner, generation)
            val client = gateway.drive(savedAccount)
            val session = nativeFactory(CloudKeePassSource(vault, client, value.key, payloads, now))
            native = session; candidate = session
            val workspace = session.open(KdbxCredentials(password, keyFile)); check(owner, generation)
            if (vault.getProviderConnections().cloudLibraries.singleOrNull { it.key == value.key } != expected) throw CloudFileException(CloudFileFailure.CONFLICT)
            if (options != null) {
                val saved = SavedCloudLibrary(value.key, options.name.trim(), options.description,
                    if (options.rememberPassword) password else null,
                    if (options.keepKeyCopy && keyFile != null) Base64.encode(keyFile) else null, keyFile != null,
                    passwordRequired = password.isNotEmpty())
                vault.saveCloudLibrary(saved, expected, generation); check(owner, generation); load(owner, generation)
            }
            onNativeOpened(value, session, workspace); accepted = true; candidate = null
            hide()
        } finally { if (!accepted) native?.lock(); if (candidate === native) candidate = null }
    }
}
