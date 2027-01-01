package com.monicapass.kmp.domain

import com.monicapass.kmp.send.BitwardenSendPreferences
import kotlinx.serialization.Serializable

@Serializable
data class GeneratedHistoryRecord(
    val id: String,
    val mode: String,
    val value: String,
    val createdAtEpochMillis: Long,
)

@Serializable
data class GeneratorUiPreferences(
    val wordPasswordLength: Int = 12,
    val pinLength: Int = 6,
    val passphraseSeparator: String = "-",
    val historyHiddenModes: List<String> = emptyList(),
    val useSymbolExclusionMode: Boolean = true,
    val excludedSymbols: String = "",
    val analyzeCommonPasswords: Boolean = false,
    val analyzeWeight: Int = 50,
    val mode: String = "PASSWORD",
    val length: Int = 20,
    val wordCount: Int = 5,
    val separator: String = "-",
    val sshAlgorithm: String = "ED25519",
    val sshRsaBits: Int = 3072,
    val sshComment: String = "monica-kmp",
    val uppercase: Boolean = true,
    val lowercase: Boolean = true,
    val digits: Boolean = true,
    val symbols: Boolean = true,
    val excludeSimilar: Boolean = true,
    val excludeAmbiguous: Boolean = true,
    val customSymbols: String = "",
    val uppercaseMin: Int = 1,
    val lowercaseMin: Int = 1,
    val digitsMin: Int = 1,
    val symbolsMin: Int = 1,
    val wordPasswordSegmentLength: Int = 0,
    val separatorCountsTowardsLength: Boolean = false,
    val passphraseCapitalize: Boolean = false,
    val passphraseIncludeNumber: Boolean = false,
    val passphraseCustomWord: String = "",
    val passphraseCustomWords: String = "",
    // These word-generator controls are independent from the symbol character sets.
    // Missing fields in an older encrypted snapshot use the original Android defaults.
    val wordFirstLetterUppercase: Boolean = false,
    val wordIncludeNumbers: Boolean = true,
)

@Serializable
data class VaultV2UiPreferences(
    val gridMode: Boolean = false,
    val filter: String = "ALL",
    val favoritesOnly: Boolean = false,
    val uncategorizedOnly: Boolean = false,
    val categoryId: String? = null,
)

@Serializable
data class CustomColorSeeds(
    val primary: Long = DEFAULT_PRIMARY,
    val secondary: Long = DEFAULT_SECONDARY,
    val tertiary: Long = DEFAULT_TERTIARY,
    val neutral: Long = DEFAULT_NEUTRAL,
    val neutralVariant: Long = DEFAULT_NEUTRAL_VARIANT,
) {
    fun normalized(): CustomColorSeeds = copy(
        primary = primary.toOpaqueArgb(),
        secondary = secondary.toOpaqueArgb(),
        tertiary = tertiary.toOpaqueArgb(),
        neutral = neutral.toOpaqueArgb(),
        neutralVariant = neutralVariant.toOpaqueArgb(),
    )

    companion object {
        const val DEFAULT_PRIMARY = 0xFF6650A4L
        const val DEFAULT_SECONDARY = 0xFF625B71L
        const val DEFAULT_TERTIARY = 0xFF7D5260L
        const val DEFAULT_NEUTRAL = 0xFF605D66L
        const val DEFAULT_NEUTRAL_VARIANT = 0xFF625B71L

        private fun Long.toOpaqueArgb(): Long = (this and 0x00FFFFFFL) or 0xFF000000L
    }
}

@Serializable
data class PresetCustomFieldPreference(
    val id: String,
    val fieldName: String,
    val fieldType: String = TYPE_TEXT,
    val isSensitive: Boolean = false,
    val isRequired: Boolean = false,
    val defaultValue: String = "",
    val placeholder: String = "",
) {
    fun normalized(): PresetCustomFieldPreference = copy(
        id = id.trim(),
        fieldName = fieldName.trim(),
        fieldType = fieldType.takeIf { it in FIELD_TYPES } ?: TYPE_TEXT,
        defaultValue = defaultValue.trim(),
        placeholder = placeholder.trim(),
    )

    companion object {
        const val TYPE_TEXT = "TEXT"
        const val TYPE_PASSWORD = "PASSWORD"
        const val TYPE_NUMBER = "NUMBER"
        const val TYPE_DATE = "DATE"
        const val TYPE_URL = "URL"
        const val TYPE_EMAIL = "EMAIL"
        const val TYPE_PHONE = "PHONE"

        val FIELD_TYPES = setOf(
            TYPE_TEXT,
            TYPE_PASSWORD,
            TYPE_NUMBER,
            TYPE_DATE,
            TYPE_URL,
            TYPE_EMAIL,
            TYPE_PHONE,
        )
    }
}

