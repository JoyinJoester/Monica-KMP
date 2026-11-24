package com.monicapass.kmp.exchange

/** Limits are applied while reading, before any parser or vault mutation is invoked. */
object ExchangeReadLimits {
    const val MEBIBYTE = 1024 * 1024
    const val CSV = 16 * MEBIBYTE
    const val MIGRATION_CSV = 32 * MEBIBYTE
    const val JSON = 64 * MEBIBYTE
    const val STEAM_MAFILE = 2 * MEBIBYTE
    const val ATTACHMENT = 32 * MEBIBYTE
    const val MIGRATION = 96 * MEBIBYTE
    const val BACKUP = 256 * MEBIBYTE

    fun forSelection(types: List<ExchangeFileType>, fileName: String?, requestedLimit: Int? = null): Int {
        require(requestedLimit == null || requestedLimit > 0) { "Maximum file size must be positive" }
        val extensions = types.flatMap { it.extensions }.map { it.lowercase() }.toSet()
        val migration = extensions.any { it in setOf("monica", "migrate", "zip", "enc.zip") }
        val requestMaximum = extensions.maxOfOrNull { extensionLimit(it, migration) } ?: JSON
        val selectedMaximum = fileName?.substringAfterLast('.', "")?.lowercase()
            ?.takeIf(String::isNotBlank)?.let { extensionLimit(it, migration) } ?: requestMaximum
        return minOf(requestMaximum, selectedMaximum, requestedLimit ?: BACKUP, BACKUP)
    }

    /** Shared intents accept CSV or JSON text, never the larger encrypted backup formats. */
    fun forShare(mimeType: String, fileName: String?): Int =
        if (mimeType.contains("csv", ignoreCase = true) || fileName?.endsWith(".csv", ignoreCase = true) == true) CSV else JSON

    private fun extensionLimit(extension: String, migration: Boolean): Int = when (extension) {
        "csv" -> if (migration) MIGRATION_CSV else CSV
        "json", "txt" -> JSON
        "mafile" -> STEAM_MAFILE
        "monica", "migrate", "zip", "enc.zip" -> MIGRATION
        "mkv", "kdbx" -> BACKUP
        "*", "png", "jpg", "jpeg", "webp" -> ATTACHMENT
        else -> JSON
    }
}

class ExchangeFileTooLargeException(val maxBytes: Int) :
    IllegalArgumentException("Selected file exceeds the ${maxBytes / ExchangeReadLimits.MEBIBYTE} MiB import limit")
