package com.monicapass.kmp.ui.navigation

import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.isDesktopUi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun PasswordAddButton(
    state: VaultAppState,
    onAddPassword: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val customization = state.uiCustomizationPreferences
    val addButtonConfig = passwordAddButtonConfig(customization)
    val actions = addButtonConfig.actions
    val useExpandableMenu = addButtonConfig.useExpandableMenu

    Box(modifier) {
        val colors = MaterialTheme.colorScheme
        FloatingActionButton(
            onClick = { if (useExpandableMenu) expanded = true else onAddPassword() },
            shape = if (isDesktopUi) RoundedCornerShape(18.dp) else FloatingActionButtonDefaults.shape,
            containerColor = if (isDesktopUi) colors.primaryContainer else FloatingActionButtonDefaults.containerColor,
            contentColor = if (isDesktopUi) colors.onPrimaryContainer else MaterialTheme.colorScheme.onPrimaryContainer,
            elevation = if (isDesktopUi) FloatingActionButtonDefaults.elevation(defaultElevation = 3.dp, hoveredElevation = 5.dp) else FloatingActionButtonDefaults.elevation(),
        ) {
            Icon(MonicaIcons.Action.add, contentDescription = stringResource(if (useExpandableMenu) Res.string.add else Res.string.add_password))
        }
        MonicaDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            actions.forEach { action ->
                MonicaDropdownMenuItem(
                    text = {
                        Text(
                            when (action) {
                                UiCustomizationPreferences.ADD_ACTION_BANK_CARD -> stringResource(Res.string.bank_card_default_title)
                                UiCustomizationPreferences.ADD_ACTION_NOTE -> stringResource(Res.string.nav_notes)
                                UiCustomizationPreferences.ADD_ACTION_AUTHENTICATOR -> stringResource(Res.string.nav_authenticator)
                                else -> stringResource(Res.string.password)
                            },
                        )
                    },
                    leadingIcon = {
                        Icon(
                            when (action) {
                                UiCustomizationPreferences.ADD_ACTION_BANK_CARD -> MonicaIcons.Navigation.wallet
                                UiCustomizationPreferences.ADD_ACTION_NOTE -> MonicaIcons.Navigation.notes
                                UiCustomizationPreferences.ADD_ACTION_AUTHENTICATOR -> MonicaIcons.Navigation.authenticator
                                else -> MonicaIcons.Navigation.passwords
                            },
                            contentDescription = null,
                        )
                    },
                    onClick = {
                        expanded = false
                        when (action) {
                            UiCustomizationPreferences.ADD_ACTION_BANK_CARD -> {
                                state.selectDestination(VaultDestination.WALLET)
                                state.openSecondaryEditor(null)
                            }
                            UiCustomizationPreferences.ADD_ACTION_NOTE -> {
                                state.selectDestination(VaultDestination.NOTES)
                                state.openSecondaryEditor(null)
                            }
                            UiCustomizationPreferences.ADD_ACTION_AUTHENTICATOR -> {
                                state.selectDestination(VaultDestination.AUTHENTICATOR)
                                state.openSecondaryEditor(null)
                            }
                            else -> onAddPassword()
                        }
                    })
            }
        }
    }
}

internal data class PasswordAddButtonConfig(
    val actions: List<String>,
    val useExpandableMenu: Boolean,
)

internal fun passwordAddButtonConfig(customization: UiCustomizationPreferences): PasswordAddButtonConfig {
    val visibleActions = customization.passwordPageVisibleContentTypes.mapNotNullTo(linkedSetOf()) { contentType ->
        when (contentType) {
            UiCustomizationPreferences.PASSWORD_CONTENT_PASSWORD -> UiCustomizationPreferences.ADD_ACTION_PASSWORD
            UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET -> UiCustomizationPreferences.ADD_ACTION_BANK_CARD
            UiCustomizationPreferences.PASSWORD_CONTENT_NOTE -> UiCustomizationPreferences.ADD_ACTION_NOTE
            UiCustomizationPreferences.PASSWORD_CONTENT_AUTHENTICATOR ->
                UiCustomizationPreferences.ADD_ACTION_AUTHENTICATOR
            else -> null
        }
    }
    val enabledActions = customization.addButtonMenuEnabledActions.toSet()
    val actions = customization.addButtonMenuOrder.filter { it in visibleActions && it in enabledActions }
    return PasswordAddButtonConfig(
        actions = actions,
        useExpandableMenu = customization.addButtonBehaviorMode ==
            UiCustomizationPreferences.ADD_BUTTON_EXPANDABLE_MENU && actions.isNotEmpty(),
    )
}

