package com.monicapass.kmp.presentation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.providers.mdbx.MdbxAttachmentLimits
import com.monicapass.kmp.providers.mdbx.knownMdbxType
import com.monicapass.kmp.providers.mdbx.displayNameIn
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.providers.webdav.*
import com.monicapass.kmp.send.BitwardenTwoFactorChallenge
import com.monicapass.kmp.vault.ImportTarget
import com.monicapass.kmp.vault.SecureVaultService
import com.monicapass.kmp.vault.VaultRestoreResult
import com.monicapass.kmp.vault.blocksVaultRestore
import com.monicapass.kmp.vault.VaultSyncReview
import com.monicapass.kmp.vault.VaultDedupReview
import com.monicapass.kmp.vault.VaultMaintenanceRecovery
import com.monicapass.kmp.vault.VaultRecoveryReview
import kotlinx.coroutines.*

enum class ProviderPage { CONNECTIONS, KEEPASS, WEBDAV, BITWARDEN }
internal enum class SettingsConnections { ALL, MDBX, KEEPASS, BITWARDEN, WEBDAV }
enum class NewConnection { KEEPASS, BITWARDEN }
enum class ProviderProblem { FAILED, AUTHENTICATION, CONFLICT, UNCERTAIN, READ_ONLY, CERTIFICATE, UNSUPPORTED, LOCAL_SAVE, BACKUP, KDBX_RESOURCE_LIMIT, KDBX_INVALID_FORMAT }

internal enum class BitwardenSyncStage { UPLOAD, REFRESH, CACHE }
internal data class BitwardenSyncIssue(val stage: BitwardenSyncStage, val cause: BitwardenVaultError?) {
    val retryable get() = stage == BitwardenSyncStage.REFRESH &&
        (cause == BitwardenVaultError.NETWORK || cause == BitwardenVaultError.INVALID_RESPONSE)
}

private fun BitwardenVaultError.problem() = when (this) {
    BitwardenVaultError.CONFLICT -> ProviderProblem.CONFLICT
    BitwardenVaultError.UNKNOWN_WRITE_RESULT -> ProviderProblem.UNCERTAIN
    BitwardenVaultError.AUTHENTICATION, BitwardenVaultError.IDENTITY_MISMATCH -> ProviderProblem.AUTHENTICATION
    BitwardenVaultError.READ_ONLY -> ProviderProblem.READ_ONLY
    BitwardenVaultError.UNSUPPORTED -> ProviderProblem.UNSUPPORTED
    else -> ProviderProblem.FAILED
}

private data class KeePassSteamReview(val detail: NativeKeePassEntryDetail, val revision: String,
    val payload: SteamMaFilePayload, val baseline: List<com.monicapass.kmp.domain.VaultSecureItem>, val generation: Long)

private class NativeSteamCachePublication(val session: Long, val navigation: Long)
internal class RemoteBackupReview(val entry: WebDavEntry, val target: ImportTarget, val revision: WebDavRevision)

private class NativeSteamWriteOwner(val session: Long, val navigation: Long, val key: String,
    val before: BitwardenVaultView, val job: Job)

