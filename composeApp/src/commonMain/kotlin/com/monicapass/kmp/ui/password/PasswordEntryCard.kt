package com.monicapass.kmp.ui.password

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.monicapass.kmp.platform.decodeImageBitmap
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.icons.EntryIconContent
import com.monicapass.kmp.ui.icons.resolveEntryIcon
import com.monicapass.kmp.ui.desktop.desktopItemClickable
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.components.vaultRowColor
import com.monicapass.kmp.ui.components.vaultRowShape
import com.monicapass.kmp.ui.components.vaultSelectionMark

@OptIn(ExperimentalFoundationApi::class)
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
    onLongClick: () -> Unit = {},
    selectionMode: Boolean = false,
    expandedGroup: Boolean = false,
    nowSeconds: Long = System.currentTimeMillis() / 1_000,
    onToggleGroupCover: (() -> Unit)? = null,
    onDoubleClick: (() -> Unit)? = null,
    onModifiedClick: ((Boolean, Boolean) -> Unit)? = null,
) {
    val showAuthenticator = customization.passwordCardShowAuthenticator && !authenticatorCode.isNullOrBlank()
    val visibleFields = visiblePasswordCardFields(customization, showAuthenticator)
    val hasSourceIcon = resolveEntryIcon(entry.customIconType, entry.customIconValue, entry.allWebsites.firstOrNull().orEmpty(), entry.title, entry.appPackageName).matched
    val showIcon = shouldShowPasswordPageCardIcon(customization, hasSourceIcon)
    val shape = if (isDesktopUi && !expandedGroup) vaultRowShape(selected) else RoundedCornerShape(if (expandedGroup) 14.dp else 18.dp)
    val hoverSource = remember { MutableInteractionSource() }
    val hovered by hoverSource.collectIsHoveredAsState()
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = modifier.fillMaxWidth().hoverable(hoverSource).desktopItemClickable(onClick = onClick, onLongClick = onLongClick,
            onDoubleClick = onDoubleClick, onModifiedClick = onModifiedClick),
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = if (isDesktopUi) vaultRowColor(selected, hovered) else if (selected) {
                colors.primaryContainer
            } else {
                colors.surfaceContainer
            },
        ),
        elevation = if (isDesktopUi) CardDefaults.cardElevation(0.dp) else CardDefaults.cardElevation(defaultElevation = 3.dp, pressedElevation = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().then(if (isDesktopUi)
                Modifier.vaultSelectionMark(selected).padding(start = 16.dp, end = 10.dp, top = 11.dp, bottom = 11.dp)
                else Modifier.padding(if (expandedGroup) 10.dp else 20.dp)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showIcon) {
                PasswordCardIcon(entry, customization, selected = isDesktopUi && selected)
                Spacer(Modifier.width(14.dp))
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(if (isDesktopUi) 3.dp else 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = entry.title.ifBlank { stringResource(Res.string.kmp_ui_unnamed) },
                        modifier = Modifier.weight(1f),
                        style = if (isDesktopUi) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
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
                            value = maskCardNumbersInPasswordPreview(entry.username),
                        )
                        UiCustomizationPreferences.PASSWORD_FIELD_WEBSITE -> PasswordCardField(
                            icon = MonicaIcons.Field.website, value = entry.allWebsites.firstOrNull().orEmpty(),
                        )
                        "APP_NAME" -> PasswordCardField(MonicaIcons.Action.grid, entry.appName.ifBlank { entry.appPackageName })
                        "NOTE_PREVIEW" -> PasswordCardField(MonicaIcons.Field.notes, maskPasswordNotePreview(entry.notes))
                        "UPDATED_AT" -> PasswordCardField(MonicaIcons.Action.history, passwordTimestampLabel(entry.updatedAtEpochMillis, dateOnly = true))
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
            if (onToggleGroupCover != null && !selectionMode) IconButton(onClick = onToggleGroupCover, modifier = Modifier.size(36.dp)) {
                Icon(if (entry.isGroupCover) MonicaIcons.Action.check else MonicaIcons.Action.image,
                    stringResource(Res.string.migration_password_set_cover), tint = MaterialTheme.colorScheme.tertiary)
            }
            if (selectionMode) Checkbox(checked = selected, onCheckedChange = { onClick() })
            else IconButton(onClick = onToggleFavorite, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = if (entry.isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                    contentDescription = stringResource(if (entry.isFavorite) Res.string.remove_from_favorites else Res.string.add_to_favorites),
                    tint = if (entry.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (showAuthenticator) {
            val otp = remember(entry.authenticatorKey) { parsePasswordCardAuthenticator(entry.authenticatorKey) }
            if (otp != null && otp.otpType != VaultOtpType.HOTP) {
                LinearProgressIndicator(
                    progress = { vaultOtpRemainingSeconds(otp, nowSeconds).toFloat() / otp.period.coerceAtLeast(1) },
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                    trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                )
            }
        }
    }
}

@Composable
internal fun PasswordCardIcon(entry: VaultEntry, customization: UiCustomizationPreferences, selected: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val containerColor = if (isDesktopUi && !selected) colors.surfaceContainerHigh else colors.primaryContainer
    val contentColor = if (isDesktopUi && !selected) colors.primary else colors.onPrimaryContainer
    Surface(modifier = Modifier.size(40.dp), shape = RoundedCornerShape(12.dp),
        color = containerColor, contentColor = contentColor) {
        Box(contentAlignment = Alignment.Center) {
            EntryIconContent(entry.customIconType, entry.customIconValue, entry.allWebsites.firstOrNull().orEmpty(), entry.title, entry.appPackageName,
                defaultIcon = when (entry.customIconType) {
                    VaultEntry.ICON_TYPE_FAVICON -> MonicaIcons.Field.website
                    VaultEntry.ICON_TYPE_UPLOADED -> MonicaIcons.Action.image
                    VaultEntry.ICON_TYPE_SIMPLE -> MonicaIcons.Navigation.passwords
                    else -> MonicaIcons.Field.key
                },
                size = 26.dp, initialWhenUnmatched = customization.unmatchedIconHandlingStrategy == UiCustomizationPreferences.UNMATCHED_INITIAL)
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
            style = if (isDesktopUi) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyLarge,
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

internal fun parsePasswordCardAuthenticator(secret: String): VaultAuthenticatorData? = runCatching {
    if (secret.isBlank()) null
    else if (secret.startsWith("otpauth://", ignoreCase = true))
        (parseQrImport(secret, { "password-card" }, 0) as QrImportPreview.Authenticator).item.authenticator
    else VaultAuthenticatorData(secret = secret)
}.getOrNull()

private val cardNumberInPasswordPreview = Regex("(?<![0-9])[0-9](?:[\\p{Zs}\\t-]*[0-9]){11,}(?![0-9])")
internal fun maskCardNumbersInPasswordPreview(value: String): String = cardNumberInPasswordPreview.replace(value) { match ->
    "•••• ${match.value.filter(Char::isDigit).takeLast(4)}"
}

internal fun maskPasswordNotePreview(value: String): String {
    val line = value.lineSequence().firstOrNull(String::isNotBlank)?.trim() ?: return ""
    val characters = mutableListOf<String>()
    var index = 0
    while (index < line.length) {
        val count = if (line[index].isHighSurrogate() && index + 1 < line.length && line[index + 1].isLowSurrogate()) 2 else 1
        characters += line.substring(index, index + count)
        index += count
    }
    return if (characters.size <= 4) "••••••" else characters.take(2).joinToString("") + "••••••" + characters.takeLast(2).joinToString("")
}