@Serializable
data class UiCustomizationPreferences(
    val passwordContentEditorEnabled: Boolean = false,
    val passwordPageAggregateEnabled: Boolean = false,
    val passwordPageVisibleContentTypes: List<String> = DEFAULT_PASSWORD_CONTENT_TYPES,
    val passwordFilterModuleOrder: List<String> = listOf("databases", "folders", "quick"),
    val passwordFilterCollapsedModules: Set<String> = emptySet(),
    val passwordFilterQuickOrder: List<String> = emptyList(),
    val passwordListQuickFiltersEnabled: Boolean = true,
    val passwordListQuickFilterItems: List<String> = DEFAULT_PASSWORD_QUICK_FILTERS,
    val passwordListCategoryQuickFiltersEnabled: Boolean = true,
    val passwordListQuickFoldersEnabled: Boolean = false,
    val passwordListQuickFolderStyle: String = QUICK_FOLDER_CLASSIC,
    val passwordListQuickFolderPathBannerEnabled: Boolean = false,
    val passwordListSystemBackToParentFolderEnabled: Boolean = false,
    val passwordListQuickAccessEnabled: Boolean = true,
    val addButtonBehaviorMode: String = ADD_BUTTON_DIRECT_PASSWORD,
    val addButtonMenuOrder: List<String> = DEFAULT_ADD_BUTTON_ACTIONS,
    val addButtonMenuEnabledActions: List<String> = DEFAULT_ADD_BUTTON_ACTIONS,
    val smartDeduplicationEnabled: Boolean = true,
    val passwordCardDisplayMode: String = PASSWORD_CARD_SHOW_ALL,
    val passwordCardDisplayFields: List<String> = listOf(PASSWORD_FIELD_USERNAME, PASSWORD_FIELD_WEBSITE),
    val passwordCardShowAuthenticator: Boolean = false,
    val passwordCardHideOtherContentWhenAuthenticator: Boolean = false,
    val stackCardMode: String = STACK_CARD_AUTO,
    val passwordGroupMode: String = PASSWORD_GROUP_SMART,
    val passwordWebsiteStackMatchMode: String = WEBSITE_MATCH_STRICT,
    val passwordSwipeSelectionMode: String = SWIPE_SELECTION_SINGLE,
    val passwordDetailSecurityAnalysisEnabled: Boolean = true,
    val separateUsernameAccountEnabled: Boolean = false,
    val passwordFieldSecurityVerification: Boolean = true,
    val passwordFieldCategoryAndNotes: Boolean = true,
    val passwordFieldAppBinding: Boolean = true,
    val passwordFieldPersonalInfo: Boolean = true,
    val passwordFieldAddressInfo: Boolean = true,
    val passwordFieldPaymentInfo: Boolean = true,
    val presetCustomFields: List<PresetCustomFieldPreference> = emptyList(),
    val iconCardsEnabled: Boolean = true,
    val passwordPageIconEnabled: Boolean = true,
    val authenticatorPageIconEnabled: Boolean = true,
    val passkeyPageIconEnabled: Boolean = true,
    val unmatchedIconHandlingStrategy: String = UNMATCHED_DEFAULT_ICON,
    val authenticatorCardDisplayFields: List<String> = listOf(AUTHENTICATOR_FIELD_ACCOUNT_NAME),
    val authenticatorCardHideCodeByDefault: Boolean = false,
    val validatorUnifiedProgressBar: String = UNIFIED_PROGRESS_ENABLED,
    val validatorProgressBarStyle: String = PROGRESS_STYLE_LINEAR,
    val validatorSmoothProgress: Boolean = true,
    val validatorVibrationEnabled: Boolean = true,
    val copyNextCodeWhenExpiring: Boolean = false,
    val steamMiniProfileBackgroundEnabled: Boolean = false,
) {
    fun normalized(): UiCustomizationPreferences {
        fun addActionForContentType(type: String): String? = when (type) {
            PASSWORD_CONTENT_PASSWORD -> ADD_ACTION_PASSWORD
            PASSWORD_CONTENT_CARD_WALLET -> ADD_ACTION_BANK_CARD
            PASSWORD_CONTENT_NOTE -> ADD_ACTION_NOTE
            PASSWORD_CONTENT_AUTHENTICATOR -> ADD_ACTION_AUTHENTICATOR
            else -> null
        }

        val normalizedContentTypes = buildList {
            add(PASSWORD_CONTENT_PASSWORD)
            passwordPageVisibleContentTypes.forEach { type ->
                if (type in PASSWORD_CONTENT_TYPES && type != PASSWORD_CONTENT_PASSWORD && type !in this) add(type)
            }
        }
        val normalizedQuickFilters = passwordListQuickFilterItems
            .map { if (it == QUICK_FILTER_AUTHENTICATOR) QUICK_FILTER_TWO_FA else it }
            .filter { it in PASSWORD_QUICK_FILTERS && it != QUICK_FILTER_AUTHENTICATOR }
            .distinct()
        val normalizedAddOrder = buildList {
            normalizedContentTypes.mapNotNull(::addActionForContentType).distinct().forEach { add(it) }
            DEFAULT_ADD_BUTTON_ACTIONS.filterNot { it in this }.forEach { add(it) }
        }
        val normalizedEnabledActions = normalizedContentTypes.mapNotNull(::addActionForContentType).distinct()
        val normalizedPasswordFields = passwordCardDisplayFields
            .filter { it in PASSWORD_CARD_FIELDS }
            .distinct()
        val normalizedPasswordMode = modeForPasswordFields(normalizedPasswordFields)
        val normalizedPresets = presetCustomFields
            .map(PresetCustomFieldPreference::normalized)
            .filter { it.id.isNotBlank() && it.fieldName.isNotBlank() }
            .distinctBy(PresetCustomFieldPreference::id)

        return copy(
            passwordFilterModuleOrder = (passwordFilterModuleOrder + listOf("databases", "folders", "quick"))
                .filter { it in setOf("databases", "folders", "quick") }.distinct(),
            passwordFilterCollapsedModules = passwordFilterCollapsedModules.intersect(setOf("databases", "folders", "quick")),
            passwordFilterQuickOrder = passwordFilterQuickOrder.filter { it in PASSWORD_QUICK_FILTERS }.distinct(),
            passwordPageVisibleContentTypes = normalizedContentTypes,
            passwordListQuickFilterItems = normalizedQuickFilters,
            passwordListQuickFolderStyle = passwordListQuickFolderStyle.takeIf { it in QUICK_FOLDER_STYLES }
                ?: QUICK_FOLDER_CLASSIC,
            // Older vaults may still carry the retired combined password view.
            passwordPageAggregateEnabled = false,
            addButtonBehaviorMode = ADD_BUTTON_DIRECT_PASSWORD,
            addButtonMenuOrder = normalizedAddOrder,
            addButtonMenuEnabledActions = normalizedEnabledActions,
            passwordCardDisplayMode = normalizedPasswordMode,
            passwordCardDisplayFields = normalizedPasswordFields,
            stackCardMode = stackCardMode.takeIf { it in STACK_CARD_MODES } ?: STACK_CARD_AUTO,
            passwordGroupMode = passwordGroupMode.takeIf { it in PASSWORD_GROUP_MODES } ?: PASSWORD_GROUP_SMART,
            passwordWebsiteStackMatchMode = passwordWebsiteStackMatchMode.takeIf { it in WEBSITE_MATCH_MODES }
                ?: WEBSITE_MATCH_STRICT,
            passwordSwipeSelectionMode = passwordSwipeSelectionMode.takeIf { it in SWIPE_SELECTION_MODES }
                ?: SWIPE_SELECTION_SINGLE,
            presetCustomFields = normalizedPresets,
            unmatchedIconHandlingStrategy = unmatchedIconHandlingStrategy.takeIf { it in UNMATCHED_ICON_STRATEGIES }
                ?: UNMATCHED_DEFAULT_ICON,
            authenticatorCardDisplayFields = authenticatorCardDisplayFields
                .filter { it in AUTHENTICATOR_CARD_FIELDS }
                .distinct(),
            validatorUnifiedProgressBar = validatorUnifiedProgressBar.takeIf { it in UNIFIED_PROGRESS_MODES }
                ?: UNIFIED_PROGRESS_ENABLED,
            validatorProgressBarStyle = validatorProgressBarStyle.takeIf { it in PROGRESS_STYLES }
                ?: PROGRESS_STYLE_LINEAR,
        )
    }

    fun withPasswordCardDisplayMode(mode: String): UiCustomizationPreferences {
        val fields = when (mode) {
            PASSWORD_CARD_TITLE_ONLY -> emptyList()
            PASSWORD_CARD_TITLE_USERNAME -> listOf(PASSWORD_FIELD_USERNAME)
            else -> listOf(PASSWORD_FIELD_USERNAME, PASSWORD_FIELD_WEBSITE)
        }
        return copy(passwordCardDisplayMode = mode, passwordCardDisplayFields = fields).normalized()
    }

    fun withPasswordCardDisplayFields(fields: List<String>): UiCustomizationPreferences =
        copy(passwordCardDisplayFields = fields).normalized()

    companion object {
        const val PASSWORD_CARD_SHOW_ALL = "SHOW_ALL"
        const val PASSWORD_CARD_TITLE_USERNAME = "TITLE_USERNAME"
        const val PASSWORD_CARD_TITLE_ONLY = "TITLE_ONLY"

        const val PASSWORD_FIELD_USERNAME = "USERNAME"
        const val PASSWORD_FIELD_WEBSITE = "WEBSITE"

        const val PASSWORD_CONTENT_PASSWORD = "PASSWORD"
        const val PASSWORD_CONTENT_CARD_WALLET = "CARD_WALLET"
        const val PASSWORD_CONTENT_NOTE = "NOTE"
        const val PASSWORD_CONTENT_AUTHENTICATOR = "AUTHENTICATOR"
        const val PASSWORD_CONTENT_PASSKEY = "PASSKEY"

        const val QUICK_FILTER_FAVORITE = "FAVORITE"
        const val QUICK_FILTER_TWO_FA = "TWO_FA"
        const val QUICK_FILTER_NOTES = "NOTES"
        const val QUICK_FILTER_UNCATEGORIZED = "UNCATEGORIZED"
        const val QUICK_FILTER_LOCAL_ONLY = "LOCAL_ONLY"
        const val QUICK_FILTER_MANUAL_STACK_ONLY = "MANUAL_STACK_ONLY"
        const val QUICK_FILTER_NEVER_STACK = "NEVER_STACK"
        const val QUICK_FILTER_UNSTACKED = "UNSTACKED"
        const val QUICK_FILTER_CARD_WALLET = "CARD_WALLET"
        const val QUICK_FILTER_AUTHENTICATOR = "AUTHENTICATOR"
        const val QUICK_FILTER_PASSKEY = "PASSKEY"
        const val QUICK_FILTER_NOTE = "NOTE"
        const val QUICK_FILTER_ATTACHMENTS = "ATTACHMENTS"

        const val QUICK_FOLDER_CLASSIC = "CLASSIC"
        const val QUICK_FOLDER_M3_CARD = "M3_CARD"

        const val ADD_BUTTON_DIRECT_PASSWORD = "DIRECT_PASSWORD"
        const val ADD_BUTTON_EXPANDABLE_MENU = "EXPANDABLE_MENU"
        const val ADD_ACTION_PASSWORD = "PASSWORD"
        const val ADD_ACTION_NOTE = "NOTE"
        const val ADD_ACTION_AUTHENTICATOR = "AUTHENTICATOR"
        const val ADD_ACTION_BANK_CARD = "BANK_CARD"

        const val STACK_CARD_AUTO = "AUTO"
        const val STACK_CARD_ALWAYS_EXPANDED = "ALWAYS_EXPANDED"

        const val PASSWORD_GROUP_SMART = "smart"
        const val PASSWORD_GROUP_NOTE = "note"
        const val PASSWORD_GROUP_WEBSITE = "website"
        const val PASSWORD_GROUP_APP = "app"
        const val PASSWORD_GROUP_TITLE = "title"

        const val WEBSITE_MATCH_STRICT = "strict"
        const val WEBSITE_MATCH_RELAXED = "relaxed"

        const val SWIPE_SELECTION_SINGLE = "SINGLE"
        const val SWIPE_SELECTION_CONTINUOUS = "CONTINUOUS"

        const val AUTHENTICATOR_FIELD_ISSUER = "ISSUER"
        const val AUTHENTICATOR_FIELD_ACCOUNT_NAME = "ACCOUNT_NAME"

        const val UNMATCHED_DEFAULT_ICON = "DEFAULT_ICON"
        const val UNMATCHED_INITIAL = "WEBSITE_OR_TITLE_INITIAL"
        const val UNMATCHED_HIDE = "HIDE"

        const val UNIFIED_PROGRESS_DISABLED = "DISABLED"
        const val UNIFIED_PROGRESS_ENABLED = "ENABLED"
        const val PROGRESS_STYLE_LINEAR = "LINEAR"
        const val PROGRESS_STYLE_WAVE = "WAVE"

        val PASSWORD_CARD_MODES = setOf(
            PASSWORD_CARD_SHOW_ALL,
            PASSWORD_CARD_TITLE_USERNAME,
            PASSWORD_CARD_TITLE_ONLY,
        )
        val PASSWORD_CARD_FIELDS = setOf(
            PASSWORD_FIELD_USERNAME,
            PASSWORD_FIELD_WEBSITE,
            "APP_NAME", "NOTE_PREVIEW", "UPDATED_AT",
        )
        val PASSWORD_CONTENT_TYPES = setOf(
            PASSWORD_CONTENT_PASSWORD,
            PASSWORD_CONTENT_CARD_WALLET,
            PASSWORD_CONTENT_NOTE,
            PASSWORD_CONTENT_AUTHENTICATOR,
            PASSWORD_CONTENT_PASSKEY,
        )
        val DEFAULT_PASSWORD_CONTENT_TYPES = listOf(
            PASSWORD_CONTENT_PASSWORD,
            PASSWORD_CONTENT_CARD_WALLET,
            PASSWORD_CONTENT_NOTE,
            PASSWORD_CONTENT_AUTHENTICATOR,
            PASSWORD_CONTENT_PASSKEY,
        )
        val PASSWORD_QUICK_FILTERS = setOf(
            QUICK_FILTER_FAVORITE,
            QUICK_FILTER_TWO_FA,
            QUICK_FILTER_NOTES,
            QUICK_FILTER_UNCATEGORIZED,
            QUICK_FILTER_LOCAL_ONLY,
            QUICK_FILTER_MANUAL_STACK_ONLY,
            QUICK_FILTER_NEVER_STACK,
            QUICK_FILTER_UNSTACKED,
            QUICK_FILTER_CARD_WALLET,
            QUICK_FILTER_PASSKEY,
            QUICK_FILTER_NOTE,
            QUICK_FILTER_ATTACHMENTS,
        )
        val DEFAULT_PASSWORD_QUICK_FILTERS = listOf(
            QUICK_FILTER_FAVORITE,
            QUICK_FILTER_TWO_FA,
            QUICK_FILTER_NOTES,
            QUICK_FILTER_UNCATEGORIZED,
            QUICK_FILTER_LOCAL_ONLY,
            QUICK_FILTER_CARD_WALLET,
            QUICK_FILTER_PASSKEY,
            QUICK_FILTER_NOTE,
            QUICK_FILTER_ATTACHMENTS,
        )
        val QUICK_FOLDER_STYLES = setOf(QUICK_FOLDER_CLASSIC, QUICK_FOLDER_M3_CARD)
        val ADD_BUTTON_BEHAVIORS = setOf(ADD_BUTTON_DIRECT_PASSWORD, ADD_BUTTON_EXPANDABLE_MENU)
        val ADD_BUTTON_ACTIONS = setOf(
            ADD_ACTION_PASSWORD,
            ADD_ACTION_NOTE,
            ADD_ACTION_AUTHENTICATOR,
            ADD_ACTION_BANK_CARD,
        )
        val DEFAULT_ADD_BUTTON_ACTIONS = listOf(
            ADD_ACTION_BANK_CARD,
            ADD_ACTION_AUTHENTICATOR,
            ADD_ACTION_NOTE,
            ADD_ACTION_PASSWORD,
        )
        val STACK_CARD_MODES = setOf(STACK_CARD_AUTO, STACK_CARD_ALWAYS_EXPANDED)
        val PASSWORD_GROUP_MODES = setOf(
            PASSWORD_GROUP_SMART,
            PASSWORD_GROUP_NOTE,
            PASSWORD_GROUP_WEBSITE,
            PASSWORD_GROUP_APP,
            PASSWORD_GROUP_TITLE,
        )
        val WEBSITE_MATCH_MODES = setOf(WEBSITE_MATCH_STRICT, WEBSITE_MATCH_RELAXED)
        val SWIPE_SELECTION_MODES = setOf(SWIPE_SELECTION_SINGLE, SWIPE_SELECTION_CONTINUOUS)
        val AUTHENTICATOR_CARD_FIELDS = setOf(
            AUTHENTICATOR_FIELD_ISSUER,
            AUTHENTICATOR_FIELD_ACCOUNT_NAME,
        )
        val UNMATCHED_ICON_STRATEGIES = setOf(
            UNMATCHED_DEFAULT_ICON,
            UNMATCHED_INITIAL,
            UNMATCHED_HIDE,
        )
        val UNIFIED_PROGRESS_MODES = setOf(UNIFIED_PROGRESS_DISABLED, UNIFIED_PROGRESS_ENABLED)
        val PROGRESS_STYLES = setOf(PROGRESS_STYLE_LINEAR, PROGRESS_STYLE_WAVE)

        fun modeForPasswordFields(fields: List<String>): String = when {
            fields.isEmpty() -> PASSWORD_CARD_TITLE_ONLY
            fields.size == 1 && fields.first() == PASSWORD_FIELD_USERNAME -> PASSWORD_CARD_TITLE_USERNAME
            else -> PASSWORD_CARD_SHOW_ALL
        }
    }
}

