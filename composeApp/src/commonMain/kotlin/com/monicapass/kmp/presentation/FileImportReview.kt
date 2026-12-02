package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.vault.ImportTarget

internal sealed class FileImportReview(val name: String, val target: ImportTarget) {
    class Backup(name: String, val modifiedMillis: Long?, target: ImportTarget, val bytes: ByteArray) : FileImportReview(name, target)
    class Csv(name: String, target: ImportTarget, val rows: List<VaultEntry>, val replace: Boolean) : FileImportReview(name, target)
    fun clear() { if (this is Backup) bytes.fill(0) }
}
