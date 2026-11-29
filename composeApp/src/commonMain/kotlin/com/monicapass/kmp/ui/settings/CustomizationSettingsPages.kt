package com.monicapass.kmp.ui.settings

import com.monicapass.kmp.ui.components.MonicaMenuStyle
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PresetCustomFieldPreference
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.password.PasswordEntryCard
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private val passwordContentTypes = listOf(
    UiCustomizationPreferences.PASSWORD_CONTENT_PASSWORD,
    UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET,
    UiCustomizationPreferences.PASSWORD_CONTENT_NOTE,
    UiCustomizationPreferences.PASSWORD_CONTENT_AUTHENTICATOR,
    UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY,
)

private val passwordCardFields = listOf(
    UiCustomizationPreferences.PASSWORD_FIELD_USERNAME,
    UiCustomizationPreferences.PASSWORD_FIELD_WEBSITE,
)

private val authenticatorCardFields = listOf(
    UiCustomizationPreferences.AUTHENTICATOR_FIELD_ISSUER,
    UiCustomizationPreferences.AUTHENTICATOR_FIELD_ACCOUNT_NAME,
)

@Composable
internal fun PageCustomizationOverviewContent(
    onOpenPasswordList: () -> Unit,
    onOpenPasswordCard: () -> Unit,
    onOpenAuthenticatorCard: () -> Unit,
    onOpenPasswordFields: () -> Unit,
    onOpenIcons: () -> Unit,
) {
    Text(
        text = stringResource(Res.string.kmp_ui_customize_page_layout_and_display_behavior_the_options_here_will_write_dire),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    CustomizationNavigationCard(
        title = stringResource(Res.string.settings_page_password_list_customization),
        subtitle = stringResource(Res.string.kmp_ui_choose_content_types_add_menu_order_and_quick_filters),
        icon = MonicaIcons.Action.list,
        onClick = onOpenPasswordList,
    )
    CustomizationNavigationCard(
        title = stringResource(Res.string.settings_page_password_card_customization),
        subtitle = stringResource(Res.string.kmp_ui_customize_password_card_content_stacks_and_groups),
        icon = MonicaIcons.Navigation.passwords,
        onClick = onOpenPasswordCard,
    )
    CustomizationNavigationCard(
        title = stringResource(Res.string.settings_page_authenticator_card_customization),
        subtitle = stringResource(Res.string.kmp_ui_customize_codes_progress_bars_and_card_field_order),
        icon = MonicaIcons.Navigation.authenticator,
        onClick = onOpenAuthenticatorCard,
    )
    CustomizationNavigationCard(
        title = stringResource(Res.string.extensions_password_field_customization_title),
        subtitle = stringResource(Res.string.kmp_ui_choose_editor_sections_and_manage_custom_field_presets),
        icon = MonicaIcons.Field.account,
        onClick = onOpenPasswordFields,
    )
    CustomizationNavigationCard(
        title = stringResource(Res.string.settings_page_icon_settings),
        subtitle = stringResource(Res.string.kmp_ui_control_password_authenticator_and_passkey_card_icons_by_page),
        icon = MonicaIcons.Action.image,
        onClick = onOpenIcons,
    )
}

@Composable
internal fun PasswordListCustomizationContent(state: VaultAppState) {
    val preferences = state.uiCustomizationPreferences
    var contentOrder by remember(preferences.passwordPageVisibleContentTypes) {
        mutableStateOf(orderedWithMissing(preferences.passwordPageVisibleContentTypes, passwordContentTypes))
    }

    Text(
        text = stringResource(Res.string.kmp_ui_customize_password_list_top_entries_and_aggregate_content_password_items_al),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    CustomizationSectionCard(
        title = stringResource(Res.string.kmp_ui_combined_password_view),
        subtitle = stringResource(Res.string.kmp_ui_show_wallet_items_notes_authenticators_and_passkeys_on_the_password_page_th),
    ) {
        PreferenceSwitchRow(
            title = stringResource(Res.string.kmp_ui_include_other_item_types),
            subtitle = if (preferences.passwordPageAggregateEnabled) {
                stringResource(Res.string.kmp_ui_enabled_the_add_button_opens_a_menu)
            } else {
                stringResource(Res.string.kmp_ui_disabled_the_add_button_creates_a_password)
            },
            icon = MonicaIcons.Navigation.dashboard,
            checked = preferences.passwordPageAggregateEnabled,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    derivePasswordPagePreferences(
                        base = preferences,
                        order = contentOrder,
                        enabledTypes = preferences.passwordPageVisibleContentTypes.toSet(),
                        aggregateEnabled = enabled,
                    ),
                )
            },
        )
    }

    CustomizationSectionCard(
        title = stringResource(Res.string.kmp_ui_included_content_and_add_menu_order),
        subtitle = stringResource(Res.string.kmp_ui_hidden_types_are_excluded_from_the_password_page_and_add_menu_reordering_al),
    ) {
        val enabledTypes = preferences.passwordPageVisibleContentTypes.toSet()
        contentOrder.forEachIndexed { index, type ->
            val locked = type == UiCustomizationPreferences.PASSWORD_CONTENT_PASSWORD
            OrderedVisibilityRow(
                title = passwordContentTypeLabel(type),
                subtitle = if (locked) stringResource(Res.string.kmp_ui_always_enabled_and_listed_first) else passwordContentTypeDescription(type),
                icon = passwordContentTypeIcon(type),
                visible = locked || type in enabledTypes,
                orderLabel = if (locked || type in enabledTypes) {
                    stringResource(Res.string.kmp_ui_menu_position_value, enabledFieldsInOrder(contentOrder, enabledTypes).indexOf(type) + 1)
                } else {
                    stringResource(Res.string.migration_wallet_hide)
                },
                locked = locked,
                canMoveUp = !locked && index > 1,
                canMoveDown = !locked && index < contentOrder.lastIndex,
                onVisibleChange = { visible ->
                    val updatedEnabled = enabledTypes.toMutableSet().apply {
                        if (visible) add(type) else remove(type)
                        add(UiCustomizationPreferences.PASSWORD_CONTENT_PASSWORD)
                    }
                    state.updateUiCustomizationPreferences(
                        derivePasswordPagePreferences(
                            base = preferences,
                            order = contentOrder,
                            enabledTypes = updatedEnabled,
                            aggregateEnabled = preferences.passwordPageAggregateEnabled,
                        ),
                    )
                },
                onMoveUp = {
                    val updatedOrder = contentOrder.moved(index, -1, firstMovableIndex = 1)
                    contentOrder = updatedOrder
                    state.updateUiCustomizationPreferences(
                        derivePasswordPagePreferences(
                            base = preferences,
                            order = updatedOrder,
                            enabledTypes = enabledTypes,
                            aggregateEnabled = preferences.passwordPageAggregateEnabled,
                        ),
                    )
                },
                onMoveDown = {
                    val updatedOrder = contentOrder.moved(index, 1, firstMovableIndex = 1)
                    contentOrder = updatedOrder
                    state.updateUiCustomizationPreferences(
                        derivePasswordPagePreferences(
                            base = preferences,
                            order = updatedOrder,
                            enabledTypes = enabledTypes,
                            aggregateEnabled = preferences.passwordPageAggregateEnabled,
                        ),
                    )
                },
            )
        }
    }

    CustomizationSectionCard(
        title = stringResource(Res.string.category_selection_menu_quick_filters),
        subtitle = stringResource(Res.string.kmp_ui_choose_the_filters_and_category_shortcuts_above_the_password_list),
    ) {
        SettingsControlGroup({
            PreferenceSwitchRow(
            title = stringResource(Res.string.qs_quick_filters),
            subtitle = stringResource(Res.string.kmp_ui_shortcuts_for_favorites_2fa_notes_uncategorized_and_local_items),
            icon = MonicaIcons.Action.search,
            checked = preferences.passwordListQuickFiltersEnabled,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(passwordListQuickFiltersEnabled = enabled),
                )
            },
        )}, {
            PreferenceSwitchRow(
            title = stringResource(Res.string.qs_category_quick_filters),
            subtitle = stringResource(Res.string.kmp_ui_show_category_shortcuts_above_the_password_list),
            icon = MonicaIcons.Action.folder,
            checked = preferences.passwordListCategoryQuickFiltersEnabled,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(passwordListCategoryQuickFiltersEnabled = enabled),
                )
            },
        )
        })
    }

    UnavailableInfoCard(
        title = stringResource(Res.string.kmp_ui_shortcut_folder_and_path_bar),
        detail = stringResource(Res.string.kmp_ui_folder_and_path_navigation_is_currently_available_only_in_the_android_app),
        icon = MonicaIcons.Action.folder,
    )
    UnavailableInfoCard(
        title = stringResource(Res.string.password_list_quick_folder_back),
        detail = stringResource(Res.string.kmp_ui_windows_desktop_navigation_does_not_use_the_android_system_return_gesture_t),
        icon = MonicaIcons.Navigation.back,
    )
    UnavailableInfoCard(
        title = stringResource(Res.string.kmp_ui_quick_access),
        detail = stringResource(Res.string.kmp_ui_recently_opened_and_frequently_opened_shortcuts_are_not_yet_available_in_th),
        icon = MonicaIcons.Navigation.home,
    )
}

