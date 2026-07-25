package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.VaultEntry

data class PasswordCsvRecord(
    val title: String,
    val username: String = "",
    val password: String = "",
    val website: String = "",
    val notes: String = "",
    val category: String = "未分类",
    val isFavorite: Boolean = false,
) {
    fun toVaultEntry(id: String): VaultEntry = VaultEntry(
        id = id,
        title = title.trim().ifBlank { website.trim().ifBlank { "未命名" } },
        username = username,
        password = password,
        website = website.trim(),
        notes = notes,
        category = category.trim().ifBlank { "未分类" },
        isFavorite = isFavorite,
    )

    companion object {
        fun fromEntry(entry: VaultEntry): PasswordCsvRecord = PasswordCsvRecord(
            title = entry.title,
            username = entry.username,
            password = entry.password,
            website = entry.website,
            notes = entry.notes,
            category = entry.category,
            isFavorite = entry.isFavorite,
        )
    }
}

object PasswordCsvCodec {
    private const val MAX_BYTES = 16 * 1024 * 1024
    private const val MAX_ROWS = 100_000
    private const val MAX_FIELD_CHARS = 1_048_576
    private val outputHeaders = listOf(
        "name",
        "username",
        "password",
        "url",
        "notes",
        "category",
        "favorite",
    )

    fun encode(records: List<PasswordCsvRecord>): ByteArray {
        require(records.size <= MAX_ROWS) { "Too many CSV records" }
        val rows = sequenceOf(outputHeaders) + records.asSequence().map { record ->
            listOf(
                record.title,
                record.username,
                record.password,
                record.website,
                record.notes,
                record.category,
                record.isFavorite.toString(),
            )
        }
        val encoded = rows.joinToString("\r\n") { row -> row.joinToString(",", transform = ::escape) }
            .encodeToByteArray()
        require(encoded.size <= MAX_BYTES) { "CSV export is too large" }
        return encoded
    }

    fun decode(encoded: ByteArray): List<PasswordCsvRecord> {
        require(encoded.size <= MAX_BYTES) { "CSV import is too large" }
        val rows = parse(encoded.decodeToString().removePrefix("\uFEFF"))
        if (rows.isEmpty()) return emptyList()
        require(rows.size - 1 <= MAX_ROWS) { "Too many CSV records" }
        val headers = rows.first().map(::normalizeHeader)
        val index = headers.withIndex().associate { it.value to it.index }
        require(index.keys.any { it in TITLE_HEADERS }) { "CSV title column is missing" }

        return rows.drop(1).filter { row -> row.any(String::isNotBlank) }.map { row ->
            fun value(vararg aliases: String): String = aliases.firstNotNullOfOrNull { alias ->
                index[alias]?.let { column -> row.getOrElse(column) { "" } }
            }.orEmpty()

            PasswordCsvRecord(
                title = value(*TITLE_HEADERS.toTypedArray()),
                username = value("username", "loginusername", "user", "email"),
                password = value("password", "loginpassword", "pass"),
                website = value("url", "website", "loginuri", "uri"),
                notes = value("notes", "note", "extra"),
                category = value("category", "folder", "group").ifBlank { "未分类" },
                isFavorite = value("favorite", "favourite").trim().lowercase() in
                    setOf("true", "1", "yes", "y"),
            )
        }
    }

    private fun parse(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var index = 0
        fun finishField() {
            require(field.length <= MAX_FIELD_CHARS) { "CSV field is too large" }
            row += field.toString()
            field.clear()
        }
        fun finishRow() {
            finishField()
            rows += row.toList()
            row.clear()
            require(rows.size <= MAX_ROWS + 1) { "Too many CSV records" }
        }

        while (index < text.length) {
            val character = text[index]
            when {
                quoted && character == '"' && text.getOrNull(index + 1) == '"' -> {
                    field.append('"')
                    index++
                }
                character == '"' -> quoted = !quoted
                !quoted && character == ',' -> finishField()
                !quoted && (character == '\r' || character == '\n') -> {
                    if (character == '\r' && text.getOrNull(index + 1) == '\n') index++
                    finishRow()
                }
                else -> field.append(character)
            }
            require(field.length <= MAX_FIELD_CHARS) { "CSV field is too large" }
            index++
        }
        require(!quoted) { "Unterminated quoted CSV field" }
        if (field.isNotEmpty() || row.isNotEmpty()) finishRow()
        return rows
    }

    private fun escape(value: String): String {
        require(value.length <= MAX_FIELD_CHARS) { "CSV field is too large" }
        return if (value.any { it == ',' || it == '"' || it == '\r' || it == '\n' }) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
    }

    private fun normalizeHeader(value: String): String = value.trim().lowercase()
        .filter(Char::isLetterOrDigit)

    private val TITLE_HEADERS = listOf("name", "title", "loginname")
}
