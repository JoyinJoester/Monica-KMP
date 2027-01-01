package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.presentation.VaultColorScheme
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun autoLockLabel(seconds: Int): String = when (seconds) {
    60 -> stringResource(Res.string.auto_lock_1_minute)
    300 -> stringResource(Res.string.auto_lock_5_minutes)
    900 -> stringResource(Res.string.auto_lock_15_minutes)
    else -> stringResource(Res.string.settings_security_duration_seconds, seconds)
}

@Composable
internal fun clipboardClearLabel(seconds: Int): String = when (seconds) {
    0 -> stringResource(Res.string.clipboard_auto_clear_never)
    else -> stringResource(Res.string.clipboard_auto_clear_seconds, seconds)
}

@Composable
internal fun NavigationPreferenceRow(
    destination: VaultDestination,
    label: String,
    enabled: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(36.dp),
                shape = RoundedCornerShape(11.dp),
                color = if (enabled) colors.primaryContainer else colors.surfaceContainerHigh,
                contentColor = if (enabled) colors.onPrimaryContainer else colors.onSurfaceVariant,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        settingsDestinationIcon(destination),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(destination.name, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            Switch(
                checked = enabled,
                onCheckedChange = onCheckedChange,
                enabled = enabled || destination != VaultDestination.SETTINGS,
            )
            DesktopTooltip(stringResource(Res.string.move_up)) {
                IconButton(onClick = onMoveUp, enabled = enabled && canMoveUp) {
                    Icon(MonicaIcons.Action.expandLess, contentDescription = stringResource(Res.string.move_up))
                }
            }
            DesktopTooltip(stringResource(Res.string.move_down)) {
                IconButton(onClick = onMoveDown, enabled = enabled && canMoveDown) {
                    Icon(MonicaIcons.Action.expandMore, contentDescription = stringResource(Res.string.move_down))
                }
            }
        }
    }
}

internal fun settingsDestinationIcon(destination: VaultDestination): ImageVector =
    com.monicapass.kmp.ui.navigation.destinationIcon(destination)

@Composable
internal fun destinationLabel(destination: VaultDestination): String = when (destination) {
    VaultDestination.VAULT_V2 -> stringResource(Res.string.nav_v2_vault_short)
    VaultDestination.PASSWORDS -> stringResource(Res.string.nav_passwords)
    VaultDestination.AUTHENTICATOR -> stringResource(Res.string.nav_authenticator)
    VaultDestination.PASSKEY -> stringResource(Res.string.nav_passkey)
    VaultDestination.NOTES -> stringResource(Res.string.nav_notes)
    VaultDestination.SEND -> stringResource(Res.string.nav_v2_send)
    VaultDestination.WALLET -> stringResource(Res.string.nav_card_wallet)
    VaultDestination.GENERATOR -> stringResource(Res.string.nav_generator)
    VaultDestination.STEAM -> stringResource(Res.string.nav_steam)
    VaultDestination.SETTINGS -> stringResource(Res.string.nav_settings)
}

@Composable
internal fun colorSchemeLabel(scheme: VaultColorScheme): String = when (scheme) {
    VaultColorScheme.DEFAULT -> stringResource(Res.string.color_scheme_default)
    VaultColorScheme.OCEAN_BLUE -> stringResource(Res.string.ocean_blue_scheme)
    VaultColorScheme.SUNSET_ORANGE -> stringResource(Res.string.sunset_orange_scheme)
    VaultColorScheme.FOREST_GREEN -> stringResource(Res.string.forest_green_scheme)
    VaultColorScheme.TECH_PURPLE -> stringResource(Res.string.tech_purple_scheme)
    VaultColorScheme.BLACK_MAMBA -> stringResource(Res.string.black_mamba_scheme)
    VaultColorScheme.GREY_STYLE -> stringResource(Res.string.grey_style_scheme)
    VaultColorScheme.WATER_LILIES -> stringResource(Res.string.water_lilies_scheme)
    VaultColorScheme.IMPRESSION_SUNRISE -> stringResource(Res.string.impression_sunrise_scheme)
    VaultColorScheme.JAPANESE_BRIDGE -> stringResource(Res.string.japanese_bridge_scheme)
    VaultColorScheme.HAYSTACKS -> stringResource(Res.string.haystacks_scheme)
    VaultColorScheme.ROUEN_CATHEDRAL -> stringResource(Res.string.rouen_cathedral_scheme)
    VaultColorScheme.PARLIAMENT_FOG -> stringResource(Res.string.parliament_fog_scheme)
    VaultColorScheme.CATPPUCCIN_LATTE -> stringResource(Res.string.catppuccin_latte_scheme)
    VaultColorScheme.CATPPUCCIN_FRAPPE -> stringResource(Res.string.catppuccin_frappe_scheme)
    VaultColorScheme.CATPPUCCIN_MACCHIATO -> stringResource(Res.string.catppuccin_macchiato_scheme)
    VaultColorScheme.CATPPUCCIN_MOCHA -> stringResource(Res.string.catppuccin_mocha_scheme)
    VaultColorScheme.CUSTOM -> stringResource(Res.string.color_scheme_custom)
}