@Composable
internal fun PasswordCardCustomizationContent(state: VaultAppState) {
    val preferences = state.uiCustomizationPreferences
    var previewSelected by remember { mutableStateOf(false) }
    var previewFavorite by remember { mutableStateOf(false) }
    var fieldOrder by remember(preferences.passwordCardDisplayFields) {
        mutableStateOf(orderedWithMissing(preferences.passwordCardDisplayFields, passwordCardFields))
    }
    val previewEntry = remember {
        VaultEntry(
            id = "settings-password-preview",
            title = "GitHub - Monica-all",
            username = "joyins",
            password = "preview-only",
            website = "https://github.com",
            hasAuthenticator = true,
        )
    }

    CustomizationSectionCard(
        title = stringResource(Res.string.kmp_ui_password_card_preview),
        subtitle = stringResource(Res.string.kmp_ui_preview_the_password_card_click_the_card_or_favorite_button_to_try_its_cont),
        containerEmphasis = true,
    ) {
        PasswordEntryCard(
            entry = previewEntry.copy(isFavorite = previewFavorite),
            selected = previewSelected,
            onClick = { previewSelected = !previewSelected },
            onToggleFavorite = { previewFavorite = !previewFavorite },
            customization = preferences,
            authenticatorCode = "123456",
            stackCount = 3,
        )
    }

    CustomizationSectionCard(
        title = stringResource(Res.string.kmp_ui_inline_authenticator),
        subtitle = stringResource(Res.string.kmp_ui_after_the_password_is_bound_to_the_authenticator_the_current_code_can_be_di),
    ) {
        SettingsControlGroup({
            PreferenceSwitchRow(
            title = stringResource(Res.string.kmp_ui_show_authenticator_code),
            subtitle = stringResource(Res.string.kmp_ui_only_effective_for_password_cards_bound_to_authenticators),
            icon = MonicaIcons.Navigation.authenticator,
            checked = preferences.passwordCardShowAuthenticator,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(passwordCardShowAuthenticator = enabled),
                )
            },
        )}, {
            PreferenceSwitchRow(
            title = stringResource(Res.string.kmp_ui_hide_other_content_when_showing_code),
            subtitle = stringResource(Res.string.kmp_ui_keep_the_title_and_code_hide_the_username_and_website_fields),
            icon = MonicaIcons.Action.visibilityOff,
            checked = preferences.passwordCardHideOtherContentWhenAuthenticator,
            enabled = preferences.passwordCardShowAuthenticator,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(passwordCardHideOtherContentWhenAuthenticator = enabled),
                )
            },
        )
        })
    }

    CustomizationSectionCard(
        title = stringResource(Res.string.kmp_ui_stacked_card_mode),
        subtitle = stringResource(Res.string.kmp_ui_controls_whether_passwords_in_the_same_group_are_expanded_on_demand_or_alwa),
    ) {
        SettingsControlGroup({
            ChoiceOptionCard(
            title = stringResource(Res.string.kmp_ui_automatic),
            subtitle = stringResource(Res.string.kmp_ui_when_there_are_multiple_items_the_stacking_quantity_is_displayed_and_expand),
            icon = MonicaIcons.Navigation.dashboard,
            selected = preferences.stackCardMode == UiCustomizationPreferences.STACK_CARD_AUTO,
            onClick = {
                state.updateUiCustomizationPreferences(
                    preferences.copy(stackCardMode = UiCustomizationPreferences.STACK_CARD_AUTO),
                )
            },
        )}, {
            ChoiceOptionCard(
            title = stringResource(Res.string.stack_mode_expand),
            subtitle = stringResource(Res.string.kmp_ui_each_password_in_a_group_always_appears_as_a_separate_card),
            icon = MonicaIcons.Action.expandMore,
            selected = preferences.stackCardMode == UiCustomizationPreferences.STACK_CARD_ALWAYS_EXPANDED,
            onClick = {
                state.updateUiCustomizationPreferences(
                    preferences.copy(stackCardMode = UiCustomizationPreferences.STACK_CARD_ALWAYS_EXPANDED),
                )
            },
        )
        })
    }

    CustomizationSectionCard(
        title = stringResource(Res.string.kmp_ui_grouping_method),
        subtitle = stringResource(Res.string.kmp_ui_choose_how_password_cards_are_grouped_into_stacks),
    ) {
        passwordGroupOptions.forEach { option ->
            ChoiceOptionCard(
                title = option.title,
                subtitle = option.subtitle,
                icon = option.icon,
                selected = preferences.passwordGroupMode == option.value,
                onClick = {
                    state.updateUiCustomizationPreferences(
                        preferences.copy(passwordGroupMode = option.value),
                    )
                },
            )
        }
    }

    CustomizationSectionCard(
        title = stringResource(Res.string.kmp_ui_website_matching_rules),
        subtitle = stringResource(Res.string.kmp_ui_strict_mode_matches_complete_websites_loose_mode_allows_addresses_with_the),
    ) {
        SettingsControlGroup({
            ChoiceOptionCard(
            title = stringResource(Res.string.kmp_ui_strict_match),
            subtitle = stringResource(Res.string.kmp_ui_keep_different_subdomains_or_paths_separate),
            icon = MonicaIcons.Field.security,
            selected = preferences.passwordWebsiteStackMatchMode == UiCustomizationPreferences.WEBSITE_MATCH_STRICT,
            onClick = {
                state.updateUiCustomizationPreferences(
                    preferences.copy(passwordWebsiteStackMatchMode = UiCustomizationPreferences.WEBSITE_MATCH_STRICT),
                )
            },
        )}, {
            ChoiceOptionCard(
            title = stringResource(Res.string.kmp_ui_loose_matching),
            subtitle = stringResource(Res.string.kmp_ui_merge_related_websites_according_to_main_domain_name),
            icon = MonicaIcons.Field.website,
            selected = preferences.passwordWebsiteStackMatchMode == UiCustomizationPreferences.WEBSITE_MATCH_RELAXED,
            onClick = {
                state.updateUiCustomizationPreferences(
                    preferences.copy(passwordWebsiteStackMatchMode = UiCustomizationPreferences.WEBSITE_MATCH_RELAXED),
                )
            },
        )
        })
    }

    CustomizationSectionCard(
        title = stringResource(Res.string.kmp_ui_card_display_field),
        subtitle = stringResource(Res.string.kmp_ui_username_and_website_can_be_hidden_independently_and_the_display_order_can),
    ) {
        val enabledFields = preferences.passwordCardDisplayFields.toSet()
        fieldOrder.forEachIndexed { index, field ->
            OrderedVisibilityRow(
                title = passwordCardFieldLabel(field),
                subtitle = passwordCardFieldDescription(field),
                icon = passwordCardFieldIcon(field),
                visible = field in enabledFields,
                orderLabel = if (field in enabledFields) stringResource(Res.string.kmp_ui_sequence_value, enabledFieldsInOrder(fieldOrder, enabledFields).indexOf(field) + 1) else stringResource(Res.string.migration_wallet_hide),
                canMoveUp = index > 0,
                canMoveDown = index < fieldOrder.lastIndex,
                onVisibleChange = { visible ->
                    val updatedEnabled = enabledFields.toMutableSet().apply {
                        if (visible) add(field) else remove(field)
                    }
                    state.updateUiCustomizationPreferences(
                        preferences.withPasswordCardDisplayFields(fieldOrder.filter(updatedEnabled::contains)),
                    )
                },
                onMoveUp = {
                    val updatedOrder = fieldOrder.moved(index, -1)
                    fieldOrder = updatedOrder
                    state.updateUiCustomizationPreferences(
                        preferences.withPasswordCardDisplayFields(updatedOrder.filter(enabledFields::contains)),
                    )
                },
                onMoveDown = {
                    val updatedOrder = fieldOrder.moved(index, 1)
                    fieldOrder = updatedOrder
                    state.updateUiCustomizationPreferences(
                        preferences.withPasswordCardDisplayFields(updatedOrder.filter(enabledFields::contains)),
                    )
                },
            )
        }
    }
}

