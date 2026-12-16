package com.monicapass.kmp.domain

import com.monicapass.kmp.domain.PasswordUrlRules.Mode
import com.monicapass.kmp.domain.PasswordUrlRules.Rule
import kotlinx.serialization.json.*

internal expect fun validUrlRegex(pattern: String): Boolean

internal data class UrlEditorRow(val url: String = "", val mode: Mode = Mode.DEFAULT, val originalIndex: Int? = null) {
    val valid = mode != Mode.REGEX || (url.isNotBlank() && validUrlRegex(url.trim()))
}

/** Keep row identity separate from the URL. Two identical rules can carry different provider fields. */
@ConsistentCopyVisibility
data class PasswordUrlEditor internal constructor(internal val rows: List<UrlEditorRow>, internal val readable: Boolean = true) {
    override fun toString() = "PasswordUrlEditor(redacted)"
    internal val valid = readable && rows.all { it.valid }

    internal fun applyTo(mapped: VaultEntry, existing: VaultEntry?): VaultEntry {
        require(valid)
        val old = existing?.customFields.orEmpty().filter { it.title == PasswordUrlRules.FIELD }
        val original = PasswordUrlRules.read(old)
        val kept = rows.filter { it.url.isNotBlank() }
        val native = old.firstOrNull()?.let {
            Json.parseToJsonElement(it.value).jsonObject["native"] == JsonPrimitive(true)
        } == true || !existing?.bitwardenUriExtras.isNullOrEmpty()
        val rules = kept.map { row ->
            val unchanged = row.originalIndex?.let { original?.getOrNull(it) }?.url == row.url
            Rule(if (unchanged) row.url else row.url.trim(), row.mode)
        }
        val fields = mapped.customFields.filterNot { it.title == PasswordUrlRules.FIELD }
        val metadata = when {
            rules == original -> old
            old.isEmpty() && rules.none { it.mode != Mode.DEFAULT } && rules.distinct().size == rules.size -> emptyList()
            else -> {
                val value = PasswordUrlRules.encode(rules, native || rules.isEmpty())
                if (old.isEmpty()) listOf(VaultCustomField("monica-url-rules", PasswordUrlRules.FIELD, value, sortOrder = fields.size))
                else old.map { it.copy(value = value) }
            }
        }
        val extras = existing?.bitwardenUriExtras.orEmpty()
        if (existing != null && rows == load(existing).rows) return mapped.copy(
            website = existing.website, websites = existing.websites, customFields = fields + old,
        )
        val addresses = rules.map { it.url }.distinct()
        return mapped.copy(
            website = addresses.firstOrNull().orEmpty(), websites = addresses.drop(1), customFields = fields + metadata,
            bitwardenUriExtras = if (extras.isEmpty()) emptyList() else kept.map { row ->
                row.originalIndex?.let { extras[it] } ?: JsonObject(emptyMap())
            },
        )
    }

    internal companion object {
        fun load(entry: VaultEntry): PasswordUrlEditor = runCatching {
            val rules = PasswordUrlRules.read(entry.customFields)
            require(rules?.none { it.url.isBlank() } != false)
            require(entry.bitwardenUriExtras.isEmpty() || rules?.size == entry.bitwardenUriExtras.size)
            val rows = rules?.mapIndexed { index, rule -> UrlEditorRow(rule.url, rule.mode, index) }
                ?: entry.allWebsites.map { UrlEditorRow(it) }
            PasswordUrlEditor(rows.ifEmpty { listOf(UrlEditorRow()) })
        }.getOrElse { PasswordUrlEditor(emptyList(), readable = false) }
    }
}

internal fun PasswordEntryDraft.withUrlEditor(editor: PasswordUrlEditor): PasswordEntryDraft =
    if (!editor.readable) copy(urlEditor = editor) else copy(
        website = editor.rows.firstOrNull()?.url.orEmpty(), websites = editor.rows.drop(1).map { it.url }, urlEditor = editor,
    )
