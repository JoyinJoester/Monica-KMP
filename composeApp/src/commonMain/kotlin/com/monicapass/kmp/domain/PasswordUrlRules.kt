package com.monicapass.kmp.domain

import kotlinx.serialization.json.*

/** Same wire format as Android. A missing policy and an unreadable policy are different states. */
internal object PasswordUrlRules {
    const val FIELD = "monica.autofill.url_rules"
    enum class Mode(val match: Int?) {
        DEFAULT(null), BASE_DOMAIN(0), HOST(1), STARTS_WITH(2), EXACT(3), REGEX(4), NEVER(5)
    }
    data class Rule(val url: String, val mode: Mode)

    fun encode(rows: List<Rule>, native: Boolean = true): String = buildJsonObject {
        put("version", 1)
        if (native) put("native", true)
        put("urls", buildJsonArray {
            rows.forEach { row -> add(buildJsonObject { put("url", row.url); put("mode", row.mode.name) }) }
        })
    }.toString()

    fun read(fields: List<VaultCustomField>): List<Rule>? {
        val values = fields.filter { it.title == FIELD }
        if (values.isEmpty()) return null
        val root = Json.parseToJsonElement(values.first().value).jsonObject
        require(values.drop(1).all { Json.parseToJsonElement(it.value) == root })
        require(root.keys.all { it in setOf("version", "native", "urls") } && root["version"] == JsonPrimitive(1))
        require("native" !in root || root["native"] == JsonPrimitive(true) || root["native"] == JsonPrimitive(false))
        return root.getValue("urls").jsonArray.map {
            val row = it.jsonObject
            require(row.keys == setOf("url", "mode") && row.values.all { value -> value.jsonPrimitive.isString })
            Rule(row.getValue("url").jsonPrimitive.content, Mode.valueOf(row.getValue("mode").jsonPrimitive.content))
        }.also { require(it.isNotEmpty() || root["native"] == JsonPrimitive(true)) }
    }

    // Android may store additional addresses only in the policy. Keep their order and duplicate rules.
    fun afterEdit(old: VaultEntry, current: VaultEntry): List<VaultCustomField> {
        val original = old.customFields.filter { it.title == FIELD }
        if (original.isEmpty() || old.allWebsites == current.allWebsites) return original
        val rules = checkNotNull(read(original))
        val removed = old.allWebsites.toSet() - current.allWebsites.toSet()
        val retained = rules.filterNot { it.url in removed }
        val known = retained.mapTo(hashSetOf()) { it.url }
        val added = current.allWebsites.filterNot { it in known }.map { Rule(it, Mode.DEFAULT) }
        return original.map { it.copy(value = encode(retained + added)) }
    }
}