@Composable
internal fun AuthenticatorCardCustomizationContent(state: VaultAppState) {
    val preferences = state.uiCustomizationPreferences
    var fieldOrder by remember(preferences.authenticatorCardDisplayFields) {
        mutableStateOf(orderedWithMissing(preferences.authenticatorCardDisplayFields, authenticatorCardFields))
    }

    CustomizationSectionCard(
        title = stringResource(Res.string.kmp_ui_authenticator_card_preview),
        subtitle = stringResource(Res.string.kmp_ui_the_preview_instantly_reflects_code_hiding_field_icon_and_progress_bar_sett),
        containerEmphasis = true,
    ) {
        AuthenticatorSettingsPreview(preferences)
    }

    CustomizationSectionCard(
        title = stringResource(Res.string.validator_settings_section),
        subtitle = stringResource(Res.string.kmp_ui_these_settings_are_used_directly_in_the_windows_authenticator_list),
    ) {
        SettingsControlGroup({
            PreferenceSwitchRow(
            title = stringResource(Res.string.authenticator_card_hide_code_title),
            subtitle = stringResource(Res.string.kmp_ui_hide_codes_until_you_choose_to_reveal_them),
            icon = MonicaIcons.Action.visibilityOff,
            checked = preferences.authenticatorCardHideCodeByDefault,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(authenticatorCardHideCodeByDefault = enabled),
                )
            },
        )}, {
            PreferenceSwitchRow(
            title = stringResource(Res.string.unified_progress_bar_title),
            subtitle = stringResource(Res.string.kmp_ui_display_unified_expiration_progress_indication_for_totp_cards),
            icon = MonicaIcons.Action.history,
            checked = preferences.validatorUnifiedProgressBar == UiCustomizationPreferences.UNIFIED_PROGRESS_ENABLED,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(
                        validatorUnifiedProgressBar = if (enabled) {
                            UiCustomizationPreferences.UNIFIED_PROGRESS_ENABLED
                        } else {
                            UiCustomizationPreferences.UNIFIED_PROGRESS_DISABLED
                        },
                    ),
                )
            },
        )}, {
            PreferenceSwitchRow(
            title = stringResource(Res.string.kmp_ui_smooth_progress),
            subtitle = stringResource(Res.string.kmp_ui_both_the_unified_progress_bar_and_the_card_independent_progress_will_be_upd),
            icon = MonicaIcons.Action.refresh,
            checked = preferences.validatorSmoothProgress,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(validatorSmoothProgress = enabled),
                )
            },
        )}, {
            PreferenceSwitchRow(
            title = stringResource(Res.string.kmp_ui_copy_the_next_set_of_codes_when_expiration_is_approaching),
            subtitle = stringResource(Res.string.kmp_ui_when_copying_totp_within_the_remaining_5_seconds_of_the_current_cycle_direc),
            icon = MonicaIcons.Action.copy,
            checked = preferences.copyNextCodeWhenExpiring,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(copyNextCodeWhenExpiring = enabled),
                )
            },
        )
        })
    }

    CustomizationSectionCard(
        title = stringResource(Res.string.kmp_ui_progress_bar_style),
        subtitle = stringResource(Res.string.kmp_ui_the_style_will_be_applied_to_the_expiration_progress_of_the_authenticator_c),
    ) {
        SettingsControlGroup({
            ChoiceOptionCard(
            title = stringResource(Res.string.progress_bar_style_linear),
            subtitle = stringResource(Res.string.kmp_ui_use_a_continuous_horizontal_progress_bar),
            icon = MonicaIcons.Action.list,
            selected = preferences.validatorProgressBarStyle == UiCustomizationPreferences.PROGRESS_STYLE_LINEAR,
            onClick = {
                state.updateUiCustomizationPreferences(
                    preferences.copy(validatorProgressBarStyle = UiCustomizationPreferences.PROGRESS_STYLE_LINEAR),
                )
            },
        )}, {
            ChoiceOptionCard(
            title = stringResource(Res.string.progress_bar_style_wave),
            subtitle = stringResource(Res.string.kmp_ui_use_continuous_waveform_curve_to_express_remaining_time),
            icon = MonicaIcons.Action.more,
            selected = preferences.validatorProgressBarStyle == UiCustomizationPreferences.PROGRESS_STYLE_WAVE,
            onClick = {
                state.updateUiCustomizationPreferences(
                    preferences.copy(validatorProgressBarStyle = UiCustomizationPreferences.PROGRESS_STYLE_WAVE),
                )
            },
        )
        })
    }

    CustomizationSectionCard(
        title = stringResource(Res.string.kmp_ui_card_display_field),
        subtitle = stringResource(Res.string.kmp_ui_the_issuer_and_account_name_can_be_hidden_independently_and_the_display_ord),
    ) {
        val enabledFields = preferences.authenticatorCardDisplayFields.toSet()
        fieldOrder.forEachIndexed { index, field ->
            OrderedVisibilityRow(
                title = authenticatorCardFieldLabel(field),
                subtitle = authenticatorCardFieldDescription(field),
                icon = authenticatorCardFieldIcon(field),
                visible = field in enabledFields,
                orderLabel = if (field in enabledFields) stringResource(Res.string.kmp_ui_sequence_value, enabledFieldsInOrder(fieldOrder, enabledFields).indexOf(field) + 1) else stringResource(Res.string.migration_wallet_hide),
                canMoveUp = index > 0,
                canMoveDown = index < fieldOrder.lastIndex,
                onVisibleChange = { visible ->
                    val updatedEnabled = enabledFields.toMutableSet().apply {
                        if (visible) add(field) else remove(field)
                    }
                    state.updateUiCustomizationPreferences(
                        preferences.copy(
                            authenticatorCardDisplayFields = fieldOrder.filter(updatedEnabled::contains),
                        ),
                    )
                },
                onMoveUp = {
                    val updatedOrder = fieldOrder.moved(index, -1)
                    fieldOrder = updatedOrder
                    state.updateUiCustomizationPreferences(
                        preferences.copy(
                            authenticatorCardDisplayFields = updatedOrder.filter(enabledFields::contains),
                        ),
                    )
                },
                onMoveDown = {
                    val updatedOrder = fieldOrder.moved(index, 1)
                    fieldOrder = updatedOrder
                    state.updateUiCustomizationPreferences(
                        preferences.copy(
                            authenticatorCardDisplayFields = updatedOrder.filter(enabledFields::contains),
                        ),
                    )
                },
            )
        }
    }

    UnavailableInfoCard(
        title = stringResource(Res.string.validator_vibration),
        detail = stringResource(Res.string.kmp_ui_the_original_version_of_android_can_trigger_the_device_to_vibrate_when_the),
        icon = MonicaIcons.Navigation.authenticator,
    )
}

