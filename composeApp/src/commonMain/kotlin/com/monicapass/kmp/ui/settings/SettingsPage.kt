package com.monicapass.kmp.ui.settings

import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource

internal enum class PasswordAction {
    IMPORT_MONICA_MIGRATION, ENABLE_BIOMETRIC, EXPORT_ANDROID_V2, EXPORT_ANDROID_V1,
}

internal enum class SettingsPage(val label: StringResource) {
    EXTENSIONS(Res.string.extensions_title),
    CLI_CENTER(Res.string.cli_center_title),
    SECURITY(Res.string.master_password_and_locking),
    SCREENSHOT_PROTECTION(Res.string.screenshot_protection),
    PERMISSIONS(Res.string.settings_page_permissions),
    PASSKEY(Res.string.settings_page_passkey),
    AUTOFILL(Res.string.autofill),
    DATA(Res.string.sync_backup_title),
    IMPORT(Res.string.import_data),
    EXPORT(Res.string.export_data),
    TRASH(Res.string.settings_page_trash),
    COMMON_ACCOUNTS(Res.string.common_account_templates_title),
    INTERFACE_SCALE(Res.string.migration_settings_scale),
    QUICK_SETUP(Res.string.qs_step_welcome_title),
    CATEGORIES(Res.string.settings_page_categories),
    THEME(Res.string.theme),
    COLOR_SCHEME(Res.string.settings_page_color_scheme),
    CUSTOM_COLOR(Res.string.settings_page_custom_color),
    LANGUAGE(Res.string.language),
    NAVIGATION(if (com.monicapass.kmp.ui.desktop.isDesktopUi) Res.string.dock_edit else Res.string.settings_page_navigation),
    PAGE_CUSTOMIZATION(Res.string.settings_page_page_customization),
    PASSWORD_LIST_CUSTOMIZATION(Res.string.settings_page_password_list_customization),
    PASSWORD_CARD_CUSTOMIZATION(Res.string.settings_page_password_card_customization),
    AUTHENTICATOR_CARD_CUSTOMIZATION(Res.string.settings_page_authenticator_card_customization),
    PASSWORD_FIELD_CUSTOMIZATION(Res.string.settings_page_password_field_customization),
    ICON_SETTINGS(Res.string.settings_page_icon_settings),
    ABOUT(Res.string.about),
    DEVELOPER(Res.string.settings_page_developer),
}

internal data class TrashTarget(val id: String, val title: String, val secureItem: Boolean)
