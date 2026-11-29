package com.monicapass.kmp.presentation

import androidx.compose.runtime.*
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.vault.SecureVaultService
import com.monicapass.kmp.domain.*
import kotlinx.serialization.json.*
import kotlinx.coroutines.*

class MdbxTokenReview internal constructor(internal val revision: MdbxRevision, internal val observation: Long,
    val targets: List<MdbxItem>, val restore: Boolean, val moving: Boolean = false)

class MdbxWorkspaceState(private val vault: SecureVaultService, private val scope: CoroutineScope, private val gateway: MdbxWorkspaceGateway,
    private val onLocalChanged: suspend () -> Unit = {},
    private val onConnections: (com.monicapass.kmp.providers.ProviderConnections) -> Unit = {}) {
    val available get() = gateway.available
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
    val canWrite get() = unlocked && !recoveryBlocked && pendingOperations.none { !it.reviewed && it.status == "UNKNOWN" }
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
        }
    }

    private fun recordSaved(result: MdbxWriteResult, token: Long) {
        check(token)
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
    var query: String
        get() = searchQuery
        set(value) { searchQuery = value.take(256); clearTokenSelection() }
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
    val selectedTokens get() = visibleTokens.filter { it.id in tokenSelection }
    fun clearTokenSelection() { tokenSelection = emptySet(); tokenReview = null; tokenObservation++ }
    fun toggleToken(value: MdbxItem) {
        if (!tokenCollection || busy || value !in visibleTokens) return
        tokenReview = null; tokenObservation++
        tokenSelection = if (value.id in tokenSelection) tokenSelection - value.id
            else if (tokenSelection.size < 32) tokenSelection + value.id else tokenSelection
    }
    fun selectAllTokens() {
        if (!tokenCollection || busy) return
        tokenReview = null; tokenObservation++; tokenSelection = visibleTokens.take(32).map { it.id }.toSet()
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
        if (!tokenReviewCurrent(value) || !value.moving || trash || destination !in folders ||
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
        value.observation == tokenObservation && value.targets == selectedTokens && value.restore == trash && unlocked && foreground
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
        if (busy || trash || targets.isEmpty()) return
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
    fun closeTokenCollection() {
        if (busy) return
        tokenCollection = false; tokenFolder = null; clearTokenSelection(); items = emptyList(); cursor = null; query = ""
        refresh()
    }
    private var native: MdbxWorkspaceSession? = null
    private var revision: MdbxRevision? = null
    private var cursor: String? = null
    private var folderCursor: String? = null
    val hasMore get() = if (tokenCollection) tokenFolderIndex < tokenFolders.size else if (folder == null) folderCursor != null else cursor != null
    private var generation = 0L
    private var foreground = true
    private var retainedSelectionGeneration: Long? = null
    private var retainedForSteam = false
    fun retainForSteam() { if (unlocked && !busy) { retainedForSteam = true; visible = false } }
    fun releaseView() { if (!retainedForSteam) lock() }
    fun finishSteam() { if (retainedForSteam) lock() }
    fun updateForeground(value: Boolean, retainOwnedSelection: Boolean = false) {
        val wasForeground = foreground
        foreground = value
        if (value) { retainedSelectionGeneration = null; return }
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
        visible = true
        run { token -> val value = vault.getProviderConnections().localMdbx; check(token); saved = value }
    }
    fun lock(clearSaved: Boolean = false) {
        retainedForSteam = false
        retainedSelectionGeneration = null
        generation++; contentSelectionJob?.cancel(); contentSelectionJob = null; job?.cancel(); job = null; native?.lock(); native = null
        clearTokenSelection(); tokenCollection = false; tokenFolder = null; tokenStacks = emptyList(); tokenFolders = emptyList(); tokenFolderIndex = 0
        snapshots = null; snapshotPreview = null; snapshotReviewRevision = null; snapshotCursor = null
        revision = null; folders = emptyList(); items = emptyList(); folder = null; detail = null
        exportedBackup = null; lastCommittedOperation = null; committedRefreshPending = null; pendingOperations = emptyList(); recoveryBlocked = false; newActionAllowed = false
        connection = null; localSteamSources = null; copiedSteam = false; history = null; historyCursor = null; cursor = null; folderCursor = null; query = ""; busy = false; selectionPending = false; recoveryPath = null; trash = false
        if (clearSaved) { saved = emptyList(); visible = false }
    }
    fun hide() { lock(); visible = false }
    fun closeDetail() { detail = null }
    fun closeSteamCopy() { localSteamSources = null }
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
    fun connect(value: SavedMdbxConnection, password: String, key: ByteArray?, create: Boolean, glitter: Boolean, onOpened: () -> Unit) {
        if (busy) return
        lock()
        val keyCopy = key?.copyOf()
        run { token ->
            val vaultGeneration = vault.sessionGeneration
            val session = gateway.session(value.location)
            native = session
            try {
                val opened = session.open(password, keyCopy, create, glitter); check(token)
                val actualIdentity = session.sourceIdentity(); check(token)
                val expectedIdentity = value.sourceIdentity ?: saved.firstOrNull { it.location == value.location }?.sourceIdentity
                if (expectedIdentity != null && expectedIdentity != actualIdentity) throw MdbxWorkspaceException(MdbxProblem.CHANGED)
                val boundConnection = value.copy(sourceIdentity = actualIdentity)
                val pending = try { session.pendingOperations() } catch (failure: MdbxWorkspaceException) {
                    if (failure.problem != MdbxProblem.RECOVERY) throw failure
                    recoveryBlocked = true; problem = MdbxProblem.RECOVERY; emptyList()
                }
                check(token)
                val page = session.folders(expected = opened); check(token)
                val current = vault.getProviderConnections()
                val list = current.localMdbx.filterNot { it.location == value.location } + boundConnection
                val next = current.copy(localMdbx = list)
                val committed = vault.saveProviderConnections(next, vaultGeneration, expected = current); check(token); onConnections(committed)
                saved = list; connection = boundConnection; revision = page.revision; folders = page.items; folderCursor = page.cursor
                pendingOperations = pending
                tokenStacks = committed.mdbxTokenStacks.filter { it.source == value.location }
                onOpened()
            } catch (error: Throwable) { session.lock(); throw error }
            finally { keyCopy?.fill(0) }
        }
    }
    fun select(value: MdbxFolder) {
        if (value !in folders || busy) return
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
        // Refresh only reconciles already-known results; it never retries a save.
        val committed = pendingOperations.firstOrNull { it.status == "COMMITTED" } ?: committedRefreshPending
        if (committed != null) { committedInAction = true; lastCommittedOperation = committed }
        pendingOperations = native!!.pendingOperations(); check(token)
        reload(token)
    }
    fun toggleTrash() { if (!busy && unlocked) { trash = !trash; detail = null; refresh() } }
    fun more() = run { token ->
        val session = native ?: return@run
        if (tokenCollection) { clearTokenSelection(); loadTokenPage(token, append = true); return@run }
        if (folder == null) {
            val next = folderCursor ?: return@run
            val page = session.folders(next, revision, false); check(token)
            folders = (folders + page.items).distinctBy { it.id }; folderCursor = page.cursor
        } else {
            val next = cursor ?: return@run
            val page = session.items(folder!!.id, revision!!, next, trash); check(token)
            items = (items + page.items).distinctBy { it.id }; cursor = page.cursor
        }
    }
    fun reveal(value: MdbxItem) {
        if (value !in items || busy) return
        run { token -> val result = native!!.reveal(value.id, revision!!); check(token); detail = result }
    }
    fun saveFolder(name: String, onSaved: () -> Unit) = change(MdbxChange.Folder(title = name, parent = folder?.id), onSaved)
    fun saveLogin(draft: MdbxLoginDraft, original: MdbxDetail?, uploads: List<MdbxUpload> = emptyList(), removed: Set<String> = emptySet(), onSaved: () -> Unit) {
        val target = folder ?: return
        if (original != null && original !== detail) return
        val payload = try { MdbxLoginPayload.encode(original, draft) } catch (_: Exception) { problem = MdbxProblem.UNSUPPORTED; return }
        change(MdbxChange.Entry(original?.item?.id, target.id, "login", draft.title, payload, uploads, removed), onSaved)
    }
    fun saveNative(original: MdbxDetail, title: String, payload: String, uploads: List<MdbxUpload>, removed: Set<String>, onSaved: () -> Unit) {
        if (original !== detail || original.item.schema != 1u || original.item.type == "api-token") return
        change(MdbxChange.Entry(original.item.id, original.item.folderId, original.item.type, title, payload, uploads, removed), onSaved)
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
        if (item !in items) return
        change(MdbxChange.Trash(item, trash), onSaved)
    }
    private fun change(value: MdbxChange, onSaved: () -> Unit) = run { token ->
        val result = native!!.write(revision!!, value); check(token)
        recordSaved(result, token)
        history = null; historyCursor = null; revision = result.revision; recoveryPath = result.recoveryPath; detail = null
        onSaved(); acknowledgeSaved(result, token)
        reload(token); check(token)
    }
    private suspend fun reload(token: Long) {
        newActionAllowed = false
        clearTokenSelection()
        // A refresh establishes a new observation. A restore must be reviewed against it again.
        snapshotPreview = null; snapshotReviewRevision = null
        val session = native ?: return
        val page = session.folders(); check(token)
        folders = page.items; folderCursor = page.cursor; revision = page.revision
        if (tokenCollection) {
            val seen = mutableSetOf<String>()
            while (folderCursor != null) {
                val next = folderCursor!!
                if (!seen.add(next) || folders.size >= 2048) throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
                val more = session.folders(next, revision); check(token)
                if (more.items.isEmpty()) throw MdbxWorkspaceException(MdbxProblem.CHANGED)
                folders = (folders + more.items).distinctBy { it.id }; folderCursor = more.cursor
                if (folders.size > 2048) throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
            }
            tokenFolders = tokenFolder?.let { target -> folders.filter { it.id == target.id } } ?: folders
            tokenFolderIndex = 0; cursor = null; items = emptyList(); detail = null; tokenPageCursors.clear()
            loadTokenPage(token, append = false)
            committedRefreshPending = null
            return
        }
        val currentFolder = folder
        if (currentFolder != null) {
            val entries = session.items(currentFolder.id, page.revision, deleted = trash); check(token)
            items = entries.items; cursor = entries.cursor
        }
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
            catch (error: Exception) { if (token == generation) {
                newActionAllowed = false
                val reason = (error as? MdbxWorkspaceException)?.problem ?: MdbxProblem.FAILED
                if (reason == MdbxProblem.UNCERTAIN || reason == MdbxProblem.LOCKED) lock()
                if (reason == MdbxProblem.CHANGED) { snapshotPreview = null; snapshotReviewRevision = null; clearTokenSelection() }
                if (reason == MdbxProblem.RECOVERY) recoveryBlocked = true
                problem = if (committedInAction && reason != MdbxProblem.LOCKED) MdbxProblem.SAVED_REFRESH else reason
            } }
            finally { if (token == generation) { busy = false; job = null } }
        }
    }
}
