package com.monicapass.kmp.presentation

import com.monicapass.kmp.exchange.MonicaMigrationPreview
import com.monicapass.kmp.exchange.PortableImportMode
import com.monicapass.kmp.exchange.PortableVaultData
import com.monicapass.kmp.vault.ImportTarget

internal enum class ImportFormat { PORTABLE, BITWARDEN, PASSWORD_CSV, ANDROID, KEEPASS, ONE_PASSWORD, AEGIS, STRATUM, CSV_ITEMS }

internal sealed class FileImportReview(val name: String, val target: ImportTarget) {
    class Backup(name: String, val modifiedMillis: Long?, target: ImportTarget, val bytes: ByteArray) : FileImportReview(name, target)

    class Records(
        name: String,
        target: ImportTarget,
        val format: ImportFormat,
        val mode: PortableImportMode,
        val data: PortableVaultData,
        val affected: Int,
        val omittedColumns: Int = 0,
        val migration: MonicaMigrationPreview? = null,
    ) : FileImportReview(name, target) {
        val replace = mode == PortableImportMode.REPLACE
        val secureCounts = data.secureItems.groupingBy { it.itemType }.eachCount()
        val count = data.entries.size + data.secureItems.size + data.passkeys.size + data.categories.size
        val skipped = migration?.skippedItems?.size ?: 0
        val blocked = replace && skipped > 0
    }

    fun clear() { if (this is Backup) bytes.fill(0) }
}