@Composable
internal fun PasswordFieldCustomizationContent(state: VaultAppState) {
    val preferences = state.uiCustomizationPreferences
    val defaults = remember { UiCustomizationPreferences() }
    var showPresetEditor by remember { mutableStateOf(false) }
    var editingPreset by remember { mutableStateOf<PresetCustomFieldPreference?>(null) }
    var deletePreset by remember { mutableStateOf<PresetCustomFieldPreference?>(null) }
    var showResetConfirmation by remember { mutableStateOf(false) }
    var showClearConfirmation by remember { mutableStateOf(false) }

    Text(
        text = stringResource(Res.string.kmp_ui_select_the_field_card_that_displays_when_adding_or_editing_a_password_closi),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    CustomizationSectionCard(
        title = stringResource(Res.string.kmp_ui_field_card),
        subtitle = stringResource(Res.string.kmp_ui_contains_separation_of_username_and_account_and_six_sets_of_configurable_fi),
    ) {
        SettingsControlGroup({
            PreferenceSwitchRow(
            title = stringResource(Res.string.kmp_ui_distinguish_between_username_and_account),
            subtitle = stringResource(Res.string.kmp_ui_treat_login_username_and_account_id_as_separate_inputs),
            icon = MonicaIcons.Field.account,
            checked = preferences.separateUsernameAccountEnabled,
            onCheckedChange = { state.updateUiCustomizationPreferences(preferences.copy(separateUsernameAccountEnabled = it)) },
        )}, {
            PreferenceSwitchRow(
            title = stringResource(Res.string.kmp_ui_password_security_verification),
            subtitle = stringResource(Res.string.kmp_ui_displays_the_totp_authenticator_key_that_can_be_bound_to_a_password_entry),
            icon = MonicaIcons.Field.security,
            checked = preferences.passwordFieldSecurityVerification,
            onCheckedChange = { state.updateUiCustomizationPreferences(preferences.copy(passwordFieldSecurityVerification = it)) },
        )}, {
            PreferenceSwitchRow(
            title = stringResource(Res.string.section_category_notes),
            subtitle = stringResource(Res.string.kmp_ui_show_category_selection_label_and_note_fields),
            icon = MonicaIcons.Field.notes,
            checked = preferences.passwordFieldCategoryAndNotes,
            onCheckedChange = { state.updateUiCustomizationPreferences(preferences.copy(passwordFieldCategoryAndNotes = it)) },
        )}, {
            PreferenceSwitchRow(
            title = stringResource(Res.string.kmp_ui_application_binding),
            subtitle = stringResource(Res.string.kmp_ui_display_associated_applications_package_names_and_autofill_bindings),
            icon = MonicaIcons.Action.link,
            checked = preferences.passwordFieldAppBinding,
            onCheckedChange = { state.updateUiCustomizationPreferences(preferences.copy(passwordFieldAppBinding = it)) },
        )}, {
            PreferenceSwitchRow(
            title = stringResource(Res.string.personal_info),
            subtitle = stringResource(Res.string.kmp_ui_show_email_and_phone_number_fields),
            icon = MonicaIcons.Field.account,
            checked = preferences.passwordFieldPersonalInfo,
            onCheckedChange = { state.updateUiCustomizationPreferences(preferences.copy(passwordFieldPersonalInfo = it)) },
        )}, {
            PreferenceSwitchRow(
            title = stringResource(Res.string.address_info),
            subtitle = stringResource(Res.string.kmp_ui_show_street_city_region_zip_code_and_country_fields),
            icon = MonicaIcons.Navigation.home,
            checked = preferences.passwordFieldAddressInfo,
            onCheckedChange = { state.updateUiCustomizationPreferences(preferences.copy(passwordFieldAddressInfo = it)) },
        )}, {
            PreferenceSwitchRow(
            title = stringResource(Res.string.payment_info),
            subtitle = stringResource(Res.string.kmp_ui_display_card_number_cardholder_expiration_date_and_security_code_fields),
            icon = MonicaIcons.Navigation.wallet,
            checked = preferences.passwordFieldPaymentInfo,
            onCheckedChange = { state.updateUiCustomizationPreferences(preferences.copy(passwordFieldPaymentInfo = it)) },
        )
        })
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedButton(
            onClick = { showResetConfirmation = true },
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
        ) {
            Icon(MonicaIcons.Action.refresh, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(Res.string.kmp_ui_reset_field_card))
        }
        OutlinedButton(
            onClick = { showClearConfirmation = true },
            enabled = preferences.presetCustomFields.isNotEmpty(),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
        ) {
            Icon(MonicaIcons.Action.delete, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(Res.string.kmp_ui_clear_preset))
        }
    }

    CustomizationSectionCard(
        title = stringResource(Res.string.password_field_customization_preset_section_title),
        subtitle = stringResource(Res.string.kmp_ui_presets_will_appear_in_the_password_editor_field_names_cannot_be_empty_sens),
    ) {
        if (preferences.presetCustomFields.isEmpty()) {
            Text(
                text = stringResource(Res.string.password_field_customization_no_preset_fields),
                modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            preferences.presetCustomFields.forEach { preset ->
                PresetFieldCard(
                    preset = preset,
                    onEdit = {
                        editingPreset = preset
                        showPresetEditor = true
                    },
                    onDelete = { deletePreset = preset },
                )
            }
        }
        Button(
            onClick = {
                editingPreset = null
                showPresetEditor = true
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Icon(MonicaIcons.Action.add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(Res.string.password_field_customization_add_preset_title))
        }
    }

    if (showPresetEditor) {
        PresetFieldEditorDialog(
            preset = editingPreset,
            onDismiss = { showPresetEditor = false },
            onSave = { draft ->
                val saved = draft.copy(
                    id = editingPreset?.id ?: nextPresetId(preferences.presetCustomFields),
                ).normalized()
                val updated = if (editingPreset == null) {
                    preferences.presetCustomFields + saved
                } else {
                    preferences.presetCustomFields.map { current ->
                        if (current.id == editingPreset?.id) saved else current
                    }
                }
                state.updateUiCustomizationPreferences(preferences.copy(presetCustomFields = updated))
                showPresetEditor = false
            },
        )
    }

    deletePreset?.let { preset ->
        ConfirmationDialog(
            title = stringResource(Res.string.password_field_customization_delete_preset_title),
            detail = stringResource(Res.string.kmp_ui_are_you_sure_to_delete_value_custom_field_data_in_existing_passwords_will_n, preset.fieldName),
            confirmLabel = stringResource(Res.string.migration_notes_delete),
            destructive = true,
            onDismiss = { deletePreset = null },
            onConfirm = {
                state.updateUiCustomizationPreferences(
                    preferences.copy(presetCustomFields = preferences.presetCustomFields.filterNot { it.id == preset.id }),
                )
                deletePreset = null
            },
        )
    }

    if (showResetConfirmation) {
        ConfirmationDialog(
            title = stringResource(Res.string.kmp_ui_reset_field_card),
            detail = stringResource(Res.string.kmp_ui_restore_the_default_display_state_of_six_groups_of_standard_field_cards_dis),
            confirmLabel = stringResource(Res.string.migration_wallet_card_face_crop_reset),
            onDismiss = { showResetConfirmation = false },
            onConfirm = {
                state.updateUiCustomizationPreferences(
                    preferences.copy(
                        passwordFieldSecurityVerification = defaults.passwordFieldSecurityVerification,
                        passwordFieldCategoryAndNotes = defaults.passwordFieldCategoryAndNotes,
                        passwordFieldAppBinding = defaults.passwordFieldAppBinding,
                        passwordFieldPersonalInfo = defaults.passwordFieldPersonalInfo,
                        passwordFieldAddressInfo = defaults.passwordFieldAddressInfo,
                        passwordFieldPaymentInfo = defaults.passwordFieldPaymentInfo,
                    ),
                )
                showResetConfirmation = false
            },
        )
    }

    if (showClearConfirmation) {
        ConfirmationDialog(
            title = stringResource(Res.string.kmp_ui_clear_all_presets),
            detail = stringResource(Res.string.kmp_ui_this_will_remove_all_preset_templates_in_the_password_editor_but_will_not_d),
            confirmLabel = stringResource(Res.string.steam_mafile_export_clear),
            destructive = true,
            onDismiss = { showClearConfirmation = false },
            onConfirm = {
                state.updateUiCustomizationPreferences(preferences.copy(presetCustomFields = emptyList()))
                showClearConfirmation = false
            },
        )
    }
}

@Composable
internal fun IconSettingsContent(state: VaultAppState) {
    val preferences = state.uiCustomizationPreferences

    Text(
        text = stringResource(Res.string.kmp_ui_unified_control_over_the_icon_placement_and_initial_letter_fallback_of_pass),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    CustomizationSectionCard(
        title = stringResource(Res.string.kmp_ui_main_switch),
        subtitle = stringResource(Res.string.kmp_ui_all_supported_cards_will_not_display_icons_when_turned_off_and_page_level_s),
    ) {
        PreferenceSwitchRow(
            title = stringResource(Res.string.kmp_ui_show_icon_in_card),
            subtitle = stringResource(Res.string.kmp_ui_unified_icon_switch_for_password_authenticator_and_passkey_pages),
            icon = MonicaIcons.Action.image,
            checked = preferences.iconCardsEnabled,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(preferences.copy(iconCardsEnabled = enabled))
            },
        )
    }

    CustomizationSectionCard(
        title = stringResource(Res.string.kmp_ui_display_by_page),
        subtitle = stringResource(Res.string.kmp_ui_control_the_card_icons_on_each_page_separately_it_will_not_take_effect_when),
    ) {
        SettingsControlGroup({
            PreferenceSwitchRow(
            title = stringResource(Res.string.icon_settings_password_page_title),
            subtitle = stringResource(Res.string.kmp_ui_password_card_type_vector_icon_or_title_initials),
            icon = MonicaIcons.Navigation.passwords,
            checked = preferences.passwordPageIconEnabled,
            enabled = preferences.iconCardsEnabled,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(preferences.copy(passwordPageIconEnabled = enabled))
            },
        )}, {
            PreferenceSwitchRow(
            title = stringResource(Res.string.icon_settings_authenticator_page_title),
            subtitle = stringResource(Res.string.kmp_ui_authenticator_card_type_vector_icon_or_issuer_initials),
            icon = MonicaIcons.Navigation.authenticator,
            checked = preferences.authenticatorPageIconEnabled,
            enabled = preferences.iconCardsEnabled,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(preferences.copy(authenticatorPageIconEnabled = enabled))
            },
        )}, {
            PreferenceSwitchRow(
            title = stringResource(Res.string.icon_settings_passkey_page_title),
            subtitle = stringResource(Res.string.kmp_ui_passkey_card_s_relying_party_placeholder_icon_or_initials),
            icon = MonicaIcons.Navigation.passkey,
            checked = preferences.passkeyPageIconEnabled,
            enabled = preferences.iconCardsEnabled,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(preferences.copy(passkeyPageIconEnabled = enabled))
            },
        )
        })
    }

    CustomizationSectionCard(
        title = stringResource(Res.string.kmp_ui_unmatched_icon_processing),
        subtitle = stringResource(Res.string.kmp_ui_used_when_the_item_does_not_have_a_website_icon_upload_icon_or_built_in_bra),
    ) {
        unmatchedIconOptions.forEach { option ->
            ChoiceOptionCard(
                title = option.title,
                subtitle = option.subtitle,
                icon = option.icon,
                selected = preferences.unmatchedIconHandlingStrategy == option.value,
                enabled = preferences.iconCardsEnabled,
                onClick = {
                    state.updateUiCustomizationPreferences(
                        preferences.copy(unmatchedIconHandlingStrategy = option.value),
                    )
                },
            )
        }
    }

    UnavailableInfoCard(
        title = stringResource(Res.string.kmp_ui_current_icon_source_restrictions),
        detail = stringResource(Res.string.kmp_ui_this_version_displays_built_in_icons_and_initials_uploaded_images_website_i),
        icon = MonicaIcons.Field.source,
        unavailableLabel = stringResource(Res.string.kmp_ui_custom_images_are_not_yet_available),
    )
}

