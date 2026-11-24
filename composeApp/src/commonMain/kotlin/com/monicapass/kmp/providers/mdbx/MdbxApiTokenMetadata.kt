package com.monicapass.kmp.providers.mdbx

import kotlinx.serialization.json.*

/** Preserve metadata and each field's unknown properties by editing the selected array row. */
object MdbxApiTokenMetadata {
    const val MAX_BYTES = 64 * 1024
    fun empty() = "{\"schema\":\"monica.api-token.fields.v1\"}"
    fun decode(raw: String): JsonObject? = runCatching {
        val json = Json.parseToJsonElement(raw) as? JsonObject ?: return null
        if ((json["schema"] as? JsonPrimitive)?.content != "monica.api-token.fields.v1") return null
        json
    }.getOrNull()
    fun valid(raw: String): Boolean {
        if (raw.encodeToByteArray().size > MAX_BYTES) return false
        val json = decode(raw) ?: return false
        if ("notes" in json && (json["notes"] as? JsonPrimitive)?.isString != true) return false
        val fields = json["custom_fields"] as? JsonArray
        if ("custom_fields" in json && fields == null || fields != null && fields.size > 128) return false
        val ids = fields.orEmpty().mapIndexed { index, element -> ((element as? JsonObject)?.get("id") as? JsonPrimitive)?.longOrNull ?: -(index + 1L) }
        if (ids.distinct().size != ids.size) return false
        return fields.orEmpty().all { element ->
            val field = element as? JsonObject ?: return@all false
            (field["title"] as? JsonPrimitive)?.isString == true && (field["value"] as? JsonPrimitive)?.isString == true &&
                (field["protected"] as? JsonPrimitive)?.booleanOrNull != null
        }
    }
    fun notes(raw: String, fallback: String = "") = (decode(raw)?.get("notes") as? JsonPrimitive)?.content ?: fallback
    fun fields(raw: String) = (decode(raw)?.get("custom_fields") as? JsonArray).orEmpty()
    fun withNotes(raw: String, value: String): String = JsonObject(requireNotNull(decode(raw)) + ("notes" to JsonPrimitive(value))).toString()
    fun editField(raw: String, index: Int, key: String, value: JsonElement): String {
        require(key in setOf("title", "value", "protected"))
        val fields = fields(raw).toMutableList()
        fields[index] = JsonObject(fields[index].jsonObject + (key to value))
        return withFields(raw, fields)
    }
    fun addField(raw: String): String {
        val fields = fields(raw).toMutableList()
        val ids = fields.mapIndexed { index, item -> (item.jsonObject["id"] as? JsonPrimitive)?.longOrNull ?: -(index + 1L) }.toSet()
        var id = -1L
        while (id in ids) id--
        fields += buildJsonObject { put("id", id); put("title", ""); put("value", ""); put("protected", false) }
        return withFields(raw, fields)
    }
    fun removeField(raw: String, index: Int): String = withFields(raw, fields(raw).filterIndexed { at, _ -> at != index })
    fun referencesAttachment(raw: String, name: String): Boolean {
        fun contains(element: JsonElement): Boolean = when (element) {
            is JsonObject -> element.values.any(::contains)
            is JsonArray -> element.any(::contains)
            is JsonPrimitive -> element.isString && element.content.contains(name)
        }
        return decode(raw)?.let(::contains) ?: true
    }
    private fun withFields(raw: String, fields: List<JsonElement>) = JsonObject(requireNotNull(decode(raw)) + ("custom_fields" to JsonArray(fields))).toString()
}
