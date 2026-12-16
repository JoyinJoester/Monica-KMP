package com.monicapass.kmp.ui.providers

import androidx.compose.runtime.Composable
import com.monicapass.kmp.presentation.TransferRole
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun roleLabel(role: TransferRole) = stringResource(when (role) {
    TransferRole.TITLE -> Res.string.autofill_title
    TransferRole.USERNAME -> Res.string.autofill_username
    TransferRole.PASSWORD -> Res.string.autofill_password
    TransferRole.URL -> Res.string.label_website
    TransferRole.NOTES -> Res.string.label_notes
    TransferRole.TOTP -> Res.string.otp_type_totp
    TransferRole.CUSTOM_FIELD -> Res.string.custom_field_title
    TransferRole.CONTENT_EXTENSIONS -> Res.string.migration_extensions
    TransferRole.ATTACHMENT -> Res.string.attachment_section_title
    TransferRole.PASSWORD_HISTORY -> Res.string.password_history_title
    TransferRole.SSH_KEY -> Res.string.entry_type_ssh_key
    TransferRole.WIFI_METADATA -> Res.string.kmp_filter_wifi
    TransferRole.SSO_PROVIDER -> Res.string.login_type_sso
    TransferRole.PASSKEY_BINDING -> Res.string.nav_passkey
    TransferRole.ICON -> Res.string.app_icon
    TransferRole.FAVORITE -> Res.string.favorite
    TransferRole.SORT_ORDER -> Res.string.migration_sort
    TransferRole.ARCHIVED -> Res.string.archive_page_title
    TransferRole.CATEGORY -> Res.string.category
    TransferRole.ENTRY_UUID -> Res.string.migration_new_id
    TransferRole.LINK_REFS -> Res.string.migration_links
    TransferRole.BOUND_RELATIONS -> Res.string.migration_bound
    TransferRole.OTHER -> Res.string.kmp_sync_field_other
})
