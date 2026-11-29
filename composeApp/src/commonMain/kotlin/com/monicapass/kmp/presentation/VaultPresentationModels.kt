package com.monicapass.kmp.presentation

enum class VaultDestination {
    VAULT_V2,
    PASSWORDS,
    AUTHENTICATOR,
    PASSKEY,
    NOTES,
    SEND,
    WALLET,
    GENERATOR,
    STEAM,
    SETTINGS,
}

enum class VaultThemeMode { SYSTEM, LIGHT, DARK }

enum class SteamAuthenticationIssue { ACCOUNT_MISMATCH, TIMEOUT }

enum class VaultLanguage(
    val preferenceValue: String,
    val languageCode: String,
    val regionCode: String,
) {
    SYSTEM("SYSTEM", "", ""),
    ENGLISH("en", "en", "US"),
    CHINESE("zh", "zh", "CN"),
    VIETNAMESE("vi", "vi", "VN"),
    JAPANESE("ja", "ja", "JP"),
    RUSSIAN("ru", "ru", "RU"),
    CLASSICAL_CHINESE("lzh", "lzh", ""),
    KOREAN("ko", "ko", "KR"),
    GERMAN("de", "de", "DE"),
    SPANISH("es", "es", "ES"),
    FRENCH("fr", "fr", "FR"),
    POLISH("pl", "pl", "PL"),
    TRADITIONAL_CHINESE("zh-HK", "zh", "HK"),
    ITALIAN("it", "it", "IT"),
    PORTUGUESE_PORTUGAL("pt-PT", "pt", "PT"),
    PORTUGUESE_BRAZIL("pt-BR", "pt", "BR"),
    TRADITIONAL_CHINESE_TAIWAN("zh-TW", "zh", "TW"),
    INDONESIAN("id", "id", "ID"),
    TURKISH("tr", "tr", "TR"),
    ARABIC("ar", "ar", ""),
    ;

    companion object {
        fun fromPreference(value: String): VaultLanguage {
            val normalized = value.trim().replace('_', '-')
            entries.firstOrNull {
                it.preferenceValue.equals(normalized, ignoreCase = true) || it.name.equals(value.trim(), ignoreCase = true)
            }?.let { return it }
            val parts = normalized.lowercase().split('-')
            return when (parts.firstOrNull()) {
                "zh" -> when {
                    "hans" in parts -> CHINESE
                    "tw" in parts -> TRADITIONAL_CHINESE_TAIWAN
                    parts.any { it in setOf("hant", "hk", "mo") } -> TRADITIONAL_CHINESE
                    else -> CHINESE
                }
                "pt" -> if ("br" in parts) PORTUGUESE_BRAZIL else PORTUGUESE_PORTUGAL
                "in", "id" -> INDONESIAN
                else -> entries.firstOrNull { it.languageCode == parts.firstOrNull() && it != SYSTEM } ?: SYSTEM
            }
        }
    }
}

enum class PasswordSourceFilter { ALL, LOCAL, KEEPASS, BITWARDEN, MDBX }

enum class VaultColorScheme {
    DEFAULT,
    OCEAN_BLUE,
    SUNSET_ORANGE,
    FOREST_GREEN,
    TECH_PURPLE,
    BLACK_MAMBA,
    GREY_STYLE,
    WATER_LILIES,
    IMPRESSION_SUNRISE,
    JAPANESE_BRIDGE,
    HAYSTACKS,
    ROUEN_CATHEDRAL,
    PARLIAMENT_FOG,
    CATPPUCCIN_LATTE,
    CATPPUCCIN_FRAPPE,
    CATPPUCCIN_MACCHIATO,
    CATPPUCCIN_MOCHA,
    CUSTOM,
}

