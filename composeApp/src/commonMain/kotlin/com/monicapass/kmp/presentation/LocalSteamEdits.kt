package com.monicapass.kmp.presentation

import com.monicapass.kmp.exchange.LocalSteamImportPolicy
import com.monicapass.kmp.exchange.SteamMaFileParser
import com.monicapass.kmp.exchange.SteamMaFilePayload
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Key-only entry follows exactly the same identity and merge policy as a local maFile. */
internal fun localSteamKeyOnlyPayload(account: String, secret: String, remark: String): SteamMaFilePayload {
    val name = account.trim().also { require(it.isNotBlank()) }
    val source = buildJsonObject {
        put("monica_missing_steamid", true)
        put("account_name", name)
        put("shared_secret", LocalSteamImportPolicy.canonicalSecret(secret))
        put("monica_display_name", remark.trim().ifBlank { name })
    }.toString().encodeToByteArray()
    return try { SteamMaFileParser.parse(source, "local-code-only.maFile") } finally { source.fill(0) }
}
