package com.monicapass.kmp.presentation

import androidx.compose.runtime.*
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.providers.backup.BackupPayloadStore
import com.monicapass.kmp.providers.providerSha256
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.CancellationException

internal data class TransferRow(val id: String, val title: String)
internal data class TransferReview(
    val ids: Set<String>, val move: Boolean, val keepBoth: Boolean, val conflicts: Int,
    val writing: Int, val losses: Map<TransferRole, Int>, val retained: Map<TransferRole, Int>,
    val canMove: Boolean,
) {
    val selected get() = ids.size
    val skipped get() = selected - writing
    val canConfirm get() = writing > 0 && (!move || canMove && losses.isEmpty())
}
internal data class TransferResult(val verified: Int, val moved: Int, val skipped: Int, val unverified: Int, val failed: Boolean)
internal data class TransferSheet(val nativeName: String, val outbound: Boolean, val rows: List<TransferRow>,
    val canImport: Boolean, val canExport: Boolean, val canMove: Boolean,
    val nativeFormat: LoginFormat, val peerFormat: LoginFormat?, val peerName: String?, val direct: Boolean,
    val review: TransferReview? = null, val result: TransferResult? = null,
    val peers: List<String> = emptyList(), val peerIndex: Int = 0)

/** Each port captures a single unlocked session, folder and initial revision. */
internal interface LoginPort {
    val name: String
    val format: LoginFormat
    val writable: Boolean
    val canRetireLocal: Boolean
    val canRetireSource: Boolean get() = false
    suspend fun retire(ids: Set<String>, checkDestination: suspend (Set<String>) -> Unit, onMoved: (Int) -> Unit): Unit = error("Source is copy-only")
    suspend fun validate()
    suspend fun rows(source: Boolean): List<TransferRow>
    suspend fun read(id: String): MappedLogin
    suspend fun prepare(original: VaultEntry, mapped: MappedLogin, source: LoginFormat) =
        mapped.withAssets(original.transferFiles(format, source))
    suspend fun attachment(owner: String, file: VaultAttachment): ByteArray = error("No native attachment reader")
    suspend fun install(entry: VaultEntry, files: List<ByteArray>)
    suspend fun refresh() {}
    suspend fun recheckSource() = validate()
}

private fun VaultEntry.localSource() = !isDeleted && !isArchived && loginType == VaultEntry.LOGIN_TYPE_PASSWORD &&
    title.isNotBlank() && keepassDatabaseId == null && keepassEntryUuid == null && keepassGroupUuid == null && keepassGroupPath == null &&
    mdbxDatabaseId == null && mdbxFolderId == null && bitwardenVaultId == null && bitwardenCipherId == null &&
    bitwardenRevisionDate == null && bitwardenFolderId == null && !bitwardenLocalModified

private class Route(
    val port: LoginPort, val peers: List<LoginPort>, val peerIndex: Int, val direct: Boolean, val outbound: Boolean,
) {
    val peer = peers.getOrNull(peerIndex)
    val source = if (outbound) peer.takeIf { direct } else port
    val destination = if (outbound) port else peer.takeIf { direct }
    val usesMdbx = source?.format == LoginFormat.MDBX || destination?.format == LoginFormat.MDBX
    suspend fun validate() {
        source?.validate()
        destination?.validate()
    }
}
private class Migration(val local: ImportTarget, val route: Route)
private class Batch(val review: TransferReview, val entries: List<VaultEntry>, val originals: Map<String, VaultEntry>)