@Composable
internal fun ExtensionsSettingsContent(
    state: VaultAppState,
    onClipboardClick: () -> Unit,
    onOpenPasswordCard: () -> Unit,
    onOpenAuthenticatorCard: () -> Unit,
) {
    val preferences = state.uiCustomizationPreferences

    Text(
        text = stringResource(Res.string.kmp_ui_configure_additional_display_security_and_authenticator_options),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    CustomizationSectionCard(title = stringResource(Res.string.quick_init_section_title)) {
        UnavailableCapabilityRow(
            title = stringResource(Res.string.kmp_ui_rerun_quick_initialization),
            detail = stringResource(Res.string.kmp_ui_to_change_your_setup_edit_page_customization_navigation_and_security_settin),
            icon = MonicaIcons.Navigation.settings,
        )
    }

    CustomizationSectionCard(title = stringResource(Res.string.qs_step_security_title)) {
        SettingsActionRow(
            title = stringResource(Res.string.kmp_ui_automatically_clear_clipboard),
            subtitle = clipboardClearSummary(state.clipboardClearSeconds),
            icon = MonicaIcons.Action.copy,
            actionLabel = stringResource(Res.string.migration_notes_nav_settings),
            onClick = onClipboardClick,
        )
    }

    CustomizationSectionCard(title = stringResource(Res.string.kmp_ui_display_options)) {
        SettingsControlGroup({
            ChoiceOptionCard(
            title = stringResource(Res.string.kmp_ui_show_all),
            subtitle = stringResource(Res.string.kmp_ui_title_username_and_website),
            icon = MonicaIcons.Action.list,
            selected = preferences.passwordCardDisplayMode == UiCustomizationPreferences.PASSWORD_CARD_SHOW_ALL,
            onClick = {
                state.updateUiCustomizationPreferences(
                    preferences.withPasswordCardDisplayMode(UiCustomizationPreferences.PASSWORD_CARD_SHOW_ALL),
                )
            },
        )}, {
            ChoiceOptionCard(
            title = stringResource(Res.string.kmp_ui_title_and_username),
            subtitle = stringResource(Res.string.kmp_ui_hide_website_fields),
            icon = MonicaIcons.Field.account,
            selected = preferences.passwordCardDisplayMode == UiCustomizationPreferences.PASSWORD_CARD_TITLE_USERNAME,
            onClick = {
                state.updateUiCustomizationPreferences(
                    preferences.withPasswordCardDisplayMode(UiCustomizationPreferences.PASSWORD_CARD_TITLE_USERNAME),
                )
            },
        )}, {
            ChoiceOptionCard(
            title = stringResource(Res.string.kmp_ui_title_only),
            subtitle = stringResource(Res.string.kmp_ui_hide_username_and_website_fields),
            icon = MonicaIcons.Navigation.passwords,
            selected = preferences.passwordCardDisplayMode == UiCustomizationPreferences.PASSWORD_CARD_TITLE_ONLY,
            onClick = {
                state.updateUiCustomizationPreferences(
                    preferences.withPasswordCardDisplayMode(UiCustomizationPreferences.PASSWORD_CARD_TITLE_ONLY),
                )
            },
        )
        })
        SettingsActionRow(
            title = stringResource(Res.string.kmp_ui_more_card_settings),
            subtitle = stringResource(Res.string.kmp_ui_current_value_set_field_order_authenticators_and_stacking_rules, passwordCardModeLabel(preferences.passwordCardDisplayMode)),
            icon = MonicaIcons.Navigation.passwords,
            actionLabel = stringResource(Res.string.kmp_ui_customize),
            onClick = onOpenPasswordCard,
        )
        SettingsControlGroup({
            PreferenceSwitchRow(
            title = stringResource(Res.string.smart_deduplication),
            subtitle = stringResource(Res.string.kmp_ui_only_merge_equivalent_copies_in_the_all_source_view_without_search_prioriti),
            icon = MonicaIcons.Navigation.dashboard,
            checked = preferences.smartDeduplicationEnabled,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(smartDeduplicationEnabled = enabled),
                )
            },
        )}, {
            PreferenceSwitchRow(
            title = stringResource(Res.string.password_detail_security_analysis_title),
            subtitle = stringResource(Res.string.kmp_ui_show_weak_passwords_reuse_and_unsafe_website_checks_in_password_details),
            icon = MonicaIcons.Field.security,
            checked = preferences.passwordDetailSecurityAnalysisEnabled,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(passwordDetailSecurityAnalysisEnabled = enabled),
                )
            },
        )
        })
        UnavailableCapabilityRow(
            title = stringResource(Res.string.kmp_ui_slide_selection_mode),
            detail = stringResource(Res.string.kmp_ui_relies_on_android_touchscreen_swipe_gestures_windows_uses_mouse_keyboard_an),
            icon = MonicaIcons.Action.list,
        )
    }

    CustomizationSectionCard(title = stringResource(Res.string.kmp_ui_steam_settings)) {
        UnavailableCapabilityRow(
            title = stringResource(Res.string.kmp_ui_steam_mini_profile_background),
            detail = stringResource(Res.string.kmp_ui_steam_mini_profile_backgrounds_are_not_yet_available_on_windows),
            icon = MonicaIcons.Navigation.steam,
        )
    }

    CustomizationSectionCard(title = stringResource(Res.string.validator_settings_section)) {
        SettingsActionRow(
            title = stringResource(Res.string.kmp_ui_authenticator_card_display),
            subtitle = stringResource(Res.string.kmp_ui_code_field_and_progress_bar_settings),
            icon = MonicaIcons.Navigation.authenticator,
            actionLabel = stringResource(Res.string.kmp_ui_customize),
            onClick = onOpenAuthenticatorCard,
        )
        PreferenceSwitchRow(
            title = stringResource(Res.string.kmp_ui_copy_the_next_set_of_codes_when_expiration_is_approaching),
            subtitle = stringResource(Res.string.kmp_ui_when_copying_totp_within_the_remaining_5_seconds_of_the_current_cycle_direc),
            icon = MonicaIcons.Action.copy,
            checked = preferences.copyNextCodeWhenExpiring,
            onCheckedChange = { enabled ->
                state.updateUiCustomizationPreferences(
                    preferences.copy(copyNextCodeWhenExpiring = enabled),
                )
            },
        )
        UnavailableCapabilityRow(
            title = stringResource(Res.string.validator_vibration),
            detail = stringResource(Res.string.kmp_ui_the_windows_desktop_does_not_have_a_vibration_channel_for_android_devices_a),
            icon = MonicaIcons.Navigation.authenticator,
        )
    }

    UnavailableInfoCard(
        title = stringResource(Res.string.kmp_ui_windows_platform_capabilities),
        detail = buildString {
            append(stringResource(Res.string.kmp_ui_this_page_is_actually_available_encryption_persistence_settings_clipboard_s))
            append(stringResource(Res.string.kmp_ui_browser_bridge))
            append(if (state.browserBridgeCapability.available) stringResource(Res.string.kmp_ui_connected) else stringResource(Res.string.kmp_ui_not_currently_connected))
            append(stringResource(Res.string.kmp_ui_mobile_gestures_vibration_and_steam_backgrounds_are_unavailable))
        },
        icon = MonicaIcons.Navigation.settings,
        unavailableLabel = stringResource(Res.string.kmp_ui_platform_description),
    )
}

