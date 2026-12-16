package com.monicapass.kmp.presentation

import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.vault.ImportTarget
import com.monicapass.kmp.vault.SecureVaultService
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Parse exactly one schema. Never retry a rejected JSON document as another format. */
internal suspend fun SecureVaultService.reviewImportFile(
    file: ExchangeFile, mode: PortableImportMode, target: ImportTarget, now: Long,
): FileImportReview.Records {
    try {
        require(file.bytes.size <= ExchangeReadLimits.JSON)
        val text = file.bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
        val name = file.displayName
        if (text.firstOrNull { !it.isWhitespace() } == '{') {
            val root = Json.parseToJsonElement(text) as? JsonObject ?: throw TransferBlocked(TransferIssue.INCOMPLETE)
            val format: ImportFormat
            val data: PortableVaultData
            if ("items" in root || "encrypted" in root) {
                if (root["encrypted"]?.let { it != JsonPrimitive(false) } == true)
                    throw TransferBlocked(TransferIssue.ENCRYPTED)
                require(root.keys.none { it in setOf("entries", "format", "secureItems", "passkeys", "categories", "attachmentPayloads", "androidBackupExtras") })
                format = ImportFormat.BITWARDEN
                data = BitwardenJsonCodec.decode(root, now, now).checkedImport()
            } else {
                require(root["format"] == JsonPrimitive(PortableVaultData.FORMAT))
                format = ImportFormat.PORTABLE
                data = PortableVaultCodec.decode(root)
            }
            return FileImportReview.Records(name, target, format, mode, data, reviewPortableImport(data, mode, target))
        }
        require(file.bytes.size <= ExchangeReadLimits.CSV)
        val header = text.lineSequence().first().split(',', limit = 5).take(4).map { it.trim().removeSurrounding("\"").uppercase() }
        if (header == listOf("ID", "TYPE", "TITLE", "DATA")) {
            return reviewAndroidFile(file, "", mode, target, now)
        }
        val csv = PasswordCsvCodec.decodeText(text, strict = true)
        require(csv.records.isNotEmpty())
        val rows = csv.records.map { it.toVaultEntry(createEntryId()) }
        return FileImportReview.Records(name, target, ImportFormat.PASSWORD_CSV, mode,
            PortableVaultData(exportedAtEpochMillis = now, entries = rows),
            if (mode == PortableImportMode.REPLACE) target.activePasswords else 0, csv.omittedColumns)
    } catch (failure: CancellationException) {
        throw failure
    } catch (blocked: TransferBlocked) {
        throw blocked
    } catch (_: Exception) {
        // Serialization exceptions may quote the input, including passwords or key material.
        throw TransferBlocked(TransferIssue.INCOMPLETE)
    }
}

internal suspend fun SecureVaultService.reviewAndroidFile(
    file: ExchangeFile, password: String, mode: PortableImportMode, target: ImportTarget, now: Long,
): FileImportReview.Records {
    val result = decodeMonicaAndroidMigration(file.bytes, password, now)
    return FileImportReview.Records(file.displayName, target, ImportFormat.ANDROID, mode, result.data,
        reviewPortableImport(result.data, mode, target), migration = result.preview)
}
