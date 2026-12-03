package com.monicapass.kmp.ui.navigation

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopPointerHand
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.monicaFastSpatialSpec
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
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val fabRadius by animateDpAsState(
        targetValue = when {
            expanded -> 28.dp
            pressed -> 24.dp
            else -> 18.dp
        },
        animationSpec = monicaFastSpatialSpec(),
        label = "fab_corner_radius",
    )
    val iconRotation by animateFloatAsState(
        targetValue = if (useExpandableMenu && expanded) 45f else 0f,
        animationSpec = monicaFastSpatialSpec(),
        label = "fab_icon_rotation",
    )
    val actionLabel = stringResource(if (useExpandableMenu) Res.string.add else Res.string.add_password)

    Box(modifier) {
        DesktopTooltip(actionLabel) {
            FloatingActionButton(
                onClick = { if (useExpandableMenu) expanded = !expanded else onAddPassword() },
                modifier = Modifier.desktopPointerHand(),
                shape = RoundedCornerShape(fabRadius),
                containerColor = if (expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
                contentColor = if (expanded) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer,
                elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 3.dp, hoveredElevation = 5.dp),
                interactionSource = interactions,
            ) {
                Icon(MonicaIcons.Action.add, contentDescription = actionLabel, modifier = Modifier.graphicsLayer { rotationZ = iconRotation })
            }
        }
        MonicaDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            actions.forEach { action ->
                MonicaDropdownMenuItem(
                    text = {
                        Text(when (action) {
                            UiCustomizationPreferences.ADD_ACTION_BANK_CARD -> stringResource(Res.string.bank_card_default_title)
                            UiCustomizationPreferences.ADD_ACTION_NOTE -> stringResource(Res.string.nav_notes)
                            UiCustomizationPreferences.ADD_ACTION_AUTHENTICATOR -> stringResource(Res.string.nav_authenticator)
                            else -> stringResource(Res.string.password)
                        })
                    },
                    leadingIcon = {
                        Icon(when (action) {
                            UiCustomizationPreferences.ADD_ACTION_BANK_CARD -> MonicaIcons.Navigation.wallet
                            UiCustomizationPreferences.ADD_ACTION_NOTE -> MonicaIcons.Navigation.notes
                            UiCustomizationPreferences.ADD_ACTION_AUTHENTICATOR -> MonicaIcons.Navigation.authenticator
                            else -> MonicaIcons.Navigation.passwords
                        }, contentDescription = null)
                    },
                    onClick = {
                        expanded = false
                        when (action) {
                            UiCustomizationPreferences.ADD_ACTION_BANK_CARD -> { state.selectDestination(VaultDestination.WALLET); state.openSecondaryEditor(null) }
                            UiCustomizationPreferences.ADD_ACTION_NOTE -> { state.selectDestination(VaultDestination.NOTES); state.openSecondaryEditor(null) }
                            UiCustomizationPreferences.ADD_ACTION_AUTHENTICATOR -> { state.selectDestination(VaultDestination.AUTHENTICATOR); state.openSecondaryEditor(null) }
                            else -> onAddPassword()
                        }
                    },
                )
            }
        }
    }
}

internal data class PasswordAddButtonConfig(val actions: List<String>, val useExpandableMenu: Boolean)

internal fun passwordAddButtonConfig(customization: UiCustomizationPreferences): PasswordAddButtonConfig {
    val visibleActions = customization.passwordPageVisibleContentTypes.mapNotNullTo(linkedSetOf()) { contentType ->
        when (contentType) {
            UiCustomizationPreferences.PASSWORD_CONTENT_PASSWORD -> UiCustomizationPreferences.ADD_ACTION_PASSWORD
            UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET -> UiCustomizationPreferences.ADD_ACTION_BANK_CARD
            UiCustomizationPreferences.PASSWORD_CONTENT_NOTE -> UiCustomizationPreferences.ADD_ACTION_NOTE
            UiCustomizationPreferences.PASSWORD_CONTENT_AUTHENTICATOR -> UiCustomizationPreferences.ADD_ACTION_AUTHENTICATOR
            else -> null
        }
    }
    val enabledActions = customization.addButtonMenuEnabledActions.toSet()
    val actions = customization.addButtonMenuOrder.filter { it in visibleActions && it in enabledActions }
    return PasswordAddButtonConfig(
        actions = actions,
        useExpandableMenu = customization.addButtonBehaviorMode == UiCustomizationPreferences.ADD_BUTTON_EXPANDABLE_MENU && actions.isNotEmpty(),
    )
}
