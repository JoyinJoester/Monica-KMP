package com.monicapass.kmp.presentation

import androidx.compose.runtime.*
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.providers.cloud.*
import com.monicapass.kmp.providers.ProviderConnections
import com.monicapass.kmp.providers.webdav.createWebDavClient
import com.monicapass.kmp.providers.webdav.WebDavErrorKind
import com.monicapass.kmp.providers.webdav.WebDavException
import com.monicapass.kmp.vault.SecureVaultService
import com.monicapass.kmp.domain.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.*
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

class MdbxTokenReview internal constructor(internal val revision: MdbxRevision, internal val observation: Long,
    val targets: List<MdbxItem>, val restore: Boolean, val moving: Boolean = false)

class MdbxWorkspaceState(private val vault: SecureVaultService, private val scope: CoroutineScope, private val gateway: MdbxWorkspaceGateway,
    private val onLocalChanged: suspend () -> Unit = {},
    recovery: com.monicapass.kmp.providers.backup.BackupPayloadStore = com.monicapass.kmp.providers.backup.UnavailableBackupPayloadStore,
    private val cloud: CloudGateway = UnavailableCloudGateway,
    private val onConnections: (com.monicapass.kmp.providers.ProviderConnections) -> Unit = {}) {
    val available get() = gateway.available
    val remoteSyncAvailable get() = gateway.remoteSyncAvailable
    var remoteAccounts by mutableStateOf<List<Pair<String, String>>>(emptyList()); private set
    var remoteReport by mutableStateOf<MdbxSyncSummary?>(null); private set
    var remoteStatus by mutableStateOf<MdbxSyncStatus?>(null); private set
    val remoteSyncFailed get() = remoteStatus?.warning == true
    var remoteSyncRunning by mutableStateOf(false); private set
    internal val remoteActionsEnabled get() = !busy && !remoteBlocked
    private val remoteBlocked get() = identityRecovery || recoveryBlocked || pendingOperations.isNotEmpty() ||
        treeIntent != null || passkeyIntent != null
    internal var remoteEditorActive = false
    private var remoteJob: Job? = null
    private var retryMillis = 5_000L
    private val remoteCooldowns = mutableMapOf<String, kotlin.time.TimeMark>()
    private val SavedCloudAccount.syncId get() = "onedrive:" + identity
    private fun ProviderConnections.targets() = webDav.map { it.id to it.name } +
        cloudAccounts.filter { it.provider == CloudProvider.ONEDRIVE && cloud.configured(it.provider) }
            .map { it.syncId to ("OneDrive · " + it.email.ifBlank { it.displayName }) }

    private fun ProviderConnections.oneDrive(id: String): SavedCloudAccount? {
        if (!id.startsWith("onedrive:")) return null
        return cloudAccounts.singleOrNull { it.provider == CloudProvider.ONEDRIVE && it.syncId == id }
            ?: throw MdbxSyncException(MdbxSyncStatus.AUTH_REQUIRED)
    }

    fun importRemote(accountId: String, remotePath: String, automatic: Boolean, ready: (SavedMdbxConnection) -> Unit) = run { token ->
        require(connection == null)
        val path = com.monicapass.kmp.providers.webdav.WebDavPath(remotePath)
        require(path.name.endsWith(".mdbx", true))
        val connections = vault.getProviderConnections()
        check(token)
        val client = connections.oneDrive(accountId)?.let { OneDriveMdbxClient(cloud.drive(it)) }
            ?: createWebDavClient(connections.webDav.single { it.id == accountId }.account)
        try {
            val bytes = client.read(path, com.monicapass.kmp.providers.webdav.WebDavClient.DEFAULT_MAX_FILE_BYTES).bytes
            try {
                check(token); val digest = com.monicapass.kmp.providers.providerSha256(bytes)
                check(token); selectionPending = true
                try {
                    val copy = gateway.saveDownloadedBootstrap(path.name, bytes) ?: return@run
                    awaitSelectionForeground(token)
                    ready(copy.copy(remoteSync = MdbxSyncBinding(accountId, path.value, automatic, digest)))
                } finally { if (token == generation) selectionPending = false }
            } finally { bytes.fill(0) }
        } finally { client.close() }
    }
    fun configureRemote(accountId: String, path: String, automatic: Boolean, expected: SavedMdbxConnection? = connection) {
        if (expected != null) updateRemote(expected, MdbxSyncBinding(accountId, path, automatic))
    }

    fun disconnectRemote(expected: SavedMdbxConnection) {
        if (expected.remoteSync != null) updateRemote(expected, null)
    }

    private fun updateRemote(expected: SavedMdbxConnection, binding: MdbxSyncBinding?) = run { token ->
        if (!unlocked || remoteBlocked) return@run
        val vaultGeneration = vault.sessionGeneration
        val connections = vault.getProviderConnections()
        check(token)
        if (connection !== expected || connections.localMdbx.singleOrNull { it.location == expected.location } != expected) {
            throw MdbxWorkspaceException(MdbxProblem.CHANGED)
        }
        if (binding != null) {
            require(com.monicapass.kmp.providers.webdav.WebDavPath(binding.path).name.endsWith(".mdbx", true))
            require(connections.targets().count { it.first == binding.webDavId } == 1)
        }
        val next = expected.copy(remoteSync = binding)
        val updated = connections.copy(localMdbx = connections.localMdbx.map { if (it == expected) next else it })
        val committed = vault.saveProviderConnections(updated, vaultGeneration, connections)
        check(token)
        remoteJob?.cancel()
        remoteJob = null
        val previous = expected.remoteSync
        val changedTarget = previous?.path != binding?.path || previous?.webDavId != binding?.webDavId
        if (changedTarget) {
            remoteReport = null
            remoteStatus = null
            retryMillis = 5_000
        }
        connection = next
        saved = committed.localMdbx
        remoteAccounts = committed.targets()
        onConnections(committed)
        if (binding != null && (binding.automatic || changedTarget)) scheduleRemote(0, force = true)
    }

    fun flushRemote() { scheduleRemote(0, force = true) }
    internal fun recheckRemote(expected: SavedMdbxConnection) {
        if (connection !== expected || !remoteActionsEnabled || !foreground || !unlocked) return
        scheduleRemote(0, force = true, reviewOnly = true)
    }

    private fun scheduleRemote(wait: Long, force: Boolean = false, reviewOnly: Boolean = false) {
        val active = connection ?: return
        if (native?.readOnlyRecovery == true) return
        val config = active.remoteSync ?: return
        if (!force && (!config.automatic || remoteSyncFailed && remoteStatus != MdbxSyncStatus.UNAVAILABLE)) return
        val token = generation
        remoteJob?.cancel()
        remoteJob = scope.launch {
            delay(wait)
            while (token == generation && foreground && (busy || !reviewOnly && remoteEditorActive)) delay(500)
            // A manual sync or a new edit can replace the scheduled job, but not the server's deadline.
            remoteCooldowns[config.webDavId]?.let { delay(-it.elapsedNow()) }
            while (token == generation && foreground && (busy || !reviewOnly && remoteEditorActive)) delay(500)
            if (token != generation || !foreground || !vault.isUnlocked || connection !== active || remoteBlocked) return@launch
            remoteJob = null
            this@MdbxWorkspaceState.run { owned ->
                remoteSyncRunning = true
                try {
                    val connections = vault.getProviderConnections()
                    check(owned)
                    if (connections.localMdbx.singleOrNull { it.location == active.location } != active) {
                        throw MdbxWorkspaceException(MdbxProblem.CHANGED)
                    }
                    val oneDrive = connections.oneDrive(config.webDavId)
                    val account = connections.webDav.singleOrNull { it.id == config.webDavId }
                    if ((account == null) == (oneDrive == null)) throw MdbxSyncException(MdbxSyncStatus.AUTH_REQUIRED)
                    val session = checkNotNull(native)
                    pendingOperations = session.pendingOperations().also { check(owned) }
                    if (pendingOperations.isNotEmpty()) {
                        remoteReport = null
                        remoteStatus = null
                        return@run
                    }
                    val result = when {
                        oneDrive != null -> session.synchronizeOneDrive(cloud.drive(oneDrive), config.path, reviewOnly = reviewOnly)
                        reviewOnly -> null
                        else -> session.synchronizeRemote(checkNotNull(account), config.path)
                    }
                    val status = if (result == null) session.reviewRemote(checkNotNull(account), config.path) else result.status
                    check(owned)
                    val latest = vault.getProviderConnections()
                    check(owned)
                    if (connection !== active || latest.localMdbx.singleOrNull { it.location == active.location } != active ||
                        latest.oneDrive(config.webDavId)?.identity != oneDrive?.identity ||
                        latest.webDav.singleOrNull { it.id == config.webDavId } != account) {
                        throw MdbxWorkspaceException(MdbxProblem.CHANGED)
                    }
                    remoteCooldowns.remove(config.webDavId)
                    remoteReport = result.takeUnless { reviewOnly }
                    remoteStatus = status
                    retryMillis = 5_000
                    if (!reviewOnly) reload(owned)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) {
                    check(owned)
                    remoteReport = null
                    val dav = failure as? WebDavException
                    remoteStatus = when {
                        failure is MdbxSyncException -> failure.status
                        dav?.kind == WebDavErrorKind.AUTH_REQUIRED -> MdbxSyncStatus.AUTH_REQUIRED
                        dav?.kind == WebDavErrorKind.CONFLICT -> MdbxSyncStatus.CONFLICT
                        dav?.kind == WebDavErrorKind.NOT_FOUND -> MdbxSyncStatus.BLOCKED
                        else -> MdbxSyncStatus.UNAVAILABLE
                    }
                    (dav?.retryAfterMillis ?: (failure as? MdbxSyncException)?.retryAfterMillis)?.let {
                        remoteCooldowns[config.webDavId] = TimeSource.Monotonic.markNow() + it.milliseconds
                    }
                    if (!reviewOnly && dav?.kind in setOf(WebDavErrorKind.NETWORK, WebDavErrorKind.RATE_LIMITED)) {
                        val retry = retryMillis
                        retryMillis = (retry * 2).coerceAtMost(600_000)
                        scheduleRemote(retry)
                    }
                    if (failure is MdbxWorkspaceException) throw failure
                } finally { if (token == generation) remoteSyncRunning = false }
            }
        }
    }
    var visible by mutableStateOf(false); private set
    var busy by mutableStateOf(false); private set
    var saved by mutableStateOf<List<SavedMdbxConnection>>(emptyList()); private set
    var connection by mutableStateOf<SavedMdbxConnection?>(null); private set
    var folders by mutableStateOf<List<MdbxFolder>>(emptyList()); private set
    var items by mutableStateOf<List<MdbxItem>>(emptyList()); private set
    var folder by mutableStateOf<MdbxFolder?>(null); private set
    var detail by mutableStateOf<MdbxDetail?>(null); private set
    var localSteamSources by mutableStateOf<List<com.monicapass.kmp.domain.VaultSecureItem>?>(null); private set
    var copiedSteam by mutableStateOf(false); private set
    var history by mutableStateOf<List<MdbxCommit>?>(null); private set
    var snapshots by mutableStateOf<List<MdbxSnapshot>?>(null); private set
    var snapshotPreview by mutableStateOf<MdbxSnapshotPreview?>(null); private set
    private var snapshotReviewRevision: MdbxRevision? = null
    private var snapshotCursor: String? = null
    val hasMoreSnapshots get() = snapshotCursor != null
    private var historyCursor: String? = null
    val hasMoreHistory get() = historyCursor != null
    var problem by mutableStateOf<MdbxProblem?>(null); private set
    var exportedBackup by mutableStateOf<String?>(null); private set
    val canExportBackup get() = unlocked && native?.completeBackupAvailable == true
    fun exportBackup() = run { token ->
        selectionPending = true
        try { val result = native!!.exportComplete(revision!!); awaitSelectionForeground(token); exportedBackup = result }
        finally { if (token == generation) selectionPending = false }
    }
    var recoveryPath by mutableStateOf<String?>(null); private set
    var pendingOperations by mutableStateOf<List<MdbxPendingOperation>>(emptyList()); private set
    var lastCommittedOperation by mutableStateOf<MdbxPendingOperation?>(null); private set
    private var committedInAction = false
    private var committedRefreshPending: MdbxPendingOperation? = null
    var recoveryBlocked by mutableStateOf(false); private set
    var newActionAllowed by mutableStateOf(false); private set
    var explicitlyReadOnly by mutableStateOf(false); private set
    val identityRecovery get() = unlocked && native?.readOnlyRecovery == true
    var upgradedFrom by mutableStateOf<String?>(null); private set
    val policyReadOnly get() = !identityRecovery && (revision?.writeAllowed == false || folder?.writeAllowed == false ||
        detail?.item?.let { item -> folders.any { it.id == item.folderId && !it.writeAllowed } } == true)
    val canWrite get() = !identityRecovery && !policyReadOnly && unlocked && !recoveryBlocked && pendingOperations.none { !it.reviewed && it.status == "UNKNOWN" }
    val canCreate get() = canWrite && (newActionAllowed || pendingOperations.none { it.status == "UNKNOWN" })

    fun authorizeNewAction(operations: List<MdbxPendingOperation>) {
        if (operations.isEmpty() || operations != pendingOperations.filter { it.status == "UNKNOWN" } || operations.any { !it.reviewed }) return
        run { token ->
            native!!.authorizeNewAction(revision!!, operations); check(token)
            newActionAllowed = true
        }
    }

    fun reviewOperation(operation: MdbxPendingOperation) {
        if (operation !in pendingOperations) return
        run { token ->
            if (operation.status == "COMMITTED") {
                committedInAction = true
                lastCommittedOperation = operation
                committedRefreshPending = operation
            }
            if (operation.status == "UNKNOWN") revision = native!!.reviewUnknownOperation(operation)
            else native!!.acknowledgeOperation(operation)
            check(token)
            pendingOperations = native!!.pendingOperations(); check(token)
            reload(token)
            if (pendingOperations.isEmpty()) scheduleRemote(300)
        }
    }

    private fun recordSaved(result: MdbxWriteResult, token: Long) {
        check(token)
        clearSearchResults()
        if (!result.noOp) {
            if (connection?.remoteSync != null && !remoteSyncFailed) {
                remoteReport = null
                remoteStatus = MdbxSyncStatus.LOCAL_SAVED
            }
            scheduleRemote(750)
        }
        committedInAction = true
        result.operation?.let { operation ->
            lastCommittedOperation = operation
            committedRefreshPending = operation
            pendingOperations = pendingOperations.filterNot { it.id == operation.id } + operation
        }
    }
    private suspend fun acknowledgeSaved(result: MdbxWriteResult, token: Long) {
        newActionAllowed = false
        result.operation?.let { operation ->
            native!!.acknowledgeOperation(operation); check(token)
            pendingOperations = pendingOperations.filterNot { it == operation }
        }
    }
    var trash by mutableStateOf(false); private set
    var selectionPending by mutableStateOf(false); private set
    private var searchQuery by mutableStateOf("")
    private var nativeSearchJob: Job? = null
    private var searchGeneration = 0L
    private var nativeSearchItems by mutableStateOf<List<MdbxItem>?>(null)
    var query: String
        get() = searchQuery
        set(value) {
            val next = value.take(256)
            if (next == searchQuery) return
            searchQuery = next
            clearTokenSelection()
            scheduleNativeSearch()
        }
    private var searchCursor by mutableStateOf<String?>(null)
    var searching by mutableStateOf(false)
        private set

    private fun clearSearchResults() {
        searchGeneration++
        nativeSearchJob?.cancel()
        nativeSearchJob = null
        nativeSearchItems = null
        searchCursor = null
        searching = false
    }

    private fun scheduleNativeSearch(append: Boolean = false) {
        if (!append) clearSearchResults()
        if (tokenCollection || searchQuery.isEmpty() || searching || !foreground || !vault.isUnlocked) return
        val next = if (append) searchCursor ?: return else null
        val query = searchQuery
        val session = native ?: return
        val expected = revision ?: return
        val targetFolder = folder?.id ?: return
        val targetTrash = trash
        val token = generation
        fun current() = token == generation && foreground && vault.isUnlocked && native === session &&
            revision === expected && !tokenCollection && folder?.id == targetFolder && trash == targetTrash && searchQuery == query
        val request = ++searchGeneration
        searching = true
        nativeSearchJob = scope.launch {
            try {
                if (!append) delay(180)
                if (!current()) return@launch
                val page = session.searchItems(expected, query, targetFolder, deleted = targetTrash, cursor = next)
                ensureActive()
                if (!current()) return@launch
                if (page.cursor != null && (page.cursor == next || page.items.isEmpty()) ||
                    page.items.any { it.folderId != targetFolder || it.deleted != targetTrash }) {
                    throw MdbxWorkspaceException(MdbxProblem.CHANGED)
                }
                nativeSearchItems = if (append) (nativeSearchItems.orEmpty() + page.items).distinctBy { it.id } else page.items
                searchCursor = page.cursor
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                ensureActive()
                if (current() && (error as? MdbxWorkspaceException)?.problem != MdbxProblem.UNSUPPORTED) handleFailure(error)
            } finally {
                if (request == searchGeneration) searching = false
            }
        }
    }
    var tokenCollection by mutableStateOf(false); private set
    var tokenFolder by mutableStateOf<MdbxFolder?>(null); private set
    var tokenSelection by mutableStateOf<Set<String>>(emptySet()); private set
    var tokenReview by mutableStateOf<MdbxTokenReview?>(null); private set
    var tokenStacks by mutableStateOf<List<MdbxTokenStack>>(emptyList()); private set
    private var tokenObservation = 0L
    private var tokenFolders = emptyList<MdbxFolder>()
    private var tokenFolderIndex = 0
    private val tokenPageCursors = mutableSetOf<String>()
    val visibleTokens get() = items.filter { it.type == "api-token" && it.title.contains(query, true) }
    val visibleItems get() = if (tokenCollection) visibleTokens else nativeSearchItems ?:
        items.filter { it.folderId == folder?.id && it.deleted == trash && it.title.contains(query, true) }
    val selectedTokens get() = visibleTokens.filter { it.id in tokenSelection }
    fun clearTokenSelection() { tokenSelection = emptySet(); tokenReview = null; tokenObservation++ }
    internal fun canSelectToken(item: MdbxItem) = canWrite && item.writeAllowed && item.knownSchema() &&
        tokenFolders.any { it.id == item.folderId && it.writeAllowed }
    fun toggleToken(value: MdbxItem) {
        if (!tokenCollection || busy || !canSelectToken(value) || value !in visibleTokens) return
        tokenReview = null; tokenObservation++
        tokenSelection = if (value.id in tokenSelection) tokenSelection - value.id
            else if (tokenSelection.size < 32) tokenSelection + value.id else tokenSelection
    }
    fun selectAllTokens() {
        if (!tokenCollection || busy) return
        tokenReview = null; tokenObservation++; tokenSelection = visibleTokens.filter(::canSelectToken).take(32).map { it.id }.toSet()
    }
    fun reviewTokenDeletion() {
        val expected = revision ?: return
        if (busy || selectedTokens.isEmpty()) return
        tokenReview = MdbxTokenReview(expected, tokenObservation, selectedTokens.toList(), trash)
    }
    fun reviewTokenMove() {
        val expected = revision ?: return
        if (busy || trash || selectedTokens.isEmpty()) return
        tokenReview = MdbxTokenReview(expected, tokenObservation, selectedTokens.toList(), false, moving = true)
    }
    fun confirmTokenMove(value: MdbxTokenReview, destination: MdbxFolder) {
        if (!tokenReviewCurrent(value) || !value.moving || trash || destination !in folders || !destination.writeAllowed ||
            value.targets.all { it.folderId == destination.id }) return
        run { token ->
            check(tokenReviewCurrent(value))
            val result = native!!.moveApiTokens(value.revision, value.targets, destination.id); check(token)
            recordSaved(result, token)
            history = null; historyCursor = null; revision = result.revision; recoveryPath = result.recoveryPath
            clearTokenSelection(); acknowledgeSaved(result, token); reload(token)
        }
    }
    fun tokenReviewCurrent(value: MdbxTokenReview) = tokenReview === value && value.revision === revision &&
        value.observation == tokenObservation && value.targets == selectedTokens && value.restore == trash && canWrite && foreground
    fun dismissTokenReview() { tokenReview = null }
    fun confirmTokenDeletion(value: MdbxTokenReview) {
        if (!tokenReviewCurrent(value) || value.moving) return
        run { token ->
            check(tokenReviewCurrent(value))
            val result = native!!.changeApiTokens(value.revision, value.targets, restore = value.restore); check(token)
            recordSaved(result, token)
            history = null; historyCursor = null; revision = result.revision; recoveryPath = result.recoveryPath
            clearTokenSelection(); acknowledgeSaved(result, token); reload(token)
        }
    }
    fun favoriteTokens() {
        val targets = selectedTokens.toList(); val expected = revision ?: return
        if (busy || trash || !canWrite || targets.isEmpty()) return
        val observation = tokenObservation
        run { token ->
            check(observation == tokenObservation && targets == selectedTokens)
            val result = native!!.changeApiTokens(expected, targets, favorite = !targets.all { it.favorite }); check(token)
            recordSaved(result, token)
            history = null; historyCursor = null; revision = result.revision; recoveryPath = result.recoveryPath
            clearTokenSelection(); acknowledgeSaved(result, token); reload(token)
        }
    }
    fun stackTokens(ungroup: Boolean = false) {
        val targets = selectedTokens.toList()
        if (busy || trash || targets.isEmpty() || !ungroup && targets.size < 2) return
        val ids = targets.map { it.id }
        val rest = tokenStacks.map { it.copy(ids = it.ids.filterNot(ids::contains)) }.filter { it.ids.size >= 2 }
        saveTokenStacks(if (ungroup) rest else rest + MdbxTokenStack(connection!!.location, ids))
    }
    fun reorderTokenStack(stack: MdbxTokenStack, ids: List<String>) {
        if (busy || stack !in tokenStacks || ids.size != stack.ids.size || ids.toSet() != stack.ids.toSet() ||
            stack.ids.any { id -> visibleTokens.none { it.id == id } }) return
        saveTokenStacks(tokenStacks.map { if (it == stack) it.copy(ids = ids.toList()) else it })
    }
    private fun saveTokenStacks(next: List<MdbxTokenStack>) {
        val source = connection?.location ?: return
        val previous = tokenStacks.toList(); val expected = revision ?: return
        val localGeneration = vault.sessionGeneration
        run { token ->
            native!!.folders(expected = expected); check(token)
            val connections = vault.saveMdbxTokenStacks(source, previous, next, localGeneration); check(token)
            tokenStacks = connections.mdbxTokenStacks.filter { it.source == source }; onConnections(connections)
            clearTokenSelection()
        }
    }
    fun showTokenCollection(filter: MdbxFolder? = folder) {
        if (!unlocked || busy || filter != null && filter !in folders) return
        tokenCollection = true; tokenFolder = filter; detail = null; query = ""; clearTokenSelection()
        refresh()
    }
    fun closeTokenCollection() = closeTokenCollection(showTrash = trash)
    fun closeTokenCollection(showTrash: Boolean) {
        if (busy) return
        trash = showTrash; detail = null
        tokenCollection = false; tokenFolder = null; clearTokenSelection(); items = emptyList(); cursor = null; query = ""
        refresh()
    }
    internal fun loginObservation(): List<Any?> = listOf(generation, connection?.location, revision, busy, recoveryBlocked, pendingOperations.isEmpty())
    internal fun nativeLoginSource(ownerCurrent: () -> Boolean = { true }): com.monicapass.kmp.providers.NativeLoginSource? {
        val selected = connection ?: return null; val engine = native ?: return null; val rev = revision ?: return null
        val token = generation; val session = vault.sessionGeneration
        fun current() = ownerCurrent() && vault.isUnlocked && vault.sessionGeneration == session && foreground && !busy &&
            !recoveryBlocked && pendingOperations.isEmpty() && connection == selected && token == generation && native === engine && revision === rev
        if (!current()) return null
        return com.monicapass.kmp.providers.mdbxLoginSource(selected.copy(name = selected.displayNameIn(saved)), engine, rev, ::current)
    }
    internal fun clientCredentialSource(): com.monicapass.kmp.providers.ClientCredentialSource? {
        val selected=connection ?: return null; val engine=native ?: return null; val rev=revision ?: return null
        val token=generation; val gen=vault.sessionGeneration
        fun current()=foreground && !busy && !recoveryBlocked && pendingOperations.isEmpty() && vault.isUnlocked && vault.sessionGeneration==gen && generation==token && connection==selected && native===engine && revision===rev
        if(!current()) return null
        suspend fun values(id:String): List<Pair<String,String>> {
            check(current()); val d=engine.exportItem(id,rev); check(current() && !d.item.deleted && d.item.schema==1u)
            return when(d.item.type) {
                "api-token" -> listOf("Token" to MdbxApiTokenPayload.text(checkNotNull(MdbxApiTokenPayload.decode(d.payload)),"token"))
                "login" -> MdbxLoginPayload.decode(d).let { login -> listOf("Password" to login.password)+login.fields.map { it.title to it.value } }
                else -> error("Unsupported credential")
            }
        }
        return com.monicapass.kmp.providers.ClientCredentialSource("mdbx:"+selected.location,selected.name,::current,{
            com.monicapass.kmp.providers.mdbxCatalogRows(engine,rev,com.monicapass.kmp.providers.NativeItemPage.VAULT_V2,::current)
                .filter { it.type in setOf("login","api-token") }.map { com.monicapass.kmp.providers.ClientCredentialEntry(it.id,it.title) }
        },{ id -> values(id).mapIndexed { index,pair -> com.monicapass.kmp.providers.ClientCredentialField(index.toString(),pair.first) } },
            { id,field -> values(id)[field.toInt()].second })
    }

    internal fun nativeItemCatalog(ownerCurrent: () -> Boolean = { true }, opened: (Boolean) -> Unit): com.monicapass.kmp.providers.NativeItemCatalog? {
        val selected = connection ?: return null; val engine = native ?: return null; val rev = revision ?: return null
        val token = generation; val gen = vault.sessionGeneration
        fun current() = ownerCurrent() && foreground && !busy && !recoveryBlocked && pendingOperations.isEmpty() && vault.isUnlocked &&
            vault.sessionGeneration == gen && generation == token && connection == selected && native === engine && revision === rev
        if (!current()) return null
        return com.monicapass.kmp.providers.NativeItemCatalog("mdbx:" + selected.location, selected.displayNameIn(saved), ::current, { page ->
            com.monicapass.kmp.providers.mdbxCatalogRows(engine,rev,page,::current)
        }, { row, inMonica, allowed ->
            val valid = com.monicapass.kmp.providers.mdbxCatalogRows(engine,rev,row.page,::current)
            check(valid.singleOrNull { it.id == row.id } == row && knownMdbxType(row.type) && allowed() && current())
            val value = engine.reveal(row.id,rev)
            check(value.item.id == row.id && value.item.title == row.title && value.item.type == row.type &&
                value.item.folderId == row.folderId && value.item.knownSchema() && !value.item.deleted)
            showExternalDetail(value, engine, rev, inMonica) { allowed() && current() }
            opened(inMonica)
        })
    }
    private var native: MdbxWorkspaceSession? = null
    private var revision: MdbxRevision? = null
    private var cursor: String? = null
    private var folderCursor: String? = null
    val hasMore get() = when {
        tokenCollection -> tokenFolderIndex < tokenFolders.size
        folder == null -> folderCursor != null
        searching || nativeSearchItems != null -> !searching && searchCursor != null
        else -> cursor != null
    }
    private var generation by mutableStateOf(0L)
    private var foreground = true
    private var retainedSelectionGeneration: Long? = null
    private var retainedForSteam = false
    fun retainForSteam() { if (unlocked && !busy) { retainedForSteam = true; visible = false } }
    fun releaseView() { if (!retainedForSteam && !retainedForPasswords) lock() }
    fun finishSteam() { if (retainedForSteam) lock() }
    fun updateForeground(value: Boolean, retainOwnedSelection: Boolean = false) {
        val wasForeground = foreground
        foreground = value
        if (value) {
            retainedSelectionGeneration = null
            if (!wasForeground && unlocked) scheduleNativeSearch()
            return
        }
        clearSearchResults()
        // A retained lease lasts through result arrival until safe foreground
        // delivery. Repeated pause notifications cannot mint or extend a lease.
        if (wasForeground && retainOwnedSelection && selectionPending) {
            retainedSelectionGeneration = generation
        } else if (wasForeground || (retainedSelectionGeneration != null && !retainOwnedSelection)) {
            lock()
        }
    }
    private suspend fun awaitSelectionForeground(token: Long) {
        while (!foreground) {
            check(token == generation && vault.isUnlocked)
            currentCoroutineContext().ensureActive()
            delay(10)
        }
        check(token)
    }
    private var contentSelectionJob: Job? = null
    private var job: Job? = null
    val unlocked get() = revision != null

    fun show() {
        if (!available || !vault.isUnlocked) return
        retainedForPasswords = false; visible = true
        run { token -> val c = vault.getProviderConnections(); check(token); saved = c.localMdbx; remoteAccounts = c.targets() }
    }
    fun lock(clearSaved: Boolean = false) {
        clearSearchResults()
        loginTransfer.dismiss()
        onSessionRevoked()
        remoteJob?.cancel(); remoteJob = null; remoteReport = null; remoteStatus = null; remoteSyncRunning = false; retryMillis = 5_000
        if (clearSaved) remoteAccounts = emptyList()
        retainedForPasswords = false; retainedForSteam = false
        retainedSelectionGeneration = null
        linkedReview = null; loginProject = null; closeTreePeer(); treeIntent = null
        passkeySources = null; passkeyIntent = null; folderReview = null
        generation++; contentSelectionJob?.cancel(); contentSelectionJob = null; job?.cancel(); job = null; native?.lock(); native = null
        clearTokenSelection(); tokenCollection = false; tokenFolder = null; tokenStacks = emptyList(); tokenFolders = emptyList(); tokenFolderIndex = 0
        snapshots = null; snapshotPreview = null; snapshotReviewRevision = null; snapshotCursor = null
        revision = null; folders = emptyList(); items = emptyList(); folder = null; detail = null
        upgradedFrom = null
        explicitlyReadOnly = false; exportedBackup = null; lastCommittedOperation = null; committedRefreshPending = null; pendingOperations = emptyList(); recoveryBlocked = false; newActionAllowed = false
        connection = null; localSteamSources = null; copiedSteam = false; history = null; historyCursor = null; cursor = null; folderCursor = null; query = ""; busy = false; selectionPending = false; recoveryPath = null; trash = false
        if (clearSaved) { saved = emptyList(); visible = false }
    }
    fun hide() { lock(); visible = false }
    fun copyLoginField(original: MdbxDetail, password: Boolean, clipboard: com.monicapass.kmp.platform.SensitiveClipboard,
        onCopied: () -> Unit) {
        if (original !== detail || original.item.deleted || !unlocked) return
        val session = native ?: return
        val expected = revision ?: return
        run { token ->
            fun current() = token == generation && foreground && vault.isUnlocked && native === session &&
                revision === expected && detail === original
            val ttl = session.clipboardTtlMillis(original.item.id, expected)
            if (!current()) return@run
            val fresh = session.reveal(original.item.id, expected)
            if (!current() || fresh.item != original.item || fresh.payload != original.payload) return@run
            val login = MdbxLoginPayload.decode(fresh)
            if (clipboard.copySensitiveUntil(if (password) login.password else login.username, ttl, ::current) && current()) onCopied()
        }
    }
    internal suspend fun openLoginDetail(id: String, inMonica: Boolean = false, current: () -> Boolean) {
        check(current()); val session = checkNotNull(native); val expected = checkNotNull(revision)
        val value = session.reveal(id, expected)
        check(current() && session === native && revision === expected && !value.item.deleted && value.item.id == id &&
            value.item.type == "login" && value.item.schema == 1u)
        showExternalDetail(value, session, expected, inMonica, current)
    }

    // A cross-library selection must use its own folder policy, even from trash or a token stack.
    private suspend fun showExternalDetail(value: MdbxDetail, engine: MdbxWorkspaceSession, rev: MdbxRevision,
        inMonica: Boolean, current: () -> Boolean) {
        suspend fun validate() {
            currentCoroutineContext().ensureActive()
            check(current() && native === engine && revision === rev)
        }
        validate()
        val target = value.item.folderId
        val known = if (trash && folder == null) emptyList() else folders
        var next = if (known.isEmpty()) null else folderCursor
        val loaded = known.toMutableList()
        val seen = mutableSetOf<String?>()
        while (loaded.none { it.id == target } && (loaded.isEmpty() || next != null)) {
            check(seen.add(next) && loaded.size < 4096)
            val page = engine.folders(next, rev)
            validate()
            loaded += page.items
            next = page.cursor
            if (next == null) break
        }
        val parent = loaded.single { it.id == target && !it.deleted }
        val keepRoot = inMonica && folder == null
        val page = if (keepRoot) null else engine.items(target, rev)
        validate()
        folders = loaded
        folderCursor = next
        if (page != null) {
            folder = parent
            items = page.items
            cursor = page.cursor
            query = ""
        } else {
            items = emptyList()
            cursor = null
        }
        if (!inMonica) {
            retainedForPasswords = false
            visible = true
        }
        trash = false
        tokenCollection = false
        tokenFolder = null
        clearTokenSelection()
        detail = value
    }
    private var retainedForPasswords = false
    fun returnToPasswords() {
        if (!unlocked || busy || !foreground) return
        retainedForPasswords = true; visible = false; detail = null
    }
    fun closeDetail() { detail = null; linkedReview = null }
    internal class LinkedReview(val owner: MdbxDetail, val expected: MdbxRevision, val rows: List<MdbxItem>)
    internal var linkedReview by mutableStateOf<LinkedReview?>(null); private set
    internal fun closeLinkedReview() { if (!busy) linkedReview = null }
    internal fun reviewLinked(owner: MdbxDetail) {
        val expected = revision ?: return
        if (owner !== detail || busy || trash || !canWrite || !owner.item.writeAllowed) return
        run { token ->
            val rows = native!!.linkedContent(expected, owner); check(token)
            check(detail === owner && revision === expected); linkedReview = LinkedReview(owner, expected, rows)
        }
    }
    internal fun openLinked(review: LinkedReview, item: MdbxItem, onOpened: () -> Unit = {}) {
        if (linkedReview !== review || detail !== review.owner || revision !== review.expected || item !in review.rows || busy) return
        run { token ->
            val record = native!!.reveal(item.id, review.expected); check(token)
            check(linkedReview === review && detail === review.owner && record.item == item && MdbxSecureFields.read(record) != null)
            linkedReview = null; detail = record
            onOpened()
        }
    }
    fun closeSteamCopy() { localSteamSources = null }
    internal var passkeySources by mutableStateOf<List<VaultPasskey>?>(null); private set
    internal var passkeyIntent by mutableStateOf<MdbxPasskeyIntent?>(null); private set
    internal fun dismissPasskeys() { if (!busy) passkeySources = null }
    internal fun choosePasskeys() = run { token ->
        val pending = vault.mdbxPasskeyTransfer(); check(token); passkeyIntent = pending
        if (pending == null) {
            val values = vault.getPasskeys(); check(token); passkeySources = values.filter { it.independentlyPortable() }
        }
    }
    @OptIn(kotlin.uuid.ExperimentalUuidApi::class)
    internal fun transferPasskey(source: VaultPasskey, move: Boolean) {
        val target = folder ?: return; val selected = connection ?: return
        val baseline = revision ?: return
        if (source !in passkeySources.orEmpty() || trash || !canCreate || passkeyIntent != null || pendingOperations.isNotEmpty()) return
        run { token ->
            val engine = native ?: throw MdbxWorkspaceException(MdbxProblem.LOCKED)
            val identity = engine.sourceIdentity() ?: throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
            val frontier = baseline.frontierProof ?: throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
            val plan = MdbxPasskeyIntent(kotlin.uuid.Uuid.random().toString(), selected.location, identity, frontier, target.id, source, move)
            val payload = plan.payload()
            check(!verifyMdbxPasskeyTarget(engine, baseline, plan, payload) { check(token) })
            check(token); vault.advanceMdbxPasskeyTransfer(null, plan, vault.sessionGeneration); check(token)
            passkeyIntent = plan; passkeySources = null
            executePasskeyPlan(plan, token)
        }
    }
    internal fun resumePasskeyTransfer() {
        val pending = passkeyIntent ?: return
        if (pending.complete || pending.location != connection?.location) return
        run { token -> executePasskeyPlan(pending, token) }
    }
    private suspend fun executePasskeyPlan(plan: MdbxPasskeyIntent, token: Long) {
        val engine = native ?: throw MdbxWorkspaceException(MdbxProblem.LOCKED)
        val gen = vault.sessionGeneration; var target = revision ?: throw MdbxWorkspaceException(MdbxProblem.LOCKED)
        check(token)
        check(plan == vault.mdbxPasskeyTransfer() && !plan.complete && plan.location == connection?.location && engine.sourceIdentity() == plan.identity)
        check(vault.getPasskeys().singleOrNull { it.id == plan.original.id } == plan.original)
        val payload = plan.payload()
        var result: MdbxWriteResult? = null
        if (!verifyMdbxPasskeyTarget(engine, target, plan, payload) { check(token) }) {
            // A different native frontier or uncertain receipt cannot authorize a new creation.
            check(plan.frontier == target.frontierProof && engine.pendingOperations().isEmpty() && canCreate)
            check(token)
            result = engine.write(target, MdbxChange.Entry(folder = plan.folder, type = "passkey", title = plan.original.displayTitle(),
                payload = payload, createId = plan.targetId))
            check(token); recordSaved(result, token); target = result.revision; revision = target; recoveryPath = result.recoveryPath
            check(verifyMdbxPasskeyTarget(engine, target, plan, payload) { check(token) })
        }
        // Pin the revision again immediately before the local compare-and-swap. A replay only
        // finishes the source disposition of the same exact destination; it never replays a native write.
        engine.reveal(plan.targetId, target); check(token)
        val complete = plan.copy(complete = true)
        vault.advanceMdbxPasskeyTransfer(plan, complete, gen); check(token); passkeyIntent = complete
        if (result != null) acknowledgeSaved(result, token)
        if (plan.move) onLocalChanged()
        reload(token)
    }
    internal fun finishPasskeyReview(restore: Boolean) {
        val plan = passkeyIntent ?: return
        if (!plan.complete || restore && !plan.move) return
        run { token ->
            // Keeping the sole remaining target requires one last successful verification.
            if (!restore && plan.move) {
                val session = native ?: return@run; val expected = revision ?: return@run
                require(connection?.location == plan.location && session.sourceIdentity() == plan.identity)
                check(verifyMdbxPasskeyTarget(session, expected, plan, plan.payload()) { check(token) })
            }
            vault.advanceMdbxPasskeyTransfer(plan, null, vault.sessionGeneration, restore); check(token)
            passkeyIntent = null
            if (restore) onLocalChanged()
        }
    }
    internal fun withdrawPasskeyPlan() {
        val plan = passkeyIntent ?: return
        if (plan.complete) return
        run { token ->
            // The target might already exist. Withdrawing only releases the intact local source;
            // it must never delete a target whose outcome is uncertain.
            vault.advanceMdbxPasskeyTransfer(plan, null, vault.sessionGeneration); check(token); passkeyIntent = null
        }
    }

    val nativeSteamSourceName get() = connection?.name.takeIf { unlocked && foreground && !busy }
    fun nativeSteamSource(): com.monicapass.kmp.steam.NativeSteamSource? {
        val candidate = native ?: return null; val expected = revision ?: return null
        if (nativeSteamSourceName == null) return null
        val token = generation; val selected = connection ?: return null
        return com.monicapass.kmp.steam.MdbxNativeSteamSource("mdbx:${selected.location}", selected.name, candidate, expected,
            eligible = { token == generation && connection == selected && native === candidate && revision === expected &&
                foreground && vault.isUnlocked && !busy },
            onWritten = { result -> recordSaved(result, token); revision = result.revision; recoveryPath = result.recoveryPath; detail = null;
                history = null; historyCursor = null; localSteamSources = null },
            onAcknowledged = { result ->
                if (token == generation && vault.isUnlocked && foreground) pendingOperations = pendingOperations.filterNot { it == result.operation }
            },
            onMaintenanceFailure = {
                if (token == generation && vault.isUnlocked && foreground) problem = MdbxProblem.SAVED_REFRESH
            })
    }
    fun chooseLocalSteam() = run { token ->
        val values = vault.getSecureItems(); check(token)
        localSteamSources = values.filter { com.monicapass.kmp.domain.isLocalSteamItem(it) && !it.isDeleted }
    }
    internal val loginTransfer = LoginTransferState(vault, recovery, onLocalChanged) { _, action -> run { action() } }

    internal var onSessionRevoked: () -> Unit = {}

    internal fun openLoginTransfer() {
        loginPort()?.let { loginTransfer.open(it) }
    }

    internal fun nearbyDatabase(): com.monicapass.kmp.nearby.NearbyDatabase? {
        val engine = native ?: return null
        val selected = connection ?: return null
        var expected = revision ?: return null
        val identity = expected.vaultIdentity?.takeIf { it.isNotBlank() } ?: return null
        val token = generation
        fun available() = token == generation && native === engine && connection == selected && revision === expected &&
            !busy && foreground && vault.isUnlocked && !identityRecovery && !recoveryBlocked && !explicitlyReadOnly &&
            expected.writeAllowed && pendingOperations.isEmpty() && treeIntent == null && passkeyIntent == null
        if (!available()) return null
        return MdbxNearbyDatabase("mdbx:" + identity + ":" + selected.location, engine,
            revision = { check(available()); expected },
            writeBatch = { changes ->
                check(available())
                val result = engine.writeBatch(expected, changes)
                check(available())
                recordSaved(result, token)
                expected = result.revision
                revision = expected
                recoveryPath = result.recoveryPath
                detail = null
                history = null
                acknowledgeSaved(result, token)
            },
            reload = { if (available()) reload(token) })
    }

    internal fun loginPort(): LoginPort? {
        val engine = native ?: return null
        val location = connection ?: return null
        val target = folder ?: return null
        var expected = revision ?: return null
        val token = generation
        if (busy || trash || tokenCollection || identityRecovery || recoveryBlocked || pendingOperations.isNotEmpty() ||
            treeIntent != null || passkeyIntent != null || !foreground) return null
        return object : LoginPort {
            override val name = "${location.name} / ${target.title}"
            override val format = LoginFormat.MDBX
            override val writable = canCreate && !explicitlyReadOnly
            override val canRetireLocal = writable && engine.durableOperations
            private fun guard() {
                check(token)
                check(native === engine && connection == location && folder == target && !trash && !tokenCollection &&
                    revision === expected && !recoveryBlocked && treeIntent == null && passkeyIntent == null)
            }
            override suspend fun validate() {
                guard()
                check(pendingOperations.isEmpty())
                engine.items(target.id, expected)
                guard()
            }
            override suspend fun rows(source: Boolean): List<TransferRow> {
                val result = mutableListOf<TransferRow>()
                val seen = hashSetOf<String>()
                var cursor: String? = null
                do {
                    guard()
                    val page = engine.items(target.id, expected, cursor)
                    guard()
                    result += page.items.filter { !it.deleted && (!source || it.type == "login" && it.schema == 1u) }
                        .map { TransferRow(it.id, it.title) }
                    cursor = page.cursor
                    require(cursor == null || seen.add(cursor) && seen.size < 4096)
                } while (cursor != null)
                return result
            }
            override suspend fun read(id: String): MappedLogin {
                guard()
                val exported = engine.exportItem(id, expected)
                guard()
                require(exported.item.id == id && exported.item.folderId == target.id)
                val mapped = exported.localLogin()
                return if (engine.unlinkedLogin(id, expected)) mapped else
                    MappedLogin(mapped.entry, mapped.retained, mapped.losses + TransferRole.BOUND_RELATIONS)
            }
            override suspend fun attachment(owner: String, file: VaultAttachment): ByteArray {
                guard()
                val exported = engine.exportItem(owner, expected)
                guard()
                check(exported.item.id == owner && exported.item.folderId == target.id)
                val descriptor = exported.attachments.single { it.id == file.id && it.entryId == owner &&
                    it.folderId == target.id && it.sha256 == file.sha256Hex && it.name == file.fileName }
                return engine.attachment(expected, descriptor)
            }
            override suspend fun prepare(original: VaultEntry, mapped: MappedLogin, source: LoginFormat): MappedLogin {
                val versions = original.passwordHistory.takeIf { original.simpleHistory() }
                val next = mapped.withAssets(original.transferFiles(format, source), versions)
                require(MdbxLoginPayload.encode(null, next.entry.mdbxDraft(), next.entry.passwordHistory).encodeToByteArray().size <= 1024 * 1024)
                return next
            }
            override suspend fun install(entry: VaultEntry, files: List<ByteArray>) {
                guard()
                check(canCreate && !explicitlyReadOnly && pendingOperations.isEmpty())
                val draft = entry.mdbxDraft()
                val id = java.util.UUID.randomUUID().toString()
                val result = engine.write(expected, MdbxChange.Entry(folder = target.id, type = "login", title = draft.title,
                    payload = MdbxLoginPayload.encode(null, draft, entry.passwordHistory), createId = id,
                    uploads = entry.attachments.mapIndexed { i, file -> MdbxUpload(file.fileName, file.mimeType, files[i]) }))
                guard()
                recordSaved(result, token)
                expected = result.revision
                revision = expected
                recoveryPath = result.recoveryPath
                val saved = engine.reveal(id, expected)
                guard()
                check(saved.item.folderId == target.id && saved.item.id == id && MdbxLoginPayload.decode(saved) == draft)
                check(MdbxLoginPayload.history(saved) == entry.passwordHistory.map { it.copy(id = "") })
                check(saved.attachments.size == files.size)
                entry.attachments.forEachIndexed { i, file ->
                    val descriptor = saved.attachments.single { it.entryId == id && it.folderId == target.id &&
                        it.name == file.fileName && it.mimeType == file.mimeType && it.size == file.sizeBytes }
                    val bytes = engine.attachment(expected, descriptor)
                    try { guard(); check(bytes.contentEquals(files[i])) } finally { bytes.fill(0) }
                }
                acknowledgeSaved(result, token)
            }
            override val canRetireSource = canRetireLocal
            override suspend fun retire(ids: Set<String>, checkDestination: suspend (Set<String>) -> Unit, onMoved: (Int) -> Unit) {
                checkDestination(ids)
                check(canWrite && canRetireSource && !explicitlyReadOnly)
                val result = engine.retireLogins(ids, target.id, expected)
                guard()
                recordSaved(result, token)
                expected = result.revision
                revision = expected
                recoveryPath = result.recoveryPath
                check(!result.noOp && result.operation != null && result.recoveryPath.isNotBlank())
                var cursor: String? = null
                val missing = ids.toMutableSet()
                val seen = hashSetOf<String>()
                do {
                    val page = engine.items(target.id, expected, cursor, deleted = true)
                    guard()
                    page.items.filter { it.deleted && it.folderId == target.id }.forEach { missing.remove(it.id) }
                    cursor = page.cursor
                    require(cursor == null || seen.add(cursor) && seen.size < 4096)
                } while (missing.isNotEmpty() && cursor != null)
                check(missing.isEmpty())
                onMoved(ids.size)
                acknowledgeSaved(result, token)
            }
            override suspend fun refresh() { reload(token) }
        }
    }

    fun copyLocalSteam(source: com.monicapass.kmp.domain.VaultSecureItem) {
        val target = folder ?: return
        if (source !in localSteamSources.orEmpty() || trash) return
        run { token ->
            val current = vault.getSecureItems(); check(token)
            check(current.singleOrNull { it.id == source.id } == source)
            val bytes = com.monicapass.kmp.exchange.LocalSteamFileCodec.encode(source)
            val payload = try { com.monicapass.kmp.exchange.SteamMaFileParser.parse(bytes, "local.maFile") } finally { bytes.fill(0) }
            val result = native!!.write(revision!!, MdbxChange.Entry(folder = target.id, type = "steam-mafile", title = source.title,
                payload = MdbxSteamPayload.encode(payload, target.id))); check(token)
            recordSaved(result, token)
            revision = result.revision; recoveryPath = result.recoveryPath; localSteamSources = null
            copiedSteam = true; acknowledgeSaved(result, token)
            reload(token); check(token)
        }
    }
    fun copyNativeSteam(original: MdbxDetail) {
        if (original !== detail || original.item.type != "steam-mafile" || original.item.deleted) return
        run { token ->
            val localGeneration = vault.sessionGeneration
            val baseline = vault.getSecureItems(); check(token)
            val exported = native!!.exportItem(original.item.id, revision!!); check(token)
            check(exported.item == original.item && exported.payload == original.payload && exported.attachments == original.attachments)
            val payload = MdbxSteamPayload.decode(exported)
            vault.upsertLocalSteamImport(payload, baseline, localGeneration, java.lang.System.currentTimeMillis()); check(token)
            onLocalChanged(); check(token); detail = null; copiedSteam = true
        }
    }
    fun closeSnapshots() { if (!busy) { snapshots = null; closeSnapshotPreview(); snapshotCursor = null } }
    fun closeSnapshotPreview() { if (!busy) { snapshotPreview = null; snapshotReviewRevision = null } }
    fun showSnapshots(more: Boolean = false) = run { token ->
        val page = native!!.snapshots(revision!!, if (more) snapshotCursor ?: return@run else null); check(token)
        snapshots = if (more) (snapshots.orEmpty() + page.items).distinctBy { it.id } else page.items
        snapshotCursor = page.cursor; snapshotPreview = null; snapshotReviewRevision = null
    }
    fun inspectSnapshot(value: MdbxSnapshot) {
        if (value !in snapshots.orEmpty() || !value.intact) return
        run { token ->
            val reviewed = revision ?: return@run
            val result = native!!.snapshotPreview(reviewed, value.id); check(token)
            check(revision === reviewed)
            snapshotPreview = result; snapshotReviewRevision = reviewed
        }
    }
    fun changeSnapshot(action: MdbxSnapshotAction, value: String, onSaved: () -> Unit) {
        if (snapshots == null) return
        if (action != MdbxSnapshotAction.CREATE && snapshots.orEmpty().none { it.id == value }) return
        if (action == MdbxSnapshotAction.RESTORE && (snapshotPreview?.id != value || snapshotReviewRevision !== revision ||
                snapshotReviewRevision == null || snapshots.orEmpty().none { it.id == value && it.intact })) return
        val expected = if (action == MdbxSnapshotAction.RESTORE) snapshotReviewRevision else revision
        run { token ->
            val result = native!!.changeSnapshot(expected ?: return@run, action, value); check(token)
            recordSaved(result, token)
            revision = result.revision; recoveryPath = result.recoveryPath; snapshotPreview = null; snapshotReviewRevision = null
            history = null; historyCursor = null; detail = null
            if (action == MdbxSnapshotAction.RESTORE) { folder = null; items = emptyList(); cursor = null; trash = false }
            onSaved(); acknowledgeSaved(result, token)
            reload(token); check(token)
            val page = native!!.snapshots(revision!!); check(token)
            snapshots = page.items; snapshotCursor = page.cursor
        }
    }
    fun closeHistory() { history = null; historyCursor = null }
    fun showHistory(more: Boolean = false) = run { token ->
        val session = native ?: return@run
        val next = if (more) historyCursor ?: return@run else null
        val page = session.history(revision ?: return@run, next); check(token)
        history = if (more) (history.orEmpty() + page.items).distinctBy { it.id } else page.items
        historyCursor = page.cursor
    }
    fun chooseAttachment(onSelected: (MdbxUpload) -> Unit) = run { token ->
        selectionPending = true
        var selected: MdbxUpload? = null
        try { selected = gateway.chooseAttachment(); currentCoroutineContext().ensureActive(); awaitSelectionForeground(token); selected?.let(onSelected) }
        catch (error: Throwable) { selected?.clear(); throw error }
        finally { if (token == generation) selectionPending = false }
    }
    internal suspend fun chooseContentAttachment(imageOnly: Boolean = false): MdbxUpload? {
        val token = generation; check(token)
        val expected = revision ?: return null
        if (busy || selectionPending) return null
        selectionPending = true
        val owner = currentCoroutineContext()[Job]
        contentSelectionJob = owner
        var selected: MdbxUpload? = null
        try {
            selected = gateway.chooseAttachment()
            currentCoroutineContext().ensureActive(); awaitSelectionForeground(token)
            if (imageOnly && selected != null) selected = selected.validatedMdbxImage()
            currentCoroutineContext().ensureActive(); check(token); check(expected === revision)
            return selected
        } catch (failure: Throwable) { selected?.clear(); throw failure }
        finally {
            if (contentSelectionJob === owner) contentSelectionJob = null
            if (token == generation) selectionPending = false
        }
    }
    internal suspend fun contentWalletSources(): List<com.monicapass.kmp.domain.VaultSecureItem> {
        val token = generation; check(token)
        val result = vault.getSecureItems().filter { it.canCopyLocalWallet() }
        currentCoroutineContext().ensureActive(); check(token); return result
    }
    @OptIn(kotlin.uuid.ExperimentalUuidApi::class)
    internal suspend fun copyContentWallet(source: VaultSecureItem): Pair<String, List<MdbxUpload>> {
        val token = generation; check(token)
        val localGeneration = vault.sessionGeneration
        val expected = revision ?: error("locked")
        require(vault.getSecureItems().singleOrNull { it.id == source.id } == source)
        val plan = planLocalWalletCopy(source) { kotlin.uuid.Uuid.random().toString() }
        require(plan.assets.size <= MdbxAttachmentLimits.MAX_COUNT && plan.assets.sumOf { it.source.sizeBytes } <= MdbxAttachmentLimits.MAX_BYTES)
        val uploads = mutableListOf<MdbxUpload>(); val copied = mutableListOf<VaultAttachment>()
        try {
            plan.assets.forEach { asset ->
                check(token)
                val bytes = vault.readSecureItemDetailAttachment(source, asset.source.id, localGeneration)
                val upload = MdbxUpload(asset.name, asset.source.mimeType, bytes); uploads += upload
                copied += asset.source.copy(id = asset.name, sha256Hex = com.monicapass.kmp.ui.providers.MdbxTokenContent.digest(bytes))
            }
            currentCoroutineContext().ensureActive()
            check(token); check(expected === revision && localGeneration == vault.sessionGeneration)
            require(vault.getSecureItems().singleOrNull { it.id == source.id } == source)
            return plan.completedSnapshot(copied) to uploads.toList()
        } catch (failure: Throwable) { uploads.forEach(MdbxUpload::clear); throw failure }
    }
    suspend fun readAttachment(original: MdbxDetail, attachment: MdbxAttachment): ByteArray {
        val token = generation; check(token)
        check(original === detail && attachment in original.attachments)
        val result = (native ?: error("locked")).attachment(revision ?: error("locked"), attachment)
        try { check(token); check(original === detail); return result }
        catch (error: Throwable) { result.fill(0); throw error }
    }
    fun choose(create: Boolean, onSelected: (SavedMdbxConnection) -> Unit) = run { token ->
        selectionPending = true
        try { val selected = gateway.choose(create); awaitSelectionForeground(token); selected?.let(onSelected) }
        finally { if (token == generation) selectionPending = false }
    }
    fun chooseKey(onSelected: (ByteArray) -> Unit) = run { token ->
        selectionPending = true
        var bytes: ByteArray? = null
        try { bytes = gateway.chooseKey(); awaitSelectionForeground(token); bytes?.let(onSelected) }
        catch (error: Throwable) { bytes?.fill(0); throw error }
        finally { if (token == generation) selectionPending = false }
    }
    fun connect(value: SavedMdbxConnection, password: String, key: ByteArray?, create: Boolean, glitter: Boolean, onOpened: () -> Unit) =
        connectInternal(value,password,key,create,glitter,false,onOpened)
    fun connectReadOnly(value: SavedMdbxConnection, password: String, key: ByteArray?, onOpened: () -> Unit) =
        connectInternal(value,password,key,false,false,true,onOpened)
    internal suspend fun inspect(value: SavedMdbxConnection): MdbxFormatReview? {
        val token = generation
        return try {
            gateway.inspect(value).also { check(token) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { MdbxFormatReview(MdbxFileKind.UNSUPPORTED) }
    }
    internal fun connectUpgradedCopy(value: SavedMdbxConnection, review: MdbxFormatReview, password: String, key: ByteArray?, onOpened: () -> Unit) =
        connectInternal(value, password, key, false, false, false, onOpened, review)

    private fun connectInternal(source: SavedMdbxConnection, password: String, key: ByteArray?, create: Boolean, glitter: Boolean,
        reader: Boolean, onOpened: () -> Unit, upgrade: MdbxFormatReview? = null) {
        if (busy || !foreground || !vault.isUnlocked) return
        lock()
        val keyCopy = key?.copyOf()
        run { token ->
            val vaultGeneration = vault.sessionGeneration
            try {
                val value = if (upgrade == null) source else {
                    check(upgrade.needsUpgrade && source.remoteSync?.bootstrapDigest == null)
                    val savedSource = vault.getProviderConnections().localMdbx.singleOrNull { it.location == source.location }
                    check(token)
                    val reviewed = savedSource ?: source
                    val copy = gateway.upgradeCopy(reviewed, upgrade, password, keyCopy)
                    check(token)
                    check(copy.location != source.location && copy.remoteSync == null && copy.sourceIdentity == null)
                    copy
                }
                val session = gateway.session(value.location)
                native = session
                value.remoteSync?.bootstrapDigest?.let { session.checkDownloadedBootstrap(it); check(token) }
                val known = vault.getProviderConnections().localMdbx.singleOrNull { it.location == value.location }; check(token)
                if (known != null && (upgrade != null || value.remoteSync?.bootstrapDigest != null)) throw MdbxWorkspaceException(MdbxProblem.CHANGED)
                val opened = if (reader) session.openRecoveryReader(password,keyCopy) else session.open(password, keyCopy, create, glitter); check(token)
                val actualIdentity = session.sourceIdentity(); check(token)
                val expectedIdentity = known?.sourceIdentity ?: value.sourceIdentity
                if (expectedIdentity != null && expectedIdentity != actualIdentity) throw MdbxWorkspaceException(MdbxProblem.CHANGED)
                val initialBinding = if (known != null) known.remoteSync else value.remoteSync
                val boundConnection = value.copy(sourceIdentity = actualIdentity, remoteSync = initialBinding?.copy(bootstrapDigest = null))
                if (session.readOnlyRecovery) {
                    check(upgrade == null && !create && initialBinding?.bootstrapDigest == null)
                    val page = session.folders(expected = opened); check(token)
                    // Do not register connections, acknowledge journals, start sync or transfer anything.
                    explicitlyReadOnly = reader; recoveryBlocked = true; connection = known ?: boundConnection
                    revision = page.revision; folders = page.items; folderCursor = page.cursor
                    onOpened()
                    return@run
                }
                val pending = try { session.pendingOperations() } catch (failure: MdbxWorkspaceException) {
                    if (failure.problem != MdbxProblem.RECOVERY) throw failure
                    recoveryBlocked = true; problem = MdbxProblem.RECOVERY; emptyList()
                }
                check(token)
                if (initialBinding?.bootstrapDigest != null) {
                    check(pending.isEmpty() && !recoveryBlocked)
                    val connections = vault.getProviderConnections()
                    check(token)
                    val drive = connections.oneDrive(initialBinding.webDavId)
                    if (drive != null) session.synchronizeOneDrive(cloud.drive(drive), initialBinding.path, registrationOnly = true)
                    else session.registerDownloadedRemote(connections.webDav.single { it.id == initialBinding.webDavId }, initialBinding.path)
                    check(token)
                }
                val page = session.folders(expected = opened); check(token)
                val current = vault.getProviderConnections()
                if (current.localMdbx.singleOrNull { it.location == value.location } != known) throw MdbxWorkspaceException(MdbxProblem.CHANGED)
                val list = current.localMdbx.filterNot { it.location == value.location } + boundConnection
                val next = current.copy(localMdbx = list)
                val committed = vault.saveProviderConnections(next, vaultGeneration, expected = current); check(token); onConnections(committed)
                upgradedFrom = source.location.takeIf { upgrade != null }
                saved = list; connection = boundConnection; revision = page.revision; folders = page.items; folderCursor = page.cursor
                pendingOperations = pending
                passkeyIntent = vault.mdbxPasskeyTransfer(); treeIntent = vault.pendingMdbxTree(); check(token)
                tokenStacks = committed.mdbxTokenStacks.filter { it.source == value.location }
                remoteAccounts = committed.targets()
                onOpened()
                if (initialBinding?.bootstrapDigest != null) scheduleRemote(0, force = true) else scheduleRemote(750)
            } catch (error: Throwable) { if (token == generation) native?.lock(); throw error }
            finally { keyCopy?.fill(0) }
        }
    }
    fun select(value: MdbxFolder) {
        if (value.deleted || value !in folders || busy) return
        run { token ->
            val page = native!!.items(value.id, revision!!, deleted = trash); check(token)
            folder = value; items = page.items; cursor = page.cursor; detail = null; query = ""
        }
    }
    fun back() {
        if (busy) return
        if (tokenSelection.isNotEmpty()) { clearTokenSelection(); return }
        if (tokenCollection) { closeTokenCollection(); return }
        val parent = folder?.id?.let { MdbxFolderIndex(folders).parent(it) }
        if (parent == null) root() else select(parent)
    }
    fun root() { if (!busy) { folder = null; detail = null; items = emptyList(); cursor = null; query = ""; trash = false } }
    fun refresh() = run { token ->
        if (identityRecovery) { reload(token); return@run }
        // Refresh only reconciles already-known results; it never retries a save.
        val committed = pendingOperations.firstOrNull { it.status == "COMMITTED" } ?: committedRefreshPending
        if (committed != null) { committedInAction = true; lastCommittedOperation = committed }
        pendingOperations = native!!.pendingOperations(); check(token)
        reload(token)
        if (pendingOperations.isEmpty()) scheduleRemote(300)
    }
    fun toggleTrash() { if (!busy && unlocked) { clearSearchResults(); trash = !trash; detail = null; refresh() } }
    fun more() = run { token ->
        val session = native ?: return@run
        if (tokenCollection) { clearTokenSelection(); loadTokenPage(token, append = true); return@run }
        if (searching) return@run
        if (nativeSearchItems != null) { scheduleNativeSearch(append = true); return@run }
        if (folder == null) {
            val next = folderCursor ?: return@run
            val page = session.folders(next, revision, trash); check(token)
            folders = (folders + page.items).distinctBy { it.id }; folderCursor = page.cursor
        } else {
            val next = cursor ?: return@run
            val page = session.items(folder!!.id, revision!!, next, trash); check(token)
            items = (items + page.items).distinctBy { it.id }; cursor = page.cursor
        }
    }
    fun reveal(value: MdbxItem) {
        if (value !in visibleItems || busy || !value.knownSchema()) return
        run { token -> val result = native!!.reveal(value.id, revision!!); check(token); detail = result }
    }
    internal class FolderReview(val folder: MdbxFolder, val action: MdbxFolderAction, val options: List<MdbxFolder>,
        val revision: MdbxRevision, val generation: Long)
    internal var folderReview by mutableStateOf<FolderReview?>(null); private set
    internal fun dismissFolderReview() { if (!busy) folderReview = null }
    internal fun reviewFolder(target: MdbxFolder, action: MdbxFolderAction) {
        val expected = revision ?: return
        if (!canWrite || !target.writeAllowed || target !in folders || target.deleted != (action == MdbxFolderAction.RESTORE)) return
        run { token ->
            val options = mutableListOf<MdbxFolder>(); val cursors = mutableSetOf<String>(); var next: String? = null
            if (action == MdbxFolderAction.MOVE || action == MdbxFolderAction.RESTORE) do {
                val page = native!!.folders(next, expected, false); check(token)
                options += page.items; next = page.cursor
                if (options.size > 4096 || next != null && (page.items.isEmpty() || !cursors.add(next)))
                    throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
            } while (next != null)
            val byId = options.associateBy { it.id }
            if (byId.size != options.size) throw MdbxWorkspaceException(MdbxProblem.CHANGED)
            // Never make an orphan, cycle or descendant a write destination.
            val eligible = options.filter { item ->
                var at: String? = item.id; val seen = mutableSetOf(target.id)
                while (at != null) {
                    if (!seen.add(at)) return@filter false
                    at = (byId[at] ?: return@filter false).parentId
                }
                !item.deleted && item.writeAllowed
            }
            folderReview = FolderReview(target, action, eligible, expected, token)
        }
    }
    internal fun confirmFolder(review: FolderReview, name: String, parent: String?) {
        if (folderReview !== review || !canWrite || busy || review.generation != generation || revision !== review.revision || review.folder !in folders) return
        if (review.action == MdbxFolderAction.SAVE && (name.isBlank() || name.length > 512)) return
        if (parent != null && review.options.none { it.id == parent }) return
        val item = review.folder
        change(MdbxChange.Folder(item.id, name, parent, review.action)) { folderReview = null }
    }
    internal var treeIntent by mutableStateOf<MdbxTreeIntent?>(null); private set
    internal var treeReview by mutableStateOf<MdbxTreeIntent?>(null); private set
    private var treePeer: MdbxWorkspaceSession? = null
    private var treePeerRevision: MdbxRevision? = null
    private fun closeTreePeer() { treePeer?.lock(); treePeer = null; treePeerRevision = null; treeReview = null }
    internal fun closeTreeReview() { if (!busy) closeTreePeer() }
    @OptIn(kotlin.uuid.ExperimentalUuidApi::class)
    internal fun prepareTree(target: SavedMdbxConnection, password: String, key: ByteArray?, move: Boolean) {
        val selected = connection ?: return
        val source = native ?: return; val from = revision ?: return
        val pending = treeIntent; val root = folder
        if (busy || !canWrite || target !in saved || target.location == selected.location ||
            pending == null && (root == null || root.deleted || trash || pendingOperations.isNotEmpty()) ||
            pending != null && (pending.source != selected.location || pending.target != target.location)) return
        run { token ->
            closeTreePeer()
            val peer = gateway.session(target.location); treePeer = peer
            val keyCopy = key?.copyOf()
            try {
                val to = peer.open(password, keyCopy, false, false); check(token)
                val identity = requireNotNull(peer.sourceIdentity()); check(token)
                require(target.sourceIdentity == identity && from.vaultIdentity != null && to.vaultIdentity != null &&
                    from.vaultIdentity != to.vaultIdentity && treePeer === peer)
                val plan = pending ?: kotlin.run {
                    check(peer.pendingOperations().isEmpty())
                    val directory = requireNotNull(root)
                    val info = source.treeInfo(from, directory.id, move); check(token)
                    peer.checkTreeDestination(to, directory.id, info.policy); check(token)
                    MdbxTreeIntent(selected.location, requireNotNull(source.sourceIdentity()), requireNotNull(from.frontierProof),
                        target.location, identity, requireNotNull(to.frontierProof), directory.id, directory.title, move, info,
                        kotlin.uuid.Uuid.random().toString(), kotlin.uuid.Uuid.random().toString())
                }
                require(plan.sourceIdentity == source.sourceIdentity() && plan.targetIdentity == identity)
                check(token); treePeerRevision = to; treeReview = plan
            } catch (error: Throwable) { if (treePeer === peer) closeTreePeer() else peer.lock(); throw error }
            finally { keyCopy?.fill(0) }
        }
    }
    internal fun confirmTree(plan: MdbxTreeIntent) {
        if (treeReview !== plan || busy || treeIntent != null && treeIntent != plan) return
        val source = native ?: return; val peer = treePeer ?: return
        val from = revision ?: return; val to = treePeerRevision ?: return
        run { token ->
            val gen = vault.sessionGeneration
            suspend fun guard() {
                check(token); check(native === source && treePeer === peer && plan.sourceIdentity == source.sourceIdentity() &&
                    plan.targetIdentity == peer.sourceIdentity()); check(token)
            }
            suspend fun ack(session: MdbxWorkspaceSession, id: String) {
                session.pendingOperations().singleOrNull { it.id == id && it.status == "COMMITTED" }?.let {
                    session.acknowledgeOperation(it); check(token)
                }
            }
            try {
                guard()
                if (treeIntent == null) {
                    check(plan.sourceFrontier == from.frontierProof && plan.targetFrontier == to.frontierProof)
                    vault.updateMdbxTree(null, plan, gen); check(token); treeIntent = plan
                }
                check(vault.pendingMdbxTree() == plan)
                var destRevision = to
                if (!peer.treeReceipt(to, plan.installId)) {
                    check(plan.sourceFrontier == from.frontierProof && plan.targetFrontier == to.frontierProof &&
                        source.pendingOperations().isEmpty() && peer.pendingOperations().isEmpty())
                    require(source.treeInfo(from, plan.root, plan.move) == plan.info); guard()
                    val installed = peer.installTree(to, source, from, plan); check(token)
                    destRevision = installed.revision
                    check(peer.treeReceipt(destRevision, plan.installId))
                }
                check(peer.treeInfo(destRevision, plan.root, false) == plan.info); guard()
                if (plan.move && !source.treeReceipt(from, plan.retireId)) {
                    check(plan.sourceFrontier == from.frontierProof && source.pendingOperations().isEmpty())
                    val result = source.retireTree(from, peer, destRevision, plan); check(token)
                    recordSaved(result, token); recoveryPath = result.recoveryPath; revision = result.revision
                    check(source.treeReceipt(result.revision, plan.retireId))
                }
                check(peer.treeInfo(destRevision, plan.root, false) == plan.info); guard()
                ack(peer, plan.installId); if (plan.move) ack(source, plan.retireId)
                vault.updateMdbxTree(plan, null, gen); check(token); treeIntent = null
                if (plan.move) { folder = null; items = emptyList(); query = ""; trash = false }
                pendingOperations = source.pendingOperations(); reload(token)
            } finally { closeTreePeer() }
        }
    }
    internal fun changeFilterFolder(source: com.monicapass.kmp.providers.NativeLoginSource, id: String?, name: String,
        parent: String?, action: MdbxFolderAction, onSaved: () -> Unit) {
        if (busy || !source.current() || source.id != connection?.location || !canWrite ||
            id == null && !canCreate || action == MdbxFolderAction.SAVE && (name.isBlank() || name.length > 512)) return
        change(MdbxChange.Folder(id, name, parent, action), onSaved)
    }

    fun saveFolder(name: String, onSaved: () -> Unit) {
        if (trash || !canCreate || name.isBlank() || name.length > 512) return
        change(MdbxChange.Folder(title = name, parent = folder?.id), onSaved)
    }
    internal class LoginProject(val group: String, val expected: MdbxRevision, val selected: MdbxDetail, val rows: List<MdbxDetail>)
    internal var loginProject by mutableStateOf<LoginProject?>(null); private set
    internal fun editProject(selected: MdbxDetail) {
        if (selected !== detail || !canWrite || !selected.item.writeAllowed || trash) return
        val group = MdbxLoginPayload.groupId(selected) ?: return
        run { token ->
            val expected = revision ?: return@run
            val rows = native!!.readLoginProject(expected, group); check(token)
            if (detail !== selected || rows.none { it.item == selected.item && it.payload == selected.payload }) throw MdbxWorkspaceException(MdbxProblem.CHANGED)
            loginProject = LoginProject(group, expected, selected, rows)
        }
    }
    internal fun closeLoginProject() { if (!busy) loginProject = null }
    internal fun saveProject(review: LoginProject, edited: List<MdbxLoginDraft>) {
        if (loginProject !== review || review.expected !== revision || review.selected !== detail || !canWrite || trash) return
        run { token ->
            val result = native!!.saveLoginProject(review.expected, review.group, review.rows, edited); check(token)
            loginProject = null; detail = null; revision = result.revision
            if (!result.noOp) { recordSaved(result, token); recoveryPath = result.recoveryPath; acknowledgeSaved(result, token) }
            history = null; reload(token)
        }
    }
    fun saveLogin(draft: MdbxLoginDraft, original: MdbxDetail?, uploads: List<MdbxUpload> = emptyList(), removed: Set<String> = emptySet(), onSaved: () -> Unit) {
        val target = original?.item?.folderId ?: folder?.id ?: return
        if (trash || !canWrite || original != null && original !== detail) return
        val payload = try { require(original == null || MdbxLoginPayload.groupId(original) == null); MdbxLoginPayload.encode(original, draft) } catch (_: Exception) { problem = MdbxProblem.UNSUPPORTED; return }
        change(MdbxChange.Entry(original?.item?.id, target, "login", draft.title, payload, uploads, removed), onSaved)
    }
    internal fun saveSecureFields(original: MdbxDetail, title: String, edited: Map<String, String>, uploads: List<MdbxUpload>,
        removed: Set<String>, create: Boolean, onSaved: () -> Unit) {
        if (trash || !canWrite || removed.isNotEmpty()) return
        if (create) {
            if (!canCreate || original.item.id.isNotEmpty() || detail != null || folder?.id != original.item.folderId ||
                original.item.type !in MdbxSecureFields.supportedTypes) return
        } else if (original !== detail) return
        val payload = try { requireNotNull(MdbxSecureFields.read(original)).encode(edited) }
            catch (_: Exception) { problem = MdbxProblem.UNSUPPORTED; return }
        change(MdbxChange.Entry(if (create) null else original.item.id, original.item.folderId, original.item.type, title, payload, uploads), onSaved)
    }
    fun saveApiToken(original: MdbxDetail?, title: String, payload: String, metadata: String, favorite: Boolean,
        uploads: List<MdbxUpload> = emptyList(), removed: Set<String> = emptySet(), onSaved: () -> Unit) {
        val target = original?.item?.folderId ?: folder?.id ?: return
        if (trash || original != null && (original !== detail || original.item.type != "api-token" || original.item.schema != 1u ||
                MdbxApiTokenPayload.decode(original.payload) == null || original.tokenMetadata == null)) return
        val token = MdbxApiTokenPayload.text(MdbxApiTokenPayload.decode(payload), "token")
        if (!MdbxApiTokenPayload.isValidStorageName(title) || !MdbxApiTokenPayload.isValidForStorage(payload) ||
            !MdbxApiTokenMetadata.valid(metadata) || token.length >= 16 && title.contains(token)) { problem = MdbxProblem.UNSUPPORTED; return }
        change(MdbxChange.Entry(original?.item?.id, target, "api-token", title, payload, uploads, removed,
            MdbxTokenMetadata(metadata, favorite)), onSaved)
    }
    fun trashItem(item: MdbxItem, onSaved: () -> Unit) {
        if (item !in visibleItems || !item.knownSchema() || !item.writeAllowed || !canWrite) return
        change(MdbxChange.Trash(item, trash), onSaved)
    }
    internal fun manageSelectedRecord(original: MdbxDetail, destination: MdbxFolder?, onSaved: () -> Unit) {
        if (busy || !canWrite || trash || original !== detail || original.item.deleted || !original.item.writeAllowed || !original.item.knownSchema()) return
        val operation = if (destination == null) MdbxChange.Trash(original.item, restore = false) else {
            if (destination !in folders || !destination.writeAllowed || destination.deleted || destination.id == original.item.folderId) return
            MdbxChange.Move(original.item, destination.id)
        }
        change(operation, onSaved)
    }
    private fun change(value: MdbxChange, onSaved: () -> Unit) = run { token ->
        if (!canWrite || value is MdbxChange.Entry && value.id != null && detail?.item?.writeAllowed == false) return@run
        val result = native!!.write(revision!!, value); check(token)
        recordSaved(result, token)
        history = null; historyCursor = null; revision = result.revision; recoveryPath = result.recoveryPath; detail = null
        onSaved(); acknowledgeSaved(result, token)
        reload(token); check(token)
    }
    private suspend fun reload(token: Long) {
        newActionAllowed = false
        clearSearchResults()
        clearTokenSelection()
        // A refresh establishes a new observation. A restore must be reviewed against it again.
        snapshotPreview = null; snapshotReviewRevision = null
        val session = native ?: return
        folderReview = null
        val page = session.folders(deleted = folder == null && trash && !tokenCollection); check(token)
        folders = page.items; folderCursor = page.cursor; revision = page.revision
        val selectedId = folder?.id
        val seen = mutableSetOf<String>()
        while (folderCursor != null && (tokenCollection || selectedId != null && folders.none { it.id == selectedId })) {
            val next = folderCursor!!
            if (!seen.add(next) || folders.size >= 2048) throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
            val more = session.folders(next, revision); check(token)
            if (more.items.isEmpty()) throw MdbxWorkspaceException(MdbxProblem.CHANGED)
            folders = (folders + more.items).distinctBy { it.id }; folderCursor = more.cursor
            if (folders.size > 2048) throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
        }
        folder = folders.firstOrNull { it.id == selectedId }
        if (tokenCollection) {
            tokenFolders = tokenFolder?.let { target -> folders.filter { it.id == target.id } } ?: folders
            tokenFolderIndex = 0; cursor = null; items = emptyList(); detail = null; tokenPageCursors.clear()
            loadTokenPage(token, append = false)
            committedRefreshPending = null
            return
        }
        if (selectedId != null && folder == null) { items = emptyList(); cursor = null }
        val currentFolder = folder
        if (currentFolder != null) {
            val entries = session.items(currentFolder.id, page.revision, deleted = trash); check(token)
            items = entries.items; cursor = entries.cursor
        }
        scheduleNativeSearch()
        detail = null
        committedRefreshPending = null
    }
    private suspend fun loadTokenPage(token: Long, append: Boolean) {
        val seen = mutableSetOf<String>()
        while (tokenFolderIndex < tokenFolders.size) {
            val target = tokenFolders[tokenFolderIndex]
            val key = target.id + ":" + cursor.orEmpty()
            if (!seen.add(key) || !tokenPageCursors.add(key)) throw MdbxWorkspaceException(MdbxProblem.CHANGED)
            val page = native!!.apiTokens(target.id, revision!!, cursor, trash); check(token)
            if (page.cursor != null && (page.items.isEmpty() || page.cursor == cursor)) throw MdbxWorkspaceException(MdbxProblem.CHANGED)
            cursor = page.cursor
            if (cursor == null) tokenFolderIndex++
            if (page.items.isNotEmpty()) {
                val next = if (append) (items + page.items).distinctBy { it.id } else page.items
                if (next.size > 4096) throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
                items = next; return
            }
        }
        if (!append) items = emptyList()
    }
    private fun check(token: Long) { check(token == generation && vault.isUnlocked && foreground) }
    private fun run(action: suspend (Long) -> Unit) {
        if (busy || !vault.isUnlocked || !foreground) return
        val token = generation; busy = true; problem = null; committedInAction = false
        job = scope.launch {
            try { check(token); action(token) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { if (token == generation) handleFailure(error) }
            finally { if (token == generation) { busy = false; job = null } }
        }
    }

    // The provider owns the coroutine, but MDBX must still serialize sync, receipts and lock cancellation.
    internal suspend fun withTransfer(action: suspend () -> Unit) {
        val token = generation
        check(token)
        check(!busy)
        busy = true
        job = currentCoroutineContext().job
        problem = null
        committedInAction = false
        try {
            action()
        } catch (error: MdbxWorkspaceException) {
            if (token == generation) handleFailure(error)
            throw error
        } finally {
            if (token == generation) { busy = false; job = null }
        }
    }

    private fun handleFailure(error: Exception) {
        newActionAllowed = false
        val reason = (error as? MdbxWorkspaceException)?.problem ?: MdbxProblem.FAILED
        if (reason == MdbxProblem.UNCERTAIN || reason == MdbxProblem.LOCKED) lock()
        if (reason == MdbxProblem.CHANGED) {
            snapshotPreview = null
            snapshotReviewRevision = null
            clearSearchResults()
            clearTokenSelection()
        }
        if (reason == MdbxProblem.RECOVERY) recoveryBlocked = true
        problem = if (committedInAction && reason != MdbxProblem.LOCKED) MdbxProblem.SAVED_REFRESH else reason
    }
}
