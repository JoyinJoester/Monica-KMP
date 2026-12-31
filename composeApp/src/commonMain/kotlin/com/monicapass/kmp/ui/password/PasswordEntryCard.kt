package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.components.selectionBadgeShape
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected as semanticSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.QrImportPreview
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultOtpType
import com.monicapass.kmp.domain.parseQrImport
import com.monicapass.kmp.domain.vaultOtpRemainingSeconds
import com.monicapass.kmp.providers.passwordWebsitePreview
import com.monicapass.kmp.ui.components.monicaLerp
import com.monicapass.kmp.ui.components.rememberConnectedRowShape
import com.monicapass.kmp.ui.components.vaultRowFeedback
import com.monicapass.kmp.ui.components.vaultSelectionMark
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopItemClickable
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.materialMotionEnabled
import com.monicapass.kmp.ui.secondary.formatAuthenticatorCode
import com.monicapass.kmp.ui.icons.EntryIconContent
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.icons.resolveEntryIcon
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.add_to_favorites
import monica_kmp.composeapp.generated.resources.collapse
import monica_kmp.composeapp.generated.resources.kmp_ui_unnamed
import monica_kmp.composeapp.generated.resources.migration_password_set_cover
import monica_kmp.composeapp.generated.resources.password_card_authenticator_seconds
import monica_kmp.composeapp.generated.resources.remove_from_favorites
import org.jetbrains.compose.resources.stringResource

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
    rowIndex: Int = 0,
    rowCount: Int = 1,
    reduceAnimations: Boolean = false,
    stackProgress: Float = 0f,
    onToggleStackBadge: (() -> Unit)? = null,
    authenticatorData: VaultAuthenticatorData? = if (authenticatorCode != null) entry.cardAuthenticator(null) else null,
) {
    val showAuthenticator = customization.passwordCardShowAuthenticator && !authenticatorCode.isNullOrBlank()
    val visibleFields = visiblePasswordCardFields(customization, showAuthenticator)
    val website = remember(entry) { passwordWebsitePreview(entry.allWebsites.firstOrNull().orEmpty()) }
    val matched = remember(entry) {
        resolveEntryIcon(entry.customIconType, entry.customIconValue, website,
            entry.title, entry.appPackageName).matched
    }
    val resolvedFields = visibleFields.mapNotNull { field ->
        val resolved = when (field) {
            UiCustomizationPreferences.PASSWORD_FIELD_USERNAME ->
                MonicaIcons.Field.account to maskCardNumbersInPasswordPreview(entry.username)
            UiCustomizationPreferences.PASSWORD_FIELD_WEBSITE ->
                MonicaIcons.Field.website to maskCardNumbersInPasswordPreview(website)
            "APP_NAME" ->
                MonicaIcons.Action.grid to maskCardNumbersInPasswordPreview(entry.appName.ifBlank { entry.appPackageName })
            "NOTE_PREVIEW" ->
                MonicaIcons.Field.notes to maskPasswordNotePreview(entry.notes)
            "UPDATED_AT" ->
                MonicaIcons.Action.history to passwordTimestampLabel(entry.updatedAtEpochMillis, dateOnly = true)
            else -> null
        }
        resolved?.takeIf { it.second.isNotBlank() }
    }
    PasswordResultRow(
        title = entry.title,
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        rowIndex = rowIndex,
        rowCount = rowCount,
        expandedGroup = expandedGroup,
        selectionMode = selectionMode,
        reduceAnimations = reduceAnimations,
        onLongClick = onLongClick,
        onDoubleClick = onDoubleClick,
        onModifiedClick = onModifiedClick,
        stackCount = stackCount,
        stackProgress = stackProgress,
        onToggleStackBadge = onToggleStackBadge,
        showIcon = shouldShowPasswordPageCardIcon(customization, matched),
        icon = {
            EntryIconContent(
                entry.customIconType, entry.customIconValue, website,
                entry.title, entry.appPackageName,
                defaultIcon = when (entry.customIconType) {
                    VaultEntry.ICON_TYPE_FAVICON -> MonicaIcons.Field.website
                    VaultEntry.ICON_TYPE_UPLOADED -> MonicaIcons.Action.image
                    VaultEntry.ICON_TYPE_SIMPLE -> MonicaIcons.Navigation.passwords
                    else -> MonicaIcons.Field.key
                },
                size = if (isDesktopUi) 22.dp else 24.dp,
                initialWhenUnmatched = customization.unmatchedIconHandlingStrategy == UiCustomizationPreferences.UNMATCHED_INITIAL,
            )
        },
        trailing = { emphasized ->
            if (selectionMode) {
                Checkbox(checked = selected, onCheckedChange = { onClick() })
            } else {
                if (onToggleGroupCover != null) PasswordCoverButton(entry.isGroupCover, onToggleGroupCover)
                PasswordFavoriteButton(entry.isFavorite, emphasized, onToggleFavorite)
            }
        },
    ) {
        resolvedFields.forEachIndexed { index, (icon, value) ->
            PasswordCardField(icon, value, prominent = index == 0)
        }
        if (showAuthenticator) {
            PasswordOtpPill(checkNotNull(authenticatorCode), authenticatorData, nowSeconds)
        }
    }
}

