package com.monicapass.kmp.presentation

import androidx.compose.runtime.*
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.providers.backup.BackupPayloadStore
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
    val review: TransferReview? = null, val result: TransferResult? = null)

/** Each port captures a single unlocked session, folder and initial revision. */
internal interface LoginPort {
    val name: String
    val format: LoginFormat
    val writable: Boolean
    val canRetireLocal: Boolean
    suspend fun validate()
    suspend fun rows(source: Boolean): List<TransferRow>
    suspend fun read(id: String): MappedLogin
    suspend fun prepare(original: VaultEntry, mapped: MappedLogin) = mapped.withAssets(original.transferFiles(format))
    suspend fun attachment(owner: String, file: VaultAttachment): ByteArray = error("No native attachment reader")
    suspend fun install(entry: VaultEntry, files: List<ByteArray>)
    suspend fun refresh() {}
    suspend fun recheckSource() = validate()
}

private fun VaultEntry.localSource() = !isDeleted && !isArchived && loginType == VaultEntry.LOGIN_TYPE_PASSWORD &&
    title.isNotBlank() && keepassDatabaseId == null && keepassEntryUuid == null && keepassGroupUuid == null && keepassGroupPath == null &&
    mdbxDatabaseId == null && mdbxFolderId == null && bitwardenVaultId == null && bitwardenCipherId == null &&
    bitwardenRevisionDate == null && bitwardenFolderId == null && !bitwardenLocalModified

private class Migration(val local: ImportTarget, val port: LoginPort, val outbound: Boolean)
private class Batch(val review: TransferReview, val entries: List<VaultEntry>, val originals: Map<String, VaultEntry>)

internal class LoginTransferState(
    private val vault: SecureVaultService, private val recovery: BackupPayloadStore,
    private val onLocalChanged: suspend () -> Unit, private val runAction: (suspend () -> Unit) -> Unit,
) {
    var sheet by mutableStateOf<TransferSheet?>(null)
        private set
    private var current: Migration? = null
    private var epoch = 0L
    fun dismiss() { epoch++; current = null; sheet = null }
    fun back() { sheet = sheet?.takeIf { it.result == null }?.copy(review = null) }
    fun switchDirection(outbound: Boolean) { current?.let { open(it.port, outbound) } }
    fun open(port: LoginPort, outbound: Boolean = port.writable) {
        if (outbound && !port.writable) return
        runAction {
            dismiss()
            val request = epoch
            val target = vault.importTarget()
            port.validate()
            val rows = if (outbound) vault.transferLogins(target).first.filter { it.localSource() }.map { TransferRow(it.id, it.title) }
                else port.rows(true)
            port.validate()
            if (request != epoch) return@runAction
            current = Migration(target, port, outbound)
            sheet = TransferSheet(port.name, outbound, rows, port.writable, true,
                outbound && port.canRetireLocal && recovery.available)
        }
    }

    private suspend fun plan(m: Migration, view: TransferSheet, ids: Set<String>, move: Boolean, keepBoth: Boolean): Batch {
        val chosen = view.rows.filter { it.id in ids }
        require(ids.isNotEmpty() && chosen.size == ids.size)
        val (local, unbound) = vault.transferLogins(m.local)
        val byId = local.associateBy { it.id }
        val names = if (m.outbound) m.port.rows(false).map { it.title } else local.map { it.title }
        val seen = names.mapTo(hashSetOf()) { it.trim().lowercase() }
        var conflicts = 0
        val mapped = chosen.mapNotNull { row ->
            if (!seen.add(row.title.trim().lowercase())) {
                conflicts++
                if (!keepBoth) return@mapNotNull null
            }
            val value = if (m.outbound) {
                val entry = byId.getValue(row.id)
                require(entry.localSource())
                val mapped = entry.mapLogin(m.port.format, if (row.id in unbound) emptySet() else setOf(TransferRole.BOUND_RELATIONS))
                m.port.prepare(entry, mapped)
            } else m.port.read(row.id)
            require(value.entry.title == row.title && row.title.isNotBlank())
            value
        }
        m.port.validate()
        check(current === m && sheet === view)
        val review = TransferReview(ids, move, keepBoth, conflicts, mapped.size,
            mapped.flatMap { it.losses }.groupingBy { it }.eachCount(),
            mapped.flatMap { it.retained }.groupingBy { it }.eachCount(), view.canMove)
        return Batch(review, mapped.map { it.entry }, byId)
    }

    fun review(ids: Set<String>, move: Boolean, keepBoth: Boolean) {
        val m = current ?: return
        val view = sheet ?: return
        if (view.review != null || view.result != null || ids.isEmpty()) return
        val selected = ids.toSet()
        runAction {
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
        runAction {
            var verified = 0
            var moved = 0
            var failed = true
            suspend fun validate() {
                m.port.validate()
                check(current === m && sheet === view)
            }
            try {
                val batch = plan(m, view, review.ids, review.move, review.keepBoth)
                check(review == batch.review && batch.review.canConfirm)
                val now = java.lang.System.currentTimeMillis()
                if (m.outbound) {
                    for (entry in batch.entries) {
                        validate()
                        val original = batch.originals.getValue(entry.id)
                        val files = mutableListOf<ByteArray>()
                        try {
                            for (file in entry.attachments) {
                                files += vault.readPasswordDetailAttachment(original, file.id, m.local.generation)
                            }
                            vault.checkTransferSource(m.local.generation, original)
                            validate()
                            m.port.install(entry, files)
                        } finally { files.forEach { it.fill(0) } }
                        verified++
                    }
                    if (review.move) {
                        vault.retireLogins(m.local, batch.entries.mapTo(hashSetOf()) { it.id }, recovery, now, ::validate)
                        moved = verified
                        onLocalChanged()
                    }
                    m.port.refresh()
                } else {
                    m.port.recheckSource()
                    vault.installLogins(m.local, batch.entries, now, m.port::attachment, ::validate)
                    verified = batch.entries.size
                    onLocalChanged()
                }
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
