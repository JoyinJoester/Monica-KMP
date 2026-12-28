package com.monicapass.kmp.domain

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal object PasswordTags {
    const val FIELD = "monica.content.tags.v1"

    fun parse(text: String) = text.split(',', '，', ';', '；', '\n', '\r')
        .map(String::trim).filter(String::isNotEmpty).distinct()

    private fun decode(field: VaultCustomField): List<String>? {
        if (field.title != FIELD || !field.value.startsWith("tags:")) return null
        return try {
            Json.decodeFromString<List<String>>(field.value.removePrefix("tags:")).takeIf { it.none(String::isBlank) }
        } catch (_: IllegalArgumentException) { null }
    }

    fun read(fields: List<VaultCustomField>) = fields.flatMap { decode(it).orEmpty() }.distinct()

    fun update(fields: List<VaultCustomField>, text: String): List<VaultCustomField> {
        val tags = parse(text)
        val previous = fields.firstOrNull { decode(it) != null }
        val others = fields.filter { decode(it) == null }
        if (tags.isEmpty()) return others.mapNotNull { field ->
            if (field.title != "monica.content.order") return@mapNotNull field
            val remaining = field.value.split(',').filterNot { it == "TAGS" }.joinToString(",")
            field.copy(value = remaining).takeIf { remaining.isNotBlank() }
        }
        val id = generateSequence(0) { it + 1 }.map { "tags-$it" }.first { id -> fields.none { it.id == id } }
        val field = previous ?: VaultCustomField(id, FIELD, "", sortOrder = fields.size)
        return others + field.copy(value = "tags:" + Json.encodeToString(tags), isProtected = true)
    }
}