/** Shared layout for local credentials, external logins and aggregate search results. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PasswordResultRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    showIcon: Boolean,
    icon: @Composable () -> Unit,
    trailing: @Composable (emphasized: Boolean) -> Unit,
    modifier: Modifier = Modifier,
    rowIndex: Int = 0,
    rowCount: Int = 1,
    expandedGroup: Boolean = false,
    selectionMode: Boolean = false,
    reduceAnimations: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onDoubleClick: (() -> Unit)? = null,
    onModifiedClick: ((Boolean, Boolean) -> Unit)? = null,
    stackCount: Int = 1,
    stackProgress: Float = 0f,
    onToggleStackBadge: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val desktop = isDesktopUi
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    val emphasized = hovered || focused || selected
    val colors = MaterialTheme.colorScheme
    val motion = materialMotionEnabled() && !reduceAnimations
    val shape = rememberConnectedRowShape(
        rowIndex, rowCount, interactions, selected,
        outerRadius = if (expandedGroup) 16.dp else if (desktop) 18.dp else 22.dp,
        innerRadius = 5.dp, pressedRadius = 11.dp, selectedRadius = 16.dp,
        reduceAnimations = reduceAnimations,
    )
    val background by animateColorAsState(
        targetValue = when {
            selected -> colors.secondaryContainer
            hovered || focused -> colors.surfaceContainerHighest
            expandedGroup || !desktop -> colors.surfaceContainer
            else -> colors.surfaceContainerLow
        },
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "passwordRowColor",
    )
    val row: @Composable (Boolean) -> Unit = { actionsBelow ->
        Row(
            modifier = Modifier.fillMaxWidth().vaultSelectionMark(selected).heightIn(min = 64.dp)
                .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showIcon) {
                val cover = stackCount > 1 && !expandedGroup
                val checked = selected && selectionMode
                val scale by animateFloatAsState(
                    targetValue = if (hovered || checked) 1.04f else 1f,
                    animationSpec = if (motion) MaterialTheme.motionScheme.fastSpatialSpec() else snap(),
                    label = "passwordAvatarScale",
                )
                val iconShape = when {
                    desktop -> selectionBadgeShape(selected || focused, grouped = cover)
                    selected -> MaterialShapes.Cookie9Sided.toShape()
                    cover -> MaterialShapes.Clover4Leaf.toShape()
                    else -> RoundedCornerShape(14.dp)
                }
                val tint = when {
                    checked -> colors.primary
                    cover && !selected -> colors.tertiaryContainer
                    else -> colors.primaryContainer
                }
                Surface(
                    Modifier.size(if (desktop) 40.dp else 44.dp).graphicsLayer { scaleX = scale; scaleY = scale },
                    shape = iconShape, color = tint,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (checked) Icon(MonicaIcons.Action.check, null, Modifier.size(22.dp)) else icon()
                    }
                }
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        maskCardNumbersInPasswordPreview(title).ifBlank { stringResource(Res.string.kmp_ui_unnamed) },
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = if (LocalDensity.current.fontScale > 1.2f) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (stackCount > 1 && !actionsBelow) PasswordStackBadge(stackCount, stackProgress, onToggleStackBadge)
                }
                content()
                if (actionsBelow) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (stackCount > 1) PasswordStackBadge(stackCount, stackProgress, onToggleStackBadge)
                        Spacer(Modifier.weight(1f))
                        trailing(emphasized)
                    }
                }
            }
            if (!actionsBelow) {
                Spacer(Modifier.width(4.dp))
                trailing(emphasized)
            }
        }
    }
    Surface(
        modifier = modifier.fillMaxWidth().semantics { semanticSelected = selected }
            .vaultRowFeedback(interactions)
            .desktopItemClickable(onClick, onLongClick, onDoubleClick, onModifiedClick,
                desktopInteractionSource = interactions),
        shape = shape,
        color = background,
        contentColor = if (selected) colors.onSecondaryContainer else colors.onSurface,
        border = if (focused) BorderStroke(2.dp, colors.primary) else null,
    ) {
        if (expandedGroup || stackCount > 1) {
            BoxWithConstraints {
                row(maxWidth < 200.dp + 96.dp * LocalDensity.current.fontScale)
            }
        } else row(false)
    }
}

@Composable
internal fun PasswordCardField(icon: ImageVector, value: String, prominent: Boolean) {
    val colors = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(14.dp), tint = if (prominent) colors.primary else colors.onSurfaceVariant)
        Text(value, style = if (prominent) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun PasswordOtpPill(code: String, otp: VaultAuthenticatorData?, nowSeconds: Long) {
    val colors = MaterialTheme.colorScheme
    val timed = otp?.takeUnless { it.otpType == VaultOtpType.HOTP }
    val remaining = timed?.let { vaultOtpRemainingSeconds(it, nowSeconds) }
    val urgent = remaining != null && remaining <= 5
    val ink = if (urgent) colors.onErrorContainer else colors.onPrimaryContainer
    Surface(
        modifier = Modifier.padding(top = 2.dp),
        shape = RoundedCornerShape(10.dp),
        color = if (urgent) colors.errorContainer else colors.primaryContainer,
        contentColor = ink,
    ) {
        Column(Modifier.width(IntrinsicSize.Max)) {
            FlowRow(Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                Text(formatAuthenticatorCode(code), style = MaterialTheme.typography.labelLarge,
                    fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                if (remaining != null) {
                    Text(stringResource(Res.string.password_card_authenticator_seconds, remaining),
                        style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
                }
            }
            if (remaining != null) {
                LinearProgressIndicator(
                    progress = { (remaining.toFloat() / timed.period.coerceAtLeast(1)).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = ink, trackColor = ink.copy(alpha = .14f),
                )
            }
        }
    }
}

@Composable
private fun PasswordStackBadge(count: Int, progress: Float, collapse: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(Res.string.collapse)
    val click = if (collapse == null) Modifier else Modifier.clickable(
        role = Role.Button, onClickLabel = label, onClick = collapse,
    )
    Surface(Modifier.clip(CircleShape).then(click), shape = CircleShape, color = colors.tertiaryContainer) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(count.toString(), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Icon(MonicaIcons.Action.expandLess, null, Modifier.size(16.dp).graphicsLayer {
                rotationZ = monicaLerp(180f, 0f, progress.coerceIn(0f, 1f))
            })
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PasswordFavoriteButton(favorite: Boolean, emphasized: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(if (favorite) Res.string.remove_from_favorites else Res.string.add_to_favorites)
    DesktopTooltip(label) {
        IconButton(onClick, Modifier.size(if (isDesktopUi) 38.dp else 48.dp)) {
            val backing = if (favorite) Modifier.background(colors.primaryContainer, MaterialShapes.SoftBurst.toShape()) else Modifier
            Box(Modifier.size(32.dp).then(backing), contentAlignment = Alignment.Center) {
                Icon(if (favorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                    label, Modifier.size(if (isDesktopUi) 18.dp else 22.dp), tint = when {
                        favorite -> colors.onPrimaryContainer
                        emphasized || !isDesktopUi -> colors.onSurfaceVariant
                        else -> colors.onSurfaceVariant.copy(alpha = .58f)
                    })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PasswordCoverButton(cover: Boolean, onClick: () -> Unit) {
    val label = stringResource(Res.string.migration_password_set_cover)
    val colors = MaterialTheme.colorScheme
    DesktopTooltip(label) {
        IconButton(onClick, Modifier.size(if (isDesktopUi) 36.dp else 48.dp)) {
            val backing = if (cover) Modifier.background(colors.tertiaryContainer, MaterialShapes.Clover4Leaf.toShape()) else Modifier
            Box(Modifier.size(30.dp).then(backing), contentAlignment = Alignment.Center) {
                Icon(if (cover) MonicaIcons.Action.check else MonicaIcons.Action.image,
                    label, Modifier.size(18.dp), tint = if (cover) colors.onTertiaryContainer else colors.tertiary)
            }
        }
    }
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
