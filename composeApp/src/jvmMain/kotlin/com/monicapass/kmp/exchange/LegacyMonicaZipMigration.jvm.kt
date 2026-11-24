package com.monicapass.kmp.exchange

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

internal actual fun decodeLegacyMonicaZip(
    encoded: ByteArray,
    importedAtEpochMillis: Long,
    codec: MonicaAndroidMigrationCodec,
    authenticated: Boolean,
): MonicaAndroidMigrationResult {
    val results = mutableListOf<MonicaAndroidMigrationResult>()
    val files = linkedMapOf<String, ByteArray>()
    var retainedAssets: Map<String, String> = emptyMap()
    var entryCount = 0
    var totalUncompressed = 0L
    val seenNames = mutableSetOf<String>()
    try {
        ZipInputStream(ByteArrayInputStream(encoded)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entryCount++
                if (entryCount > MAX_ENTRIES) throw MonicaMigrationFormatException("Monica ZIP has too many entries")
                val path = validateEntryName(entry)
                val name = path.substringAfterLast('/')
                if (!entry.isDirectory) {
                    if (!seenNames.add(path.lowercase())) {
                        throw MonicaMigrationFormatException("Duplicate Monica ZIP entry: $name")
                    }
                    val bytes = readBounded(zip, MAX_ENTRY_BYTES) { count ->
                        totalUncompressed += count
                        if (totalUncompressed > MAX_TOTAL_BYTES) {
                            throw MonicaMigrationFormatException("Monica ZIP expands beyond the allowed size")
                        }
                    }
                    if (entry.compressedSize > 0 && bytes.size / entry.compressedSize.coerceAtLeast(1) > MAX_COMPRESSION_RATIO) {
                        throw MonicaMigrationFormatException("Monica ZIP entry has an unsafe compression ratio: $name")
                    }
                    files[path] = bytes
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        validateAndroidArchiveManifest(files)
        val hasLegacyCsv = files.keys.any { isLegacyAndroidCsv(it.substringAfterLast('/')) }
        if (files.keys.any(::isAndroidRecordPath) || files.keys.any { it.startsWith("trash/") } ||
            (!hasLegacyCsv && ("database_export.json" in files || "categories.json" in files || files.keys.any(::isAndroidAssetPath)))) {
            return decodeAndroidArchiveFiles(files, importedAtEpochMillis, authenticated)
        }
        files.filterKeys { isLegacyAndroidCsv(it.substringAfterLast('/')) }.values.forEach { bytes ->
            results += codec.decodeLegacyCsv(bytes, importedAtEpochMillis)
        }
        if (results.isNotEmpty()) retainedAssets = retainAndroidArchiveAssets(
            files.filterKeys { !isLegacyAndroidCsv(it.substringAfterLast('/')) && it != "database_export.json" }, authenticated)
    } catch (failure: MonicaMigrationFormatException) {
        throw failure
    } catch (failure: ZipException) {
        throw MonicaMigrationFormatException("Invalid Monica ZIP archive: ${failure.message}")
    } catch (failure: IllegalArgumentException) {
        throw MonicaMigrationFormatException(failure.message ?: "Invalid Android backup data")
    } finally {
        files.values.forEach { it.fill(0) }
    }
    if (results.isEmpty()) {
        throw MonicaMigrationFormatException(
            "Monica ZIP contains no supported legacy CSV; JSON-only backups require an original-app portable export",
        )
    }
    val entries = results.flatMap { it.data.entries }
    val secureItems = results.flatMap { it.data.secureItems }
    requireUnique("password", entries.map { it.id })
    requireUnique("secure item", secureItems.map { it.id })
    val data = PortableVaultData(
        exportedAtEpochMillis = importedAtEpochMillis,
        entries = entries,
        categories = results.flatMap { it.data.categories }.distinctBy { it.id },
        secureItems = secureItems,
        passkeys = results.flatMap { it.data.passkeys },
        androidBackupExtras = retainedAssets,
    ).also(PortableVaultData::validate)
    return MonicaAndroidMigrationResult(
        data = data,
        preview = MonicaMigrationPreview(
            sourceName = "Monica Android ZIP backup",
            authenticated = false,
            passwordCount = data.entries.size,
            secureItemCount = data.secureItems.size,
            passkeyCount = data.passkeys.size,
            skippedItems = results.flatMap { it.preview.skippedItems } + retainedAndroidAssetPreview(retainedAssets.keys),
        ),
    )
}

private fun validateEntryName(entry: ZipEntry): String {
    val normalized = entry.name.replace('\\', '/')
    val segments = normalized.split('/')
    if (
        normalized.startsWith('/') ||
        normalized.startsWith("\\") ||
        normalized.contains(':') ||
        segments.any { it == ".." }
    ) {
        throw MonicaMigrationFormatException("Unsafe Monica ZIP entry path: ${entry.name}")
    }
    if (!entry.isDirectory) validateAndroidArchivePath(normalized)
    return normalized
}

internal fun isLegacyAndroidCsv(name: String): Boolean {
    val lower = name.lowercase()
    return lower == "passwords.csv" || lower == "secure_items.csv" || lower == "backup.csv" ||
        (lower.startsWith("monica_") && lower.endsWith("_password.csv")) ||
        (lower.startsWith("monica_") && lower.endsWith("_other.csv")) ||
        (lower.startsWith("monica_") && lower.endsWith("_totp.csv")) ||
        (lower.startsWith("monica_") && lower.endsWith("_cards_docs.csv")) ||
        (lower.startsWith("monica_") && lower.endsWith("_notes.csv"))
}

private inline fun readBounded(
    zip: ZipInputStream,
    maxBytes: Int,
    onBytesRead: (Int) -> Unit,
): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var total = 0
    while (true) {
        val read = zip.read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) throw MonicaMigrationFormatException("Monica ZIP entry is too large")
        onBytesRead(read)
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}

private fun requireUnique(kind: String, ids: List<String>) {
    if (ids.size != ids.distinct().size) {
        throw MonicaMigrationFormatException("Duplicate $kind IDs across Monica ZIP entries")
    }
}

private const val MAX_ENTRIES = 100_000
private const val MAX_ENTRY_BYTES = 32 * 1024 * 1024
private const val MAX_TOTAL_BYTES = 64L * 1024 * 1024
private const val MAX_COMPRESSION_RATIO = 200L