@Composable
private fun CustomizationNavigationCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp).semantics(mergeDescendants = true) {
            contentDescription = "$title，$subtitle"
        },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp, pressedElevation = 3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                MonicaIcons.Navigation.forward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CustomizationSectionCard(
    title: String,
    subtitle: String? = null,
    containerEmphasis: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (containerEmphasis) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (containerEmphasis) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.primary
                },
            )
            subtitle?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (containerEmphasis) {
                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.82f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}

@Composable
private fun PreferenceSwitchRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    SettingsControlRow(icon, title, subtitle, enabled = enabled, checked = checked,
        onCheckedChange = onCheckedChange, modifier = Modifier.semantics { contentDescription = title })
}

@Composable
private fun OrderedVisibilityRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    visible: Boolean,
    orderLabel: String,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onVisibleChange: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    locked: Boolean = false,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (visible) {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.58f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f)
            },
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(orderLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            IconButton(
                onClick = onMoveUp,
                enabled = canMoveUp,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(MonicaIcons.Action.expandLess, contentDescription = stringResource(Res.string.kmp_ui_value_move_up, title))
            }
            IconButton(
                onClick = onMoveDown,
                enabled = canMoveDown,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(MonicaIcons.Action.expandMore, contentDescription = stringResource(Res.string.kmp_ui_value_move_down, title))
            }
            val visibilityDescription = if (locked) stringResource(Res.string.kmp_ui_value_fixed_enabled, title) else stringResource(Res.string.kmp_ui_value_display_switch, title)
            Switch(
                checked = visible,
                onCheckedChange = onVisibleChange,
                enabled = !locked,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics {
                    contentDescription = visibilityDescription
                },
            )
        }
    }
}

@Composable
private fun ChoiceOptionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    val choiceDescription = stringResource(Res.string.kmp_ui_value_value_value, title, subtitle, if (selected) stringResource(Res.string.local_settings_selected) else stringResource(Res.string.sso_ref_entry_none))
    SettingsControlRow(icon, title, subtitle, onClick = onClick, enabled = enabled, selected = selected,
        modifier = Modifier.heightIn(min = 64.dp).semantics {
            contentDescription = choiceDescription
        })
}

@Composable
private fun SettingsActionRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    actionLabel: String,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).semantics(mergeDescendants = true) {
            contentDescription = "$title，$subtitle，$actionLabel"
        },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(actionLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            Icon(
                MonicaIcons.Navigation.forward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun UnavailableInfoCard(
    title: String,
    detail: String,
    icon: ImageVector,
    unavailableLabel: String = stringResource(Res.string.kmp_ui_unavailable_on_windows),
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(unavailableLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            }
        }
    }
}

@Composable
private fun UnavailableCapabilityRow(
    title: String,
    detail: String,
    icon: ImageVector,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(Res.string.kmp_ui_unavailable_on_windows), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            }
        }
    }
}

