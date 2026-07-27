package com.monicapass.kmp.steam

data class SteamSession(
    val steamId: String,
    val deviceId: String,
    val identitySecret: String,
    val accessToken: String = "",
    val steamLoginSecure: String = "",
    val sessionId: String = "",
    val language: String = "english",
) {
    val hasRealSteamId: Boolean
        get() = steamId.matches(STEAM_ID_PATTERN)

    val effectiveSteamLoginSecure: String
        get() = cookieValue(steamLoginSecure, "steamLoginSecure")
            .ifBlank {
                if (steamId.isNotBlank() && accessToken.isNotBlank()) "$steamId||${accessToken.trim()}" else ""
            }

    val effectiveSessionId: String
        get() = cookieValue(sessionId, "sessionid")

    val hasCommunitySession: Boolean
        get() = hasRealSteamId && effectiveSteamLoginSecure.isNotBlank()

    val canUseConfirmations: Boolean
        get() = hasCommunitySession && deviceId.isNotBlank() && identitySecret.isNotBlank()

    fun cookies(includeSession: Boolean = false): Map<String, String> = buildMap {
        if (effectiveSteamLoginSecure.isNotBlank()) put("steamLoginSecure", effectiveSteamLoginSecure)
        put("mobileClient", "android")
        put("mobileClientVersion", "777777 3.6.4")
        if (includeSession && effectiveSessionId.isNotBlank()) put("sessionid", effectiveSessionId)
    }

    companion object {
        private val STEAM_ID_PATTERN = Regex("7656119\\d{10}")

        private fun cookieValue(raw: String, name: String): String {
            val trimmed = raw.trim().removeSurrounding("\"")
            if (trimmed.isNotBlank() && !trimmed.contains('=') && !trimmed.contains(';')) return trimmed
            val pair = trimmed.split(';')
                .firstOrNull { part ->
                    val candidate = part.trim()
                    candidate.startsWith("$name=", ignoreCase = true) ||
                        (name == "steamLoginSecure" && !candidate.contains('=') && candidate.contains("||"))
                }
                ?.trim()
                ?: return ""
            return if (pair.startsWith("$name=", ignoreCase = true)) {
                pair.substringAfter('=').trim().removeSurrounding("\"")
            } else {
                pair
            }
        }
    }
}

data class SteamConfirmation(
    val id: String,
    val nonce: String,
    val type: String,
    val headline: String,
    val summary: String,
    val imageUrl: String,
    val creationTime: Long,
)

data class SteamInventoryOverview(
    val games: List<SteamInventoryGame>,
    val wallet: SteamWalletInfo,
)

data class SteamInventoryGame(
    val appId: Int,
    val contextId: String,
    val name: String,
    val contextName: String,
    val iconUrl: String,
    val itemCount: Int,
)

data class SteamInventoryPage(
    val items: List<SteamInventoryItem>,
    val lastAssetId: String?,
    val hasMore: Boolean,
    val totalCount: Int,
)

data class SteamInventoryItem(
    val appId: Int,
    val contextId: String,
    val assetId: String,
    val classId: String,
    val instanceId: String,
    val amount: Int,
    val marketHashName: String,
    val name: String,
    val type: String,
    val iconUrl: String,
    val marketable: Boolean,
    val tradable: Boolean,
    val commodity: Boolean,
    val publisherFeePercent: Double?,
) {
    val stackKey: String
        get() = "${classId}_${instanceId}"
}

data class SteamWalletInfo(
    val currency: Int,
    val steamFeePercent: Double,
    val publisherFeePercent: Double,
    val marketMinimum: Int,
    val currencyIncrement: Int,
) {
    companion object {
        val Fallback = SteamWalletInfo(
            currency = 1,
            steamFeePercent = 0.05,
            publisherFeePercent = 0.10,
            marketMinimum = 1,
            currencyIncrement = 1,
        )
    }
}

data class SteamMarketPrice(
    val lowestPrice: String?,
    val medianPrice: String?,
    val volume: Int?,
)

data class SteamMarketHistoryPoint(
    val label: String,
    val price: Double,
    val volume: Int?,
)

data class SteamMarketListing(
    val listingId: String,
    val appId: Int,
    val contextId: String,
    val assetId: String,
    val marketHashName: String,
    val name: String,
    val iconUrl: String,
    val sellerReceives: Int,
    val fee: Int,
    val createdAt: Long,
    val active: Boolean,
) {
    val buyerPrice: Int
        get() = sellerReceives + fee
}

data class SteamMarketListingsPage(
    val items: List<SteamMarketListing>,
    val totalActive: Int,
    val nextStart: Int,
    val hasMore: Boolean,
)

data class SteamMarketSellResult(
    val success: Boolean,
    val requiresConfirmation: Boolean,
    val message: String?,
)
