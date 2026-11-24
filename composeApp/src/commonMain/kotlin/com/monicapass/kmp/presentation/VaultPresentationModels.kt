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
    ;

    companion object {
        fun fromPreference(value: String): VaultLanguage = entries.firstOrNull {
            it.preferenceValue.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true)
        } ?: SYSTEM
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