@Composable
private fun AuthenticatorSettingsPreview(preferences: UiCustomizationPreferences) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (preferences.iconCardsEnabled &&
                    preferences.authenticatorPageIconEnabled &&
                    preferences.unmatchedIconHandlingStrategy != UiCustomizationPreferences.UNMATCHED_HIDE
                ) {
                    Surface(
                        modifier = Modifier.size(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (preferences.unmatchedIconHandlingStrategy == UiCustomizationPreferences.UNMATCHED_INITIAL) {
                                Text("G", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            } else {
                                Icon(MonicaIcons.Navigation.authenticator, contentDescription = stringResource(Res.string.kmp_ui_github_authenticator_icon))
                            }
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("GitHub", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    preferences.authenticatorCardDisplayFields.forEach { field ->
                        Text(
                            text = when (field) {
                                UiCustomizationPreferences.AUTHENTICATOR_FIELD_ISSUER -> stringResource(Res.string.kmp_ui_issuer_github)
                                UiCustomizationPreferences.AUTHENTICATOR_FIELD_ACCOUNT_NAME -> stringResource(Res.string.kmp_ui_account_joyins_example_com)
                                else -> ""
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    text = if (preferences.authenticatorCardHideCodeByDefault) "••• •••" else "123 456",
                    style = MaterialTheme.typography.titleLarge,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (preferences.validatorUnifiedProgressBar == UiCustomizationPreferences.UNIFIED_PROGRESS_ENABLED) {
                val progress = if (preferences.validatorSmoothProgress) 0.63f else 0.67f
                if (preferences.validatorProgressBarStyle == UiCustomizationPreferences.PROGRESS_STYLE_WAVE) {
                    WaveProgressPreview(progress)
                } else {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun WaveProgressPreview(progress: Float) {
    val activeSegments = (progress * 12).toInt().coerceIn(0, 12)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(12) { index ->
            Surface(
                modifier = Modifier.weight(1f).height(if (index % 2 == 0) 6.dp else 10.dp),
                shape = CircleShape,
                color = if (index < activeSegments) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
            ) {}
        }
    }
}

@Composable
private fun PresetFieldCard(
    preset: PresetCustomFieldPreference,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.36f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(MonicaIcons.Field.key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(preset.fieldName, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        buildList {
                            add(presetFieldTypeLabel(preset.fieldType))
                            if (preset.isSensitive) add(stringResource(Res.string.kmp_ui_sensitive))
                            if (preset.isRequired) add(stringResource(Res.string.custom_field_required))
                        }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (preset.defaultValue.isNotBlank() || preset.placeholder.isNotBlank()) {
                        Text(
                            listOfNotNull(
                                preset.defaultValue.takeIf(String::isNotBlank)?.let { stringResource(Res.string.kmp_ui_default_value_value, it) },
                                preset.placeholder.takeIf(String::isNotBlank)?.let { stringResource(Res.string.kmp_ui_tip_value, it) },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onEdit, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(MonicaIcons.Action.edit, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.timeline_op_update))
                }
                TextButton(onClick = onDelete, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(MonicaIcons.Action.delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.attachment_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun PresetFieldEditorDialog(
    preset: PresetCustomFieldPreference?,
    onDismiss: () -> Unit,
    onSave: (PresetCustomFieldPreference) -> Unit,
) {
    var fieldName by remember(preset?.id) { mutableStateOf(preset?.fieldName.orEmpty()) }
    var fieldType by remember(preset?.id) { mutableStateOf(preset?.fieldType ?: PresetCustomFieldPreference.TYPE_TEXT) }
    var sensitive by remember(preset?.id) { mutableStateOf(preset?.isSensitive ?: false) }
    var required by remember(preset?.id) { mutableStateOf(preset?.isRequired ?: false) }
    var defaultValue by remember(preset?.id) { mutableStateOf(preset?.defaultValue.orEmpty()) }
    var placeholder by remember(preset?.id) { mutableStateOf(preset?.placeholder.orEmpty()) }
    var typeMenuExpanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (preset == null) stringResource(Res.string.password_field_customization_add_preset_title) else stringResource(Res.string.password_field_customization_edit_preset_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = fieldName,
                    onValueChange = { fieldName = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(Res.string.kmp_ui_field_name_required)) },
                    singleLine = true,
                    supportingText = if (fieldName.isBlank()) ({ Text(stringResource(Res.string.kmp_ui_please_enter_a_recognizable_field_name)) }) else null,
                )
                Box(Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { typeMenuExpanded = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(Res.string.kmp_ui_field_type_value, presetFieldTypeLabel(fieldType)), modifier = Modifier.weight(1f))
                        Icon(MonicaIcons.Action.expandMore, contentDescription = stringResource(Res.string.kmp_ui_expand_field_type))
                    }
                    MonicaDropdownMenu(
                        expanded = typeMenuExpanded,
                        onDismissRequest = { typeMenuExpanded = false },
                        modifier = Modifier.fillMaxWidth(),
                        style = MonicaMenuStyle.CHOICE) {
                        PresetCustomFieldPreference.FIELD_TYPES.forEach { type ->
                            MonicaDropdownMenuItem(
                                text = { Text(presetFieldTypeLabel(type)) },
                                trailingIcon = if (fieldType == type) {
                                    { Icon(MonicaIcons.Action.check, contentDescription = stringResource(Res.string.local_settings_selected)) }
                                } else null,
                                onClick = {
                                    fieldType = type
                                    if (type == PresetCustomFieldPreference.TYPE_PASSWORD) sensitive = true
                                    typeMenuExpanded = false
                                },
                                selected = fieldType == type)
                        }
                    }
                }
                DialogSwitchRow(stringResource(Res.string.kmp_ui_sensitive_fields), stringResource(Res.string.kmp_ui_hide_the_value_like_a_password), sensitive) { sensitive = it }
                DialogSwitchRow(stringResource(Res.string.password_field_customization_required_field), stringResource(Res.string.kmp_ui_required_when_creating_password), required) { required = it }
                OutlinedTextField(
                    value = defaultValue,
                    onValueChange = { defaultValue = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(Res.string.kmp_ui_default_value)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = placeholder,
                    onValueChange = { placeholder = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(Res.string.kmp_ui_input_prompt)) },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        PresetCustomFieldPreference(
                            id = preset?.id.orEmpty(),
                            fieldName = fieldName,
                            fieldType = fieldType,
                            isSensitive = sensitive,
                            isRequired = required,
                            defaultValue = defaultValue,
                            placeholder = placeholder,
                        ),
                    )
                },
                enabled = fieldName.isNotBlank(),
            ) {
                Text(stringResource(Res.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.attachment_move_dialog_cancel)) } },
    )
}

@Composable
private fun DialogSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.semantics { contentDescription = title },
        )
    }
}

@Composable
private fun ConfirmationDialog(
    title: String,
    detail: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    destructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(detail) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmLabel, color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.attachment_move_dialog_cancel)) } },
    )
}

private fun derivePasswordPagePreferences(
    base: UiCustomizationPreferences,
    order: List<String>,
    enabledTypes: Set<String>,
    aggregateEnabled: Boolean,
): UiCustomizationPreferences {
    val normalizedOrder = orderedWithMissing(order, passwordContentTypes)
    val normalizedEnabled = normalizedOrder.filter { type ->
        type == UiCustomizationPreferences.PASSWORD_CONTENT_PASSWORD || type in enabledTypes
    }
    val addOrder = normalizedOrder.mapNotNull(::contentTypeToAddAction).distinct()
    val enabledActions = normalizedEnabled.mapNotNull(::contentTypeToAddAction).distinct()
    return base.copy(
        passwordPageAggregateEnabled = aggregateEnabled,
        passwordPageVisibleContentTypes = normalizedEnabled,
        addButtonBehaviorMode = if (aggregateEnabled) {
            UiCustomizationPreferences.ADD_BUTTON_EXPANDABLE_MENU
        } else {
            UiCustomizationPreferences.ADD_BUTTON_DIRECT_PASSWORD
        },
        addButtonMenuOrder = addOrder,
        addButtonMenuEnabledActions = enabledActions,
    )
}

private fun contentTypeToAddAction(type: String): String? = when (type) {
    UiCustomizationPreferences.PASSWORD_CONTENT_PASSWORD -> UiCustomizationPreferences.ADD_ACTION_PASSWORD
    UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET -> UiCustomizationPreferences.ADD_ACTION_BANK_CARD
    UiCustomizationPreferences.PASSWORD_CONTENT_NOTE -> UiCustomizationPreferences.ADD_ACTION_NOTE
    UiCustomizationPreferences.PASSWORD_CONTENT_AUTHENTICATOR -> UiCustomizationPreferences.ADD_ACTION_AUTHENTICATOR
    else -> null
}

@Composable
private fun passwordContentTypeLabel(type: String): String = when (type) {
    UiCustomizationPreferences.PASSWORD_CONTENT_PASSWORD -> stringResource(Res.string.global_fill_password)
    UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET -> stringResource(Res.string.migration_wallet_nav_card_wallet)
    UiCustomizationPreferences.PASSWORD_CONTENT_NOTE -> stringResource(Res.string.note_detail_title)
    UiCustomizationPreferences.PASSWORD_CONTENT_AUTHENTICATOR -> stringResource(Res.string.nav_authenticator)
    UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY -> "Passkey"
    else -> type
}

@Composable
private fun passwordContentTypeDescription(type: String): String = when (type) {
    UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET -> stringResource(Res.string.kmp_ui_wallet_items_such_as_bank_cards_and_identity_documents)
    UiCustomizationPreferences.PASSWORD_CONTENT_NOTE -> stringResource(Res.string.kmp_ui_secure_notes)
    UiCustomizationPreferences.PASSWORD_CONTENT_AUTHENTICATOR -> stringResource(Res.string.kmp_ui_totp_hotp_and_steam_guard)
    UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY -> stringResource(Res.string.kmp_ui_saved_passkey_metadata)
    else -> stringResource(Res.string.kmp_ui_password_item)
}

private fun passwordContentTypeIcon(type: String): ImageVector = when (type) {
    UiCustomizationPreferences.PASSWORD_CONTENT_PASSWORD -> MonicaIcons.Navigation.passwords
    UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET -> MonicaIcons.Navigation.wallet
    UiCustomizationPreferences.PASSWORD_CONTENT_NOTE -> MonicaIcons.Navigation.notes
    UiCustomizationPreferences.PASSWORD_CONTENT_AUTHENTICATOR -> MonicaIcons.Navigation.authenticator
    UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY -> MonicaIcons.Navigation.passkey
    else -> MonicaIcons.Navigation.settings
}

@Composable
private fun passwordCardFieldLabel(field: String): String = when (field) {
    UiCustomizationPreferences.PASSWORD_FIELD_USERNAME -> stringResource(Res.string.migration_wallet_username)
    UiCustomizationPreferences.PASSWORD_FIELD_WEBSITE -> stringResource(Res.string.migration_wallet_wallet_pass_website)
    else -> field
}

@Composable
private fun passwordCardFieldDescription(field: String): String = when (field) {
    UiCustomizationPreferences.PASSWORD_FIELD_USERNAME -> stringResource(Res.string.kmp_ui_login_username_or_account_id)
    UiCustomizationPreferences.PASSWORD_FIELD_WEBSITE -> stringResource(Res.string.kmp_ui_first_associated_website_address)
    else -> stringResource(Res.string.kmp_ui_card_field)
}

private fun passwordCardFieldIcon(field: String): ImageVector = when (field) {
    UiCustomizationPreferences.PASSWORD_FIELD_USERNAME -> MonicaIcons.Field.account
    UiCustomizationPreferences.PASSWORD_FIELD_WEBSITE -> MonicaIcons.Field.website
    else -> MonicaIcons.Field.key
}

@Composable
private fun authenticatorCardFieldLabel(field: String): String = when (field) {
    UiCustomizationPreferences.AUTHENTICATOR_FIELD_ISSUER -> stringResource(Res.string.issuer)
    UiCustomizationPreferences.AUTHENTICATOR_FIELD_ACCOUNT_NAME -> stringResource(Res.string.account_name)
    else -> field
}

@Composable
private fun authenticatorCardFieldDescription(field: String): String = when (field) {
    UiCustomizationPreferences.AUTHENTICATOR_FIELD_ISSUER -> stringResource(Res.string.kmp_ui_code_service_or_website_name)
    UiCustomizationPreferences.AUTHENTICATOR_FIELD_ACCOUNT_NAME -> stringResource(Res.string.kmp_ui_account_associated_with_the_code)
    else -> stringResource(Res.string.kmp_ui_authenticator_field)
}

private fun authenticatorCardFieldIcon(field: String): ImageVector = when (field) {
    UiCustomizationPreferences.AUTHENTICATOR_FIELD_ISSUER -> MonicaIcons.Field.security
    UiCustomizationPreferences.AUTHENTICATOR_FIELD_ACCOUNT_NAME -> MonicaIcons.Field.account
    else -> MonicaIcons.Field.key
}

@Composable
private fun passwordCardModeLabel(mode: String): String = when (mode) {
    UiCustomizationPreferences.PASSWORD_CARD_TITLE_ONLY -> stringResource(Res.string.kmp_ui_title_only)
    UiCustomizationPreferences.PASSWORD_CARD_TITLE_USERNAME -> stringResource(Res.string.kmp_ui_title_and_username)
    else -> stringResource(Res.string.kmp_ui_show_all)
}

@Composable
private fun clipboardClearSummary(seconds: Int): String = when (seconds) {
    0 -> stringResource(Res.string.kmp_ui_never_clear_automatically)
    in 1..59 -> stringResource(Res.string.kmp_ui_clear_after_value_seconds, seconds)
    else -> if (seconds % 60 == 0) stringResource(Res.string.kmp_ui_clear_in_value_minutes, seconds / 60) else stringResource(Res.string.kmp_ui_clear_after_value_seconds, seconds)
}

@Composable
private fun presetFieldTypeLabel(type: String): String = when (type) {
    PresetCustomFieldPreference.TYPE_TEXT -> stringResource(Res.string.send_type_text)
    PresetCustomFieldPreference.TYPE_PASSWORD -> stringResource(Res.string.global_fill_password)
    PresetCustomFieldPreference.TYPE_NUMBER -> stringResource(Res.string.autofill_generated_password_numbers)
    PresetCustomFieldPreference.TYPE_DATE -> stringResource(Res.string.password_field_customization_type_date)
    PresetCustomFieldPreference.TYPE_URL -> stringResource(Res.string.providers_url)
    PresetCustomFieldPreference.TYPE_EMAIL -> stringResource(Res.string.migration_wallet_email)
    PresetCustomFieldPreference.TYPE_PHONE -> stringResource(Res.string.document_phone_label)
    else -> stringResource(Res.string.send_type_text)
}

private fun nextPresetId(existing: List<PresetCustomFieldPreference>): String {
    val ids = existing.map(PresetCustomFieldPreference::id).toSet()
    var index = 1
    while ("preset-$index" in ids) index += 1
    return "preset-$index"
}

private fun orderedWithMissing(configured: List<String>, supported: List<String>): List<String> = buildList {
    configured.filter(supported::contains).distinct().forEach(::add)
    supported.filterNot(::contains).forEach(::add)
}

private fun enabledFieldsInOrder(order: List<String>, enabled: Set<String>): List<String> = order.filter(enabled::contains)

private fun List<String>.moved(index: Int, delta: Int, firstMovableIndex: Int = 0): List<String> {
    val target = (index + delta).coerceIn(firstMovableIndex, lastIndex)
    if (index !in indices || target == index) return this
    return toMutableList().apply {
        val item = removeAt(index)
        add(target, item)
    }
}

private data class ChoiceDefinition(
    val value: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
)

private val passwordGroupOptions: List<ChoiceDefinition>
    @Composable get() = listOf(
    ChoiceDefinition(
        value = UiCustomizationPreferences.PASSWORD_GROUP_SMART,
        title = stringResource(Res.string.kmp_ui_smart_stacking_notes_website_application_title),
        subtitle = stringResource(Res.string.kmp_ui_automatically_select_the_most_stable_grouping_key_based_on_available_inform),
        icon = MonicaIcons.Navigation.dashboard,
    ),
    ChoiceDefinition(
        value = UiCustomizationPreferences.PASSWORD_GROUP_NOTE,
        title = stringResource(Res.string.group_mode_note),
        subtitle = stringResource(Res.string.kmp_ui_use_the_first_non_blank_line_of_the_note),
        icon = MonicaIcons.Field.notes,
    ),
    ChoiceDefinition(
        value = UiCustomizationPreferences.PASSWORD_GROUP_WEBSITE,
        title = stringResource(Res.string.group_mode_website),
        subtitle = stringResource(Res.string.kmp_ui_website_address_takes_priority),
        icon = MonicaIcons.Field.website,
    ),
    ChoiceDefinition(
        value = UiCustomizationPreferences.PASSWORD_GROUP_APP,
        title = stringResource(Res.string.group_mode_app),
        subtitle = stringResource(Res.string.kmp_ui_use_application_name_or_package_id),
        icon = MonicaIcons.Navigation.home,
    ),
    ChoiceDefinition(
        value = UiCustomizationPreferences.PASSWORD_GROUP_TITLE,
        title = stringResource(Res.string.group_mode_title),
        subtitle = stringResource(Res.string.group_mode_title_desc),
        icon = MonicaIcons.Field.account,
    ),
)

private val unmatchedIconOptions: List<ChoiceDefinition>
    @Composable get() = listOf(
    ChoiceDefinition(
        value = UiCustomizationPreferences.UNMATCHED_DEFAULT_ICON,
        title = stringResource(Res.string.kmp_ui_show_default_icon),
        subtitle = stringResource(Res.string.kmp_ui_use_monica_default_vector_icon_consistent_with_item_type),
        icon = MonicaIcons.Field.key,
    ),
    ChoiceDefinition(
        value = UiCustomizationPreferences.UNMATCHED_INITIAL,
        title = stringResource(Res.string.kmp_ui_display_website_or_title_initials),
        subtitle = stringResource(Res.string.kmp_ui_extract_identifiable_characters_from_website_domain_name_or_title),
        icon = MonicaIcons.Field.account,
    ),
    ChoiceDefinition(
        value = UiCustomizationPreferences.UNMATCHED_HIDE,
        title = stringResource(Res.string.icon_settings_unmatched_strategy_hide),
        subtitle = stringResource(Res.string.kmp_ui_do_not_occupy_card_space_when_no_real_icon_is_matched),
        icon = MonicaIcons.Action.visibilityOff,
    ),
)