/** One operation at a time; late results may never repopulate a locked or replaced workspace. */
class ProviderWorkspaceState(
    private val vault: SecureVaultService,
    private val scope: CoroutineScope,
    private val files: ExchangeFileGateway,
    private val local: LocalKeePassGateway = UnavailableLocalKeePassGateway,
    private val bitwarden: BitwardenVaultService = UnavailableBitwardenVaultService,
    private val webDavFactory: (WebDavAccount) -> WebDavClient = ::createWebDavClient,
    private val keepassFactory: (KeePassSource) -> NativeKeePassSession = ::createNativeKeePassSession,
    private val onVaultRestored: () -> Unit = {},
    private val backupPayloads: com.monicapass.kmp.providers.backup.BackupPayloadStore = com.monicapass.kmp.providers.backup.UnavailableBackupPayloadStore,
    private val backupClock: () -> Long = { 0L },
    private val onLocalChanged: suspend () -> Unit = {},
    mdbxGateway: com.monicapass.kmp.providers.mdbx.MdbxWorkspaceGateway = com.monicapass.kmp.providers.mdbx.UnavailableMdbxWorkspaceGateway,
    cloudGateway: com.monicapass.kmp.providers.cloud.CloudGateway = com.monicapass.kmp.providers.cloud.UnavailableCloudGateway,
    folderBackupGateway: com.monicapass.kmp.providers.backup.FolderBackupGateway = com.monicapass.kmp.providers.backup.NoFolderBackupGateway,
) {
    val cloud = CloudWorkspaceState(vault, scope, cloudGateway, files, backupPayloads, backupClock, keepassFactory,
        onNativeOpened = { file, native, workspace ->
            if (!foreground || !unlocked || !vault.isUnlocked || busy) { native.lock(); throw CancellationException("Cloud workspace revoked") }
            leaveKeePass()
            revokeWorkspace(keepLocals = true)
            keepass = native; keepassWorkspace = workspace; keepassDetail = null
            activeCloudFile = file.key
            activeKey = "cloud:${file.key.identity}"; activeName = connections.cloudLibraries.singleOrNull { it.key == file.key }?.name ?: file.name; page = ProviderPage.KEEPASS
            navigationRevision++
        }, onConnectionsChanged = { connections = it })
    val mdbx = MdbxWorkspaceState(vault, scope, mdbxGateway, onLocalChanged = onLocalChanged, recovery = backupPayloads.maintenance, cloud = cloudGateway) { connections = it }
    val maintenanceAvailable get() = backupPayloads.maintenance.available
    var maintenanceVisible by mutableStateOf(false)
        private set
    var syncReview by mutableStateOf<VaultSyncReview?>(null)
        private set
    var dedupReview by mutableStateOf<VaultDedupReview?>(null)
        private set
    var recoveryReview by mutableStateOf<VaultRecoveryReview?>(null)
        private set
    var recoveryPoints by mutableStateOf<List<VaultMaintenanceRecovery>>(emptyList())
        private set
    private var syncBytes: ByteArray? = null
    private var syncPath: WebDavPath? = null
    private var maintenanceOwner = 0L
    private var maintenanceRunning = false

    fun clearMaintenance() {
        maintenanceOwner++
        if (maintenanceRunning) job?.cancel()
        syncBytes?.fill(0); syncBytes = null; syncPath = null
        syncReview = null; dedupReview = null; recoveryReview = null; recoveryPoints = emptyList(); maintenanceVisible = false
    }
    private fun maintenanceRun(action: suspend (Long) -> Unit) {
        if (busy || !maintenanceAvailable || connections.pendingWrites.isNotEmpty() || automaticBackups.busy || automaticBackups.config.pending != null) return
        val owner = maintenanceOwner
        run { token ->
            maintenanceRunning = true
            try { action(token); check(token); check(owner == maintenanceOwner) }
            finally { maintenanceRunning = false }
        }
    }
    fun openMaintenance() = maintenanceRun { token ->
        val points = vault.getMaintenanceRecovery(); check(token)
        recoveryPoints = points; maintenanceVisible = true
    }
    fun analyzeDuplicates() = maintenanceRun { token ->
        val plan = vault.previewDeduplication(); check(token)
        dedupReview = plan; recoveryReview = null
    }
    fun applyDuplicates(selected: Set<String>) {
        val plan = dedupReview ?: return
        maintenanceRun { token ->
            vault.applyDeduplication(plan, selected, backupPayloads.maintenance, backupClock()); check(token)
            dedupReview = null; recoveryPoints = vault.getMaintenanceRecovery(); check(token); onLocalChanged(); message = true
        }
    }
    fun previewRecovery(id: String) = maintenanceRun { token ->
        val plan = vault.previewMaintenanceRecovery(id, backupPayloads.maintenance); check(token)
        recoveryReview = plan; dedupReview = null
    }
    fun applyRecovery(selected: Set<String>) {
        val plan = recoveryReview ?: return
        maintenanceRun { token ->
            vault.applyMaintenanceRecovery(plan, selected, backupPayloads.maintenance); check(token)
            recoveryReview = null; recoveryPoints = vault.getMaintenanceRecovery(); check(token); onLocalChanged(); message = true
        }
    }
    fun publishSyncVersion() {
        val client = webDav ?: return
        maintenanceRun { token ->
            val bytes = vault.exportSyncVersion()
            try {
                val hash = providerSha256(bytes); check(token)
                val path = directory.child("Monica-$hash.mkv-sync")
                pendingDav(PendingWebDavWrite("create", path.value, newSha256 = hash), token); check(token)
                when (client.create(path, bytes)) {
                    is WebDavWriteResult.Written, WebDavWriteResult.Conflict -> {
                        val observed = client.read(path)
                        try { check(token); require(observed.bytes.contentEquals(bytes)) { "Published version differs" } }
                        finally { observed.bytes.fill(0) }
                        completed(token)
                    }
                    is WebDavWriteResult.Uncertain -> { problem = ProviderProblem.UNCERTAIN; message = false }
                }
                webDavEntries = client.list(directory); check(token)
            } finally { bytes.fill(0) }
        }
    }
    fun previewSync(value: WebDavEntry) {
        val client = webDav ?: return
        if (!value.name.endsWith(".mkv-sync") || value.directory) return
        maintenanceRun { token ->
            val read = client.read(value.path)
            try {
                check(token)
                val plan = vault.previewSyncVersion(read.bytes); check(token)
                syncBytes?.fill(0); syncBytes = read.bytes.copyOf(); syncPath = value.path
                syncReview = plan
            } finally { read.bytes.fill(0) }
        }
    }
    fun applySync(selected: Set<String>) {
        val plan = syncReview ?: return
        val path = syncPath ?: return
        val client = webDav ?: return
        maintenanceRun { token ->
            val read = client.read(path)
            try {
                check(token)
                require(read.bytes.contentEquals(syncBytes)) { "Remote version changed; preview again" }
                vault.applySyncVersion(read.bytes, plan, selected, backupPayloads.maintenance, backupClock()); check(token)
                syncBytes?.fill(0); syncBytes = null; syncPath = null; syncReview = null
                onLocalChanged(); message = true
            } finally { read.bytes.fill(0) }
        }
    }
    val automaticBackups = AutomaticBackupState(vault,
        com.monicapass.kmp.providers.backup.AutomaticBackupService(vault, backupPayloads, backupClock, webDavFactory), scope)
    val folderBackups = FolderBackupState(vault, com.monicapass.kmp.providers.backup.FolderBackupService(vault, folderBackupGateway, backupClock), scope, onVaultRestored)
    val activeWebDavAccount get() = webDavConnection?.account
    val available get() = local.available || bitwarden.available || mdbx.available || cloud.available
    val sendAccounts get() = if (!bitwarden.sendsAvailable) emptyList() else connections.bitwarden.filter {
        !it.account.requiresReauthentication && !it.account.requiresReconciliation && !it.account.serverDeleted &&
            it.account.securityOperationId == null && "bitwarden:${it.account.providerIdentity()}" !in connections.pendingWrites
    }
    suspend fun performSend(identity: String, command: BitwardenAccountSendCommand,
        expectedConnection: com.monicapass.kmp.send.BitwardenSendConnection? = null): BitwardenAccountSendResult {
        val token = session
        check(token)
        check(!busy) { "Account operation in progress" }
        val selected = sendAccounts.singleOrNull { it.account.providerIdentity() == identity }
            ?: throw BitwardenVaultException(BitwardenVaultError.AUTHENTICATION)
        expectedConnection?.let { selected.account.requireSendConnection(it) }
        stopBitwardenPageRefresh()
        busy = true
        try {
            val result = bitwarden.send(selected.account, selected.snapshot, command)
            check(token)
            check(result.account.providerIdentity() == identity && result.account.vaultKeyBase64 == selected.account.vaultKeyBase64)
            persist(connections.copy(bitwarden = connections.bitwarden.map {
                if (it.account.providerIdentity() == identity) it.copy(account = result.account, snapshot = result.snapshot) else it
            }), token)
            if (bitwardenView?.account?.providerIdentity() == identity) bitwardenView = bitwardenView?.copy(account = result.account)
            return result
        } finally { if (token == session) busy = false }
    }
    var visible by mutableStateOf(false)
        private set
    var page by mutableStateOf(ProviderPage.CONNECTIONS)
        private set
    private var savedConnections by mutableStateOf(ProviderConnections())
    var connections: ProviderConnections
        get() = savedConnections
        private set(value) {
            if (savedConnections != value) connectionRevision++
            savedConnections = value
            otherAccounts = otherAccounts.filterValues { it.saved in value.bitwarden && it.key !in value.pendingWrites }
        }
    var busy by mutableStateOf(false)
        private set
    internal var syncIssue by mutableStateOf<BitwardenSyncIssue?>(null)
        private set
    var problem by mutableStateOf<ProviderProblem?>(null)
        private set
    var certificate by mutableStateOf<UntrustedWebDavCertificate?>(null)
        private set
    var message by mutableStateOf(false)
        private set
    var activeName by mutableStateOf("")
        private set
    var activeKey by mutableStateOf("")
        private set
    var keepassWorkspace by mutableStateOf<NativeKeePassWorkspace?>(null)
        private set
    internal var keepassHistoryPage by mutableStateOf<KeePassHistoryPage?>(null)
        private set
    private var selectedKeePassDetail by mutableStateOf<NativeKeePassEntryDetail?>(null)
    var keepassDetail: NativeKeePassEntryDetail?
        get() = selectedKeePassDetail
        private set(value) {
            if (value == null || selectedKeePassDetail?.entry?.id != value.entry.id ||
                selectedKeePassDetail?.sourceRevision != value.sourceRevision) keepassHistoryPage = null
            selectedKeePassDetail = value
        }
    var localSteamSources by mutableStateOf<List<com.monicapass.kmp.domain.VaultSecureItem>?>(null)
        private set
    var nativeSteamCopy by mutableStateOf<NativeKeePassEntryDetail?>(null)
        private set
    val nativeSteamCopyAvailable get() = keepassDetail?.let(KeePassSteamPayload::isReadable) == true &&
        keepassWorkspace?.readOnlyReasons?.none { it == KeePassReadOnlyReason.DUPLICATE_FIELDS || it == KeePassReadOnlyReason.UNSUPPORTED_XML } == true
    private var steamReview: KeePassSteamReview? = null
    private var steamTarget: Pair<String, String>? = null
    private var steamGeneration = 0L
    private var steamCopyOwner = 0L
    private var steamRunningOwner: Long? = null
    private var currentBitwardenView by mutableStateOf<BitwardenVaultView?>(null)
    private var bitwardenLoginEpoch by mutableStateOf(0L)
    var bitwardenView: BitwardenVaultView?
        get() = currentBitwardenView
        private set(value) {
            loginInbox = null
            val previous = currentBitwardenView
            if (previous != null && previous.account.providerIdentity() != value?.account?.providerIdentity()) {
                rememberAccount(previous)
            }
            if (value != null) otherAccounts = otherAccounts - "bitwarden:${value.account.providerIdentity()}"
            currentBitwardenView = value
            bitwardenLoginEpoch++
        }
    private var otherAccounts by mutableStateOf(emptyMap<String, BitwardenListIndex>())
    private fun rememberAccount(view: BitwardenVaultView) {
        if (!com.monicapass.kmp.ui.desktop.isDesktopUi || !foreground || !unlocked || !vault.isUnlocked ||
            vaultGeneration != vault.sessionGeneration) return
        val id = view.account.providerIdentity()
        val saved = connections.bitwarden.singleOrNull { it.account.providerIdentity() == id } ?: return
        if (!connections.canSearch(saved) || !saved.matchesSearchView(view)) return
        val index = BitwardenListIndex(saved, view)
        otherAccounts = otherAccounts + (index.key to index)
    }
    private fun indexedAccount(key: String) = otherAccounts[key]?.takeIf { index ->
        foreground && unlocked && vault.isUnlocked && vaultGeneration == vault.sessionGeneration && key != activeKey &&
            key !in connections.pendingWrites && index.saved in connections.bitwarden
    }
    private fun accountLabel(account: BitwardenVaultAccount) =
        if (connections.bitwarden.count { it.account.email.equals(account.email, ignoreCase = true) } > 1)
            "${account.email} · ${account.vaultUrl}" else account.email

    private suspend fun restoreIndex(index: BitwardenListIndex, token: Long): BitwardenVaultView {
        suspend fun validate() {
            val latest = vault.getProviderConnections()
            currentCoroutineContext().ensureActive()
            check(token)
            if (indexedAccount(index.key) !== index || index.key in latest.pendingWrites || index.saved !in latest.bitwarden) {
                if (otherAccounts[index.key] === index) otherAccounts = otherAccounts - index.key
                throw BitwardenVaultException(BitwardenVaultError.CONFLICT)
            }
        }
        validate()
        val saved = index.saved
        val view = bitwarden.restoreCached(saved.account, saved.snapshot)
        validate()
        if (!saved.matchesSearchView(view)) {
            otherAccounts = otherAccounts - index.key
            throw BitwardenVaultException(BitwardenVaultError.IDENTITY_MISMATCH)
        }
        return view
    }
    private fun activateAccount(view: BitwardenVaultView, entryId: String? = null) {
        stopBitwardenPageRefresh(); stopOutboxRetry(); outbox.lock(); cancelProtectedOperation(); leaveKeePass()
        reviewReady = false
        bitwardenView = view; bitwardenDetailId = entryId
        activeKey = "bitwarden:${view.account.providerIdentity()}"; activeName = view.account.email
        navigationRevision++
        page = ProviderPage.BITWARDEN; query = ""; selectedGroup = null; trash = false
    }
    private val outbox = BitwardenOutbox(bitwarden, { connections }, ::persist, { bitwardenView }) {
        clearProtectedDetail(); bitwardenView = it
    }
    val bitwardenQueueAvailable get() = bitwarden.queuedWritesAvailable
    private var outboxRetry: Job? = null
    private var outboxDelay = 15_000L
    private fun stopOutboxRetry() { outboxRetry?.cancel(); outboxRetry = null; outboxDelay = 15_000L }

    fun queueBitwardenCipher(identity: String, draft: BitwardenVaultCipherDraft, revision: String? = null,
        closed: Boolean = false, onSaved: () -> Unit = {}) = run { token ->
        outbox.stage(identity, draft, revision, closed, token)
        message = true; onSaved()
        if (!closed) drainOutbox(token)
    }
    internal var requestedQueue by mutableStateOf<String?>(null)
        private set
    internal fun consumeQueueRequest() { requestedQueue = null }
    internal fun showBitwardenQueue(saved: SavedBitwardenConnection) {
        openBitwarden(saved, uploadPending = false) {
            if (visible && activeKey == "bitwarden:${saved.account.providerIdentity()}") requestedQueue = activeKey
        }
    }
    fun flushBitwardenQueue() = run { token -> drainOutbox(token, manual = true) }
    fun autoUploadBitwarden(enabled: Boolean) = run { token ->
        val id = bitwardenView?.account?.providerIdentity() ?: return@run
        stopOutboxRetry()
        val manual = connections.bitwardenManualUpload
        persist(connections.copy(bitwardenManualUpload = if (enabled) manual - id else manual + id), token)
        if (enabled) drainOutbox(token)
    }
    fun discardUnsentBitwarden(operationId: String) = run { token ->
        val id = bitwardenView?.account?.providerIdentity() ?: return@run
        val record = connections.bitwardenOutbox.singleOrNull { it.operationId == operationId && it.accountIdentity == id && it.wirePatch == null }
            ?: throw BitwardenVaultException(BitwardenVaultError.CONFLICT)
        persist(connections.copy(bitwardenOutbox = connections.bitwardenOutbox - record), token)
    }
    private suspend fun drainOutbox(token: Long, manual: Boolean = false) {
        val id = bitwardenView?.account?.providerIdentity() ?: return
        try {
            outbox.drain(token, manual)
            stopOutboxRetry()
        } catch (error: BitwardenVaultException) {
            check(token)
            if (id == bitwardenView?.account?.providerIdentity()) syncIssue = BitwardenSyncIssue(BitwardenSyncStage.UPLOAD, error.error)
            if (error.error == BitwardenVaultError.NETWORK && id !in connections.bitwardenManualUpload &&
                connections.bitwardenOutbox.any { it.accountIdentity == id && it.wirePatch == null }) {
                outboxRetry?.cancel()
                val wait = outboxDelay
                outboxDelay = (wait * 2).coerceAtMost(900_000L)
                outboxRetry = scope.launch {
                    delay(wait)
                    while (busy && token == session && foreground && visible) delay(1_000)
                    if (token == session && foreground && visible && page == ProviderPage.BITWARDEN &&
                        bitwardenView?.account?.providerIdentity() == id && id !in connections.bitwardenManualUpload) {
                        outboxRetry = null
                        this@ProviderWorkspaceState.run { retryToken -> drainOutbox(retryToken) }
                    }
                }
            }
            throw error
        }
    }
    var bitwardenDetailId by mutableStateOf<String?>(null)
        private set
    var protectedDetail by mutableStateOf<BitwardenVaultCipher?>(null)
        private set
    var bitwardenRefreshing by mutableStateOf(false)
        private set
    var reauthenticating by mutableStateOf(false)
        private set
    var challenge by mutableStateOf<BitwardenTwoFactorChallenge?>(null)
        private set
    var captchaSiteKey by mutableStateOf<String?>(null)
        private set
    var webDavEntries by mutableStateOf<List<WebDavEntry>>(emptyList())
        private set
    internal var selectedRemoteBackup by mutableStateOf<WebDavEntry?>(null)
        private set
    internal var remoteBackupReview by mutableStateOf<RemoteBackupReview?>(null)
        private set
    private var remoteBackupRead: Job? = null
    internal val remoteRestoreBlocked get() = connections.blocksVaultRestore ||
        automaticBackups.config.pending != null || folderBackups.config.pending != null
    internal val remoteRestoreEnabled get() = !busy && !automaticBackups.busy && !folderBackups.busy && !remoteRestoreBlocked
    var directory by mutableStateOf(WebDavPath.Root)
        private set
    var selectedGroup by mutableStateOf<String?>(null)
    var trash by mutableStateOf(false)
    var query by mutableStateOf("")
    var reviewReady by mutableStateOf(false)
        private set
    var navigationRevision by mutableStateOf(0L)
        private set
    private var activeCloudFile: com.monicapass.kmp.providers.cloud.CloudFileKey? = null
    val cloudNative get() = activeCloudFile != null
    fun reopenCloud() {
        val key = activeCloudFile ?: return
        if (busy || !foreground || !unlocked || !vault.isUnlocked) return
        val saved = connections.cloudLibraries.any { it.key == key }
        home()
        if (saved) cloud.showLibrary(key) else cloud.showFile(key)
    }
    val remoteKeePass get() = remoteKeePassPath != null
    val remotePath get() = remoteKeePassPath
    val localConnection get() = localSelection?.let { selection -> connections.localKeePass.firstOrNull { it.location == selection.location } }
    val writeFrozen get() = activeKey in connections.pendingWrites || activeKey?.startsWith("cloud:") == true && keepassWorkspace?.writable != true || bitwardenView?.account?.let { it.requiresReconciliation || it.securityOperationId != null || it.serverDeleted } == true
    val accountSecurityRecord get() = connections.pendingBitwardenAccountSecurity[activeKey]
    val accountSecurityAvailable get() = backupPayloads.available && bitwardenView?.accountSecuritySupported == true && !writeFrozen
    val accountSecurityRecoveryAvailable get() = accountSecurityRecord != null && bitwardenView?.account?.serverDeleted != true
    val accountSecurityExportAvailable get() = backupPayloads.available && (accountSecurityRecord != null || connections.bitwardenAccountSecurityHistory[activeKey]?.isNotEmpty() == true)
    private var recoveringAccountSecurity = false
    val attachmentRecoveryAvailable get() = backupPayloads.available && activeKey in connections.pendingBitwardenAttachments
    val steamReplacementRecoveryKeys get() = connections.pendingBitwardenSteamReplacements.keys.filter { key ->
        key in connections.pendingWrites && connections.bitwarden.any { "bitwarden:${it.account.providerIdentity()}" == key }
    }
    var steamReplacementRecoveryReview by mutableStateOf<SteamReplacementRecoveryReview?>(null)
        private set
    var steamReplacementRecoveryBusy by mutableStateOf(false)
        private set
    val steamReplacementHistoryKeys get() = connections.bitwardenSteamReplacementHistory.keys.filter { key ->
        connections.bitwardenSteamReplacementHistory[key].orEmpty().isNotEmpty() &&
            connections.bitwarden.any { "bitwarden:${it.account.providerIdentity()}" == key }
    }
    var steamReplacementHistoryVisible by mutableStateOf(false)
        private set
    var steamReplacementHistoryReview by mutableStateOf<SteamReplacementHistoryReview?>(null)
        private set
    var steamReplacementHistoryBusy by mutableStateOf(false)
        private set
    val attachmentRecoveryRequiresPassword get() = connections.pendingBitwardenAttachments[activeKey]?.let { intent ->
        bitwardenView?.ciphers?.firstOrNull { it.id == intent.cipherId }?.reprompt == 1
    } == true
    var protectedAttachmentReady by mutableStateOf(false)
        private set
    private class ProtectedAttachmentSelection(val file: ExchangeFile, val session: Long, val detailRevision: Long,
        val key: String, val cipherId: String, val revision: String)
    private var protectedAttachment: ProtectedAttachmentSelection? = null
    val editableKeePassCopyAvailable get() = local.supportsEditableCopies && localSelection != null && keepassWorkspace?.writable == false
    val bitwardenDetail get() = protectedDetail?.takeIf { it.id == bitwardenDetailId } ?: bitwardenView?.ciphers?.firstOrNull { it.id == bitwardenDetailId }
    private var session by mutableStateOf(0L)
    private var connectionRevision by mutableStateOf(0L)
    private var nativeSteamCachePublication: NativeSteamCachePublication? = null
    private var nativeSteamWriteOwner: NativeSteamWriteOwner? = null
    private var job: Job? = null
    private var refreshJob: Job? = null
    private var refreshTimer: Job? = null
    private var refreshOwner = 0L
    private var detailRevision = 0L
    private var authRevision = 0L
    private var unlocked by mutableStateOf(false)
    private var foreground by mutableStateOf(true)
    var protectedOperationPending by mutableStateOf(false)
        private set
    private var protectedOperationRevision = 0L
    private var keepass: NativeKeePassSession? = null
    private var keepassConflict = false
    // Only local files can be retained. A remote engine belongs to its WebDAV/cloud client.
    private class OpenLocal(val saved: SavedKeePassConnection, val selection: LocalKeePassSelection,
        val engine: NativeKeePassSession, val workspace: NativeKeePassWorkspace, val generation: Long) {
        val key = "keepass:${saved.id}"
    }
    private var otherLocals by mutableStateOf(emptyMap<String, OpenLocal>())
    private fun retained(key: String): OpenLocal? = otherLocals[key]?.takeIf {
        foreground && unlocked && vault.isUnlocked && it.generation == vault.sessionGeneration &&
            it.saved in connections.localKeePass && key !in connections.pendingWrites
    }
    private fun releaseLocal(key: String) {
        val old = otherLocals[key] ?: return
        otherLocals = otherLocals - key
        old.engine.lock()
    }
    private fun lockLocals() {
        val old = otherLocals
        otherLocals = emptyMap()
        old.values.forEach { it.engine.lock() }
    }
    private fun leaveKeePass() {
        val engine = keepass ?: return
        val ws = keepassWorkspace
        val saved = localConnection
        val selection = localSelection
        if (!keepassConflict && com.monicapass.kmp.ui.desktop.isDesktopUi && saved != null && selection != null && ws != null &&
            activeKey == "keepass:${saved.id}" && activeKey !in connections.pendingWrites &&
            foreground && unlocked && vault.isUnlocked && vaultGeneration == vault.sessionGeneration) {
            releaseLocal(activeKey)
            otherLocals = otherLocals + (activeKey to OpenLocal(saved, selection, engine, ws, vault.sessionGeneration))
        } else engine.lock()
        keepass = null; keepassWorkspace = null; keepassDetail = null
        localSelection = null; remoteKeePassPath = null; activeCloudFile = null
    }
    private fun activateLocal(target: OpenLocal) {
        stopBitwardenPageRefresh(); cancelProtectedOperation(); clearSearch()
        leaveKeePass()
        if (otherLocals[target.key] === target) otherLocals = otherLocals - target.key else releaseLocal(target.key)
        stopOutboxRetry(); outbox.lock(); clearProtectedDetail(); bitwardenDetailId = null
        localSelection = target.selection; remoteKeePassPath = null; activeCloudFile = null
        activeKey = target.key; activeName = target.saved.name
        keepassConflict = false
        keepass = target.engine; keepassWorkspace = target.workspace; keepassDetail = null; bitwardenView = null
        selectedGroup = null; query = ""; trash = false; page = ProviderPage.KEEPASS
        navigationRevision++
        reviewReady = writeFrozen
    }
    private suspend fun validateLocal(target: OpenLocal) {
        try {
            target.engine.validateRevision(target.workspace.revision)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            if (otherLocals[target.key] === target) releaseLocal(target.key)
            throw failure
        }
        currentCoroutineContext().ensureActive()
        check(retained(target.key) === target)
    }
    internal fun lockLocal(key: String) {
        if (busy || !key.startsWith("keepass:")) return
        if (key == activeKey) {
            revokeWorkspace(keepLocals = true)
            page = ProviderPage.CONNECTIONS
        } else { loginTransfer.dismiss(); clearSearch(); releaseLocal(key) }
    }
    private var webDav: WebDavClient? = null
    private var webDavConnection: SavedWebDavConnection? = null
    private var localSelection: LocalKeePassSelection? = null
    private var remoteKeePassPath by mutableStateOf<WebDavPath?>(null)

    var searchResults by mutableStateOf<List<ProviderSearchResult>>(emptyList())
        private set
    var searchSources by mutableStateOf<List<ProviderSearchSource>>(emptyList())
        private set
    var searchBusy by mutableStateOf(false)
        private set
    var searchVisible by mutableStateOf(false)
        private set
    internal var quickSearchVisible by mutableStateOf(false)
        private set
    var searchComplete by mutableStateOf(false)
        private set
    private class MdbxSearch(val catalog: NativeItemCatalog, val rows: Map<String, NativeItemSummary>)
    private var searchMdbx: MdbxSearch? = null
    private var searchJob: Job? = null
    private var searchRevision = 0L

    fun clearSearch() {
        searchMdbx = null; searchRevision++; searchJob?.cancel(); searchJob = null
        quickSearchVisible = false
        searchVisible = false; searchComplete = false
        searchBusy = false; searchResults = emptyList(); searchSources = emptyList()
    }

    internal data class SourceTile(val kind: ProviderSearchKind, val key: String, val name: String, val open: Boolean)
    internal var passwordSourceRequest by mutableStateOf<SourceTile?>(null)
        private set
    private var sourceRequestVersion = 0L
    private var onSourceOpened: (() -> Unit)? = null
    internal fun cancelSourceRequest() {
        sourceRequestVersion++
        passwordSourceRequest = null
        onSourceOpened = null
    }
    internal fun consumePasswordSource() {
        val request = passwordSourceRequest ?: return
        val resume = onSourceOpened
        cancelSourceRequest()
        if (foreground && unlocked && vault.isUnlocked && sourceTiles().any { it.key == request.key && it.open }) resume?.invoke()
    }
    // Keep pending writes scoped to the WebDAV account. Lists and editors refer to one file.
    internal val activeSourceKey: String get() {
        val path = remoteKeePassPath
        return if (path != null && keepassWorkspace != null && activeKey.startsWith("webdav:"))
            remoteSourceKey(activeKey.removePrefix("webdav:"), path.value) else activeKey
    }
    internal data class RemoteFile(val accountId: String, val path: WebDavPath) {
        val key get() = remoteSourceKey(accountId, path.value)
    }
    internal fun remoteFiles(): List<RemoteFile> = connections.webDav.flatMap { saved ->
        connections.remoteKeePassFiles["webdav:${saved.id}"].orEmpty().distinct().mapNotNull { file ->
            runCatching { WebDavPath(file) }.getOrNull()?.takeIf { it != WebDavPath.Root }?.let { RemoteFile(saved.id, it) }
        }
    }
    internal fun sourceTiles(): List<SourceTile> {
        val c = connections
        val order = c.sourceTileOrder.withIndex().associate { it.value to it.index }
        return (c.localKeePass.map { SourceTile(ProviderSearchKind.KEEPASS, "keepass:${it.id}",
                if (c.localKeePass.count { other -> other.name == it.name } > 1) it.location else it.name, (activeKey == "keepass:${it.id}" && keepassWorkspace != null) || retained("keepass:${it.id}") != null) } +
            remoteFiles().map { file ->
                val account = c.webDav.single { it.id == file.accountId }
                val label = if (c.webDav.count { it.name == account.name } > 1) "${account.name} · ${account.account.username} · ${account.account.endpoint}" else account.name
                SourceTile(ProviderSearchKind.KEEPASS, file.key, "$label · /${file.path.value}", activeSourceKey == file.key)
            } +
            c.localMdbx.map { SourceTile(ProviderSearchKind.MDBX, "mdbx:${it.location}", it.displayNameIn(c.localMdbx), mdbx.connection == it && mdbx.unlocked) } +
            c.bitwarden.map {
                val key = "bitwarden:${it.account.providerIdentity()}"
                SourceTile(ProviderSearchKind.BITWARDEN, key, accountLabel(it.account),
                    activeKey == key && bitwardenView != null || indexedAccount(key) != null)
            }
        ).sortedBy { order[it.key] ?: Int.MAX_VALUE }
    }
    internal fun setDefaultLoginSource(key: String?) {
        if (key != null && sourceTiles().none { it.key == key }) return
        run { token -> persist(connections.copy(defaultLoginSource = key), token) }
    }
    internal fun reorderSourceTiles(before: List<String>, from: String, to: String) {
        if (sourceTiles().map { it.key } != before || from !in before || to !in before || from == to) return
        run { token ->
            check(sourceTiles().map { it.key } == before)
            val next = before.toMutableList(); next.remove(from); next.add(before.indexOf(to), from)
            persist(connections.copy(sourceTileOrder = next), token)
        }
    }
    internal var createLoginTarget by mutableStateOf<String?>(null)
        private set
    internal var createLoginFolder: String? = null
        private set
    internal fun consumeCreateLogin() { createLoginTarget = null; createLoginFolder = null }
    internal fun canCreateLoginIn(tile: SourceTile) = tile.open && when (tile.kind) {
        ProviderSearchKind.MDBX -> mdbx.canCreate
        ProviderSearchKind.KEEPASS -> if (tile.key == activeSourceKey) !writeFrozen && keepassWorkspace?.writable == true
            else retained(tile.key)?.workspace?.writable == true
        ProviderSearchKind.BITWARDEN -> if (tile.key == activeKey) !writeFrozen && bitwardenView?.account?.requiresReauthentication == false
            else indexedAccount(tile.key) != null
        ProviderSearchKind.LOCAL -> false
    }
    internal fun startLoginIn(tile: SourceTile, folder: String?, inMonica: Boolean = false) {
        if (tile !in sourceTiles() || !unlocked || busy) return
        consumeCreateLogin()
        if (!tile.open) { openSourceTile(tile, inMonica); return }
        if (tile.kind != ProviderSearchKind.MDBX && tile.key != activeSourceKey) return
        if (!canCreateLoginIn(tile)) {
            problem = if (tile.kind == ProviderSearchKind.BITWARDEN && bitwardenView?.account?.requiresReauthentication == true)
                ProviderProblem.AUTHENTICATION else ProviderProblem.READ_ONLY
            return
        }
        if (!inMonica) show()
        if (tile.kind == ProviderSearchKind.MDBX) {
            mdbx.root()
            if (!inMonica) mdbx.show()
            createLoginFolder = folder
            createLoginTarget = tile.key
            return
        }
        clearDetail()
        trash = false
        selectedGroup = folder
        page = if (tile.kind == ProviderSearchKind.KEEPASS) ProviderPage.KEEPASS else ProviderPage.BITWARDEN
        createLoginTarget = tile.key
    }

    internal fun openSourceTile(tile: SourceTile, inMonica: Boolean = false, onOpened: () -> Unit = {}) {
        if (busy || !foreground || !unlocked || tile !in sourceTiles() || !vault.isUnlocked) return
        cancelSourceRequest()
        if (!inMonica) show()
        indexedAccount(tile.key)?.let { index ->
            val version = sourceRequestVersion
            run(onSuccess = onOpened) { token ->
                val view = restoreIndex(index, token)
                if (version != sourceRequestVersion) throw CancellationException("Selection cancelled")
                activateAccount(view)
            }
            return
        }
        retained(tile.key)?.let { target ->
            val version = sourceRequestVersion
            run(freezeOnConflict = false, onSuccess = onOpened) { token ->
                validateLocal(target); check(token)
                if (version != sourceRequestVersion) throw CancellationException("Selection cancelled")
                activateLocal(target)
            }
            return
        }
        if (tile.open && inMonica && (tile.kind == ProviderSearchKind.MDBX || tile.key == activeSourceKey)) { onOpened(); return }
        if (inMonica && tile.kind != ProviderSearchKind.BITWARDEN) onSourceOpened = onOpened
        when (tile.kind) {
            ProviderSearchKind.KEEPASS -> if (!tile.open) passwordSourceRequest = tile else page = ProviderPage.KEEPASS
            ProviderSearchKind.MDBX -> {
                if (!inMonica) mdbx.show()
                if (!tile.open) passwordSourceRequest = tile
            }
            ProviderSearchKind.BITWARDEN -> connections.bitwarden.singleOrNull { "bitwarden:${it.account.providerIdentity()}" == tile.key }?.let { saved ->
                val version = sourceRequestVersion
                openBitwarden(saved) { if (version == sourceRequestVersion) onOpened() }
            }
            ProviderSearchKind.LOCAL -> Unit
        }
    }
    internal fun loginObservation(): List<Any?> = listOf(vault.sessionGeneration, navigationRevision, activeKey, busy, writeFrozen,
        keepassWorkspace?.revision, otherLocals, otherAccounts, bitwardenLoginEpoch, mdbx.loginObservation(), connections.pendingWrites)
    internal fun openNativeLogin(source: NativeLoginSource, entryId: String, fromPasswordList: Boolean = false,
        inMonica: Boolean = false, allowed: () -> Boolean = { true }, onOpened: () -> Unit = {}) {
        if (!source.current() || !allowed()) return
        val target = if (source.kind == ProviderSearchKind.KEEPASS) retained(source.id) else null
        val account = if (source.kind == ProviderSearchKind.BITWARDEN) indexedAccount(source.sourceKey) else null
        run(freezeOnConflict = target == null) { token ->
            when (source.kind) {
                ProviderSearchKind.MDBX -> mdbx.openLoginDetail(entryId, inMonica) {
                    allowed() && mdbx.nativeLoginSource()?.id == source.id && source.current()
                }
                ProviderSearchKind.KEEPASS -> {
                    if (target != null) validateLocal(target)
                    val engine = target?.engine ?: checkNotNull(keepass)
                    val ws = target?.workspace ?: checkNotNull(keepassWorkspace)
                    check((target != null || activeSourceKey == source.id) && ws.entries.any { it.id == entryId && !it.recycled && (if (fromPasswordList) it.passwordListEligible else it.fillEligible) })
                    val detail = engine.checkedEntry(entryId, ws.revision); check(token)
                    check(allowed() && detail.sourceRevision == ws.revision && !detail.entry.recycled && detail.entry.id == entryId)
                    if (target != null) {
                        check(retained(source.id) === target)
                        activateLocal(target)
                    } else check(keepass === engine && keepassWorkspace === ws)
                    keepassDetail = detail; page = ProviderPage.KEEPASS
                }
                ProviderSearchKind.BITWARDEN -> {
                    val view = if (account != null) restoreIndex(account, token) else checkNotNull(bitwardenView)
                    check(allowed() && view.account.providerIdentity() == source.id &&
                        view.ciphers.singleOrNull { it.id == entryId }?.let { it.type == 1 && searchableBitwardenCipher(it) } == true)
                    if (account != null) activateAccount(view, entryId) else {
                        check(activeKey == source.sourceKey && !writeFrozen)
                        clearProtectedDetail(); bitwardenDetailId = entryId; page = ProviderPage.BITWARDEN
                    }
                }
                else -> error("Unexpected native source")
            }
            check(token)
            if (!inMonica) visible = true
            onOpened()
        }
    }

    internal data class DesktopLoginRow(val id: String, val title: String, val folderId: String?,
        val websites: List<String> = emptyList(), val username: String = "", val expiresAt: Long? = null,
        val ungrouped: Boolean = folderId == null) {
        override fun toString() = "DesktopLoginRow(<redacted>)"
    }

    internal suspend fun desktopLoginRows(source: NativeLoginSource, report: Boolean = false): List<DesktopLoginRow> {
        check(source.current())
        val rows = when (source.kind) {
            ProviderSearchKind.KEEPASS -> {
                val ws = checkNotNull(keepassWorkspace)
                checkNotNull(keepass).validateRevision(ws.revision)
                ws.entries.filter { item ->
                    !item.recycled && item.plainLoginTitle && (if (report) item.reportEligible else item.fillEligible)
                }.map { item ->
                    DesktopLoginRow(item.id, item.rawTitle, item.groupId, if (item.plainLoginUrl) listOf(item.url) else emptyList(),
                        item.userName.takeIf { item.plainLoginUsername }.orEmpty(), item.expiresAt, item.groupId == ws.rootGroupId)
                }
            }
            ProviderSearchKind.BITWARDEN -> checkNotNull(bitwardenView).ciphers
                .filter { it.type == 1 && searchableBitwardenCipher(it) }.map { cipher ->
                    val urls = cipher.uris.filter { it.match == null || it.match == 0 || it.match == 1 }.map { it.uri }
                    DesktopLoginRow(cipher.id, cipher.name, cipher.folderId, urls, cipher.values["username"].orEmpty())
                }
            else -> error("Unsupported source")
        }
        check(source.current())
        return rows
    }

    internal suspend fun desktopPasswordRisks(source: NativeLoginSource, ids: Set<String>): KeePassPasswordRisks {
        check(source.current() && source.kind == ProviderSearchKind.KEEPASS)
        val revision = checkNotNull(keepassWorkspace).revision
        return checkNotNull(keepass).passwordRisks(revision, ids).also { check(source.current()) }
    }

    internal suspend fun privateLoginMatches(source: NativeLoginSource, ids: Set<String>, query: String, notes: Boolean): Set<String> {
        check(source.current() && query.isNotBlank())
        val matches = when (source.kind) {
            ProviderSearchKind.KEEPASS -> checkNotNull(keepass).privateMatches(checkNotNull(keepassWorkspace).revision, ids, query, notes)
            ProviderSearchKind.BITWARDEN -> checkNotNull(bitwardenView).ciphers.mapNotNull { cipher ->
                if (cipher.id !in ids || cipher.type != 1 || !searchableBitwardenCipher(cipher)) return@mapNotNull null
                val text = if (notes) cipher.notes else cipher.values["username"].orEmpty()
                cipher.id.takeIf { text.contains(query, true) }
            }.toSet()
            else -> error("Unsupported source")
        }
        check(source.current())
        return matches
    }

    internal suspend fun moveDesktopLogins(revision: String, ids: Set<String>, destination: String, allowed: () -> Boolean) {
        val ws = checkNotNull(keepassWorkspace)
        check(ws.revision == revision && ws.writable && ids.isNotEmpty() && !busy && !writeFrozen)
        check(ws.groups.any { it.id == destination && it.id != ws.rootGroupId && it.acceptsLoginMoves })
        check(ws.entries.count { it.id in ids && it.groupId == ws.rootGroupId && it.writable &&
            it.reportEligible && it.plainLoginTitle && !it.recycled } == ids.size)
        val change = KeePassChange.Transfer(ids.toSet(), emptySet(), destination, copy = false)
        var saved = false
        mutateKeePass({ engine ->
            check(keepassWorkspace === ws && allowed())
            engine.applyChange(revision, change)
        }) { saved = true }
        job?.join()
        check(saved)
    }

    internal fun desktopLoginVersion(source: NativeLoginSource, id: String, title: String): String {
        check(source.current())
        return when (source.kind) {
            ProviderSearchKind.KEEPASS -> checkNotNull(keepassWorkspace).let { ws ->
                check(ws.entries.any { it.id == id && it.rawTitle == title && it.plainLoginTitle && it.fillEligible && !it.recycled })
                ws.revision
            }
            ProviderSearchKind.BITWARDEN -> checkNotNull(bitwardenView).ciphers.single {
                it.id == id && it.name == title && it.type == 1 && searchableBitwardenCipher(it)
            }.let { "$bitwardenLoginEpoch:${it.revisionDate}" }
            else -> error("Unsupported source")
        }
    }

    internal val desktopLibraryEpoch get() = session

    /** All calls originate on the UI dispatcher. Join the provider's existing guarded operation
     * so the command cannot report success merely because a write was scheduled. */
    internal suspend fun actOnDesktopLogin(source: NativeLoginSource, id: String, title: String?, allowed: () -> Boolean) {
        check(source.current() && allowed())
        var done = false
        when {
            title == null -> openNativeLogin(source, id) { done = true }
            source.kind == ProviderSearchKind.KEEPASS -> {
                val ws = checkNotNull(keepassWorkspace)
                check(ws.writable && ws.entries.single { it.id == id }.let { it.writable && it.fillEligible && it.plainLoginTitle && !it.recycled })
                val patch = NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", title, false)), expectedRevision = ws.revision)
                mutateKeePass({ check(allowed()); it.updateEntry(id, patch) }) { done = true }
            }
            source.kind == ProviderSearchKind.BITWARDEN -> {
                val cipher = checkNotNull(bitwardenView).ciphers.single { it.id == id }
                check(cipher.editable && cipher.type == 1 && searchableBitwardenCipher(cipher) && cipher.revisionDate.isNotBlank())
                val draft = cipher.draft().copy(name = title)
                mutateBitwarden({ service, account ->
                    if (!allowed()) throw BitwardenVaultException(BitwardenVaultError.CONFLICT)
                    service.saveCipher(account, draft, cipher.revisionDate)
                }) { done = true }
            }
            else -> error("Unsupported source")
        }
        job?.join()
        check(done)
    }
    /** Bind the entire browser picker, including local and independently inspected accounts. */
    internal fun browserLoginValidity(): () -> Boolean {
        val token = session
        val revision = navigationRevision
        val workspace = keepassWorkspace
        val accounts = bitwardenLoginEpoch
        val saved = connectionRevision
        val database = mdbx.loginObservation()
        val generation = vault.sessionGeneration
        fun current() = vault.isUnlocked && vaultGeneration == generation && vault.sessionGeneration == generation &&
            unlocked && foreground && !busy && token == session && revision == navigationRevision &&
            keepassWorkspace === workspace && accounts == bitwardenLoginEpoch && saved == connectionRevision &&
            database == mdbx.loginObservation()
        return if (current()) ::current else ({ false })
    }

    /** Native leases carry their own identity and are revoked on background, re-open or a new revision. */
    internal fun loginSources(includeBitwarden: Boolean = true): List<NativeLoginSource> {
        if (!foreground || !unlocked || !vault.isUnlocked || vaultGeneration != vault.sessionGeneration || busy) return emptyList()
        val token = session; val gen = vault.sessionGeneration; val key = activeKey
        val revision = navigationRevision
        fun current() = revision == navigationRevision && token == session && foreground && unlocked && vault.isUnlocked && vault.sessionGeneration == gen &&
            !busy && activeKey == key && !writeFrozen
        return buildList {
            val engine = keepass; val ws = keepassWorkspace
            if (engine != null && ws != null && current()) add(keepassLoginSource(activeSourceKey, localConnection?.let(::localLabel) ?: activeName, engine, ws) {
                current() && keepass === engine && keepassWorkspace === ws
            })
            mdbx.nativeLoginSource { token == session && revision == navigationRevision && foreground && unlocked }?.let(::add)
            val view = bitwardenView
            if (includeBitwarden && view != null && key == "bitwarden:${view.account.providerIdentity()}" && current()) {
                val identity = view.account.providerIdentity()
                val saved = connections.bitwarden.singleOrNull { it.account.providerIdentity() == identity }
                if (saved != null && connections.canSearch(saved) && saved.matchesSearchView(view)) {
                    val epoch = bitwardenLoginEpoch
                    fun eligible() = current() && bitwardenLoginEpoch == epoch && connections.canSearch(saved)
                    fun ciphers() = if (eligible()) bitwardenView?.ciphers.orEmpty().filter { it.type == 1 && searchableBitwardenCipher(it) } else emptyList()
                    add(NativeLoginSource(ProviderSearchKind.BITWARDEN, identity, accountLabel(view.account), ::eligible, {
                        ciphers().map { it.loginSummary() }
                    }, { id ->
                        ciphers().singleOrNull { it.id == id }?.let { cipher ->
                            LoginValue(cipher.values["username"].orEmpty(), cipher.values["password"].orEmpty(), cipher.uris.map { it.uri }).takeIf { it.usable() }
                        }
                    }, folderList = { view.folders.map { LoginFolder(it.id, it.name) } }))
                }
            }
        }
    }

    // Additional libraries are for on-screen navigation only. Never offer them to fill or client APIs.
    internal fun uiLoginSources(): List<NativeLoginSource> = buildList {
        addAll(loginSources())
        if (busy) return@buildList
        val revision = navigationRevision
        val token = session
        for ((key, index) in otherAccounts) {
            fun live() = token == session && revision == navigationRevision && !busy && indexedAccount(key) === index
            if (live()) add(index.source(accountLabel(index.saved.account), ::live))
        }
        for ((key, target) in otherLocals) {
            fun live() = token == session && revision == navigationRevision && !busy && retained(key) === target
            if (live()) add(keepassLoginSource(key, localLabel(target.saved), target.engine, target.workspace, summariesOnly = true, current = ::live))
        }
    }
    private fun localLabel(saved: SavedKeePassConnection) =
        if (connections.localKeePass.count { it.name == saved.name } > 1) saved.location else saved.name

    internal fun clientCredentialSources(): List<ClientCredentialSource> {
        val token=session; val gen=vault.sessionGeneration; val key=activeKey
        val revision = navigationRevision
        fun current()=navigationRevision == revision && foreground && unlocked && vault.isUnlocked && vault.sessionGeneration==gen && session==token && activeKey==key && !busy && !writeFrozen && key !in connections.pendingWrites
        if(!current()) return emptyList()
        return buildList {
            mdbx.clientCredentialSource()?.let(::add)
            val engine=keepass; val ws=keepassWorkspace
            if(engine!=null && ws!=null) {
                fun live()=current() && keepass===engine && keepassWorkspace===ws
                suspend fun detail(id:String): NativeKeePassEntryDetail {
                    check(live() && ws.entries.any { it.id==id && !it.recycled && it.fillEligible })
                    return engine.checkedEntry(id,ws.revision).also { check(live() && it.sourceRevision==ws.revision && !it.entry.recycled) }
                }
                add(ClientCredentialSource(key,activeName,::live,{
                    engine.validateRevision(ws.revision); ws.entries.filter { !it.recycled && it.fillEligible }.map { ClientCredentialEntry(it.id,it.title) }
                },{ id -> detail(id).fields.mapIndexedNotNull { index,f ->
                    if(f.name in setOf("Title","UserName","URL","Notes") || f.displayValue.isEmpty()) null else ClientCredentialField(index.toString(),f.name)
                } },{ id,field -> detail(id).fields[field.toInt()].also { check(it.name !in setOf("Title","UserName","URL","Notes")) }.displayValue }))
            }
            val view=bitwardenView; val epoch=bitwardenLoginEpoch
            if(view!=null && key=="bitwarden:"+view.account.providerIdentity()) {
                fun live()=current() && bitwardenView===view && bitwardenLoginEpoch==epoch && connections.bitwarden.singleOrNull {
                    it.account.providerIdentity()==view.account.providerIdentity()
                }?.let { it.matchesSearchView(view) }==true
                fun cipher(id:String)=view.ciphers.single { it.id==id && searchableBitwardenCipher(it) && it.type in setOf(1,2) }
                add(ClientCredentialSource(key,activeName,::live,{
                    view.ciphers.filter { searchableBitwardenCipher(it) && it.type in setOf(1,2) }.map { ClientCredentialEntry(it.id,it.name) }
                },{ id -> val c=cipher(id); buildList {
                    if(!c.values["password"].isNullOrEmpty()) add(ClientCredentialField("password","Password"))
                    c.customFields.forEachIndexed { index,f -> if(f.value.isNotEmpty()) add(ClientCredentialField("field:$index",f.name)) }
                } },{ id,field -> val c=cipher(id)
                    if(field=="password") c.values.getValue("password") else c.customFields[field.removePrefix("field:").toInt()].value
                }))
            }
        }
    }

    internal fun itemCatalogs(): List<NativeItemCatalog> {
        val token = session; val gen = vault.sessionGeneration; val key = activeKey
        val revision = navigationRevision
        fun current() = foreground && unlocked && vault.isUnlocked && vault.sessionGeneration == gen && session == token &&
            activeKey == key && !busy && navigationRevision == revision
        if (!current()) return emptyList()
        return buildList {
            val activeAllowed = !writeFrozen && key !in connections.pendingWrites
            mdbx.nativeItemCatalog(ownerCurrent = ::current) { inMonica -> if (!inMonica) visible = true }?.let(::add)
            fun addLibrary(id: String, name: String, engine: NativeKeePassSession, ws: NativeKeePassWorkspace, target: OpenLocal? = null) {
                fun live() = current() && if (target != null) retained(id) === target
                    else !writeFrozen && key !in connections.pendingWrites && keepass === engine && keepassWorkspace === ws
                add(NativeItemCatalog(id, name, ::live, { page ->
                    if (target == null) engine.validateRevision(ws.revision) else validateLocal(target)
                    ws.entries.filter { !it.recycled && (if (page == NativeItemPage.VAULT_V2) it.overviewEligible else typedPage(it.catalogType) == page) }
                        .map { entry ->
                            // Keep the resolved title for revision checks, but never render expanded field references.
                            NativeItemSummary(entry.id, entry.title, page,
                                entry.catalogType ?: if (entry.fillEligible) "login" else "other",
                                favorite = entry.favorite,
                                previewTitle = entry.title.takeIf { it == entry.rawTitle }.orEmpty())
                        }
                }, { row, inMonica, allowed ->
                    check(live() && ws.entries.singleOrNull { it.id == row.id && !it.recycled && it.title == row.title }?.let {
                        if (row.page == NativeItemPage.VAULT_V2) it.overviewEligible else typedPage(it.catalogType) == row.page } == true)
                    val value = engine.checkedEntry(row.id,ws.revision)
                    currentCoroutineContext().ensureActive(); check(allowed() && live() && value.sourceRevision == ws.revision && !value.entry.recycled &&
                        value.entry.id == row.id && value.entry.title == row.title)
                    if (target != null) activateLocal(target)
                    keepassDetail = value; page = ProviderPage.KEEPASS
                    if (!inMonica) visible = true
                }))
            }
            val engine = keepass; val ws = keepassWorkspace
            if (activeAllowed && engine != null && ws != null) addLibrary(activeSourceKey, localConnection?.let(::localLabel) ?: activeName, engine, ws)
            for ((id, target) in otherLocals) if (retained(id) === target)
                addLibrary(id, localLabel(target.saved), target.engine, target.workspace, target)
            val view = bitwardenView; val epoch = bitwardenLoginEpoch
            for ((accountKey, index) in otherAccounts) {
                fun live() = current() && indexedAccount(accountKey) === index
                if (!live()) continue
                add(NativeItemCatalog(accountKey, accountLabel(index.saved.account), ::live, { index.rows(it) }, { row, inMonica, allowed ->
                    check(allowed() && live() && row in index.rows(row.page))
                    val restored = restoreIndex(index, token)
                    check(allowed() && live() && restored.ciphers.singleOrNull { it.id == row.id }?.matchesRow(row) == true)
                    activateAccount(restored, row.id)
                    if (!inMonica) visible = true
                }))
            }
            if (activeAllowed && view != null && key == "bitwarden:" + view.account.providerIdentity()) {
                fun live() = current() && !writeFrozen && key !in connections.pendingWrites && bitwardenView === view && bitwardenLoginEpoch == epoch &&
                    connections.bitwarden.singleOrNull { it.account.providerIdentity() == view.account.providerIdentity() }?.let {
                        it.matchesSearchView(view)
                    } == true
                if (live()) add(NativeItemCatalog(key,accountLabel(view.account),::live,{ target ->
                    if (target == NativeItemPage.VAULT_V2) view.ciphers.filter(::searchableBitwardenCipher).map { it.overviewSummary() }
                    else view.ciphers.filter { target in it.catalogPages() }.map { NativeItemSummary(it.id,it.name,target) }
                },{ row, inMonica, allowed ->
                    check(allowed() && live() && view.ciphers.singleOrNull { it.id == row.id }?.matchesRow(row) == true)
                    clearProtectedDetail(); bitwardenDetailId = row.id; page = ProviderPage.BITWARDEN
                    if (!inMonica) visible = true
                }))
            }
        }
    }

    fun searchConnectedVaults(quick: Boolean = false) {
        if (!foreground || !unlocked || !vault.isUnlocked || busy) return
        clearSearch()
        stopBitwardenPageRefresh()
        cancelProtectedOperation()
        quickSearchVisible = quick
        searchVisible = true
        val attempt = searchRevision
        val token = session
        val native = keepassWorkspace
        val catalog = mdbx.nativeItemCatalog(ownerCurrent = { token == session && foreground && unlocked }) {}
        val nativeKey = activeSourceKey
        val nativeName = activeName
        searchBusy = true
        searchJob = scope.launch {
            suspend fun valid() { check(token); check(attempt == searchRevision); currentCoroutineContext().ensureActive() }
            try {
                val saved = vault.getProviderConnections(); valid()
                val results = mutableListOf<ProviderSearchResult>()
                val issues = mutableListOf<ProviderSearchSource>()
                results += withContext(Dispatchers.Default) {
                    vault.localSearchSummaries()
                }
                valid()
                for (connection in saved.localKeePass) {
                    val key = "keepass:${connection.id}"
                    val target = retained(key)?.takeIf { it.saved == connection }
                    val ws = target?.workspace ?: native?.takeIf { nativeKey == key && keepassWorkspace === it && localConnection == connection && !writeFrozen }
                    val label = localLabel(connection)
                    if (ws == null || key in saved.pendingWrites) {
                        issues += ProviderSearchSource(ProviderSearchKind.KEEPASS, key, label, ProviderSearchIssue.LOCKED)
                        continue
                    }
                    try {
                        if (target != null) validateLocal(target) else checkNotNull(keepass).validateRevision(ws.revision)
                        valid()
                        results += ws.entries.filterNot { it.recycled }.map {
                            ProviderSearchResult(ProviderSearchKind.KEEPASS, key, it.id, ws.revision, label, it.title, it.userName, it.url,
                                readOnly = !ws.writable || !it.writable)
                        }
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { issues += ProviderSearchSource(ProviderSearchKind.KEEPASS, key, label, ProviderSearchIssue.UNAVAILABLE) }
                }
                if (native != null && (nativeKey.startsWith("remote:") || nativeKey.startsWith("cloud:")) &&
                    keepassWorkspace === native && !writeFrozen && activeKey !in saved.pendingWrites) {
                    results += native.entries.filterNot { it.recycled }.map {
                        ProviderSearchResult(ProviderSearchKind.KEEPASS, nativeKey, it.id, native.revision, nativeName, it.title, it.userName, it.url,
                            readOnly = !native.writable || !it.writable)
                    }
                }
                var reviewedMdbx: MdbxSearch? = null
                for (conn in saved.localMdbx) {
                    val label = conn.displayNameIn(saved.localMdbx)
                    if (catalog == null || mdbx.connection != conn) issues += ProviderSearchSource(ProviderSearchKind.MDBX, conn.location, label, ProviderSearchIssue.LOCKED)
                    else {
                        try {
                            val found = catalog.rows(NativeItemPage.VAULT_V2).filter { knownMdbxType(it.type) }
                            valid()
                            reviewedMdbx = MdbxSearch(catalog, found.associateBy { it.id })
                            results += found.map {
                                ProviderSearchResult(ProviderSearchKind.MDBX, conn.location, it.id, attempt.toString(),
                                    label, it.title, "", "", it.type, it.readOnly || it.type == "steam-mafile")
                            }
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { issues += ProviderSearchSource(ProviderSearchKind.MDBX, conn.location, label, ProviderSearchIssue.UNAVAILABLE) }
                    }
                }
                for (connection in saved.bitwarden) {
                    valid()
                    val id = connection.account.providerIdentity()
                    val name = "${connection.account.email} · ${connection.account.vaultUrl}"
                    if (!saved.canSearch(connection)) {
                        issues += ProviderSearchSource(ProviderSearchKind.BITWARDEN, id, name, ProviderSearchIssue.REAUTHENTICATE)
                        continue
                    }
                    try {
                        val view = bitwarden.inspectCached(connection.account, connection.snapshot); valid()
                        if (!connection.matchesSearchView(view)) {
                            issues += ProviderSearchSource(ProviderSearchKind.BITWARDEN, id, name, ProviderSearchIssue.REAUTHENTICATE)
                            continue
                        }
                        val revision = bitwardenSearchRevision(connection)
                        results += view.ciphers.filter(::searchableBitwardenCipher).map {
                            ProviderSearchResult(ProviderSearchKind.BITWARDEN, id, it.id, revision, name, it.name,
                                it.values["username"].orEmpty(), it.uris.firstOrNull()?.uri.orEmpty(), readOnly = !it.editable)
                        }
                        if (view.ciphers.any { it.deletedDate == null && !searchableBitwardenCipher(it) })
                            issues += ProviderSearchSource(ProviderSearchKind.BITWARDEN, id, name, ProviderSearchIssue.PROTECTED)
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { issues += ProviderSearchSource(ProviderSearchKind.BITWARDEN, id, name, ProviderSearchIssue.UNAVAILABLE) }
                }
                valid()
                check(vault.getProviderConnections() == saved)
                valid()
                check(reviewedMdbx?.catalog?.current?.invoke() != false)
                searchMdbx = reviewedMdbx
                searchResults = results; searchSources = issues; searchComplete = true
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (attempt == searchRevision && token == session) { searchResults = emptyList(); problem = ProviderProblem.FAILED } }
            finally { if (attempt == searchRevision) searchBusy = false }
        }
    }

    private var searchFocusVersion = 0L
    internal fun revokeQuickSearch() {
        searchFocusVersion++
        if (quickSearchVisible) clearSearch()
    }

    fun openSearchResult(result: ProviderSearchResult, onLocal: (String) -> Unit, onOpened: () -> Unit) {
        if (searchResults.none { it === result } || searchBusy || busy) return
        val quick = quickSearchVisible
        val focus = searchFocusVersion
        fun stillFocused() = !quick || searchFocusVersion == focus
        fun finish() {
            if (quick) {
                if (cloud.visible) cloud.hide()
                if (result.kind != ProviderSearchKind.MDBX && mdbx.visible) mdbx.hide()
                settingsConnections = null
                visible = result.kind != ProviderSearchKind.LOCAL
            }
            clearSearch()
            onOpened()
        }
        val mdbSearch = searchMdbx
        val reviewedSearch = searchRevision
        val target = if (result.kind == ProviderSearchKind.KEEPASS) retained(result.sourceId) else null
        run(freezeOnConflict = result.kind == ProviderSearchKind.KEEPASS && target == null) { token ->
            when (result.kind) {
                ProviderSearchKind.LOCAL -> {
                    val current = vault.localSearchSummaries(result).singleOrNull()
                    if (current != result) throw KeePassProviderException(KeePassFailureCode.CONFLICT)
                    check(token)
                    if (!stillFocused()) return@run
                    settingsConnections = null; visible = false
                    onLocal(result.entryId)
                    finish()
                }
                ProviderSearchKind.BITWARDEN -> {
                    val current = vault.getProviderConnections()
                    val saved = current.bitwarden.singleOrNull { it.account.providerIdentity() == result.sourceId }
                        ?: throw BitwardenVaultException(BitwardenVaultError.CONFLICT)
                    check(current.canSearch(saved))
                    check(bitwardenSearchRevision(saved) == result.revision)
                    val view = bitwarden.restoreCached(saved.account, saved.snapshot); check(token)
                    check(vault.getProviderConnections() == current)
                    check(token)
                    check(saved.matchesSearchView(view))
                    check(view.ciphers.singleOrNull { it.id == result.entryId }?.let(::searchableBitwardenCipher) == true)
                    if (!stillFocused()) return@run
                    activateAccount(view, result.entryId)
                    finish()
                }
                ProviderSearchKind.MDBX -> {
                    val reviewed = checkNotNull(mdbSearch)
                    check(reviewed.catalog.key == "mdbx:" + result.sourceId && reviewedSearch.toString() == result.revision)
                    val row = reviewed.rows.getValue(result.entryId)
                    check(mdbx.connection in vault.getProviderConnections().localMdbx)
                    check(token)
                    reviewed.catalog.open(row, allowed = ::stillFocused)
                    check(token); finish()
                }
                ProviderSearchKind.KEEPASS -> {
                    val latest = vault.getProviderConnections()
                    check(token)
                    check((target?.key ?: activeKey) !in latest.pendingWrites)
                    val local = target?.saved ?: localConnection
                    if (result.sourceId.startsWith("keepass:")) check(local != null && local in latest.localKeePass)
                    if (target != null) validateLocal(target)
                    val native = target?.engine ?: keepass ?: throw KeePassProviderException(KeePassFailureCode.LOCKED)
                    val ws = target?.workspace ?: checkNotNull(keepassWorkspace)
                    check((target != null || activeSourceKey == result.sourceId) && ws.revision == result.revision)
                    val detail = native.checkedEntry(result.entryId, result.revision); check(token)
                    check(!detail.entry.recycled && detail.entry.id == result.entryId && detail.sourceRevision == result.revision)
                    if (!stillFocused()) return@run
                    if (target != null) {
                        check(retained(result.sourceId) === target)
                        activateLocal(target)
                    } else check(keepass === native && keepassWorkspace === ws)
                    keepassDetail = detail; page = ProviderPage.KEEPASS; finish()
                }
            }
        }
    }

    suspend fun hydrate() {
        val token = session
        val generation = vault.sessionGeneration
        val value = vault.getProviderConnections()
        if (token == session && vault.isUnlocked && generation == vault.sessionGeneration) {
            if (vaultGeneration != null && vaultGeneration != generation) revokeWorkspace()
            connections = value; vaultGeneration = generation; unlocked = true
        }
        if (token == session && vault.isUnlocked && automaticBackups.available) automaticBackups.hydrate()
        if (token == session && vault.isUnlocked && folderBackups.available) folderBackups.hydrate()
    }

    internal var settingsConnections by mutableStateOf<SettingsConnections?>(null)
        private set
    internal fun showSettingsConnections(section: SettingsConnections) {
        if (!canStartConnection || !available) return
        home()
        settingsConnections = section
        show()
        if (section == SettingsConnections.MDBX) mdbx.show()
    }

    fun show() { if (unlocked && available) visible = true }
    val canStartConnection get() = unlocked && foreground && vault.isUnlocked && !busy
    fun supports(connection: NewConnection) = when (connection) {
        NewConnection.KEEPASS -> local.available
        NewConnection.BITWARDEN -> bitwarden.available
    }
    var newConnection by mutableStateOf<NewConnection?>(null)
        private set
    fun consumeNewConnection() { newConnection = null }
    fun startConnection(connection: NewConnection) {
        if (!canStartConnection || !supports(connection)) return
        home()
        newConnection = connection
        show()
    }
    fun hide() {
        cancelRemoteBackupReview()
        if (!busy) loginTransfer.dismiss()
        consumeQueueRequest()
        cancelSourceRequest()
        consumeCreateLogin()
        consumeNewConnection()
        cloud.hide()
        if (protectedSteamReadPending) cancelProtectedOperation()
        if (!busy || job?.isActive != true && nativeSteamWriteOwner?.job?.isActive != true) { closeKeePassComparison(); closeSteamCopy(); clearMaintenance(); clearSearch(); stopBitwardenPageRefresh(); cancelProtectedOperation(); settingsConnections = null; visible = false }
    }
    fun home() {
        if (busy) return
        cloud.hide()
        leaveKeePass()
        revokeWorkspace(keepLocals = true)
        page = ProviderPage.CONNECTIONS
    }
    fun clearDetail() { closeSteamCopy(); stopBitwardenPageRefresh(); cancelProtectedOperation(); if (!busy) { keepassDetail = null; bitwardenDetailId = null } }
    var protectedSteamGuard by mutableStateOf<BitwardenProtectedSteamGuard?>(null)
        private set
    private var protectedSteamReadPending = false
    fun clearProtectedSteamGuard() { protectedSteamGuard = null }
    fun cancelProtectedSteamGuardOperation() {
        clearProtectedSteamGuard()
        if (protectedSteamReadPending) cancelProtectedOperation()
    }
    fun expireProtectedSteamGuard() {
        if (protectedSteamGuard?.window != backupClock() / 30_000L) clearProtectedSteamGuard()
    }
    fun clearProtectedDetail() { detailRevision++; protectedDetail = null; clearProtectedSteamGuard() }
    fun cancelProtectedOperation() {
        protectedOperationRevision++
        protectedSteamReadPending = false
        protectedAttachment?.file?.bytes?.fill(0)
        protectedAttachment = null; protectedAttachmentReady = false
        clearProtectedDetail()
        if (protectedOperationPending) { job?.cancel(); protectedOperationPending = false }
    }
    fun resumeAfterBackground() { foreground = true }
    fun suspendForBackground() {
        cloud.lock()
        mdbx.lock()
        clearMaintenance()
        clearSearch()
        if (!unlocked) return
        foreground = false
        cancelProtectedOperation()
        automaticBackups.lock()
        folderBackups.lock()
        job?.cancel(); job = null; busy = false
        revokeWorkspace()
        page = ProviderPage.CONNECTIONS
    }

    fun lock() {
        otherAccounts = emptyMap()
        lockLocals()
        consumeCreateLogin()
        cloud.lock()
        cancelNativeSteamWrite()
        mdbx.lock(clearSaved = true)
        clearMaintenance()
        clearSearch()
        cancelProtectedOperation()
        automaticBackups.lock()
        folderBackups.lock()
        webDav?.close()
        session++
        nativeSteamCachePublication = null
        stopBitwardenPageRefresh(); clearProtectedDetail(); authRevision++; reauthenticating = false; recoveringAccountSecurity = false
        unlocked = false
        vaultGeneration = null
        job?.cancel(); job = null
        keepass?.lock(); keepass = null
        bitwarden.lock()
        settingsConnections = null
        visible = false; busy = false
        connections = ProviderConnections()
        resetViews()
        webDav = null; webDavConnection = null; localSelection = null; remoteKeePassPath = null; activeCloudFile = null
        challenge = null; captchaSiteKey = null; certificate = null
        syncIssue = null; problem = null; activeName = ""; activeKey = ""; reviewReady = false
        page = ProviderPage.CONNECTIONS
    }

    private fun resetViews(preserveSourceRequest: Boolean = false) {
        cancelRemoteBackupReview()
        loginTransfer.dismiss()
        syncIssue = null
        consumeQueueRequest()
        consumeNewConnection()
        if (!preserveSourceRequest) cancelSourceRequest()
        stopOutboxRetry(); outbox.lock()
        closeKeePassComparison()
        steamReplacementHistoryReview = null; steamReplacementHistoryVisible = false
        steamReplacementRecoveryReview = null
        closeSteamCopy()
        clearMaintenance()
        keepassWorkspace = null; keepassDetail = null; bitwardenView = null; bitwardenDetailId = null
        webDavEntries = emptyList(); selectedGroup = null; query = ""; trash = false; message = false
    }

    private fun revokeWorkspace(keepLocals: Boolean = false) {
        if (!keepLocals) { lockLocals(); otherAccounts = emptyMap() }
        consumeCreateLogin()
        cancelNativeSteamWrite()
        clearSearch()
        cancelProtectedOperation()
        webDav?.close()
        session++
        stopBitwardenPageRefresh(); clearProtectedDetail(); authRevision++; reauthenticating = false; recoveringAccountSecurity = false
        keepass?.lock(); keepass = null
        bitwarden.lock()
        resetViews()
        webDav = null; webDavConnection = null; localSelection = null; remoteKeePassPath = null; activeCloudFile = null
        challenge = null; captchaSiteKey = null; certificate = null
        syncIssue = null; problem = null; activeName = ""; activeKey = ""; reviewReady = false
    }

    private var vaultGeneration by mutableStateOf<Long?>(null)
    private fun check(token: Long) {
        if (!foreground || !unlocked || !vault.isUnlocked || token != session || vaultGeneration != vault.sessionGeneration) throw CancellationException("Provider session revoked")
    }

    private fun cancelNativeSteamWrite() {
        nativeSteamWriteOwner?.job?.cancel()
        nativeSteamWriteOwner = null
    }

    private fun checkSteamWrite(owner: NativeSteamWriteOwner) {
        check(owner.session)
        if (nativeSteamWriteOwner !== owner || !owner.job.isActive || !busy || activeKey != owner.key ||
            navigationRevision != owner.navigation || keepass != null || bitwardenView?.account?.let {
                it.providerIdentity() == owner.before.account.providerIdentity() &&
                    it.vaultKeyBase64 == owner.before.account.vaultKeyBase64 && it.deviceIdentifier == owner.before.account.deviceIdentifier
            } != true) throw CancellationException("Steam write owner revoked")
    }

    private suspend fun writeNativeBitwardenSteam(token: Long, navigation: Long, key: String,
        before: BitwardenVaultView, cipher: BitwardenVaultCipher, attachmentId: String, expectedMaFile: String,
        authenticated: com.monicapass.kmp.steam.SteamAuthenticatedSession, password: String? = null) {
        check(token); currentCoroutineContext().ensureActive()
        check(!busy && !writeFrozen && navigation == navigationRevision && activeKey == key &&
            bitwardenView == before && before.ciphers.singleOrNull { it.id == cipher.id }?.let { baseline ->
                baseline == cipher || password != null && baseline.reprompt == 1 && baseline.revisionDate == cipher.revisionDate &&
                    com.monicapass.kmp.steam.BitwardenSteamPayload.protectedReadable(cipher)
            } == true)
        val owner = NativeSteamWriteOwner(token, navigation, key, before, currentCoroutineContext().job)
        nativeSteamWriteOwner = owner; busy = true; syncIssue = null; problem = null; message = false
        clearSearch(); stopBitwardenPageRefresh()
        val ownedJournal = ownedSteamReplacementJournal(owner)
        try {
            pending(token, key); checkSteamWrite(owner)
            val outcome = if (password == null) bitwarden.replaceSteamSession(before.account, cipher.id, cipher.revisionDate,
                attachmentId, expectedMaFile, authenticated, ownedJournal)
            else (bitwarden.performProtectedCipherOperation(before.account, cipher.id, cipher.revisionDate, password,
                BitwardenProtectedAction.ReplaceSteamSession(attachmentId, expectedMaFile, authenticated, ownedJournal)) as BitwardenProtectedResult.SteamReplacement).outcome
            checkSteamWrite(owner)
            check(outcome.record.phase == BitwardenSteamReplacementPhase.VERIFIED &&
                key !in connections.pendingWrites && bitwardenView == outcome.view)
            clearProtectedDetail(); message = true
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            checkSteamWrite(owner)
            problem = when ((failure as? BitwardenVaultException)?.error) {
                BitwardenVaultError.CONFLICT -> ProviderProblem.CONFLICT
                BitwardenVaultError.UNKNOWN_WRITE_RESULT -> ProviderProblem.UNCERTAIN
                else -> ProviderProblem.FAILED
            }
            if (key in connections.pendingWrites) {
                val account = ((failure as? BitwardenVaultException)?.account ?: before.account).copy(requiresReconciliation = true)
                check(account.providerIdentity() == before.account.providerIdentity() && account.vaultKeyBase64 == before.account.vaultKeyBase64 &&
                    account.deviceIdentifier == before.account.deviceIdentifier)
                persist(connections.copy(bitwarden = connections.bitwarden.map {
                    if (it.account.providerIdentity() == account.providerIdentity()) it.copy(account = account) else it
                }), token)
                bitwardenView = bitwardenView?.copy(account = account)
            }
            throw failure
        } finally {
            if (nativeSteamWriteOwner === owner) {
                nativeSteamWriteOwner = null
                if (token == session) busy = false
            }
        }
    }

    private fun ownedSteamReplacementJournal(owner: NativeSteamWriteOwner): BitwardenSteamReplacementJournal {
        val journal = steamReplacementJournal(owner.session, owner.key)
        return object : BitwardenSteamReplacementJournal by journal {
            override suspend fun prepare(record: BitwardenSteamReplacementRecord, originalCiphertext: ByteArray, uploadCiphertext: ByteArray) {
                checkSteamWrite(owner); journal.prepare(record, originalCiphertext, uploadCiphertext); checkSteamWrite(owner)
            }
            override suspend fun save(record: BitwardenSteamReplacementRecord) {
                checkSteamWrite(owner); journal.save(record); checkSteamWrite(owner)
            }
            override suspend fun load(id: String): BitwardenSteamReplacementRecord {
                checkSteamWrite(owner); return journal.load(id).also { checkSteamWrite(owner) }
            }
            override suspend fun originalPayload(id: String): ByteArray {
                checkSteamWrite(owner)
                val bytes = journal.originalPayload(id)
                try { checkSteamWrite(owner); return bytes } catch (failure: Throwable) { bytes.fill(0); throw failure }
            }
            override suspend fun uploadPayload(id: String): ByteArray {
                checkSteamWrite(owner)
                val bytes = journal.uploadPayload(id)
                try { checkSteamWrite(owner); return bytes } catch (failure: Throwable) { bytes.fill(0); throw failure }
            }
            override suspend fun complete(record: BitwardenSteamReplacementRecord, view: BitwardenVaultView) {
                checkSteamWrite(owner); journal.complete(record, view); checkSteamWrite(owner)
            }
        }
    }

    private fun run(freezeOnConflict: Boolean = true, onSuccess: () -> Unit = {}, action: suspend (Long) -> Unit) {
        if (!foreground || !unlocked || !vault.isUnlocked || busy) return
        clearSearch()
        stopBitwardenPageRefresh()
        val token = session
        syncUncertain = false
        busy = true; syncIssue = null; problem = null; message = false
        job = scope.launch {
            var success = false
            try { action(token); check(token); success = true }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (token == session && unlocked) {
                    message = false
                    if (freezeOnConflict && failure is KeePassProviderException && failure.code in setOf(KeePassFailureCode.CONFLICT, KeePassFailureCode.WRITE_UNCERTAIN)) {
                        keepassConflict = true
                        keepassWorkspace = keepassWorkspace?.copy(writable = false)
                        keepassDetail = keepassDetail?.let { it.copy(entry = it.entry.copy(writable = false)) }
                    }
                    problem = when (failure) {
                        is ProviderConnectionConflictException -> ProviderProblem.CONFLICT
                        is ProviderConnectionPendingWriteException -> ProviderProblem.UNCERTAIN
                        is KeePassProviderException -> when (failure.code) {
                            KeePassFailureCode.CONFLICT -> ProviderProblem.CONFLICT
                            KeePassFailureCode.WRITE_UNCERTAIN -> ProviderProblem.UNCERTAIN
                            KeePassFailureCode.READ_ONLY -> ProviderProblem.READ_ONLY
                            KeePassFailureCode.INVALID_CREDENTIALS -> ProviderProblem.AUTHENTICATION
                            KeePassFailureCode.RESOURCE_LIMIT -> ProviderProblem.KDBX_RESOURCE_LIMIT
                            KeePassFailureCode.INVALID_FORMAT -> ProviderProblem.KDBX_INVALID_FORMAT
                            KeePassFailureCode.RECOVERY_FAILED -> ProviderProblem.BACKUP
                            else -> ProviderProblem.FAILED
                        }
                        is BitwardenVaultException -> failure.error.problem()
                        is BitwardenCacheFailure -> ProviderProblem.LOCAL_SAVE
                        is UntrustedWebDavCertificate -> { certificate = failure; ProviderProblem.CERTIFICATE }
                        is WebDavException -> when (failure.kind) {
                            WebDavErrorKind.CONFLICT -> ProviderProblem.CONFLICT
                            WebDavErrorKind.AUTH_REQUIRED -> ProviderProblem.AUTHENTICATION
                            WebDavErrorKind.UNSUPPORTED_REVISION -> ProviderProblem.READ_ONLY
                            else -> ProviderProblem.FAILED
                        }
                        else -> ProviderProblem.FAILED
                    }
                    if (failure is BitwardenVaultException && failure.account != null) {
                        val account = failure.account!!
                        val old = connections.bitwarden.firstOrNull { it.account.providerIdentity() == account.providerIdentity() }
                        if (old != null) try {
                            persist(connections.copy(bitwarden = connections.bitwarden.map {
                                if (it.account.providerIdentity() == account.providerIdentity()) it.copy(account = account) else it
                            }), token)
                            if (bitwardenView?.account?.providerIdentity() == account.providerIdentity() && bitwardenView?.account?.vaultKeyBase64 == account.vaultKeyBase64)
                                bitwardenView = bitwardenView?.copy(account = account)
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { if (token == session && unlocked) problem = ProviderProblem.LOCAL_SAVE }
                    }
                    if (steamReplacementRecoveryReview?.session == token &&
                        activeKey in connections.pendingBitwardenSteamReplacements && bitwardenView != null) {
                        steamReplacementRecoveryReview = newSteamRecoveryReview()
                    }
                }
            } finally { if (token == session) { busy = false; job = null } }
            if (success && token == session && unlocked && foreground && vault.isUnlocked) onSuccess()
        }
    }

    internal suspend fun registerImportedCommandVaults(items: List<com.monicapass.kmp.providers.mdbx.SavedMdbxConnection>) {
        check(vault.isUnlocked && foreground && !busy)
        val token=session
        val current=vault.getProviderConnections(); check(token)
        val additions=items.filter { item -> current.localMdbx.none { it.location==item.location } }.distinctBy { it.location }
        if(additions.isEmpty()) return
        persist(current.copy(localMdbx=current.localMdbx+additions),token)
    }

    private suspend fun persist(value: ProviderConnections, token: Long) {
        currentCoroutineContext().ensureActive()
        check(token)
        val saved = try {
            vault.saveProviderConnections(value, checkNotNull(vaultGeneration), expected = connections)
        } catch (failure: IllegalStateException) {
            refreshConnections(token)
            throw failure
        }
        currentCoroutineContext().ensureActive()
        check(token)
        connections = saved
    }

    private suspend fun refreshConnections(token: Long) {
        check(token)
        val current = vault.getProviderConnections()
        check(token)
        connections = current
    }

    private suspend fun pending(token: Long, key: String = activeKey) {
        check(token)
        check(key.isNotBlank() && key !in connections.pendingWrites) { "Review the previous write first" }
        persist(connections.copy(pendingWrites = connections.pendingWrites + key), token)
    }
    private suspend fun completed(token: Long, key: String = activeKey, confirmed: Boolean = true) {
        val intent = connections.pendingWebDavWrites[key]
        val next = if (confirmed && intent?.operation == "move" && intent.destination != null) {
            connections.afterRemoteMove(key, intent.source, intent.destination)
        } else connections
        persist(next.copy(pendingWrites = next.pendingWrites - key, pendingWebDavWrites = next.pendingWebDavWrites - key), token)
        message = true
    }
    private suspend fun pendingDav(value: PendingWebDavWrite, token: Long) {
        check(token)
        persist(connections.copy(pendingWrites = connections.pendingWrites + activeKey, pendingWebDavWrites = connections.pendingWebDavWrites + (activeKey to value)), token)
    }

    private var comparison: NativeKeePassComparison? = null
    private var comparisonSource: LocalKeePassSelection? = null
    private var comparisonOwner = 0L
    internal var comparisonTarget by mutableStateOf<String?>(null)
        private set
    internal var comparisonPlan by mutableStateOf<ComparePlan?>(null)
        private set

    internal fun closeKeePassComparison() {
        comparisonOwner++
        comparison?.close(); comparison = null
        comparisonSource = null; comparisonTarget = null; comparisonPlan = null
    }

    internal fun chooseKeePassComparison() {
        val current = keepass ?: return
        if (busy || writeFrozen || !local.available) return
        closeKeePassComparison()
        val owner = comparisonOwner
        run { token ->
            val other = local.choose(false) ?: return@run
            check(token)
            if (owner != comparisonOwner || keepass !== current) return@run
            require(other.location != localSelection?.location)
            (other.source as? KeePassAutomation)?.backup = connections.localKeePass.firstOrNull { it.location == other.location }?.backup
            comparisonSource = other
            comparisonTarget = other.name
        }
    }

    internal fun reviewKeePassComparison(password: String, keyFile: ByteArray?) {
        val current = keepass ?: return
        val revision = keepassWorkspace?.revision ?: return
        val other = comparisonSource ?: return
        val owner = comparisonOwner
        run { token ->
            try {
                val result = compareNativeKeePass(current, revision, activeName, other.source, other.name,
                    KdbxCredentials(password.takeUnless { it.isEmpty() && keyFile != null }, keyFile))
                try {
                    check(token)
                    if (owner != comparisonOwner || current !== keepass) throw CancellationException("Comparison closed")
                    comparison = result; comparisonPlan = result.plan
                } catch (failure: Throwable) { result.close(); throw failure }
            } finally { keyFile?.fill(0) }
        }
    }

    internal suspend fun checkLocalKeePassRevision() {
        val engine = keepass ?: return
        val ws = keepassWorkspace ?: return
        if (busy || ws.security == null || !ws.writable || localSelection == null) return
        try {
            engine.validateRevision(ws.revision)
        } catch (failure: KeePassProviderException) {
            if (engine !== keepass || keepassWorkspace !== ws || busy) return
            if (failure.code !in setOf(KeePassFailureCode.CONFLICT, KeePassFailureCode.NOT_FOUND)) return
            keepassConflict = true
            keepassWorkspace = ws.copy(writable = false)
            keepassDetail = keepassDetail?.let { it.copy(entry = it.entry.copy(writable = false)) }
            problem = ProviderProblem.CONFLICT
        }
    }

    internal val autoTypeAvailable get() = local.autoTypeAvailable

    internal suspend fun checkedAutoTypeEntry(selected: NativeKeePassEntryDetail): NativeKeePassEntryDetail {
        val engine = checkNotNull(keepass)
        check(!busy && !writeFrozen && keepassDetail === selected && !selected.historical)
        val result = engine.checkedEntry(selected.entry.id, selected.sourceRevision)
        check(engine === keepass && keepassDetail === selected && !busy && !writeFrozen && selected == result)
        return result
    }

    internal var syncUncertain by mutableStateOf(false)
        private set
    internal val comparisonLocation get() = comparisonSource?.location
    internal val canSyncKeePass get() = comparison?.canSynchronize == true && keepassWorkspace?.writable == true && !writeFrozen

    internal fun synchronizeKeePass(choices: Map<String, CompareChoice>) {
        val reviewed = comparison ?: return
        if (busy || !canSyncKeePass) return
        run { token ->
            try {
                otherLocals.values.filter { it.selection.location == comparisonLocation }.forEach { releaseLocal(it.key) }
                val updated = reviewed.synchronize(choices)
                check(token)
                if (comparison !== reviewed) return@run
                keepassWorkspace = updated
                keepassDetail = null
                selectedGroup = null
                trash = false
                navigationRevision++
                message = true
                closeKeePassComparison()
            } catch (failure: KeePassProviderException) {
                if (comparison !== reviewed) throw failure
                syncUncertain = failure.code == KeePassFailureCode.WRITE_UNCERTAIN
                if (syncUncertain || failure.code == KeePassFailureCode.CONFLICT) {
                    closeKeePassComparison()
                }
                throw failure
            }
        }
    }

    internal fun writeKeePassComparison(choices: Map<String, CompareChoice>, password: String) {
        val reviewed = comparison ?: return
        val other = comparisonSource ?: return
        val owner = comparisonOwner
        if (busy || writeFrozen) return
        run { token ->
            val target = local.choose(true) ?: return@run
            check(token)
            if (owner != comparisonOwner || reviewed !== comparison) return@run
            require(target.location != other.location && target.location != localSelection?.location)
            reviewed.writeResult(target.source, choices, password)
            check(token)
            if (owner != comparisonOwner) return@run
            closeKeePassComparison()
            val name = if (target.location.startsWith("monica-kdbx:")) "merged.kdbx" else target.name
            openLocal(target.copy(name = name), false, name, KdbxCredentials(password), token)
            message = true
        }
    }

    internal fun selectKeePassFile(onSelected: (LocalKeePassSelection) -> Unit) {
        run { token ->
            val selection = local.choose(false) ?: return@run
            check(token)
            onSelected(selection)
        }
    }
    internal fun openSelectedKeePass(selection: LocalKeePassSelection, password: String, keyFile: ByteArray?) {
        run(freezeOnConflict = false) { token -> try {
            openLocal(selection, false, selection.name, KdbxCredentials(password, keyFile), token)
        } finally { keyFile?.fill(0) } }
    }
    fun chooseKeePass(create: Boolean, name: String, password: String, keyFile: ByteArray? = null) {
        run(freezeOnConflict = false) { token ->
            try {
                val selection = local.choose(create) ?: return@run
                check(token)
                openLocal(selection, create, name, KdbxCredentials(password, keyFile), token)
            } finally { keyFile?.fill(0) }
        }
    }
    fun chooseKeyFile(onSelected: (ExchangeFile) -> Unit) {
        run { token ->
            val file = files.openBounded(listOf(ExchangeFileType("KeePass key file", listOf("key", "keyx", "xml"))), 4 * 1024 * 1024) ?: return@run
            try { check(token); onSelected(file) } catch (failure: Exception) { file.bytes.fill(0); throw failure }
        }
    }
    fun openSavedKeePass(value: SavedKeePassConnection, password: String, keyFile: ByteArray? = null) {
        run(freezeOnConflict = false) { token -> try {
            val selection = LocalKeePassSelection(value.name, value.location, local.source(value.location))
            openLocal(selection, false, value.name, KdbxCredentials(password, keyFile), token)
        } finally { keyFile?.fill(0) } }
    }
    fun copyKeePassForEditing(password: String, keyFile: ByteArray? = null) {
        val selection = localSelection ?: return
        if (!editableKeePassCopyAvailable) return
        run(freezeOnConflict = false) { token -> try {
            val copied = local.copyForEditing(selection.location)
            check(token)
            openLocal(copied, false, copied.name, KdbxCredentials(password, keyFile), token)
        } finally { keyFile?.fill(0) } }
    }
    fun exportLocalKeePass() {
        val selected = localSelection ?: return
        val workspace = keepassWorkspace ?: return
        run { token ->
            val snapshot = selected.source.read()
            try {
                check(token)
                if (snapshot.revision != workspace.revision) throw KeePassProviderException(KeePassFailureCode.CONFLICT)
                files.save(ExchangeSaveRequest(selected.name, snapshot.bytes, "application/octet-stream"))
                check(token)
            } finally { snapshot.bytes.fill(0) }
        }
    }
    private suspend fun openLocal(selection: LocalKeePassSelection, create: Boolean, name: String, credentials: KdbxCredentials, token: Long) {
        val saved = connections.localKeePass.firstOrNull { it.location == selection.location }
            ?: SavedKeePassConnection(vault.createEntryId(), selection.name, selection.location)
        val candidate = keepassFactory(selection.source)
        val result = try {
            val opened = when {
                create -> candidate.create(name.ifBlank { selection.name }, credentials)
                credentials.password == "" && credentials.keyFileBytes != null -> try {
                    candidate.open(KdbxCredentials(keyFileBytes = credentials.keyFileBytes))
                } catch (failure: KeePassProviderException) {
                    if (failure.code != KeePassFailureCode.INVALID_CREDENTIALS) throw failure
                    check(token)
                    candidate.open(credentials)
                }
                else -> candidate.open(credentials)
            }
            check(token)
            if (saved !in connections.localKeePass) persist(connections.copy(localKeePass = connections.localKeePass + saved), token)
            check(token)
            opened
        } catch (failure: Throwable) {
            candidate.lock()
            throw failure
        }
        val automation = selection.source as? KeePassAutomation
        automation?.backup = saved.backup
        activateLocal(OpenLocal(saved, selection, candidate, result, vault.sessionGeneration))
        automation?.trigger(KeePassEvent.OPENED, result.revision) { check(token) }

    }

    fun connectWebDav(name: String, account: WebDavAccount, trustFingerprint: String? = null) {
        run { token ->
            val identity = webDavProviderIdentity(account)
            val existing = connections.webDav.filter { webDavProviderIdentity(it.account) == identity }.let { matches ->
                matches.firstOrNull { "webdav:${it.id}" in connections.pendingWrites } ?: matches.firstOrNull()
            }
            val accepted = account.copy(trustedCertificateSha256 = trustFingerprint ?: account.trustedCertificateSha256)
            if (trustFingerprint != null) {
                val challenged = certificate ?: throw WebDavException(WebDavErrorKind.UNSAFE_TARGET, "Certificate challenge missing")
                if (challenged.fingerprintSha256 != trustFingerprint || challengedEndpoint != identity) throw WebDavException(WebDavErrorKind.UNSAFE_TARGET, "Certificate challenge changed")
            }
            val client = webDavFactory(accepted)
            try {
                val entries = try { client.list() } catch (error: UntrustedWebDavCertificate) { challengedEndpoint = identity; throw error }
                check(token)
                val saved = SavedWebDavConnection(existing?.id ?: vault.createEntryId(), name.ifBlank { existing?.name ?: "WebDAV" }, accepted)
                persist(connections.copy(webDav = connections.webDav.filterNot { it.id == saved.id } + saved), token)
                useWebDav(saved, client, entries)
            } finally { if (webDav !== client) client.close() }
        }
    }
    private var challengedEndpoint: String? = null
    internal fun forgetRemoteFile(key: String, path: String) {
        val files = connections.remoteKeePassFiles[key] ?: return
        if (path !in files || key in connections.pendingWrites) return
        run { token ->
            val remaining = files - path
            val next = if (remaining.isEmpty()) connections.remoteKeePassFiles - key
                else connections.remoteKeePassFiles + (key to remaining)
            persist(connections.copy(remoteKeePassFiles = next), token)
        }
    }
    fun openWebDav(value: SavedWebDavConnection) {
        run { token ->
            val client = webDavFactory(value.account)
            try {
                val entries = try { client.list() } catch (error: UntrustedWebDavCertificate) { challengedEndpoint = webDavProviderIdentity(value.account); throw error }; check(token)
                useWebDav(value, client, entries)
            } finally { if (webDav !== client) client.close() }
        }
    }
    private fun useWebDav(saved: SavedWebDavConnection, client: WebDavClient, entries: List<WebDavEntry>, preserveSourceRequest: Boolean = false) {
        if (webDav !== client) webDav?.close()
        leaveKeePass()
        resetViews(preserveSourceRequest); webDavConnection = saved; webDav = client
        localSelection = null; remoteKeePassPath = null; activeCloudFile = null
        clearProtectedDetail()
        activeKey = "webdav:${saved.id}"; activeName = saved.name
        webDavEntries = entries; directory = WebDavPath.Root; page = ProviderPage.WEBDAV
        certificate = null; reviewReady = writeFrozen
        navigationRevision++
    }
    fun browse(path: WebDavPath) {
        val client = webDav ?: return
        cancelRemoteBackupReview()
        run { token -> val entries = client.list(path); check(token)
            directory = path; webDavEntries = entries; page = ProviderPage.WEBDAV; reviewReady = writeFrozen
        }
    }
    fun openRemoteKeePass(path: WebDavPath, password: String, create: Boolean = false, name: String = path.name,
        keyFile: ByteArray? = null, savedId: String? = null) {
        val saved = if (savedId != null) connections.webDav.singleOrNull { it.id == savedId } else webDavConnection
        if (saved == null || busy || !foreground || !unlocked || !vault.isUnlocked) { keyFile?.fill(0); return }
        val key = "webdav:${saved.id}"
        if (savedId != null && (create || path.value !in connections.remoteKeePassFiles[key].orEmpty()) ||
            create && key in connections.pendingWrites) { keyFile?.fill(0); return }
        val request = sourceRequestVersion
        run(freezeOnConflict = false) { token ->
            var staged: WebDavClient? = null
            try {
                fun checkRequest() {
                    check(token)
                    if (request != sourceRequestVersion) throw CancellationException("Selection changed")
                }
                val client = if (savedId == null) {
                    check(activeKey == key)
                    checkNotNull(webDav)
                } else webDavFactory(saved.account).also { staged = it }
                val entries = if (savedId == null) null else client.list(path.parent).also { listing ->
                    checkRequest()
                    if (listing.none { !it.directory && it.path == path }) throw WebDavException(WebDavErrorKind.NOT_FOUND, "File not found")
                }
                val source = RemoteKeePassSource(client, path, { intent -> pendingDav(intent, token) }, { completed(token) }, { check(token) })
                val candidate = keepassFactory(source)
                val result = try {
                    val credentials = KdbxCredentials(password, keyFile)
                    val opened = if (create) candidate.create(name, credentials) else candidate.open(credentials)
                    checkRequest()
                    val recent = connections.remoteKeePassFiles[key].orEmpty()
                    if (recent.firstOrNull() != path.value) {
                        val ordered = listOf(path.value) + (recent - path.value)
                        val pinned = ordered.singleOrNull { remoteSourceKey(saved.id, it) == connections.defaultLoginSource }
                        val updated = if (pinned != null && pinned !in ordered.take(12)) ordered.take(11) + pinned else ordered.take(12)
                        persist(connections.copy(remoteKeePassFiles = connections.remoteKeePassFiles + (key to updated)), token)
                    }
                    checkRequest()
                    opened
                } catch (failure: Throwable) {
                    candidate.lock()
                    throw failure
                }
                if (entries != null) {
                    useWebDav(saved, client, entries, preserveSourceRequest = true)
                    directory = path.parent
                }
                keepass?.lock(); keepass = candidate
                activeName = path.name
                keepassWorkspace = result; keepassDetail = null; bitwardenView = null; localSelection = null
                remoteKeePassPath = path; selectedGroup = null; trash = false; page = ProviderPage.KEEPASS
                navigationRevision++
                reviewReady = writeFrozen
            } finally {
                keyFile?.fill(0)
                if (staged !== webDav) staged?.close()
            }
        }
    }
    fun selectKeePassEntry(id: String, historyIndex: Int? = null, onSelected: () -> Unit = {}) {
        val candidate = keepass ?: return
        val revision = keepassWorkspace?.revision ?: return
        run { token ->
            val result = if (historyIndex == null) candidate.entry(id) else candidate.checkedHistoryEntry(id, historyIndex, revision)
            check(token); keepassDetail = result; onSelected()
        }
    }

    internal data class KeePassHistoryPage(val number: Int, val versions: List<NativeKeePassHistoryVersion>)

    internal fun showKeePassHistoryPage(page: Int, previewNewest: ((Int) -> Unit)? = null) {
        val candidate = keepass ?: return
        val original = keepassDetail ?: return
        val id = original.entry.id
        val revision = original.sourceRevision
        if (busy || keepassWorkspace?.revision != revision) return
        run { token ->
            val versions = if (original.historyVersions.isNotEmpty()) original.historyVersions.newestFirst()
                else candidate.historyPage(id, page, revision)
            val newest = versions.firstOrNull() ?: return@run
            val preview = if (previewNewest != null) candidate.checkedHistoryEntry(id, newest.index, revision) else null
            check(token)
            if (candidate !== keepass || keepassDetail !== original || keepassWorkspace?.revision != revision) return@run
            keepassHistoryPage = KeePassHistoryPage(page, versions)
            if (preview != null) {
                keepassDetail = preview
                previewNewest?.invoke(newest.index)
            }
        }
    }

    fun applyKeePassHistory(id: String, index: Int, revision: String, delete: Boolean, onSaved: () -> Unit = {}) {
        val detail = keepassDetail ?: return
        if (detail.entry.recycled || detail.entry.id != id || detail.sourceRevision != revision || keepassWorkspace?.revision != revision ||
            (keepassHistoryPage?.versions ?: detail.historyVersions).none { it.index == index } || writeFrozen || busy) return
        mutateKeePass({ candidate ->
            if (delete) candidate.deleteHistory(id, index, revision) else candidate.restoreHistory(id, index, revision)
        }, onSaved = onSaved)
    }
    fun closeSteamCopy() {
        steamCopyOwner++
        localSteamSources = null; nativeSteamCopy = null; steamReview = null; steamTarget = null
        if (steamRunningOwner != null) job?.cancel()
        steamRunningOwner = null
    }
    val nativeSteamSourceName get() = activeName.takeIf {
        (keepass != null && keepassWorkspace != null || bitwardenView?.account?.requiresReauthentication == false) &&
            !writeFrozen && foreground && unlocked && vault.isUnlocked
    }
    fun protectedSteamOnlineReview(): ProtectedSteamOnlineReview? {
        val view = bitwardenView ?: return null
        val cipher = bitwardenDetail ?: return null
        if (busy || nativeSteamSourceName == null || keepass != null ||
            !com.monicapass.kmp.steam.BitwardenSteamPayload.protectedReadable(cipher)) return null
        return ProtectedSteamOnlineReview(view, cipher, session, navigationRevision, activeKey, detailRevision, activeName)
    }
    fun protectedSteamOnlineReviewCurrent(review: ProtectedSteamOnlineReview) =
        review.session == session && review.navigation == navigationRevision && review.key == activeKey &&
            review.detailVersion == detailRevision &&
            review.view == bitwardenView && bitwardenDetail?.id == review.cipher.id &&
            bitwardenDetail?.revisionDate == review.cipher.revisionDate && foreground && unlocked && vault.isUnlocked && !writeFrozen
    suspend fun acquireProtectedSteamSource(review: ProtectedSteamOnlineReview, password: String): com.monicapass.kmp.steam.NativeSteamSource {
        check(!busy && protectedSteamOnlineReviewCurrent(review)); currentCoroutineContext().ensureActive()
        busy = true; syncIssue = null; problem = null; stopBitwardenPageRefresh()
        var lease: BitwardenProtectedSteamLease? = null
        try {
            lease = (bitwarden.performProtectedCipherOperation(review.view.account, review.cipher.id,
                review.cipher.revisionDate, password, BitwardenProtectedAction.SteamOnlineSource) as BitwardenProtectedResult.SteamOnlineSource).lease
            currentCoroutineContext().ensureActive(); check(review.session)
            check(protectedSteamOnlineReviewCurrent(review))
            val granted = lease
            fun eligible() = review.session == session && review.navigation == navigationRevision && review.key == activeKey &&
                review.view == bitwardenView && foreground && unlocked && vault.isUnlocked && !busy && !writeFrozen
            return com.monicapass.kmp.steam.ProtectedBitwardenNativeSteamSource(review.key, review.sourceName, granted,
                ::eligible, writer = if (backupPayloads.available) { material, authenticated, writePassword ->
                    writeNativeBitwardenSteam(review.session, review.navigation, review.key, review.view, material.cipher,
                        material.attachmentId, material.payload.rawJson, authenticated, writePassword)
                } else null)
        } catch (failure: Throwable) {
            lease?.close()
            if (review.session == session) problem = when ((failure as? BitwardenVaultException)?.error) {
                BitwardenVaultError.AUTHENTICATION -> ProviderProblem.AUTHENTICATION
                BitwardenVaultError.CONFLICT -> ProviderProblem.CONFLICT
                else -> ProviderProblem.FAILED
            }
            throw failure
        } finally { if (review.session == session) busy = false }
    }
    fun nativeSteamSource(): com.monicapass.kmp.steam.NativeSteamSource? {
        if (nativeSteamSourceName == null || busy) return null
        bitwardenView?.let { initial ->
            if (keepass == null && activeKey == "bitwarden:${initial.account.providerIdentity()}") {
                val token = session; val key = activeKey; val navigation = navigationRevision
                fun eligible(view: BitwardenVaultView) = token == session && navigation == navigationRevision && activeKey == key && keepass == null &&
                    bitwardenView?.let { it.account.providerIdentity() == view.account.providerIdentity() &&
                        it.account.vaultKeyBase64 == view.account.vaultKeyBase64 && it.account.deviceIdentifier == view.account.deviceIdentifier &&
                        it.snapshot.encryptedSyncJson == view.snapshot.encryptedSyncJson && !it.account.requiresReauthentication } == true &&
                    foreground && unlocked && vault.isUnlocked && !writeFrozen &&
                    (!busy || nativeSteamCachePublication?.let { it.session == token && it.navigation == navigation } == true)
                return com.monicapass.kmp.steam.BitwardenNativeSteamSource(key, activeName, bitwarden, initial,
                    eligible = ::eligible, onSynced = { next ->
                        val before = bitwardenView ?: throw CancellationException("Steam source revoked")
                        if (busy || !eligible(before)) throw CancellationException("Steam source revoked")
                        val publication = NativeSteamCachePublication(token, navigation)
                        nativeSteamCachePublication = publication; busy = true
                        try { publishBitwarden(next, token, stillCurrent = { eligible(before) }) }
                        finally {
                            if (nativeSteamCachePublication === publication) {
                                if (token == session) busy = false
                                nativeSteamCachePublication = null
                            }
                        }
                    }, writer = if (backupPayloads.available) { before, cipher, attachmentId, maFile, authenticated ->
                        writeNativeBitwardenSteam(token, navigation, key, before, cipher, attachmentId, maFile, authenticated)
                    } else null)
            }
        }
        val candidate = keepass ?: return null
        val workspace = keepassWorkspace ?: return null
        if (nativeSteamSourceName == null || busy) return null
        val token = session; val key = activeKey
        return com.monicapass.kmp.steam.KeePassNativeSteamSource(activeSourceKey, activeName, candidate, workspace,
            eligible = { token == session && activeKey == key && keepass === candidate && keepassWorkspace?.revision == workspace.revision &&
                foreground && unlocked && vault.isUnlocked && !busy && !writeFrozen },
            onWritten = { result -> keepassWorkspace = result; keepassDetail = null; closeSteamCopy() })
    }
    private fun steamRun(action: suspend (Long, Long) -> Unit) {
        val owner = steamCopyOwner
        run { token ->
            steamRunningOwner = owner
            try { action(token, owner); checkSteamCopy(token, owner) }
            finally { if (steamRunningOwner == owner) steamRunningOwner = null }
        }
    }
    private fun checkSteamCopy(token: Long, owner: Long) {
        check(token)
        if (owner != steamCopyOwner) throw CancellationException("Steam copy review revoked")
    }
    fun chooseLocalSteam() {
        val workspace = keepassWorkspace ?: return
        val group = selectedGroup ?: workspace.rootGroupId
        if (page != ProviderPage.KEEPASS || writeFrozen || !workspace.writable || trash ||
            workspace.groups.none { it.id == group && !it.recycled && it.writable }) return
        steamRun { token, owner ->
            val generation = vault.sessionGeneration
            val values = vault.getSecureItems(); checkSteamCopy(token, owner)
            steamGeneration = generation; steamTarget = group to workspace.revision
            localSteamSources = values.filter { com.monicapass.kmp.domain.isLocalSteamItem(it) && !it.isDeleted }
        }
    }
    internal val loginTransfer = LoginTransferState(vault, backupPayloads.maintenance, onLocalChanged) { usesMdbx, action ->
        run { if (usesMdbx) mdbx.withTransfer(action) else action() }
    }
    init {
        mdbx.onSessionRevoked = {
            loginTransfer.revokeMdbx()
            if (searchVisible) clearSearch()
        }
    }

    internal fun openLoginTransfer() {
        val port = activeLoginPort() ?: return
        val locals = if (port.format == LoginFormat.BITWARDEN) otherLocals.keys.mapNotNull(::retained).flatMap { target ->
            target.workspace.groups.filterNot { it.recycled }.mapNotNull { group -> activeLoginPort(target, group.id) }
        } else emptyList()
        loginTransfer.open(port, mdbx.loginPort(), locals)
    }

    internal fun openMdbxLoginTransfer() {
        val port = mdbx.loginPort() ?: return
        val peer = activeLoginPort() ?: return mdbx.openLoginTransfer()
        loginTransfer.open(port, peer)
    }

    private fun activeLoginPort(retainedLocal: OpenLocal? = null, folderId: String? = null): LoginPort? {
        if (busy || trash || writeFrozen || !foreground || !unlocked || !vault.isUnlocked) return null
        val key = activeKey
        val token = session
        val selected = selectedGroup
        val group = folderId ?: selected
        var local = retainedLocal
        val navigation = navigationRevision
        fun active() {
            check(token)
            check(activeKey == key && navigationRevision == navigation && selectedGroup == selected && !trash && !writeFrozen)
            local?.let { check(retained(it.key) === it) }
        }
        val kp = local?.engine ?: keepass
        if (kp != null && (local != null || page == ProviderPage.KEEPASS && localConnection != null)) {
            var db = local?.workspace ?: keepassWorkspace ?: return null
            val destination = db.groups.singleOrNull { it.id == (group ?: db.rootGroupId) && !it.recycled } ?: return null
            return object : LoginPort {
                override val name = if (retainedLocal == null) "$activeName / ${destination.name}" else {
                    val groups = db.groups.associateBy { it.id }
                    val path = generateSequence(destination) { it.parentId?.let(groups::get) }.take(groups.size).toList().asReversed()
                    val saved = retainedLocal.saved
                    val label = if (connections.localKeePass.count { it.name == saved.name } > 1) saved.location else saved.name
                    (listOf(label) + path.map { it.name }).joinToString(" / ")
                }
                override val format = LoginFormat.KEEPASS
                override val writable = db.writable && destination.writable
                override val canRetireLocal = writable
                override suspend fun validate() {
                    active()
                    val target = local
                    if (target != null) validateLocal(target) else {
                        check(keepass === kp && keepassWorkspace === db)
                        kp.validateRevision(db.revision)
                    }
                    active()
                }
                override suspend fun rows(source: Boolean) = db.entries.filter {
                    !it.recycled && it.groupId == destination.id && (!source || it.passwordListEligible && it.plainLoginTitle)
                }.map { TransferRow(it.id, it.rawTitle) }
                override suspend fun prepare(original: VaultEntry, mapped: MappedLogin, source: LoginFormat): MappedLogin {
                    val history = original.passwordHistory.takeIf { it.isNotEmpty() && original.simpleHistory() &&
                        kp.acceptsLoginHistory(mapped.entry.keepassFields(), it, db.revision) }
                    return mapped.withAssets(original.transferFiles(format, source, db.supportsEntryCustomData), history)
                }
                override suspend fun read(id: String) = kp.checkedEntry(id, db.revision).localLogin(kp.loginAssets(id, db.revision))
                override suspend fun attachment(owner: String, file: VaultAttachment): ByteArray {
                    active()
                    val read = kp.checkedEntryWithAttachment(owner, db.revision, file.fileName, MAX_ATTACHMENT_BYTES)
                    try {
                        active()
                        check(read.detail.attachments.single { it.name == file.fileName }.hash == file.keepassBinaryRef)
                        return read.bytes
                    } catch (failure: Throwable) { read.bytes.fill(0); throw failure }
                }
                private fun publish(result: NativeKeePassWorkspace) {
                    active()
                    db = result
                    val old = local
                    if (old == null) {
                        keepassWorkspace = result
                        keepassDetail = null
                    } else {
                        val next = OpenLocal(old.saved, old.selection, kp, result, old.generation)
                        otherLocals = otherLocals + (old.key to next)
                        local = next
                    }
                }
                override val canRetireSource = writable
                override suspend fun retire(ids: Set<String>, checkDestination: suspend (Set<String>) -> Unit, onMoved: (Int) -> Unit) {
                    checkDestination(ids)
                    check(writable)
                    publish(kp.retireLogins(ids, destination.id, db.revision))
                    validate()
                    check(ids.all { id -> db.entries.single { it.id == id }.recycled })
                    onMoved(ids.size)
                }
                override suspend fun install(entry: VaultEntry, files: List<ByteArray>) {
                    val fields = entry.keepassFields()
                    val before = db.entries.mapTo(hashSetOf()) { it.id }
                    val uploads = entry.attachments.mapIndexed { i, file -> KeePassLoginFile(file.fileName, file.mimeType, files[i]) }
                    val result = if (uploads.isEmpty() && entry.passwordHistory.isEmpty())
                        kp.createEntry(destination.id, NativeKeePassEntryPatch(fields, expectedRevision = db.revision))
                    else kp.createLogin(destination.id, fields, uploads, entry.passwordHistory, db.revision)
                    publish(result)
                    val created = result.entries.single { it.id !in before && it.groupId == destination.id && !it.recycled }
                    val actual = kp.checkedEntry(created.id, result.revision).fields.associateBy { it.name }
                    check(fields.all { f -> actual[f.name]?.let { it.value == f.value && it.displayValue == f.value && (!f.protected || it.protected) } == true })
                    val saved = kp.loginAssets(created.id, result.revision)
                    check(saved.history == entry.passwordHistory.map { it.copy(id = "") })
                    val descriptors = checkNotNull(saved.files)
                    check(descriptors.size == uploads.size)
                    for (upload in uploads) {
                        val file = descriptors.single { it.fileName == upload.name && it.mimeType == upload.mime }
                        val data = attachment(created.id, file)
                        try { check(data.contentEquals(upload.bytes)) } finally { data.fill(0) }
                    }
                }
            }
        } else if (page == ProviderPage.BITWARDEN) {
            var view = bitwardenView ?: return null
            if (view.account.requiresReauthentication || bitwardenRefreshing) return null
            val destination = group?.let { id -> view.folders.single { it.id == id }.name }
            return object : LoginPort {
                override val name = listOfNotNull(accountLabel(view.account), destination).joinToString(" / ")
                override val format = LoginFormat.BITWARDEN
                override val writable = true
                override val canRetireLocal = true
                override suspend fun validate() {
                    active()
                    check(bitwardenView === view && !view.account.requiresReauthentication)
                }
                override suspend fun rows(source: Boolean) = view.ciphers.filter {
                    it.deletedDate == null && it.folderId == group && (!source || it.type == 1 && it.editable &&
                        it.reprompt == 0 && it.organizationId == null && it.nativePasskeyCount == 0)
                }.map { TransferRow(it.id, it.name) }
                private val limit = 32 * 1024 * 1024 - 80
                override suspend fun read(id: String): MappedLogin {
                    val row = view.ciphers.single { it.id == id }
                    val mapped = row.localLogin()
                    val files = row.attachments
                    if (files.isEmpty() || files.size > MdbxAttachmentLimits.MAX_COUNT ||
                        files.distinctBy { it.id }.size != files.size || files.any { it.fileName.isBlank() || it.sizeBytes !in 65L..(limit + 80L) } ||
                        files.sumOf { it.sizeBytes } > MdbxAttachmentLimits.MAX_BYTES) return mapped
                    checkedView()
                    val assets = files.map { file ->
                        val bytes = bitwarden.downloadAttachmentBounded(view.account, id, file.id, limit)
                        try {
                            validate()
                            require(bytes.size in 1..limit)
                            VaultAttachment(file.id, VaultAttachment.SOURCE_BITWARDEN, file.fileName,
                                sizeBytes = bytes.size.toLong(), sha256Hex = providerSha256(bytes), createdAtEpochMillis = 0, updatedAtEpochMillis = 0)
                        } finally { bytes.fill(0) }
                    }
                    return mapped.withAssets(assets, mapped.entry.passwordHistory)
                }
                override suspend fun attachment(owner: String, file: VaultAttachment): ByteArray {
                    validate()
                    val row = view.ciphers.single { it.id == owner }
                    check(row.attachments.single { it.id == file.id }.fileName == file.fileName)
                    val bytes = bitwarden.downloadAttachmentBounded(view.account, owner, file.id, file.sizeBytes.toInt())
                    try {
                        validate()
                        check(bytes.size.toLong() == file.sizeBytes && providerSha256(bytes) == file.sha256Hex)
                        return bytes
                    } catch (failure: Throwable) { bytes.fill(0); throw failure }
                }
                override suspend fun prepare(original: VaultEntry, mapped: MappedLogin, source: LoginFormat): MappedLogin {
                    val files = original.transferFiles(format, source)?.takeIf { backupPayloads.available }
                    val history = original.passwordHistory.takeIf { rows -> rows.all { row ->
                        row.password.isNotEmpty() && row.legacyAndroidId == null && row.bitwardenHistoryExtras == null &&
                            (row.bitwardenLastUsedDate == null || runCatching {
                                java.time.Instant.parse(row.bitwardenLastUsedDate).toEpochMilli() == row.lastUsedAtEpochMillis
                            }.getOrDefault(false))
                    } }
                    val next = mapped.withAssets(files, history)
                    return if (files.orEmpty().any { it.mimeType != "application/octet-stream" })
                        MappedLogin(next.entry, next.retained, next.losses + TransferRole.OTHER) else next
                }
                private suspend fun checkedView(): BitwardenVaultView {
                    val latest = bitwarden.sync(view.account)
                    validate()
                    check(latest.account.providerIdentity() == view.account.providerIdentity() && latest.account.vaultKeyBase64 == view.account.vaultKeyBase64 &&
                        !latest.account.requiresReauthentication && !latest.account.requiresReconciliation &&
                        !latest.account.serverDeleted && latest.account.securityOperationId == null &&
                        latest.ciphers == view.ciphers && latest.folders == view.folders)
                    return latest
                }
                override suspend fun recheckSource() { checkedView() }
                override val canRetireSource = backupPayloads.maintenance.available
                override suspend fun retire(ids: Set<String>, checkDestination: suspend (Set<String>) -> Unit, onMoved: (Int) -> Unit) {
                    for (id in ids) {
                        val fresh = checkedView()
                        val original = fresh.ciphers.single { it.id == id && it.folderId == group }
                        check(original.localLogin().losses.all { it == TransferRole.ATTACHMENT })
                        checkDestination(setOf(id))
                        pending(token)
                        val after = try { bitwarden.trashCipher(fresh.account, id, original.revisionDate) }
                        catch (failure: BitwardenVaultException) {
                            if (failure.error !in setOf(BitwardenVaultError.UNKNOWN_WRITE_RESULT, BitwardenVaultError.LOCKED)) completed(token)
                            throw failure
                        }
                        check(token)
                        check(after.account.providerIdentity() == fresh.account.providerIdentity() && after.account.vaultKeyBase64 == fresh.account.vaultKeyBase64 &&
                            !after.account.requiresReconciliation && after.ciphers.single { it.id == id }.deletedDate != null &&
                            after.ciphers.filterNot { it.id == id } == fresh.ciphers.filterNot { it.id == id })
                        publishBitwarden(after, token)
                        view = checkNotNull(bitwardenView)
                        completed(token)
                        onMoved(1)
                    }
                }
                override suspend fun install(entry: VaultEntry, files: List<ByteArray>) {
                    require(files.size == entry.attachments.size)
                    val draft = entry.bitwardenDraft(group)
                    val latest = checkedView()
                    pending(token)
                    val result = try { bitwarden.saveCipher(latest.account, draft) } catch (failure: BitwardenVaultException) {
                        if (failure.error !in setOf(BitwardenVaultError.UNKNOWN_WRITE_RESULT, BitwardenVaultError.LOCKED)) completed(token)
                        throw failure
                    }
                    check(token)
                    check(result.account.providerIdentity() == view.account.providerIdentity() && result.account.vaultKeyBase64 == view.account.vaultKeyBase64)
                    val existing = view.ciphers.mapTo(hashSetOf()) { it.id }
                    check(result.ciphers.filter { it.id in existing } == view.ciphers && result.folders == view.folders)
                    publishBitwarden(result, token)
                    view = checkNotNull(bitwardenView)
                    val created = view.ciphers.single { it.id !in existing && it.deletedDate == null && it.type == 1 }
                    fun verified(): BitwardenVaultCipher {
                        val saved = view.ciphers.single { it.id == created.id }
                        check(saved.editable && saved.type == 1 && saved.reprompt == 0 && saved.organizationId == null &&
                            saved.deletedDate == null && saved.nativePasskeyCount == 0 && saved.name == draft.name &&
                            saved.notes == draft.notes && saved.folderId == group && saved.favorite == draft.favorite &&
                            saved.uris == draft.uris && saved.customFields == draft.customFields &&
                            saved.passwordHistory == draft.passwordHistory.orEmpty() && draft.values.all { (k, v) -> saved.values[k].orEmpty() == v })
                        return saved
                    }
                    check(verified().attachments.isEmpty())
                    completed(token)
                    files.forEachIndexed { index, bytes ->
                        val before = verified()
                        val file = entry.attachments[index]
                        val fresh = checkedView()
                        pending(token)
                        val after = bitwarden.uploadAttachmentDurably(fresh.account, created.id, before.revisionDate,
                            file.fileName, bytes, attachmentJournal(token, key))
                        check(after.ciphers.filterNot { it.id == created.id } == view.ciphers.filterNot { it.id == created.id })
                        finishAttachment(after, token, key)
                        view = after
                        val saved = verified()
                        check(saved.attachments.size == index + 1 && saved.attachments.containsAll(before.attachments))
                        val added = saved.attachments.single { it !in before.attachments && it.fileName == file.fileName }
                        val read = bitwarden.downloadAttachmentBounded(view.account, created.id, added.id, bytes.size)
                        try { validate(); check(read.contentEquals(bytes)) } finally { read.fill(0) }
                    }
                    checkedView()
                }
            }
        }
        return null
    }

    fun copyLocalSteam(source: com.monicapass.kmp.domain.VaultSecureItem) {
        val target = steamTarget ?: return
        val candidate = keepass ?: return
        if (source !in localSteamSources.orEmpty() || writeFrozen || trash ||
            (selectedGroup ?: keepassWorkspace?.rootGroupId) != target.first) return
        steamRun { token, owner ->
            val current = vault.getSecureItems(); checkSteamCopy(token, owner)
            if (steamGeneration != vault.sessionGeneration || current.singleOrNull { it.id == source.id } != source)
                throw KeePassProviderException(KeePassFailureCode.CONFLICT)
            val bytes = LocalSteamFileCodec.encode(source)
            try {
                require(bytes.size in 1..KeePassSteamPayload.MAX_BYTES)
                val payload = SteamMaFileParser.parse(bytes, "local.maFile")
                checkSteamCopy(token, owner)
                val result = candidate.createEntryWithAttachment(target.first, KeePassSteamPayload.patch(payload),
                    KeePassSteamPayload.fileName(payload), bytes, target.second)
                checkSteamCopy(token, owner)
                keepassWorkspace = result; keepassDetail = null
                localSteamSources = null; steamTarget = null; message = true
            } finally { bytes.fill(0) }
        }
    }
    fun reviewNativeSteam() {
        val original = keepassDetail ?: return
        val revision = keepassWorkspace?.revision ?: return
        val candidate = keepass ?: return
        if (!nativeSteamCopyAvailable) return
        steamRun { token, owner ->
            val generation = vault.sessionGeneration
            val baseline = vault.getSecureItems(); checkSteamCopy(token, owner)
            val read = candidate.checkedEntryWithAttachment(original.entry.id, revision,
                KeePassSteamPayload.attachmentName(original), KeePassSteamPayload.MAX_BYTES)
            try {
                checkSteamCopy(token, owner)
                if (read.detail != original) throw KeePassProviderException(KeePassFailureCode.CONFLICT)
                val payload = KeePassSteamPayload.decode(read)
                checkSteamCopy(token, owner)
                steamReview = KeePassSteamReview(original, revision, payload, baseline, generation)
                nativeSteamCopy = original
            } finally { read.bytes.fill(0) }
        }
    }
    fun copyNativeSteam() {
        val review = steamReview ?: return
        val candidate = keepass ?: return
        if (nativeSteamCopy !== review.detail || keepassDetail !== review.detail) return
        steamRun { token, owner ->
            val read = candidate.checkedEntryWithAttachment(review.detail.entry.id, review.revision,
                KeePassSteamPayload.attachmentName(review.detail), KeePassSteamPayload.MAX_BYTES)
            try {
                checkSteamCopy(token, owner)
                val payload = KeePassSteamPayload.decode(read)
                if (read.detail != review.detail || payload != review.payload) throw KeePassProviderException(KeePassFailureCode.CONFLICT)
                vault.upsertLocalSteamImport(payload, review.baseline, review.generation, java.lang.System.currentTimeMillis())
                checkSteamCopy(token, owner); onLocalChanged(); checkSteamCopy(token, owner)
                nativeSteamCopy = null; steamReview = null; message = true
            } finally { read.bytes.fill(0) }
        }
    }
    fun mutateKeePass(action: suspend (NativeKeePassSession) -> NativeKeePassWorkspace, clearDetail: Boolean = false, onSaved: () -> Unit = {}) {
        val candidate = keepass ?: return
        if (writeFrozen) return
        val id = keepassDetail?.entry?.id
        run { token ->
            val result = action(candidate); check(token)
            keepassWorkspace = result
            val refreshed = if (clearDetail) null else id?.let { candidate.entry(it) }
            check(token)
            if (candidate !== keepass) return@run
            keepassDetail = refreshed
            message = true; onSaved()
        }
    }
    fun saveKeePass(id: String?, groupId: String, patch: NativeKeePassEntryPatch, onSaved: () -> Unit = {}) {
        mutateKeePass({ candidate ->
            val result = if (id == null) candidate.createEntry(groupId, patch) else candidate.updateEntry(id, patch)
            result
        }, clearDetail = id == null, onSaved = onSaved)
    }

    internal val supportsKeePassBackup get() = localSelection?.source is KeePassAutomation && localConnection != null

    internal fun configureKeePassBackup(config: KeePassBackup?, chooseFolder: Boolean = false) {
        val saved = localConnection ?: return
        val automation = localSelection?.source as? KeePassAutomation ?: return
        run { token ->
            val updated = if (chooseFolder) {
                val directory = local.chooseBackupDirectory() ?: return@run
                config?.copy(directory = directory) ?: KeePassBackup(directory)
            } else config
            check(token)
            check(saved == localConnection && automation === localSelection?.source)
            persist(connections.copy(localKeePass = connections.localKeePass.map {
                if (it == saved) saved.copy(backup = updated) else it
            }), token)
            automation.backup = updated
            message = true
        }
    }

    internal fun backupKeePassNow(onSaved: () -> Unit) {
        val automation = localSelection?.source as? KeePassAutomation ?: return
        val revision = keepassWorkspace?.revision ?: return
        run { token ->
            automation.trigger(KeePassEvent.MANUAL, revision) { check(token) }
            check(token)
            message = true
            onSaved()
        }
    }

    internal fun inspectKeePass(revision: String, publish: (KeePassInspection) -> Unit) {
        val engine = keepass ?: return
        run { token ->
            val report = engine.inspect(revision)
            check(token)
            if (keepass === engine && keepassWorkspace?.revision == revision) publish(report)
        }
    }

    internal suspend fun keePassIcon(revision: String, id: String) = keepass?.icon(revision, id)

    internal fun importKeePassIcon(revision: String, id: String?) {
        val engine = keepass ?: return
        if (writeFrozen) return
        run { token ->
            val file = files.openBounded(listOf(ExchangeFileType("PNG", listOf("png"), listOf("image/png"))), MAX_KEEPASS_ICON_BYTES) ?: return@run
            try {
                check(token)
                check(engine === keepass)
                val result = engine.applyChange(revision, KeePassChange.Icon(id, file.displayName, file.bytes))
                check(token)
                keepassWorkspace = result
                keepassDetail = null
                message = true
            } finally { file.bytes.fill(0) }
        }
    }

    fun addKeePassAttachment(id: String) {
        mutateKeePass({ candidate ->
            val file = files.openBounded(listOf(ExchangeFileType("Attachment", listOf("*"))), MAX_ATTACHMENT_BYTES)
                ?: return@mutateKeePass candidate.workspace()
            try { candidate.addAttachment(id, file.displayName, file.bytes) } finally { file.bytes.fill(0) }
        })
    }
    fun downloadKeePassAttachment(id: String, name: String, historyIndex: Int? = null) {
        val candidate = keepass ?: return
        run { token ->
            if (files is StreamingExportGateway) {
                val revision = keepassWorkspace?.revision ?: return@run
                files.saveStream(name, { check(token) }) { sink ->
                    check(token)
                    candidate.streamAttachment(id, name, historyIndex, revision, sink)
                }
                return@run
            }
            val bytes = candidate.readAttachment(id, name, historyIndex)
            try { check(token); files.save(ExchangeSaveRequest(name, bytes, "application/octet-stream")); check(token) }
            finally { bytes.fill(0) }
        }
    }

    fun createDirectory(name: String) {
        val client = webDav ?: return
        if (writeFrozen) return
        run { token ->
            val path = directory.child(name)
            pendingDav(PendingWebDavWrite("directory", path.value), token); check(token)
            client.createDirectory(path); check(token); completed(token)
            webDavEntries = client.list(directory); check(token)
        }
    }
    fun backup(name: String) {
        val client = webDav ?: return
        if (writeFrozen) return
        run { token ->
            require(name.endsWith(".mkv-backup"))
            val path = directory.child(name)
            val bytes = vault.exportEncryptedBackup()
            try { require(bytes.size <= WebDavClient.DEFAULT_MAX_FILE_BYTES); check(token); pendingDav(PendingWebDavWrite("create", path.value, newSha256 = providerSha256(bytes)), token); handleWrite(client.create(path, bytes), token)
                webDavEntries = client.list(directory); check(token)
            } finally { bytes.fill(0) }
        }
    }
    fun downloadRemote(value: WebDavEntry) {
        val client = webDav ?: return
        run { token ->
            val read = client.read(value.path)
            try { check(token); files.save(ExchangeSaveRequest(value.name, read.bytes, "application/octet-stream")); check(token) }
            finally { read.bytes.fill(0) }
        }
    }
    internal fun cancelRemoteBackupReview() {
        remoteBackupRead?.cancel()
        remoteBackupRead = null
        selectedRemoteBackup = null
        remoteBackupReview = null
    }

    internal fun reviewRemoteBackup(entry: WebDavEntry) = readRemoteBackup(entry, null, "")

    internal fun restoreRemoteBackup(review: RemoteBackupReview, password: String) {
        if (remoteBackupReview !== review || password.isBlank()) return
        readRemoteBackup(review.entry, review, password)
    }

    private fun readRemoteBackup(entry: WebDavEntry, review: RemoteBackupReview?, password: String) {
        val client = webDav ?: return
        if (!canStartConnection || page != ProviderPage.WEBDAV) return
        cancelRemoteBackupReview()
        if (!remoteRestoreEnabled) {
            problem = ProviderProblem.UNCERTAIN
            return
        }
        if (entry.directory || entry.path.parent != directory || !entry.path.name.endsWith(".mkv-backup") ||
            webDavEntries.none { it === entry }) {
            problem = ProviderProblem.CONFLICT
            return
        }
        selectedRemoteBackup = entry
        run { token ->
            if (selectedRemoteBackup !== entry) return@run
            remoteBackupRead = currentCoroutineContext().job
            try {
                val target = review?.target ?: vault.importTarget(forRestore = true)
                check(token)
                val limit = review?.revision?.sizeBytes ?: entry.sizeBytes ?: WebDavClient.DEFAULT_MAX_FILE_BYTES.toLong()
                require(limit in 1L..WebDavClient.DEFAULT_MAX_FILE_BYTES.toLong())
                val read = client.read(entry.path, limit.toInt())
                try {
                    currentCoroutineContext().ensureActive()
                    check(token)
                    // A weak or missing ETag cannot identify the bytes reviewed by the user.
                    if (read.bytes.size.toLong() !in 1L..limit || read.bytes.size.toLong() != read.revision.sizeBytes ||
                        entry.sizeBytes?.let { it != read.revision.sizeBytes } == true ||
                        entry.etag?.let { it != read.revision.etag } == true ||
                        review != null && review.revision != read.revision || providerSha256(read.bytes) != read.revision.sha256)
                        throw WebDavException(WebDavErrorKind.CONFLICT, "Backup changed")
                    currentCoroutineContext().ensureActive()
                    check(token)
                    if (remoteRestoreBlocked || automaticBackups.busy || folderBackups.busy)
                        throw ProviderConnectionPendingWriteException()
                    if (review == null) {
                        remoteBackupReview = RemoteBackupReview(entry, target, read.revision)
                    } else {
                        remoteBackupRead = null
                        selectedRemoteBackup = null
                        when (val result = vault.restoreEncryptedBackup(read.bytes, password, target = target)) {
                            VaultRestoreResult.Success -> {
                                // A successful restore publishes the next vault generation before returning.
                                if (session == token && vault.isUnlocked && vault.sessionGeneration == target.generation + 1) {
                                    try { onVaultRestored() } finally { if (session == token) lock() }
                                }
                            }
                            VaultRestoreResult.InvalidCredentials -> problem = ProviderProblem.AUTHENTICATION
                            is VaultRestoreResult.StorageFailure -> problem = if (result.reviewRequired) ProviderProblem.CONFLICT else ProviderProblem.FAILED
                            is VaultRestoreResult.Corrupted -> problem = ProviderProblem.FAILED
                        }
                    }
                } finally { read.bytes.fill(0) }
            } finally {
                if (session == token) {
                    remoteBackupRead = null
                    if (remoteBackupReview == null) selectedRemoteBackup = null
                }
            }
        }
    }
    fun moveRemote(value: WebDavEntry, destination: WebDavPath) {
        val client = webDav ?: return
        if (writeFrozen || value.directory) return
        run { token ->
            if (value.path == destination) throw WebDavException(WebDavErrorKind.UNSAFE_TARGET, "Choose a different destination")
            val read = client.read(value.path)
            read.bytes.fill(0); check(token)
            if (!read.revision.canReplace) throw WebDavException(WebDavErrorKind.UNSUPPORTED_REVISION, "File has no strong revision")
            if (value.etag != read.revision.etag) throw WebDavException(WebDavErrorKind.CONFLICT, "File changed")
            pendingDav(PendingWebDavWrite("move", value.path.value, destination.value, read.revision.sha256, read.revision.sha256, read.revision.etag), token)
            handleWrite(client.move(value.path, destination, read.revision), token)
            if (activeKey in connections.pendingWrites) return@run
            webDavEntries = client.list(directory); check(token)
        }
    }
    private suspend fun handleWrite(result: WebDavWriteResult, token: Long) {
        check(token)
        when (result) {
            is WebDavWriteResult.Written -> completed(token)
            WebDavWriteResult.Conflict -> { completed(token, confirmed = false); throw WebDavException(WebDavErrorKind.CONFLICT, "File changed") }
            is WebDavWriteResult.Uncertain -> { problem = ProviderProblem.UNCERTAIN; message = false }
        }
    }
    /** The UI requests fresh evidence of the exact pending target; unrelated browsing cannot clear it. */
    fun acknowledgeReviewedWrites() {
        val client = webDav ?: return
        val intent = connections.pendingWebDavWrites[activeKey] ?: return
        run { token ->
            suspend fun readRevision(path: String): WebDavRevision? = try {
                val read = client.read(WebDavPath(path))
                try { check(token); read.revision } finally { read.bytes.fill(0) }
            } catch (error: WebDavException) { if (error.kind == WebDavErrorKind.NOT_FOUND) null else throw error }
            val source = if (intent.operation == "directory") null else readRevision(intent.source)
            val verified = when (intent.operation) {
                "create", "recovery" -> source != null && source.sha256 == intent.newSha256
                "replace" -> source != null && source.sha256 == intent.newSha256 &&
                    intent.recoveryPath?.let { readRevision(it)?.sha256 == intent.expectedSha256 } == true
                "move" -> {
                    val destination = intent.destination?.let { readRevision(it) }
                    source == null && destination?.sha256 == intent.expectedSha256
                }
                "directory" -> client.list(WebDavPath(intent.source).parent).any { it.path.value == intent.source && it.directory }
                else -> false
            }
            check(token)
            if (verified) { completed(token); reviewReady = false } else problem = ProviderProblem.UNCERTAIN
        }
    }

    fun loginBitwarden(url: String, email: String, password: String, captchaResponse: String? = null) {
        if (busy) return
        val attempt = ++authRevision
        reauthenticating = false; recoveringAccountSecurity = false
        run { token -> acceptLogin(bitwarden.beginLogin(url, email, password, captchaResponse), token, attempt) }
    }
    fun reauthenticateBitwarden(password: String, captchaResponse: String? = null) {
        val account = bitwardenView?.account ?: return
        if (busy) return
        clearProtectedDetail()
        val attempt = ++authRevision
        reauthenticating = true
        recoveringAccountSecurity = false
        run { token -> acceptLogin(bitwarden.reauthenticate(account, password, captchaResponse), token, attempt, account) }
    }
    fun recoverBitwardenAccountSecurity(password: String, captchaResponse: String? = null) {
        val account = bitwardenView?.account ?: return
        val record = accountSecurityRecord ?: return
        if (!accountSecurityRecoveryAvailable || busy) return
        cancelProtectedOperation()
        val attempt = ++authRevision
        reauthenticating = true; recoveringAccountSecurity = true
        run { token -> acceptLogin(bitwarden.recoverAccountSecurity(account, record.id, password, accountSecurityJournal(token, activeKey), captchaResponse), token, attempt, account) }
    }
    fun changeBitwardenAccountSecurity(password: String, action: BitwardenAccountSecurityAction, onSaved: () -> Unit = {}) {
        val account = bitwardenView?.account ?: return
        if (!accountSecurityAvailable || busy) return
        run { token ->
            val owner = ++protectedOperationRevision
            protectedOperationPending = true
            try {
                val outcome = bitwarden.changeAccountSecurity(account, password, action, accountSecurityJournal(token, activeKey))
                check(token)
                if (owner != protectedOperationRevision) throw CancellationException("Account operation revoked")
                persist(connections.copy(bitwarden = connections.bitwarden.map {
                    if (it.account.providerIdentity() == outcome.account.providerIdentity()) it.copy(account = outcome.account) else it
                }), token)
                clearProtectedDetail(); bitwardenView = bitwardenView?.copy(account = outcome.account, accountSecuritySupported = false)
                problem = if (outcome.record.phase == BitwardenAccountSecurityPhase.UNCERTAIN) ProviderProblem.UNCERTAIN else null
                message = outcome.record.phase == BitwardenAccountSecurityPhase.CONFIRMED; onSaved()
            } finally { if (owner == protectedOperationRevision) protectedOperationPending = false }
        }
    }
    private fun accountSecurityJournal(token: Long, key: String) = BitwardenAccountSecurityVaultJournal(vault, backupPayloads, key,
        { check(token) }, { connections }, { persist(it, token) })
    fun exportBitwardenAccountRecovery() {
        val record = accountSecurityRecord ?: connections.bitwardenAccountSecurityHistory[activeKey]?.lastOrNull() ?: return
        if (!accountSecurityExportAvailable) return
        run { token ->
            val bytes = backupPayloads.read(record.id)
            try {
                check(token); check(providerSha256(bytes) == record.recoverySha256)
                files.save(ExchangeSaveRequest("monica-account-recovery.mkv-backup", bytes, "application/octet-stream"))
                check(token)
            } finally { bytes.fill(0) }
        }
    }
    fun submitTwoFactor(code: String, provider: Int) {
        val pending = challenge ?: return
        val attempt = authRevision
        val expected = if (reauthenticating) bitwardenView?.account else null
        run { token -> acceptLogin(bitwarden.submitTwoFactor(pending.pendingSessionId, code, provider), token, attempt, expected) }
    }
    fun emailTwoFactor() {
        val pending = challenge ?: return
        run { token -> val sent = bitwarden.requestEmailCode(pending.pendingSessionId); check(token); message = sent }
    }
    fun cancelLogin() {
        authRevision++
        if (reauthenticating || challenge != null) job?.cancel()
        challenge?.let { bitwarden.cancelLogin(it.pendingSessionId) }
        challenge = null; captchaSiteKey = null; reauthenticating = false; recoveringAccountSecurity = false
    }
    private suspend fun acceptLogin(result: BitwardenVaultLoginResult, token: Long, attempt: Long, expected: BitwardenVaultAccount? = null) {
        check(token)
        currentCoroutineContext().ensureActive()
        if (attempt != authRevision) {
            if (result is BitwardenVaultLoginResult.ChallengeRequired) bitwarden.cancelLogin(result.challenge.pendingSessionId)
            return
        }
        reviewReady = false
        when (result) {
            is BitwardenVaultLoginResult.Ready -> {
                if (expected != null && (expected.providerIdentity() != result.view.account.providerIdentity() || expected.vaultKeyBase64 != result.view.account.vaultKeyBase64))
                    throw BitwardenVaultException(BitwardenVaultError.IDENTITY_MISMATCH)
                if (recoveringAccountSecurity) finishBitwardenAccountSecurity(result.view, token)
                else publishBitwarden(result.view, token, reauthenticated = expected != null)
                leaveKeePass()
                activeKey = "bitwarden:${result.view.account.providerIdentity()}"; activeName = result.view.account.email
                challenge = null; captchaSiteKey = null; reauthenticating = false; recoveringAccountSecurity = false
                page = ProviderPage.BITWARDEN; query = ""; selectedGroup = null; trash = false
                navigationRevision++
                outbox.authenticate(result.view.account)
                drainOutbox(token)
            }
            is BitwardenVaultLoginResult.ChallengeRequired -> challenge = result.challenge
            is BitwardenVaultLoginResult.CaptchaRequired -> { captchaSiteKey = result.siteKey ?: ""; problem = ProviderProblem.AUTHENTICATION }
            is BitwardenVaultLoginResult.Failure -> throw BitwardenVaultException(result.error)
        }
    }
    private suspend fun finishBitwardenAccountSecurity(view: BitwardenVaultView, token: Long) {
        val key = "bitwarden:${view.account.providerIdentity()}"
        val record = connections.pendingBitwardenAccountSecurity[key] ?: error("Account recovery missing")
        check(record.phase == BitwardenAccountSecurityPhase.RECOVERED && view.account.securityOperationId == null && !view.account.serverDeleted)
        val previous = connections.bitwarden.single { it.account.providerIdentity() == view.account.providerIdentity() }
        check(previous.account.vaultKeyBase64 == view.account.vaultKeyBase64 && previous.account.securityOperationId == record.id)
        persist(connections.copy(
            bitwarden = connections.bitwarden.map { if (it.account.providerIdentity() == view.account.providerIdentity()) SavedBitwardenConnection(view.account, view.snapshot) else it },
            pendingWrites = connections.pendingWrites - key,
            pendingBitwardenAccountSecurity = connections.pendingBitwardenAccountSecurity - key,
            bitwardenAccountSecurityHistory = connections.bitwardenAccountSecurityHistory + (key to (connections.bitwardenAccountSecurityHistory[key].orEmpty() + record)),
        ), token)
        clearProtectedDetail(); bitwardenView = view; message = true
    }
    private suspend fun publishBitwarden(view: BitwardenVaultView, token: Long, reauthenticated: Boolean = false, stillCurrent: () -> Boolean = { true }) {
        check(token)
        if (!stillCurrent()) throw CancellationException("Provider publication revoked")
        val previous = connections.bitwarden.firstOrNull { it.account.providerIdentity() == view.account.providerIdentity() }
        if (previous != null && previous.account.vaultKeyBase64 != view.account.vaultKeyBase64)
            throw BitwardenVaultException(BitwardenVaultError.IDENTITY_MISMATCH)
        val retained = view.copy(account = view.account.copy(
            requiresReconciliation = view.account.requiresReconciliation || previous?.account?.requiresReconciliation == true,
            requiresReauthentication = view.account.requiresReauthentication || !reauthenticated && previous?.account?.requiresReauthentication == true,
            securityOperationId = view.account.securityOperationId ?: previous?.account?.securityOperationId,
            serverDeleted = view.account.serverDeleted || previous?.account?.serverDeleted == true,
        ))
        val saved = SavedBitwardenConnection(retained.account, retained.snapshot)
        persist(connections.copy(bitwarden = if (previous == null) connections.bitwarden + saved
            else connections.bitwarden.map { if (it === previous) saved else it }), token)
        if (!stillCurrent()) throw CancellationException("Provider publication revoked")
        clearProtectedDetail()
        bitwardenView = retained
    }
    fun openBitwarden(saved: SavedBitwardenConnection) = openBitwarden(saved) {}
    private fun openBitwarden(saved: SavedBitwardenConnection, uploadPending: Boolean = true, onOpened: () -> Unit) {
        if (!busy) cancelSteamReplacementHistory()
        clearProtectedDetail()
        run(onSuccess = onOpened) { token ->
            val current = connections.bitwarden.singleOrNull { it.account.providerIdentity() == saved.account.providerIdentity() }
                ?: throw BitwardenVaultException(BitwardenVaultError.IDENTITY_MISMATCH)
            if (saved.account.vaultKeyBase64 != current.account.vaultKeyBase64) throw BitwardenVaultException(BitwardenVaultError.IDENTITY_MISMATCH)
            val view = bitwarden.restoreCached(current.account, current.snapshot); check(token)
            check(view.account.providerIdentity() == current.account.providerIdentity() && view.account.vaultKeyBase64 == current.account.vaultKeyBase64)
            activateAccount(view)
            if (uploadPending) drainOutbox(token)
        }
    }
    private class BitwardenCacheFailure(cause: Exception) : Exception(cause)

    private suspend fun refreshBitwarden(account: BitwardenVaultAccount, token: Long, current: () -> Boolean) {
        var stage = BitwardenSyncStage.REFRESH
        try {
            val view = bitwarden.sync(account)
            currentCoroutineContext().ensureActive()
            check(token)
            if (!current()) throw CancellationException("Refresh cancelled")
            if (view.account.providerIdentity() != account.providerIdentity() || view.account.vaultKeyBase64 != account.vaultKeyBase64)
                throw BitwardenVaultException(BitwardenVaultError.IDENTITY_MISMATCH)
            stage = BitwardenSyncStage.CACHE
            publishBitwarden(view.copy(account = view.account.copy(requiresReconciliation = writeFrozen || view.account.requiresReconciliation)), token, stillCurrent = current)
            if (syncIssue != null) {
                syncIssue = null
                problem = null
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            check(token)
            if (!current()) throw CancellationException("Refresh cancelled")
            syncIssue = BitwardenSyncIssue(stage, (failure as? BitwardenVaultException)?.error)
            if (stage == BitwardenSyncStage.CACHE && failure !is ProviderConnectionConflictException) throw BitwardenCacheFailure(failure)
            throw failure
        }
    }

    var loginInbox by mutableStateOf<BitwardenLoginInbox?>(null)
        private set
    fun closeLoginInbox() { loginInbox = null }
    fun reviewLogins() {
        val view = bitwardenView ?: return
        if (writeFrozen || busy) return
        loginInbox = null
        run { token ->
            val result = bitwarden.loginRequests(view.account)
            check(token)
            if (bitwardenView !== view) return@run
            if (view.account != result.account) publishBitwarden(view.copy(account = result.account), token)
            loginInbox = result
        }
    }
    fun answerLogin(shown: BitwardenLoginRequest, approve: Boolean, password: String) {
        val view = bitwardenView ?: return
        val inbox = loginInbox ?: return
        if (busy || writeFrozen || inbox.account != view.account || inbox.requests.none { it === shown }) return
        loginInbox = null
        run { token ->
            val updated = bitwarden.answerLogin(view.account, shown, approve, password)
            check(token)
            if (bitwardenView !== view) return@run
            if (updated != view.account) publishBitwarden(view.copy(account = updated), token)
            message = true
        }
    }

    fun syncBitwarden() {
        val account = bitwardenView?.account ?: return
        if (account.requiresReauthentication) { problem = ProviderProblem.AUTHENTICATION; return }
        if (!busy) { cancelSteamReplacementRecovery(); cancelSteamReplacementHistory() }
        clearProtectedDetail()
        run { token ->
            drainOutbox(token, manual = true)
            refreshBitwarden(bitwardenView?.account ?: account, token) {
                bitwardenView?.account?.providerIdentity() == account.providerIdentity()
            }
            message = true
        }
    }
    fun selectBitwarden(id: String) { if (!busy) { stopBitwardenPageRefresh(); cancelProtectedOperation(); bitwardenDetailId = id } }
    fun revealProtectedBitwarden(password: String) {
        val account = bitwardenView?.account ?: return
        if (account.requiresReauthentication) { problem = ProviderProblem.AUTHENTICATION; return }
        val detail = bitwardenDetail ?: return
        if (detail.readOnlyReason != BitwardenVaultReadOnlyReason.PASSWORD_REQUIRED || busy) return
        val revision = ++detailRevision
        run { token ->
            val revealed = bitwarden.revealProtectedCipher(account, detail.id, detail.revisionDate, password)
            check(token); currentCoroutineContext().ensureActive()
            if (revision == detailRevision && bitwardenDetailId == detail.id && bitwardenView?.account?.providerIdentity() == account.providerIdentity())
                protectedDetail = revealed
        }
    }
    /** A lease belongs to the current rendered page, account and dialog/editor state. */
    fun beginBitwardenPageRefresh(inMonica: Boolean = false, periodic: Boolean = false): Long {
        stopBitwardenPageRefresh()
        val owner = refreshOwner
        val account = bitwardenView?.account ?: return owner
        if (searchVisible || visible == inMonica || account.serverDeleted || syncIssue?.stage == BitwardenSyncStage.UPLOAD) return owner
        if (account.requiresReauthentication) { problem = ProviderProblem.AUTHENTICATION; return owner }
        launchRefresh(owner, account, inMonica, delayed = true)
        if (periodic) {
            val token = session
            refreshTimer = scope.launch {
                while (isActive && owner == refreshOwner) {
                    delay(120_000)
                    if (!refreshEligible(owner, token, account, inMonica)) break
                    val latest = bitwardenView?.account ?: break
                    if (latest.requiresReauthentication || latest.serverDeleted || writeFrozen) break
                    if (refreshJob == null && syncIssue == null) launchRefresh(owner, latest, inMonica, delayed = false)
                }
            }
        }
        return owner
    }
    internal fun retryBitwardenRefresh() {
        val account = bitwardenView?.account ?: return
        if (syncIssue?.retryable != true || bitwardenRefreshing || account.requiresReauthentication || account.serverDeleted ||
            !refreshEligible(refreshOwner, session, account, !visible)) return
        refreshJob?.cancel()
        launchRefresh(refreshOwner, account, !visible, delayed = false)
    }
    private fun launchRefresh(owner: Long, account: BitwardenVaultAccount, inMonica: Boolean, delayed: Boolean) {
        val token = session
        refreshJob = scope.launch(start = CoroutineStart.LAZY) {
            try {
                if (delayed) delay(1_200)
                if (!refreshEligible(owner, token, account, inMonica)) return@launch
                bitwardenRefreshing = true
                refreshBitwarden(account, token) { refreshEligible(owner, token, account, inMonica) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (refreshEligible(owner, token, account, inMonica)) {
                    problem = when (failure) {
                        is BitwardenVaultException -> failure.error.problem()
                        is BitwardenCacheFailure -> ProviderProblem.LOCAL_SAVE
                        is ProviderConnectionConflictException -> ProviderProblem.CONFLICT
                        else -> ProviderProblem.FAILED
                    }
                    val blocked = (failure as? BitwardenVaultException)?.account
                    if (blocked != null && blocked.providerIdentity() == account.providerIdentity() && blocked.vaultKeyBase64 == account.vaultKeyBase64) {
                        try {
                            persist(connections.copy(bitwarden = connections.bitwarden.map {
                                if (it.account.providerIdentity() == blocked.providerIdentity()) it.copy(account = blocked) else it
                            }), token)
                            if (refreshEligible(owner, token, account, inMonica)) bitwardenView = bitwardenView?.copy(account = blocked)
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { if (refreshEligible(owner, token, account, inMonica)) problem = ProviderProblem.LOCAL_SAVE }
                    }
                }
            } finally {
                if (owner == refreshOwner && refreshJob === currentCoroutineContext()[Job]) {
                    bitwardenRefreshing = false
                    refreshJob = null
                }
            }
        }
        refreshJob?.start()
    }
    private fun refreshEligible(owner: Long, token: Long, account: BitwardenVaultAccount, inMonica: Boolean) = owner == refreshOwner && token == session &&
        unlocked && vault.isUnlocked && foreground && visible != inMonica && !busy && !searchVisible && page == ProviderPage.BITWARDEN && bitwardenDetailId == null &&
        bitwardenView?.account?.providerIdentity() == account.providerIdentity()
    fun endBitwardenPageRefresh(owner: Long) { if (owner == refreshOwner) stopBitwardenPageRefresh() }
    private fun stopBitwardenPageRefresh() {
        refreshOwner++
        refreshTimer?.cancel(); refreshTimer = null
        refreshJob?.cancel(); refreshJob = null; bitwardenRefreshing = false
    }
    fun mutateBitwarden(action: suspend (BitwardenVaultService, BitwardenVaultAccount) -> BitwardenVaultView, onSaved: () -> Unit = {}) {
        val account = bitwardenView?.account ?: return
        if (account.requiresReauthentication) { problem = ProviderProblem.AUTHENTICATION; return }
        if (writeFrozen) return
        run { token ->
            pending(token)
            try {
                val view = action(bitwarden, account); check(token); publishBitwarden(view, token); completed(token); onSaved()
            } catch (failure: BitwardenVaultException) {
                if (activeKey !in connections.pendingBitwardenAttachments && failure.error !in setOf(BitwardenVaultError.UNKNOWN_WRITE_RESULT, BitwardenVaultError.LOCKED)) completed(token)
                throw failure
            }
        }
    }
    fun addBitwardenAttachment(id: String, revision: String) {
        if (!backupPayloads.available) { problem = ProviderProblem.UNSUPPORTED; return }
        mutateBitwarden({ service, account ->
            val file = files.openBounded(listOf(ExchangeFileType("Attachment", listOf("*"))), 32 * 1024 * 1024)
                ?: return@mutateBitwarden bitwardenView!!
            try {
                val result = service.uploadAttachmentDurably(account, id, revision, file.displayName, file.bytes, attachmentJournal(session, activeKey))
                finishAttachment(result, session, activeKey)
                result
            } finally { file.bytes.fill(0) }
        })
    }
    /** Pick before requesting the password; the selected bytes never authorize an operation. */
    fun prepareProtectedBitwardenAttachment(id: String, revision: String) {
        if (!backupPayloads.available || writeFrozen || busy || bitwardenDetail?.let { it.id == id && it.protectedEditable && it.revisionDate == revision } != true) return
        val owner = detailRevision
        val key = activeKey
        run { token ->
            val file = files.openBounded(listOf(ExchangeFileType("Attachment", listOf("*"))), 32 * 1024 * 1024) ?: return@run
            var retained = false
            try {
                check(token)
                if (owner != detailRevision || bitwardenDetailId != id || activeKey != key) throw CancellationException("Attachment selection revoked")
                protectedAttachment?.file?.bytes?.fill(0)
                protectedAttachment = ProtectedAttachmentSelection(file, token, owner, key, id, revision)
                protectedAttachmentReady = true; retained = true
            } finally { if (!retained) file.bytes.fill(0) }
        }
    }
    fun uploadProtectedBitwardenAttachment(password: String, onSaved: () -> Unit = {}) {
        val selected = protectedAttachment ?: return
        if (selected.session != session || selected.detailRevision != detailRevision || selected.key != activeKey ||
            selected.cipherId != bitwardenDetailId || busy || writeFrozen) { cancelProtectedOperation(); return }
        // Cancellation may wipe the selection while the worker encrypts its own copy.
        val bytes = selected.file.bytes.copyOf()
        performProtectedBitwarden(BitwardenProtectedAction.Upload(selected.file.displayName, bytes, attachmentJournal(session, activeKey)), password) {
            protectedAttachment?.file?.bytes?.fill(0); protectedAttachment = null; protectedAttachmentReady = false
            onSaved()
        }
    }
    private fun attachmentJournal(token: Long, key: String) = object : BitwardenAttachmentJournal {
        override val available get() = backupPayloads.available
        override suspend fun prepare(intent: BitwardenAttachmentIntent, ciphertext: ByteArray) {
            check(token)
            check(key in connections.pendingWrites && key !in connections.pendingBitwardenAttachments)
            backupPayloads.create(intent.id, ciphertext)
            // Failed metadata publication leaves only an orphan ciphertext, never a network write.
            persist(connections.copy(pendingBitwardenAttachments = connections.pendingBitwardenAttachments + (key to intent)), token)
        }
        override suspend fun save(intent: BitwardenAttachmentIntent) {
            check(token)
            val before = connections.pendingBitwardenAttachments[key] ?: error("Recovery intent missing")
            check(before.id == intent.id && before.copy(phase = intent.phase, attachmentId = intent.attachmentId, uploadType = intent.uploadType) == intent)
            check(before.attachmentId == null || before.attachmentId == intent.attachmentId)
            check(intent.phase == BitwardenAttachmentPhase.VERIFIED || intent.phase.ordinal == before.phase.ordinal + 1)
            persist(connections.copy(pendingBitwardenAttachments = connections.pendingBitwardenAttachments + (key to intent)), token)
        }
        override suspend fun load(id: String): BitwardenAttachmentIntent {
            check(token)
            return (connections.pendingBitwardenAttachments[key] ?: error("Recovery intent missing")).also { check(it.id == id) }
        }
        override suspend fun payload(id: String): ByteArray { load(id); return backupPayloads.read(id) }
    }
    internal fun steamReplacementJournal(token: Long, key: String) = object : BitwardenSteamReplacementJournal {
        override val available get() = backupPayloads.steamReplacement.available
        override suspend fun prepare(record: BitwardenSteamReplacementRecord, originalCiphertext: ByteArray, uploadCiphertext: ByteArray) {
            check(token); BitwardenSteamReplacementPolicy.validate(record)
            check(key in connections.pendingWrites && key !in connections.pendingBitwardenSteamReplacements &&
                key !in connections.pendingBitwardenAttachments && key !in connections.pendingBitwardenAccountSecurity)
            check(connections.bitwardenSteamReplacementHistory[key].orEmpty().size < 32)
            check(originalCiphertext.size == record.originalEncryptedSize && providerSha256(originalCiphertext) == record.originalEncryptedSha256)
            check(uploadCiphertext.size == record.upload.encryptedSize && providerSha256(uploadCiphertext) == record.upload.encryptedSha256)
            backupPayloads.steamReplacement.create(record.originalPayloadId, originalCiphertext)
            backupPayloads.steamReplacement.create(record.id, uploadCiphertext)
            val old = backupPayloads.steamReplacement.read(record.originalPayloadId)
            try { check(providerSha256(old) == record.originalEncryptedSha256 && old.size == record.originalEncryptedSize) } finally { old.fill(0) }
            val new = backupPayloads.steamReplacement.read(record.id)
            try { check(providerSha256(new) == record.upload.encryptedSha256 && new.size == record.upload.encryptedSize) } finally { new.fill(0) }
            check(token)
            persist(connections.copy(pendingBitwardenSteamReplacements = connections.pendingBitwardenSteamReplacements + (key to record)), token)
        }
        override suspend fun save(record: BitwardenSteamReplacementRecord) {
            check(token)
            val previous = connections.pendingBitwardenSteamReplacements[key] ?: error("Steam replacement receipt missing")
            BitwardenSteamReplacementPolicy.validateAdvance(previous, record)
            persist(connections.copy(pendingBitwardenSteamReplacements = connections.pendingBitwardenSteamReplacements + (key to record)), token)
        }
        override suspend fun load(id: String): BitwardenSteamReplacementRecord {
            check(token)
            check(key in connections.pendingWrites)
            return requireNotNull(connections.pendingBitwardenSteamReplacements[key]?.takeIf { it.id == id }) {
                "Pending Steam replacement receipt missing"
            }.also { BitwardenSteamReplacementPolicy.validate(it) }
        }
        override suspend fun originalPayload(id: String): ByteArray = backupPayloads.steamReplacement.read(load(id).originalPayloadId)
        override suspend fun uploadPayload(id: String): ByteArray { load(id); return backupPayloads.steamReplacement.read(id) }
        override suspend fun complete(record: BitwardenSteamReplacementRecord, view: BitwardenVaultView) {
            check(token); BitwardenSteamReplacementPolicy.validate(record)
            check(record.phase == BitwardenSteamReplacementPhase.VERIFIED && !view.account.requiresReconciliation)
            val pending = connections.pendingBitwardenSteamReplacements[key]
            val history = connections.bitwardenSteamReplacementHistory[key].orEmpty()
            check(key in connections.pendingWrites && pending == record)
            val previous = connections.bitwarden.single { it.account.providerIdentity() == view.account.providerIdentity() }
            check(key == "bitwarden:${view.account.providerIdentity()}" && previous.account.vaultKeyBase64 == view.account.vaultKeyBase64 &&
                previous.account.deviceIdentifier == view.account.deviceIdentifier)
            persist(connections.copy(
                bitwarden = connections.bitwarden.map { if (it.account.providerIdentity() == view.account.providerIdentity()) SavedBitwardenConnection(view.account, view.snapshot) else it },
                pendingWrites = connections.pendingWrites - key,
                pendingBitwardenSteamReplacements = connections.pendingBitwardenSteamReplacements - key,
                bitwardenSteamReplacementHistory = connections.bitwardenSteamReplacementHistory +
                    (key to if (history.any { it.id == record.id }) history else history + record),
            ), token)
            bitwardenView = view
        }
    }
    internal fun steamReplacementHistory(token: Long, key: String, expected: BitwardenSteamReplacementRecord) =
        object : BitwardenSteamReplacementHistory {
            override val available get() = backupPayloads.steamReplacement.available
            override suspend fun loadVerified(id: String): BitwardenSteamReplacementRecord {
                currentCoroutineContext().ensureActive(); check(token)
                require(id == expected.id && expected.phase == BitwardenSteamReplacementPhase.VERIFIED)
                require(connections.bitwardenSteamReplacementHistory[key].orEmpty().singleOrNull { it.id == id } == expected)
                BitwardenSteamReplacementPolicy.validate(expected)
                return expected
            }
            private suspend fun read(id: String, original: Boolean): ByteArray {
                val record = loadVerified(id)
                val bytes = backupPayloads.steamReplacement.read(if (original) record.originalPayloadId else record.id)
                try {
                    currentCoroutineContext().ensureActive(); check(token); loadVerified(id)
                    check(bytes.size == if (original) record.originalEncryptedSize else record.upload.encryptedSize)
                    check(providerSha256(bytes) == if (original) record.originalEncryptedSha256 else record.upload.encryptedSha256)
                    currentCoroutineContext().ensureActive(); check(token)
                    return bytes
                } catch (failure: Throwable) { bytes.fill(0); throw failure }
            }
            override suspend fun originalPayload(id: String) = read(id, true)
            override suspend fun uploadPayload(id: String) = read(id, false)
        }

    private suspend fun finishAttachment(view: BitwardenVaultView, token: Long, key: String) {
        check(token)
        val intent = connections.pendingBitwardenAttachments[key] ?: error("Recovery intent missing")
        check(intent.phase == BitwardenAttachmentPhase.VERIFIED && !view.account.requiresReconciliation)
        val previous = connections.bitwarden.single { it.account.providerIdentity() == view.account.providerIdentity() }
        check(previous.account.vaultKeyBase64 == view.account.vaultKeyBase64 && key == "bitwarden:${view.account.providerIdentity()}")
        // Snapshot, proof receipt and release of this write gate are one local-vault publication.
        persist(connections.copy(
            bitwarden = connections.bitwarden.map { if (it.account.providerIdentity() == view.account.providerIdentity()) SavedBitwardenConnection(view.account, view.snapshot) else it },
            pendingWrites = connections.pendingWrites - key,
            pendingBitwardenAttachments = connections.pendingBitwardenAttachments - key,
        ), token)
        bitwardenView = view
        try { backupPayloads.remove(intent.id) } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { /* A proved orphan ciphertext may remain. */ }
    }
    fun openSteamReplacementHistory(key: String) {
        if (busy || steamReplacementHistoryBusy || key !in steamReplacementHistoryKeys || !backupPayloads.steamReplacement.available) return
        cancelSteamReplacementRecovery(); cancelSteamReplacementHistory()
        run { token ->
            val saved = connections.bitwarden.single { "bitwarden:${it.account.providerIdentity()}" == key }
            val view = bitwardenView?.takeIf { activeKey == key } ?: bitwarden.restoreCached(saved.account, saved.snapshot)
            check(token); check(saved == connections.bitwarden.single { "bitwarden:${it.account.providerIdentity()}" == key })
            leaveKeePass()
            bitwardenView = view; bitwardenDetailId = null
            activeKey = key; activeName = view.account.email; navigationRevision++; page = ProviderPage.BITWARDEN
            clearProtectedDetail(); steamReplacementHistoryVisible = true
        }
    }

    fun reviewSteamReplacementHistory(id: String) {
        if (!steamReplacementHistoryVisible || busy || !foreground || !unlocked || !vault.isUnlocked) return
        val record = connections.bitwardenSteamReplacementHistory[activeKey].orEmpty().singleOrNull { it.id == id } ?: return
        try { BitwardenSteamReplacementPolicy.validate(record) } catch (_: Exception) { problem = ProviderProblem.CONFLICT; return }
        val view = bitwardenView ?: return
        val saved = connections.bitwarden.singleOrNull { "bitwarden:${it.account.providerIdentity()}" == activeKey } ?: return
        val cipher = view.ciphers.singleOrNull { it.id == record.cipherId }
        val final = kotlinx.serialization.json.Json.parseToJsonElement(requireNotNull(record.finalCipherJson)) as kotlinx.serialization.json.JsonObject
        val finalRevision = (final["revisionDate"] as? kotlinx.serialization.json.JsonPrimitive)?.content
        val original = kotlinx.serialization.json.Json.parseToJsonElement(record.originalCipherJson) as kotlinx.serialization.json.JsonObject
        val protected = cipher?.reprompt == 1 || (original["reprompt"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "1"
        // This admits only a fresh password prompt. The service still proves the complete native state and both MACs before writing.
        val passwordRequired = protected && cipher?.readOnlyReason == BitwardenVaultReadOnlyReason.PASSWORD_REQUIRED && cipher.deletedDate == null
        steamReplacementHistoryReview = SteamReplacementHistoryReview(activeKey, cipher?.name?.takeIf(String::isNotBlank) ?: record.cipherId, activeName,
            record.originalRevision, protected, !writeFrozen && !view.account.requiresReauthentication &&
                connections.bitwardenSteamReplacementHistory[activeKey].orEmpty().size < 32 &&
                cipher != null && cipher.revisionDate == finalRevision && (passwordRequired ||
                    cipher.attachments.any { it.id == record.upload.attachmentId } && (cipher.editable || cipher.protectedEditable)),
            record, saved, view, session, navigationRevision, vault.sessionGeneration)
    }

    fun cancelSteamReplacementHistory() {
        steamReplacementHistoryReview = null; steamReplacementHistoryVisible = false
        if (steamReplacementHistoryBusy) { job?.cancel(); cancelNativeSteamWrite() }
    }

    fun closeSteamReplacementHistoryReview() {
        if (steamReplacementHistoryBusy) cancelSteamReplacementHistory() else steamReplacementHistoryReview = null
    }

    fun restoreSteamReplacementHistory(review: SteamReplacementHistoryReview, password: String? = null) {
        if (busy || steamReplacementHistoryBusy || steamReplacementHistoryReview !== review || !review.canRestore ||
            !steamReplacementHistoryVisible || !foreground || !unlocked || !vault.isUnlocked || writeFrozen ||
            review.session != session || review.navigation != navigationRevision || review.generation != vault.sessionGeneration ||
            activeKey != review.key || bitwardenView != review.view ||
            connections.bitwardenSteamReplacementHistory[review.key].orEmpty().singleOrNull { it.id == review.record.id } != review.record ||
            connections.bitwarden.singleOrNull { "bitwarden:${it.account.providerIdentity()}" == review.key } != review.connection ||
            review.requiresPassword && password == null) return
        // Consumes this confirmation before either password verification or network work.
        steamReplacementHistoryReview = SteamReplacementHistoryReview(review.key, review.title, review.sourceName, review.originalRevision,
            review.requiresPassword, false, review.record, review.connection, review.view, review.session, review.navigation, review.generation)
        run { token ->
            val owner = NativeSteamWriteOwner(token, navigationRevision, activeKey, review.view, currentCoroutineContext().job)
            nativeSteamWriteOwner = owner; steamReplacementHistoryBusy = true
            val retained = steamReplacementHistory(token, owner.key, review.record)
            val history = object : BitwardenSteamReplacementHistory by retained {
                override suspend fun loadVerified(id: String): BitwardenSteamReplacementRecord {
                    checkSteamWrite(owner); return retained.loadVerified(id).also { checkSteamWrite(owner) }
                }
                private suspend fun read(id: String, original: Boolean): ByteArray {
                    checkSteamWrite(owner)
                    val bytes = if (original) retained.originalPayload(id) else retained.uploadPayload(id)
                    try { checkSteamWrite(owner); return bytes } catch (failure: Throwable) { bytes.fill(0); throw failure }
                }
                override suspend fun originalPayload(id: String) = read(id, true)
                override suspend fun uploadPayload(id: String) = read(id, false)
            }
            try {
                pending(token, owner.key); checkSteamWrite(owner)
                val journal = ownedSteamReplacementJournal(owner)
                val outcome = if (review.requiresPassword) {
                    val cipher = review.view.ciphers.singleOrNull { it.id == review.record.cipherId }
                        ?: throw BitwardenVaultException(BitwardenVaultError.CONFLICT)
                    (bitwarden.performProtectedCipherOperation(review.view.account, cipher.id, cipher.revisionDate, requireNotNull(password),
                        BitwardenProtectedAction.RestoreSteamReplacement(review.record.id, history, journal)) as BitwardenProtectedResult.SteamReplacement).outcome
                } else bitwarden.restoreSteamReplacement(review.view.account, review.record.id, history, journal)
                checkSteamWrite(owner)
                check(outcome.record.restoredFromId == review.record.id && outcome.record.phase == BitwardenSteamReplacementPhase.VERIFIED &&
                    owner.key !in connections.pendingWrites && bitwardenView == outcome.view)
                clearProtectedDetail(); steamReplacementHistoryReview = null; steamReplacementHistoryVisible = false; message = true
            } catch (failure: BitwardenVaultException) {
                checkSteamWrite(owner)
                if (owner.key !in connections.pendingBitwardenSteamReplacements && failure.error !in
                    setOf(BitwardenVaultError.UNKNOWN_WRITE_RESULT, BitwardenVaultError.LOCKED)) completed(token, owner.key)
                throw failure
            } finally {
                if (nativeSteamWriteOwner === owner) nativeSteamWriteOwner = null
                steamReplacementHistoryBusy = false
            }
        }
    }

    private fun newSteamRecoveryReview(canContinue: Boolean = false): SteamReplacementRecoveryReview {
        val record = requireNotNull(connections.pendingBitwardenSteamReplacements[activeKey])
        BitwardenSteamReplacementPolicy.validate(record)
        check(activeKey in connections.pendingWrites)
        val view = requireNotNull(bitwardenView)
        val connection = connections.bitwarden.single { "bitwarden:${it.account.providerIdentity()}" == activeKey }
        val cipher = view.ciphers.singleOrNull { it.id == record.cipherId }
        val original = kotlinx.serialization.json.Json.parseToJsonElement(record.originalCipherJson) as kotlinx.serialization.json.JsonObject
        val reprompt = (original["reprompt"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "1"
        return SteamReplacementRecoveryReview(activeKey, cipher?.name ?: record.cipherId, activeName, record.phase,
            reprompt || cipher?.reprompt == 1, canContinue && record.phase == BitwardenSteamReplacementPhase.READY_TO_REMOVE,
            record, connection, view, session, navigationRevision, vault.sessionGeneration)
    }

    /** Reachable from a hydrated receipt even when the process-only Steam source has retired. */
    fun openSteamReplacementRecovery(key: String) {
        if (busy || steamReplacementRecoveryBusy || !backupPayloads.available || key !in steamReplacementRecoveryKeys) return
        cancelSteamReplacementHistory()
        steamReplacementRecoveryReview = null
        run { token ->
            val saved = connections.bitwarden.single { "bitwarden:${it.account.providerIdentity()}" == key }
            val view = bitwardenView?.takeIf { activeKey == key } ?: bitwarden.restoreCached(saved.account, saved.snapshot)
            check(token)
            check(saved == connections.bitwarden.single { "bitwarden:${it.account.providerIdentity()}" == key })
            leaveKeePass()
            bitwardenView = view; bitwardenDetailId = null
            activeKey = key; activeName = view.account.email; navigationRevision++; page = ProviderPage.BITWARDEN
            clearProtectedDetail()
            steamReplacementRecoveryReview = newSteamRecoveryReview()
        }
    }

    fun cancelSteamReplacementRecovery() {
        steamReplacementRecoveryReview = null
        if (steamReplacementRecoveryBusy) { job?.cancel(); cancelNativeSteamWrite() }
    }

    /** Reconciliation is read-only for upload/removal; continuation consumes a fresh READY review. */
    fun recoverSteamReplacement(review: SteamReplacementRecoveryReview, removeOriginal: Boolean = false, password: String? = null) {
        if (busy || steamReplacementRecoveryBusy || steamReplacementRecoveryReview !== review || !backupPayloads.available ||
            !foreground || !unlocked || !vault.isUnlocked || review.session != session ||
            review.navigation != navigationRevision || review.generation != vault.sessionGeneration ||
            activeKey != review.key || bitwardenView != review.view ||
            connections.pendingBitwardenSteamReplacements[review.key] != review.record ||
            connections.bitwarden.singleOrNull { "bitwarden:${it.account.providerIdentity()}" == review.key } != review.connection ||
            review.key !in connections.pendingWrites || review.view.account.requiresReauthentication ||
            review.view.account.serverDeleted || review.view.account.securityOperationId != null ||
            removeOriginal && !review.canContinue || review.requiresPassword && password == null) return
        // Remove the continuation grant before any suspended operation or password verification.
        steamReplacementRecoveryReview = newSteamRecoveryReview()
        run { token ->
            val owner = NativeSteamWriteOwner(token, navigationRevision, activeKey, review.view, currentCoroutineContext().job)
            nativeSteamWriteOwner = owner; steamReplacementRecoveryBusy = true
            try {
                val journal = ownedSteamReplacementJournal(owner)
                val outcome = if (review.requiresPassword) {
                    val cipher = review.view.ciphers.singleOrNull { it.id == review.record.cipherId }
                        ?: throw BitwardenVaultException(BitwardenVaultError.CONFLICT)
                    val action = BitwardenProtectedAction.RecoverSteamReplacement(review.record.id, journal, removeOriginal)
                    (bitwarden.performProtectedCipherOperation(review.view.account, cipher.id, cipher.revisionDate,
                        requireNotNull(password), action) as BitwardenProtectedResult.SteamReplacement).outcome
                } else bitwarden.recoverSteamReplacement(review.view.account, review.record.id, journal, removeOriginal)
                checkSteamWrite(owner)
                check(outcome.record.id == review.record.id && outcome.view.account.providerIdentity() == review.view.account.providerIdentity() &&
                    outcome.view.account.vaultKeyBase64 == review.view.account.vaultKeyBase64 &&
                    outcome.view.account.deviceIdentifier == review.view.account.deviceIdentifier)
                if (outcome.record.phase == BitwardenSteamReplacementPhase.VERIFIED) {
                    check(review.key !in connections.pendingWrites && bitwardenView == outcome.view)
                    steamReplacementRecoveryReview = null
                } else {
                    check(outcome.record == connections.pendingBitwardenSteamReplacements[review.key] &&
                        review.key in connections.pendingWrites && outcome.view.account.requiresReconciliation)
                    persist(connections.copy(bitwarden = connections.bitwarden.map {
                        if (it.account.providerIdentity() == outcome.view.account.providerIdentity())
                            SavedBitwardenConnection(outcome.view.account, outcome.view.snapshot) else it
                    }), token)
                    checkSteamWrite(owner); bitwardenView = outcome.view
                    steamReplacementRecoveryReview = newSteamRecoveryReview(canContinue = true)
                }
                clearProtectedDetail(); message = true
            } finally {
                if (nativeSteamWriteOwner === owner) nativeSteamWriteOwner = null
                steamReplacementRecoveryBusy = false
            }
        }
    }

    fun recoverBitwardenAttachment(password: String? = null) {
        val account = bitwardenView?.account ?: return
        val key = activeKey
        val intent = connections.pendingBitwardenAttachments[key] ?: return
        if (!attachmentRecoveryAvailable || account.requiresReauthentication) return
        if (attachmentRecoveryRequiresPassword) {
            if (password == null || bitwardenDetailId != intent.cipherId) return
            performProtectedBitwarden(BitwardenProtectedAction.RecoverAttachment(intent.id, attachmentJournal(session, key)), password)
            return
        }
        run { token ->
            val view = bitwarden.recoverAttachment(account, intent.id, attachmentJournal(token, key))
            finishAttachment(view, token, key)
            clearProtectedDetail(); message = true
        }
    }
    fun performProtectedBitwarden(action: BitwardenProtectedAction, password: String, onSaved: () -> Unit = {}) {
        performProtectedBitwardenInternal(action, password, null, onSaved)
    }
    fun readProtectedSteamGuard(password: String, clipboard: com.monicapass.kmp.platform.SensitiveClipboard? = null, onSaved: () -> Unit = {}) {
        val detail = bitwardenDetail ?: return
        if (!com.monicapass.kmp.steam.BitwardenSteamPayload.protectedReadable(detail)) return
        clearProtectedSteamGuard()
        performProtectedBitwardenInternal(BitwardenProtectedAction.SteamGuard, password, clipboard, onSaved)
    }
    private fun performProtectedBitwardenInternal(action: BitwardenProtectedAction, password: String,
        guardClipboard: com.monicapass.kmp.platform.SensitiveClipboard?, onSaved: () -> Unit) {
        val detail = bitwardenDetail ?: return
        val account = bitwardenView?.account ?: return
        val reading = action is BitwardenProtectedAction.Download || action == BitwardenProtectedAction.SteamGuard
        val recovering = action is BitwardenProtectedAction.RecoverAttachment || action is BitwardenProtectedAction.RecoverSteamReplacement
        if (detail.reprompt != 1 || !reading && !recovering && writeFrozen || account.requiresReauthentication || busy || !foreground || !unlocked || !vault.isUnlocked) {
            if (action is BitwardenProtectedAction.Upload) action.bytes.fill(0)
            return
        }
        run { token ->
            val owner = ++protectedOperationRevision
            val detailOwner = detailRevision
            protectedOperationPending = true
            protectedSteamReadPending = action == BitwardenProtectedAction.SteamGuard
            try {
                if (!reading && !recovering) pending(token)
                val result = bitwarden.performProtectedCipherOperation(account, detail.id, detail.revisionDate, password, action)
                try {
                    check(token)
                    if (owner != protectedOperationRevision || detailOwner != detailRevision || detail.id != bitwardenDetailId) throw CancellationException("Protected operation revoked")
                    when (result) {
                        is BitwardenProtectedResult.SteamReplacement -> {
                            val outcome = result.outcome
                            check(outcome.record == connections.pendingBitwardenSteamReplacements[activeKey] ||
                                connections.bitwardenSteamReplacementHistory[activeKey].orEmpty().any { it == outcome.record })
                            bitwardenView = outcome.view; clearProtectedDetail(); message = true; onSaved()
                        }
                        is BitwardenProtectedResult.View -> {
                            if (action is BitwardenProtectedAction.Upload || recovering) finishAttachment(result.view, token, activeKey)
                            else { publishBitwarden(result.view, token); completed(token) }
                            clearProtectedDetail()
                            message = true; onSaved()
                        }
                        is BitwardenProtectedResult.Bytes -> {
                            val selected = detail.attachments.singleOrNull { it.id == (action as BitwardenProtectedAction.Download).attachmentId }
                                ?: throw BitwardenVaultException(BitwardenVaultError.CONFLICT)
                            files.save(ExchangeSaveRequest(selected.fileName, result.bytes, "application/octet-stream")); check(token); message = true; onSaved()
                        }
                        is BitwardenProtectedResult.SteamGuard -> {
                            fun current() = token == session && owner == protectedOperationRevision && detailOwner == detailRevision &&
                                detail.id == bitwardenDetailId && foreground && unlocked && vault.isUnlocked &&
                                result.guard.window == backupClock() / 30_000L && job?.isActive == true
                            if (action != BitwardenProtectedAction.SteamGuard || !current()) throw CancellationException("Guard proof expired")
                            if (guardClipboard == null) protectedSteamGuard = result.guard
                            else {
                                val remaining = (result.guard.window + 1) * 30_000L - backupClock()
                                // 30_000 is the configurable default sentinel, not an explicit bounded lease.
                                if (!guardClipboard.copySensitiveIfCurrent(result.guard.code, remaining.coerceIn(1L, 29_999L), ::current))
                                    throw CancellationException("Guard copy revoked")
                            }
                            onSaved()
                        }
                        is BitwardenProtectedResult.SteamOnlineSource -> {
                            result.lease.close()
                            throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
                        }
                    }
                } finally { if (result is BitwardenProtectedResult.Bytes) result.bytes.fill(0) }
            } catch (failure: BitwardenVaultException) {
                if (!reading && !recovering && activeKey !in connections.pendingBitwardenAttachments &&
                    activeKey !in connections.pendingBitwardenSteamReplacements && failure.error !in setOf(BitwardenVaultError.UNKNOWN_WRITE_RESULT, BitwardenVaultError.LOCKED)) completed(token)
                throw failure
            } finally {
                if (action is BitwardenProtectedAction.Upload) {
                    action.bytes.fill(0)
                    if (activeKey in connections.pendingBitwardenAttachments) {
                        protectedAttachment?.file?.bytes?.fill(0); protectedAttachment = null; protectedAttachmentReady = false
                    }
                }
                if (owner == protectedOperationRevision) { protectedOperationPending = false; protectedSteamReadPending = false }
            }
        }
    }
    fun downloadBitwardenAttachment(id: String, attachment: BitwardenVaultAttachment) {
        val account = bitwardenView?.account ?: return
        run { token ->
            val bytes = bitwarden.downloadAttachment(account, id, attachment.id)
            try { check(token); files.save(ExchangeSaveRequest(attachment.fileName, bytes, "application/octet-stream")); check(token) }
            finally { bytes.fill(0) }
        }
    }
    fun forget(key: String) {
        if (busy || key in connections.pendingWrites) return
        run { token ->
            check(token)
            try {
                val saved = vault.forgetProviderConnection(key, connections, checkNotNull(vaultGeneration))
                check(token)
                connections = saved
                if (key == activeKey && key.startsWith("keepass:")) {
                    leaveKeePass(); activeKey = ""; activeName = ""; page = ProviderPage.CONNECTIONS; navigationRevision++
                }
                releaseLocal(key)
                otherAccounts = otherAccounts - key
                if (key == activeKey && key.startsWith("bitwarden:")) {
                    stopOutboxRetry(); outbox.lock(); cancelProtectedOperation(); bitwarden.lock()
                    bitwardenView = null; bitwardenDetailId = null
                    activeKey = ""; activeName = ""; page = ProviderPage.CONNECTIONS; navigationRevision++
                }
            } catch (failure: IllegalStateException) {
                refreshConnections(token)
                throw failure
            }
        }
    }
}

/** Remote native writes first create and verify an encrypted recovery file, then use strong CAS. */
internal class RemoteKeePassSource(
    private val client: WebDavClient,
    private val path: WebDavPath,
    private val onPending: suspend (PendingWebDavWrite) -> Unit,
    private val onCompleted: suspend () -> Unit,
    private val guard: () -> Unit,
) : KeePassSource {
    override val writable get() = observed?.canReplace ?: true
    private var observed: WebDavRevision? = null
    override suspend fun read(): KeePassSourceSnapshot {
        guard(); val read = client.read(path)
        try {
            guard(); observed = read.revision
            return KeePassSourceSnapshot(read.bytes, read.revision.sha256)
        } catch (failure: Exception) { read.bytes.fill(0); throw failure }
    }
    override suspend fun write(expectedRevision: String, previousBytes: ByteArray, newBytes: ByteArray, ensureActive: () -> Unit): String {
        val revision = observed ?: throw KeePassProviderException(KeePassFailureCode.CONFLICT)
        if (!revision.canReplace) throw KeePassProviderException(KeePassFailureCode.READ_ONLY)
        if (revision.sha256 != expectedRevision) throw KeePassProviderException(KeePassFailureCode.CONFLICT)
        if (previousBytes.size.toLong() != revision.sizeBytes || providerSha256(previousBytes) != revision.sha256) throw KeePassProviderException(KeePassFailureCode.CONFLICT)
        guard(); ensureActive()
        // Deterministic revision name prevents duplicate backups after reconnecting.
        val backup = path.parent.child("${path.name}.${revision.sha256}.monica-recovery")
        onPending(PendingWebDavWrite("recovery", backup.value, newSha256 = revision.sha256))
        guard(); ensureActive()
        when (client.create(backup, previousBytes)) {
            is WebDavWriteResult.Written -> Unit
            WebDavWriteResult.Conflict -> {
                val read = client.read(backup)
                try { if (!read.bytes.contentEquals(previousBytes)) throw KeePassProviderException(KeePassFailureCode.RECOVERY_FAILED) }
                finally { read.bytes.fill(0) }
            }
            is WebDavWriteResult.Uncertain -> throw KeePassProviderException(KeePassFailureCode.WRITE_UNCERTAIN)
        }
        guard(); ensureActive()
        onPending(PendingWebDavWrite("replace", path.value, expectedSha256 = revision.sha256, newSha256 = providerSha256(newBytes), expectedEtag = revision.etag, recoveryPath = backup.value))
        guard(); ensureActive()
        return accept(client.replace(path, newBytes, revision))
    }
    override suspend fun create(newBytes: ByteArray, ensureActive: () -> Unit): String {
        guard(); ensureActive(); onPending(PendingWebDavWrite("create", path.value, newSha256 = providerSha256(newBytes)))
        guard(); ensureActive()
        return accept(client.create(path, newBytes))
    }
    private suspend fun accept(result: WebDavWriteResult): String {
        guard()
        return when (result) {
            is WebDavWriteResult.Written -> { observed = result.revision; onCompleted(); result.revision.sha256 }
            WebDavWriteResult.Conflict -> { onCompleted(); throw KeePassProviderException(KeePassFailureCode.CONFLICT) }
            is WebDavWriteResult.Uncertain -> throw KeePassProviderException(KeePassFailureCode.WRITE_UNCERTAIN)
        }
    }
}
