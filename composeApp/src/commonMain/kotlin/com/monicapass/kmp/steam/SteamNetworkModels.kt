package com.monicapass.kmp.steam

data class SteamSession(
    val steamId: String,
    val deviceId: String,
    val identitySecret: String,
    val accessToken: String = "",
    val steamLoginSecure: String = "",
    val sessionId: String = "",
    val language: String = "english",
    val sharedSecret: String = "",
    val revocationCode: String = "",
) {
    override fun toString(): String = "SteamSession([redacted])"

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
    val currencyCode: String?
        get() = mapOf(1 to "USD", 2 to "GBP", 3 to "EUR", 4 to "CHF", 5 to "RUB", 6 to "PLN",
            7 to "BRL", 8 to "JPY", 9 to "NOK", 10 to "IDR", 11 to "MYR", 12 to "PHP", 13 to "SGD",
            14 to "THB", 15 to "VND", 16 to "KRW", 17 to "TRY", 18 to "UAH", 19 to "MXN", 20 to "CAD",
            21 to "AUD", 22 to "NZD", 23 to "CNY", 24 to "INR", 25 to "CLP", 26 to "PEN", 27 to "COP",
            28 to "ZAR", 29 to "HKD", 30 to "TWD", 31 to "SAR", 32 to "AED", 33 to "SEK", 34 to "ARS",
            35 to "ILS", 36 to "BYN", 37 to "KZT", 38 to "KWD", 39 to "QAR", 40 to "CRC")[currency]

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