@Serializable
data class VaultUiPreferences(
    val defaultsVersion: Int = 0,
    val quickSetupCompleted: Boolean = false,
    val themeMode: String = "SYSTEM",
    val language: String = "SYSTEM",
    val colorScheme: String = "DEFAULT",
    val customColorSeeds: CustomColorSeeds = CustomColorSeeds(),
    val oledPureBlackEnabled: Boolean = false,
    val interfaceScalePercent: Int = 100,
    val reduceAnimations: Boolean = false,
    val screenshotProtectionEnabled: Boolean = true,
    val autoLockSeconds: Int = 300,
    val clipboardClearSeconds: Int = 0,
    val destinationOrder: List<String> = emptyList(),
    val navigationDestinationOrder: List<String> = emptyList(),
    val autoHideBottomNavWhenSingleTab: Boolean = false,
    val noteGridMode: Boolean = true,
    val walletStackLoopEnabled: Boolean = false,
    val walletStacks: List<VaultWalletStack> = emptyList(),
    val noteTileOrder: List<String> = emptyList(),
    val walletItemOrder: List<String> = emptyList(),
    val authenticatorLayoutMode: String = "LIST",
    val totpTimeOffsetSeconds: Int = 0,
    val generatorHistory: List<GeneratedHistoryRecord> = emptyList(),
    val generator: GeneratorUiPreferences = GeneratorUiPreferences(),
    val vaultV2: VaultV2UiPreferences = VaultV2UiPreferences(),
    val customization: UiCustomizationPreferences = UiCustomizationPreferences(),
    val bitwardenSend: BitwardenSendPreferences = BitwardenSendPreferences(),
    val steamOperations: com.monicapass.kmp.steam.SteamOperationJournal = com.monicapass.kmp.steam.SteamOperationJournal(),
    val steamEnrollments: List<com.monicapass.kmp.steam.SteamEnrollment> = emptyList(),
    val agentReadPolicy: AgentReadPolicy = AgentReadPolicy(),
    val paletteAdjustments: Map<String, String> = emptyMap(),
)