internal class LoginTransferState(
    private val vault: SecureVaultService, private val recovery: BackupPayloadStore,
    private val onLocalChanged: suspend () -> Unit, private val runAction: (Boolean, suspend () -> Unit) -> Unit,
) {
    var sheet by mutableStateOf<TransferSheet?>(null)
        private set
    private var current: Migration? = null
    private var epoch = 0L
    fun dismiss() { epoch++; current = null; sheet = null }
    fun revokeMdbx() {
        if (sheet?.nativeFormat == LoginFormat.MDBX || current?.route?.peers?.any { it.format == LoginFormat.MDBX } == true || sheet == null) dismiss()
    }
    fun back() { sheet = sheet?.takeIf { it.result == null }?.copy(review = null) }
    fun switchDirection(outbound: Boolean) {
        val m = current?.route ?: return
        open(m.port, m.peers, m.peerIndex, m.direct, outbound)
    }

    fun selectDirect(direct: Boolean) {
        val m = current?.route ?: return
        if (m.peer == null || direct == m.direct || sheet?.review != null) return
        open(m.port, m.peers, m.peerIndex, direct, m.outbound || direct && !m.peer.writable)
    }

    fun selectPeer(index: Int) {
        val m = current?.route ?: return
        val peer = m.peers.getOrNull(index) ?: return
        if (sheet?.review != null || index == m.peerIndex && m.direct) return
        open(m.port, m.peers, index, true, m.outbound || !peer.writable)
    }

    fun open(port: LoginPort, peer: LoginPort? = null, others: List<LoginPort> = emptyList()) {
        open(port, (listOfNotNull(peer) + others).filter { port.writable || it.writable }, 0, false, port.writable)
    }

    private fun open(port: LoginPort, peers: List<LoginPort>, index: Int, direct: Boolean, outbound: Boolean) {
        val peer = peers.getOrNull(index)
        val canExport = !direct || peer?.writable == true
        if (outbound && !port.writable || !outbound && !canExport) return
        val route = Route(port, peers, index, direct, outbound)
        runAction(route.usesMdbx) {
            dismiss()
            val request = epoch
            val target = vault.importTarget()
            route.validate()
            val rows = route.source?.rows(true) ?: vault.transferLogins(target).first.filter { it.localSource() }.map { TransferRow(it.id, it.title) }
            route.validate()
            if (request != epoch) return@runAction
            current = Migration(target, route)
            sheet = TransferSheet(port.name, outbound, rows, port.writable, canExport,
                recovery.available && (route.source?.canRetireSource ?: port.canRetireLocal) && route.destination?.canRetireLocal != false, port.format, peer?.format, peer?.name, direct,
                peers = peers.map { it.name }, peerIndex = index)
        }
    }

    private suspend fun plan(m: Migration, view: TransferSheet, ids: Set<String>, move: Boolean, keepBoth: Boolean): Batch {
        val chosen = view.rows.filter { it.id in ids }
        require(ids.isNotEmpty() && chosen.size == ids.size)
        check(current === m && sheet === view)
        val (local, unbound) = if (m.route.direct) emptyList<VaultEntry>() to emptySet<String>() else vault.transferLogins(m.local)
        val byId = local.associateBy { it.id }
        val names = m.route.destination?.rows(false)?.map { it.title } ?: local.map { it.title }
        val seen = names.mapTo(hashSetOf()) { it.trim().lowercase() }
        var conflicts = 0
        val originals = byId.toMutableMap()
        val mapped = chosen.mapNotNull { row ->
            if (!seen.add(row.title.trim().lowercase())) {
                conflicts++
                if (!keepBoth) return@mapNotNull null
            }
            val source = m.route.source?.read(row.id)
            val entry = source?.entry ?: byId.getValue(row.id).also { require(it.localSource()) }
            require(entry.id == row.id && entry.title == row.title && row.title.isNotBlank())
            originals[row.id] = entry
            val destination = m.route.destination ?: return@mapNotNull checkNotNull(source)
            val losses = source?.losses ?: if (row.id in unbound) emptySet() else setOf(TransferRole.BOUND_RELATIONS)
            destination.prepare(entry, entry.mapLogin(destination.format, losses), m.route.source?.format ?: LoginFormat.LOCAL)
        }
        m.route.validate()
        check(current === m && sheet === view)
        val review = TransferReview(ids, move, keepBoth, conflicts, mapped.size,
            mapped.flatMap { it.losses }.groupingBy { it }.eachCount(),
            mapped.flatMap { it.retained }.groupingBy { it }.eachCount(), view.canMove && (m.route.source?.format != LoginFormat.MDBX || mapped.size <= 128))
        return Batch(review, mapped.map { it.entry }, originals)
    }

    fun review(ids: Set<String>, move: Boolean, keepBoth: Boolean) {
        val m = current ?: return
        val view = sheet ?: return
        if (view.review != null || view.result != null || ids.isEmpty()) return
        val selected = ids.toSet()
        runAction(m.route.usesMdbx) {
            try {
                val batch = plan(m, view, selected, move, keepBoth)
                sheet = view.copy(review = batch.review)
            } catch (failure: Exception) {
                if (current === m) dismiss()
                throw failure
            }
        }
    }

    fun confirm(review: TransferReview, acknowledged: Boolean) {
        val m = current ?: return
        val view = sheet ?: return
        if (view.review !== review || !review.canConfirm || review.losses.isNotEmpty() && !acknowledged) return
        runAction(m.route.usesMdbx) {
            var verified = 0
            var moved = 0
            var failed = true
            suspend fun validate() {
                m.route.validate()
                check(current === m && sheet === view)
            }
            try {
                val batch = plan(m, view, review.ids, review.move, review.keepBoth)
                check(review == batch.review && batch.review.canConfirm)
                val now = java.lang.System.currentTimeMillis()
                val destination = m.route.destination
                val installed = mutableMapOf<String, VaultEntry>()
                if (destination != null) {
                    for (entry in batch.entries) {
                        validate()
                        val source = m.route.source
                        val original = if (source == null) batch.originals.getValue(entry.id) else null
                        val files = mutableListOf<ByteArray>()
                        try {
                            for (file in entry.attachments) {
                                val bytes = source?.attachment(entry.id, file)
                                    ?: vault.readPasswordDetailAttachment(checkNotNull(original), file.id, m.local.generation)
                                files += bytes
                                check(bytes.size.toLong() == file.sizeBytes)
                                if (source != null) {
                                    val hash = checkNotNull(file.sha256Hex ?: file.keepassBinaryRef)
                                    check(providerSha256(bytes).equals(hash, ignoreCase = true))
                                }
                            }
                            if (original != null) vault.checkTransferSource(m.local.generation, original)
                            else if (source?.format == LoginFormat.BITWARDEN) source.recheckSource()
                            validate()
                            destination.install(entry, files)
                        } finally { files.forEach { it.fill(0) } }
                        verified++
                    }
                } else {
                    val source = checkNotNull(m.route.source)
                    source.recheckSource()
                    val saved = vault.installLogins(m.local, batch.entries, now, source::attachment, ::validate)
                    batch.entries.forEachIndexed { index, row -> installed[row.id] = saved[index] }
                    verified = batch.entries.size
                    onLocalChanged()
                }
                if (review.move) {
                    validate()
                    val ids = batch.entries.mapTo(linkedSetOf()) { it.id }
                    val source = m.route.source
                    if (source == null) {
                        checkNotNull(destination).recheckSource()
                        val target = if (destination.format == LoginFormat.BITWARDEN) vault.importTarget() else m.local
                        check(target.generation == m.local.generation)
                        ids.forEach { vault.checkTransferSource(target.generation, batch.originals.getValue(it)) }
                        vault.retireLogins(target, ids, recovery, now, ::validate)
                        moved = verified
                        onLocalChanged()
                    } else {
                        source.recheckSource()
                        if (source.format == LoginFormat.BITWARDEN) {
                            val target = vault.importTarget()
                            check(target.generation == m.local.generation)
                            vault.installLogins(target, ids.map(batch.originals::getValue), now, source::attachment, ::validate, recovery)
                            source.recheckSource()
                        }
                        suspend fun checkDestination(retiring: Set<String>) {
                            if (destination != null) destination.recheckSource()
                            else vault.verifyInstalledLogins(m.local.generation, retiring.map(installed::getValue))
                            validate()
                        }
                        source.retire(ids, ::checkDestination) { moved += it }
                        source.refresh()
                    }
                }
                destination?.refresh()
                failed = false
            } catch (cancelled: CancellationException) {
                if (current === m) dismiss()
                throw cancelled
            } finally {
                if (current === m) {
                    current = null
                    sheet = view.copy(rows = emptyList(), review = null, result = TransferResult(verified, moved,
                        review.skipped, review.writing - verified, failed))
                }
            }
        }
    }
}
