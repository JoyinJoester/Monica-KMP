package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.buildOtpAuthUri
import com.monicapass.kmp.domain.importBase32Secret
import com.monicapass.kmp.domain.validateImportedOtpUri

data class PasswordCsvRecord(
    val title: String,
    val username: String = "",
    val password: String = "",
    val website: String = "",
    val notes: String = "",
    val category: String = "未分类",
    val isFavorite: Boolean = false,
    // Import only. The public CSV export deliberately omits OTP secrets and extra fields.
    val otpAuth: String = "",
    val tags: String = "",
    val archived: Boolean = false,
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
        isArchived = archived,
        hasAuthenticator = otpAuth.isNotBlank(),
        authenticatorKey = otpAuth,
        customFields = if (tags.isBlank()) emptyList() else listOf(
            VaultCustomField(id = "$id-tags", title = "Tags", value = tags),
        ),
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
        return decodeText(encoded.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")).records
    }

    internal class Decoded(val records: List<PasswordCsvRecord>, val omittedColumns: Int)

    internal fun decodeText(text: String, strict: Boolean = false): Decoded {
        val rows = parse(text)
        if (rows.isEmpty()) return Decoded(emptyList(), 0)
        require(rows.size - 1 <= MAX_ROWS) { "Too many CSV records" }
        val headers = rows.first().map(::normalizeHeader)
        val index = headers.withIndex().associate { it.value to it.index }
        require(index.keys.any { it in TITLE_HEADERS }) { "CSV title column is missing" }

        val used = mutableSetOf<Int>()
        if (strict) {
            require(headers.distinct().size == headers.size && "data" !in headers)
            require(headers.any { it in setOf("username", "loginusername", "user", "email", "password", "loginpassword", "pass", "otpauth", "logintotp", "totp", "website", "url", "loginuri", "uri") })
        }
        val records = rows.drop(1).filter { row -> row.any(String::isNotBlank) }.map { row ->
            if (strict) require(row.size <= headers.size)
            fun value(vararg aliases: String): String = aliases.firstNotNullOfOrNull { alias ->
                index[alias]?.let { column -> used.add(column); row.getOrElse(column) { "" } }
            }.orEmpty()

            val title = value(*TITLE_HEADERS.toTypedArray())
            val username = value("username", "loginusername", "user", "email")
            val otpValues = listOf(value("otpauth"), value("logintotp"), value("totp"))
                .map(String::trim).filter(String::isNotEmpty).distinct()
            require(otpValues.size <= 1) { "Conflicting OTP columns" }
            val raw = otpValues.singleOrNull().orEmpty()
            val otpAuth = if (raw.isEmpty() || raw.startsWith("otpauth://", true)) raw else {
                require(value("otpauth").isBlank()) { "Invalid OTPAuth column" }
                buildOtpAuthUri(VaultAuthenticatorData(secret = importBase32Secret(raw), issuer = title, accountName = username))
            }
            if (otpAuth.isNotEmpty()) validateImportedOtpUri(otpAuth)
            PasswordCsvRecord(
                title = title,
                username = username,
                password = value("password", "loginpassword", "pass"),
                website = value("url", "website", "loginuri", "uri"),
                notes = value("notes", "note", "extra"),
                category = value("category", "folder", "group", "grouping").ifBlank { "未分类" },
                isFavorite = value("favorite", "favourite", "fav").trim().lowercase() in TRUE_VALUES,
                otpAuth = otpAuth,
                tags = value("tags"),
                archived = value("archived").trim().lowercase() in TRUE_VALUES,
            )
        }
        return Decoded(records, headers.size - used.size)
    }

    internal fun parse(text: String): List<List<String>> {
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
    private val TRUE_VALUES = setOf("true", "1", "yes", "y")
}
