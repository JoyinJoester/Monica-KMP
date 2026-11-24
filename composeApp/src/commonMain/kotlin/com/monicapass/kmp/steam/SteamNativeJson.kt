package com.monicapass.kmp.steam

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive

/** Native session patches cannot round-trip duplicate JSON properties through a map. */
internal fun requireUnambiguousSteamJson(text: String) {
    val scopes = mutableListOf<MutableSet<String>?>(); var index = 0
    while (index < text.length) {
        when (text[index]) {
            '{' -> { scopes += mutableSetOf<String>(); require(scopes.size <= 128); index++ }
            '[' -> { scopes.add(null); require(scopes.size <= 128); index++ }
            '}', ']' -> { require(scopes.isNotEmpty()); scopes.removeAt(scopes.lastIndex); index++ }
            '"' -> {
                val start = index++
                while (index < text.length) {
                    if (text[index] == '\\') { index += 2; continue }
                    if (text[index++] == '"') break
                }
                require(index <= text.length && text[index - 1] == '"')
                var next = index; while (next < text.length && text[next].isWhitespace()) next++
                if (next < text.length && text[next] == ':') {
                    val keys = requireNotNull(scopes.lastOrNull())
                    val key = Json.parseToJsonElement(text.substring(start, index)).jsonPrimitive.content
                    require(keys.add(key)) { "Duplicate native Steam JSON property" }
                }
            }
            else -> index++
        }
    }
    require(scopes.isEmpty())
}
