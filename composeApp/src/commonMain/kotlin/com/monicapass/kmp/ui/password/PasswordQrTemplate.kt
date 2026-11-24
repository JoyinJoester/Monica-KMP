package com.monicapass.kmp.ui.password

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import com.monicapass.kmp.domain.VaultEntry

/** No scripting, recursive expansion or saved resolved secrets. Names travel across databases. */
@OptIn(ExperimentalEncodingApi::class)
internal object PasswordQrTemplate {
    const val WIFI = "WIFI:T:WPA;S:%ACCOUNT%;P:%PASSWORD%;H:false;;"
    val keys = listOf("ACCOUNT", "PASSWORD", "TITLE", "URL", "EMAIL", "PHONE", "NOTES")
    data class Values(val fields: Map<String, String?>, val custom: List<Pair<String, String?>> = emptyList())
    class Invalid(val field: String) : IllegalArgumentException("Unavailable template field")
    fun values(entry: VaultEntry, password: String?, custom: List<Pair<String, String?>> = emptyList()) = Values(
        mapOf("ACCOUNT" to entry.username, "PASSWORD" to password, "TITLE" to entry.title, "URL" to entry.website,
            "EMAIL" to entry.email, "PHONE" to entry.phone, "NOTES" to entry.notes), custom)
    fun customToken(name: String) = "%FIELD:${Base64.UrlSafe.encode(name.encodeToByteArray()).trimEnd('=')}%"
    fun isTemplate(block: PasswordContentBlocks.Block) = block.value("mode") == "template"
    fun supported(block: PasswordContentBlocks.Block): Boolean = when (block.value("mode")) {
        "", "literal" -> true
        "template" -> block.value("templateVersion") == "1"
        else -> false
    }
    fun render(template: String, values: Values): String {
        require(template.encodeToByteArray().size <= 256 * 1024)
        val wifi = template.startsWith("WIFI:", ignoreCase = true)
        val result = StringBuilder()
        var offset = 0
        // %% represents a literal percent; values are inserted once, never parsed as templates.
        val tokens = Regex("%%|%([A-Z][A-Z0-9_]*)(?::([^%]*))?%")
        for (match in tokens.findAll(template)) {
            result.append(template, offset, match.range.first)
            if (match.value == "%%") result.append('%') else {
                val key = match.groupValues[1]
                val value = if (key == "FIELD") {
                    val name = runCatching {
                        val encoded = match.groupValues[2]
                        val bytes = Base64.UrlSafe.decode(encoded.padEnd((encoded.length + 3) / 4 * 4, '='))
                        bytes.decodeToString(throwOnInvalidSequence = true)
                    }.getOrElse { throw Invalid("FIELD") }
                    values.custom.filter { it.first == name }.singleOrNull()?.second ?: throw Invalid(name)
                } else {
                    if (match.groupValues[2].isNotEmpty()) throw Invalid(key)
                    values.fields[key] ?: throw Invalid(key)
                }
                result.append(if (wifi) escapeWifi(value) else value)
            }
            require(result.length <= 256 * 1024) { "Rendered template too large" }
            offset = match.range.last + 1
        }
        result.append(template, offset, template.length)
        require(result.toString().encodeToByteArray().size <= 256 * 1024)
        return result.toString()
    }
    fun escapeWifi(value: String) = buildString { value.forEach { c ->
        if (c in "\\;,:\"") append('\\')
        append(c)
    } }
    fun resolve(block: PasswordContentBlocks.Block, values: Values): String {
        require(supported(block))
        return if (isTemplate(block)) render(block.value("content"), values) else block.value("content")
    }
}
