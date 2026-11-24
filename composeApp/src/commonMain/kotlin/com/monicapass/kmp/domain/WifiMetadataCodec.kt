package com.monicapass.kmp.domain

import kotlinx.serialization.json.*

/** Reads both original Android JSON and the early KMP WIFI: representation without discarding extensions. */
internal object WifiMetadataCodec {
    const val ORIGINAL_QR = "monicaImportedQr"

    data class Imported(val metadata: JsonObject, val password: String)

    fun read(raw: String): JsonObject? = runCatching {
        val value = raw.trim()
        val metadata = when {
            value.isEmpty() -> JsonObject(emptyMap())
            value.startsWith("WIFI:", ignoreCase = true) -> requireNotNull(importQr(raw)).metadata
            else -> Json.parseToJsonElement(raw).jsonObject
        }
        listOf("ssid", "security").forEach { key -> metadata[key]?.let {
            require(it is JsonPrimitive && it.isString)
        } }
        metadata["hiddenNetwork"]?.let { require(it is JsonPrimitive && !it.isString && it.booleanOrNull != null) }
        metadata
    }.getOrNull()

    fun importQr(raw: String): Imported? = runCatching {
        val value = raw.trim()
        require(value.startsWith("WIFI:", ignoreCase = true))
        val fields = linkedMapOf<String, String>()
        val token = StringBuilder()
        var escaped = false
        fun consume() {
            val text = token.toString()
            token.clear()
            val separator = text.indexOf(':')
            if (separator <= 0) return
            val key = text.substring(0, separator).uppercase()
            val field = text.substring(separator + 1)
            if (key in setOf("S", "T", "P", "H")) {
                require(fields[key] == null || fields[key] == field) { "Conflicting Wi-Fi QR fields" }
                fields[key] = field
            }
        }
        value.substring(5).forEach { char ->
            when {
                escaped -> { token.append(char); escaped = false }
                char == '\\' -> escaped = true
                char == ';' -> consume()
                else -> token.append(char)
            }
        }
        require(!escaped) { "Incomplete Wi-Fi QR escape" }
        consume()
        val ssid = fields["S"].orEmpty()
        require(ssid.isNotBlank()) { "Wi-Fi QR has no SSID" }
        val security = when (val supplied = fields["T"].orEmpty()) {
            "", "nopass", "NONE" -> "NONE"
            "WPA" -> "WPA_WPA2"
            else -> supplied
        }
        val hidden = when (fields["H"]?.lowercase()) {
            null, "", "false" -> false
            "true" -> true
            else -> error("Unsupported Wi-Fi hidden flag")
        }
        Imported(buildJsonObject {
            put("ssid", ssid)
            put("security", security)
            put("hiddenNetwork", hidden)
            // Keep the complete source, including unrecognized fields and their exact escaping.
            put(ORIGINAL_QR, raw)
        }, fields["P"].orEmpty())
    }.getOrNull()

    fun update(raw: String, key: String, value: JsonPrimitive): String =
        JsonObject(requireNotNull(read(raw)) { "Unsupported Wi-Fi metadata must be preserved" } + (key to value)).toString()
}
