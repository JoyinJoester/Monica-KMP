package com.monicapass.kmp.ui.desktop

import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.backup.BackupStatus
import com.monicapass.kmp.providers.mdbx.MdbxProblem
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource

internal enum class WorkspacePhase(val priority: Int, val label: StringResource) {
    IDLE(0, Res.string.workspace_idle), COMPLETE(1, Res.string.workspace_saved),
    RUNNING(2, Res.string.workspace_active), PENDING(3, Res.string.workspace_pending),
    QUEUED(2, Res.string.workspace_queued),
    FAILED(4, Res.string.workspace_error), DIRTY(3, Res.string.workspace_unsaved),
    REFRESH(3, Res.string.workspace_refresh_error), READ_ONLY(0, Res.string.workspace_read_only),
}

internal data class WorkspaceActivity(val id: String, val title: StringResource, val phase: WorkspacePhase, val count: Int = 0)
internal fun List<WorkspaceActivity>.primaryActivity(): WorkspaceActivity = maxBy { it.phase.priority }

/** Only reads already-published UI state. Never probes a file, provider or network. */
internal fun workspaceActivities(app: VaultAppState): List<WorkspaceActivity> = buildList {
    val p = app.providers
    val m = p.mdbx
    add(WorkspaceActivity("local", Res.string.workspace_local_save, when {
        app.operationError != null -> WorkspacePhase.FAILED
        app.editorSaveBusy -> WorkspacePhase.RUNNING
        app.desktopWorkspace.hasUnsavedChanges -> WorkspacePhase.DIRTY
        else -> WorkspacePhase.IDLE
    }))
    if (app.exchangeBusy || app.exchangeError != null) add(WorkspaceActivity("exchange", Res.string.workspace_exchange,
        if (app.exchangeError != null) WorkspacePhase.FAILED else WorkspacePhase.RUNNING))
    if (p.visible || p.busy || p.problem != null || p.bitwardenRefreshing) add(WorkspaceActivity("provider", Res.string.workspace_sources, when {
        p.problem in setOf(ProviderProblem.UNCERTAIN, ProviderProblem.CONFLICT) -> WorkspacePhase.PENDING
        p.problem == ProviderProblem.READ_ONLY -> WorkspacePhase.READ_ONLY
        p.problem != null -> WorkspacePhase.FAILED
        p.busy || p.bitwardenRefreshing -> WorkspacePhase.RUNNING
        p.keepassWorkspace?.writable == false -> WorkspacePhase.READ_ONLY
        else -> WorkspacePhase.IDLE
    }))
    val pending = p.connections.let {
        (it.pendingWrites + it.pendingWebDavWrites.keys).size + it.pendingCloudWrites.size +
            it.pendingCloudFolders.size + it.pendingBitwardenAttachments.size +
            it.pendingBitwardenAccountSecurity.size + it.pendingBitwardenSteamReplacements.size
    }
    if (pending > 0) add(WorkspaceActivity("pending", Res.string.workspace_connections_pending, WorkspacePhase.PENDING, pending))
    if (p.connections.bitwardenOutbox.isNotEmpty()) add(WorkspaceActivity("bitwarden-queue", Res.string.filter_bitwarden,
        WorkspacePhase.QUEUED, p.connections.bitwardenOutbox.size))
    if (m.visible || m.remoteSyncRunning || m.remoteSyncFailed) add(WorkspaceActivity("mdbx", Res.string.mdbx_pc_title, when {
        m.problem == MdbxProblem.SAVED_REFRESH -> WorkspacePhase.REFRESH
        m.recoveryBlocked || m.pendingOperations.isNotEmpty() ||
            (m.remoteReport?.conflicts ?: 0) > 0 || (m.remoteReport?.blocked ?: 0) > 0 -> WorkspacePhase.PENDING
        m.remoteSyncFailed || m.problem != null -> WorkspacePhase.FAILED
        m.busy || m.remoteSyncRunning -> WorkspacePhase.RUNNING
        m.explicitlyReadOnly || m.identityRecovery -> WorkspacePhase.READ_ONLY
        m.remoteReport != null -> WorkspacePhase.COMPLETE
        else -> WorkspacePhase.IDLE
    }))
    if (p.cloud.visible || p.cloud.busy || p.cloud.problem != null) add(WorkspaceActivity("cloud", Res.string.workspace_cloud, when {
        p.cloud.problem in setOf(CloudUiProblem.UNCERTAIN, CloudUiProblem.CONFLICT) -> WorkspacePhase.PENDING
        p.cloud.problem != null -> WorkspacePhase.FAILED
        p.cloud.busy -> WorkspacePhase.RUNNING
        else -> WorkspacePhase.IDLE
    }))
    fun backup(id: String, title: StringResource, enabled: Boolean, busy: Boolean, failed: Boolean, pending: Boolean, status: BackupStatus) {
        if (enabled || busy || failed || pending) add(WorkspaceActivity(id, title, workspaceBackupPhase(busy, failed, pending, status)))
    }
    p.automaticBackups.let { backup("webdav-backup", Res.string.workspace_backup, it.config.enabled, it.busy, it.failed, it.config.pending != null, it.config.status) }
    p.folderBackups.let { backup("folder-backup", Res.string.workspace_folder_backup, it.config.enabled, it.busy, it.failed, it.config.pending != null, it.config.status) }
}

internal fun workspaceBackupPhase(busy: Boolean, failed: Boolean, pending: Boolean, status: BackupStatus): WorkspacePhase = when {
    failed -> WorkspacePhase.FAILED
    busy -> WorkspacePhase.RUNNING
    status in setOf(BackupStatus.FAILED, BackupStatus.AUTHENTICATION, BackupStatus.RETRY) -> WorkspacePhase.FAILED
    status in setOf(BackupStatus.REVIEW, BackupStatus.CONFLICT, BackupStatus.RETENTION) || pending -> WorkspacePhase.PENDING
    status == BackupStatus.COMPLETE -> WorkspacePhase.COMPLETE
    else -> WorkspacePhase.IDLE
}

/** Unknown parents and cycles stop the path instead of inventing ancestors or looping. */
internal fun workspaceAncestorIds(selected: String?, parents: Map<String, String?>): List<String> {
    val path = mutableListOf<String>()
    val visited = mutableSetOf<String>()
    var next = selected
    while (next != null && next in parents && visited.add(next)) {
        path += next
        next = parents[next]
    }
    return path.asReversed()
}
