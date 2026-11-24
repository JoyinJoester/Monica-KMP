package com.monicapass.kmp.mdbx

import kotlinx.serialization.json.*
import java.util.UUID
import java.util.Base64
import java.security.MessageDigest

/** Expand only the current portable formats before checking identities that would change on move. */
internal object NativeMdbxPortableTokenContent {
    fun decoded(metadata: String): List<JsonElement> {
        val root = Json.parseToJsonElement(metadata).jsonObject
        val fields = (root["custom_fields"] as? JsonArray).orEmpty().map { it.jsonObject }
        fun title(field: JsonObject) = field.getValue("title").jsonPrimitive.content
        fun value(field: JsonObject) = field.getValue("value").jsonPrimitive.content
        val result = mutableListOf<JsonElement>()
        val wallets = fields.filter { title(it).startsWith("monica.content.wallet.") }
        require(wallets.map(::title).distinct().size == wallets.size)
        wallets.forEach { field ->
            val wallet = Json.parseToJsonElement(value(field)).jsonObject
            require(wallet["version"]?.jsonPrimitive?.intOrNull == 1)
            val kind = wallet.getValue("kind").jsonPrimitive.content
            require(kind in setOf("BANK_CARD","NOTE","DOCUMENT","ADDRESS") && title(field) == "monica.content.wallet.${kind.lowercase()}")
            require(wallet["data"] is JsonObject && wallet["assets"] is JsonArray)
            wallet.getValue("assets").jsonArray.forEach { asset ->
                require(asset.jsonObject.getValue("role").jsonPrimitive.content in setOf("CARD_FACE","FRONT","BACK","INLINE_IMAGE","ATTACHMENT"))
            }
            result += wallet
        }
        val prefix = "monica.content.block."
        val groups = fields.filter { title(it).startsWith(prefix) }.groupBy { title(it).removePrefix(prefix).substringBefore('.') }
        groups.forEach { (id, rows) ->
            require(UUID.fromString(id).toString() == id)
            val header = Json.parseToJsonElement(value(rows.single { title(it) == prefix + id })).jsonObject
            require(header["version"]?.jsonPrimitive?.intOrNull == 1 && header["encoding"]?.jsonPrimitive?.content == "base64")
            val count = header.getValue("parts").jsonPrimitive.int
            require(count in 1..220 && rows.size == count + 1)
            val encoded = (0 until count).joinToString("") { index ->
                value(rows.single { title(it) == "$prefix$id.${index.toString().padStart(4,'0')}" }).also { require(it.length <= 1600) }
            }
            val bytes = Base64.getDecoder().decode(encoded)
            try {
                require(bytes.size <= 256 * 1024)
                val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                require(digest == header.getValue("sha256").jsonPrimitive.content)
                val content = Json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)).jsonObject
                require(content["version"]?.jsonPrimitive?.intOrNull == 1 && content["id"]?.jsonPrimitive?.content == id)
                require(content.getValue("kind").jsonPrimitive.content in setOf("API_KEY","API_TOKEN","SSH_KEY","GPG_KEY","QR_CODE") && content["data"] is JsonObject)
                result += content
            } finally { bytes.fill(0) }
        }
        return result
    }
}
