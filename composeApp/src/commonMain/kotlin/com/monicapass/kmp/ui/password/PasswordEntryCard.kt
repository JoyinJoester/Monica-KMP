package com.monicapass.kmp.ui.password

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.ui.icons.MonicaIcons

@Composable
fun PasswordEntryCard(
    entry: VaultEntry,
    selected: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    modifier: Modifier = Modifier,
    customization: UiCustomizationPreferences = UiCustomizationPreferences(),
    authenticatorCode: String? = null,
    stackCount: Int = 1,
) {
    val showAuthenticator = customization.passwordCardShowAuthenticator && !authenticatorCode.isNullOrBlank()
    val visibleFields = visiblePasswordCardFields(customization, showAuthenticator)
    val hasSourceIcon = entry.customIconType != VaultEntry.ICON_TYPE_NONE &&
        !entry.customIconValue.isNullOrBlank()
    val showIcon = shouldShowPasswordPageCardIcon(customization, hasSourceIcon)
    val shape = RoundedCornerShape(16.dp)
    Card(
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp, pressedElevation = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showIcon) {
                PasswordCardIcon(entry, customization)
                Spacer(Modifier.width(16.dp))
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = entry.title.ifBlank { "未命名" },
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (stackCount > 1) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) {
                            Text(
                                text = stackCount.toString(),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
                visibleFields.forEach { field ->
                    when (field) {
                        UiCustomizationPreferences.PASSWORD_FIELD_USERNAME -> PasswordCardField(
                            icon = MonicaIcons.Field.account,
                            value = entry.username,
                        )
                        UiCustomizationPreferences.PASSWORD_FIELD_WEBSITE -> PasswordCardField(
                            icon = MonicaIcons.Field.website,
                            value = entry.allWebsites.firstOrNull().orEmpty(),
                        )
                    }
                }
                if (showAuthenticator) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            MonicaIcons.Field.security,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = formatCardAuthenticatorCode(checkNotNull(authenticatorCode)),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            IconButton(onClick = onToggleFavorite, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = if (entry.isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                    contentDescription = if (entry.isFavorite) "取消收藏" else "收藏",
                    tint = if (entry.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PasswordCardIcon(entry: VaultEntry, customization: UiCustomizationPreferences) {
    val initial = entry.allWebsites.firstOrNull()
        ?.substringAfter("://")
        ?.removePrefix("www.")
        ?.firstOrNull(Char::isLetterOrDigit)
        ?: entry.title.firstOrNull(Char::isLetterOrDigit)
    val hasSourceIcon = entry.customIconType != VaultEntry.ICON_TYPE_NONE &&
        !entry.customIconValue.isNullOrBlank()
    Surface(
        modifier = Modifier.size(40.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (!hasSourceIcon &&
                customization.unmatchedIconHandlingStrategy == UiCustomizationPreferences.UNMATCHED_INITIAL &&
                initial != null
            ) {
                Text(initial.uppercaseChar().toString(), fontWeight = FontWeight.Bold)
            } else {
                Icon(
                    imageVector = when (entry.customIconType) {
                        VaultEntry.ICON_TYPE_FAVICON -> MonicaIcons.Field.website
                        VaultEntry.ICON_TYPE_UPLOADED -> MonicaIcons.Action.image
                        VaultEntry.ICON_TYPE_SIMPLE -> MonicaIcons.Navigation.passwords
                        else -> MonicaIcons.Field.key
                    },
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun PasswordCardField(icon: androidx.compose.ui.graphics.vector.ImageVector, value: String) {
    if (value.isBlank()) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun formatCardAuthenticatorCode(code: String): String {
    val split = (code.length / 2).coerceAtLeast(1)
    return code.chunked(split).joinToString(" ")
}

internal fun visiblePasswordCardFields(
    customization: UiCustomizationPreferences,
    hasAuthenticator: Boolean,
): List<String> = if (hasAuthenticator && customization.passwordCardHideOtherContentWhenAuthenticator) {
    emptyList()
} else {
    customization.passwordCardDisplayFields
}

internal fun shouldShowPasswordPageCardIcon(
    customization: UiCustomizationPreferences,
    hasSourceIcon: Boolean,
): Boolean = customization.iconCardsEnabled &&
    customization.passwordPageIconEnabled &&
    (hasSourceIcon || customization.unmatchedIconHandlingStrategy != UiCustomizationPreferences.UNMATCHED_HIDE)
