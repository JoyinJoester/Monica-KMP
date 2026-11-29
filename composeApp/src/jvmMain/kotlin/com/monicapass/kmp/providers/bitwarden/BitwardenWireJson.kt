package com.monicapass.kmp.providers.bitwarden

import com.monicapass.kmp.providers.StrictVaultJson
import kotlinx.serialization.json.JsonObject

internal object BitwardenWireJson {
    fun parseObject(source: String, limit: Int = 8 * 1024 * 1024): JsonObject =
        StrictVaultJson.parseObject(source, limit)
}
