package com.monicapass.kmp.ui.password

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.ui.components.ExpressiveEmblem
import com.monicapass.kmp.ui.components.ExpressiveShapeTokens
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopItemClickable
import com.monicapass.kmp.ui.desktop.desktopPointerHand
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.EntryIconContent
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.icons.resolveEntryIcon
import com.monicapass.kmp.ui.monicaFastEffectsSpec
import com.monicapass.kmp.ui.monicaFastSpatialSpec
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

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
    val cardInteractions = remember { MutableInteractionSource() }
    val hovered by cardInteractions.collectIsHoveredAsState()
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    var copiedField by remember(entry.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(copiedField) { if (copiedField != null) { delay(1_400); copiedField = null } }
    val colors = MaterialTheme.colorScheme
    val containerColor by animateColorAsState(
        when {
            selected -> colors.primaryContainer
            isDesktopUi && hovered -> colors.surfaceContainerHigh
            expandedGroup -> colors.surfaceContainer
            else -> colors.surfaceContainerLow
        },
        monicaFastEffectsSpec(), label = "password_card_bg",
    )
    val borderColor by animateColorAsState(
        when {
            selected -> colors.primary.copy(alpha = 0.45f)
            isDesktopUi && hovered -> colors.outlineVariant.copy(alpha = 0.72f)
            else -> colors.outlineVariant.copy(alpha = 0.22f)
        },
        monicaFastEffectsSpec(), label = "password_card_border",
    )
    val cornerRadius by animateDpAsState(
        when { expandedGroup -> 14.dp; selected -> 22.dp; else -> 18.dp },
        monicaFastSpatialSpec(), label = "password_card_radius",
    )
    val effectsSpec = monicaFastEffectsSpec<Float>()
    Card(
        modifier = modifier.fillMaxWidth().desktopItemClickable(
            onClick = onClick, onLongClick = onLongClick,
            onDoubleClick = onDoubleClick, onModifiedClick = onModifiedClick,
            interactionSource = cardInteractions,
        ),
        shape = RoundedCornerShape(cornerRadius),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp, hoveredElevation = 1.dp, pressedElevation = 2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(if (expandedGroup) 12.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showIcon) {
                PasswordCardIcon(entry, customization, active = selected || (isDesktopUi && hovered))
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = entry.title.ifBlank { stringResource(Res.string.kmp_ui_unnamed) },
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (stackCount > 1) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colors.secondaryContainer,
                            contentColor = colors.onSecondaryContainer,
                        ) {
                            Text(
                                text = stackCount.toString(),
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
                visibleFields.forEach { field ->
                    when (field) {
                        UiCustomizationPreferences.PASSWORD_FIELD_USERNAME -> PasswordCardField(
                            MonicaIcons.Field.account, maskCardNumbersInPasswordPreview(entry.username),
                        )
                        UiCustomizationPreferences.PASSWORD_FIELD_WEBSITE -> PasswordCardField(
                            MonicaIcons.Field.website, entry.allWebsites.firstOrNull().orEmpty(),
                        )
                        "APP_NAME" -> PasswordCardField(MonicaIcons.Action.grid, entry.appName.ifBlank { entry.appPackageName })
                        "NOTE_PREVIEW" -> PasswordCardField(MonicaIcons.Field.notes, maskPasswordNotePreview(entry.notes))
                        "UPDATED_AT" -> PasswordCardField(MonicaIcons.Action.history, passwordTimestampLabel(entry.updatedAtEpochMillis, dateOnly = true))
                    }
                }
                if (showAuthenticator) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(MonicaIcons.Field.security, null, Modifier.size(18.dp), tint = colors.primary)
                        Text(formatCardAuthenticatorCode(checkNotNull(authenticatorCode)),
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = colors.primary)
                    }
                }
            }
            if (isDesktopUi && !selectionMode && stackCount == 1) {
                AnimatedVisibility(visible = hovered || copiedField != null, enter = fadeIn(effectsSpec), exit = fadeOut(effectsSpec)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (entry.username.isNotBlank()) {
                            val label = stringResource(if (copiedField == "user") Res.string.generator_copied else Res.string.copy_username)
                            DesktopTooltip(label) {
                                IconButton(
                                    onClick = { scope.launch { if (clipboard.copySensitiveIfCurrent(entry.username) { true }) copiedField = "user" } },
                                    modifier = Modifier.size(36.dp).desktopPointerHand().testTag("password_card_copy_username_${entry.id}"),
                                ) {
                                    AnimatedContent(copiedField == "user", transitionSpec = { fadeIn(effectsSpec) togetherWith fadeOut(effectsSpec) }, label = "u_copy") { done ->
                                        Icon(if (done) MonicaIcons.Action.check else MonicaIcons.Field.account, label, Modifier.size(18.dp),
                                            tint = if (done) colors.primary else colors.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        if (entry.password.isNotBlank()) {
                            val label = stringResource(if (copiedField == "pass") Res.string.generator_copied else Res.string.copy_password)
                            DesktopTooltip(label) {
                                IconButton(
                                    onClick = { scope.launch { if (clipboard.copySensitiveIfCurrent(entry.password) { true }) copiedField = "pass" } },
                                    modifier = Modifier.size(36.dp).desktopPointerHand().testTag("password_card_copy_password_${entry.id}"),
                                ) {
                                    AnimatedContent(copiedField == "pass", transitionSpec = { fadeIn(effectsSpec) togetherWith fadeOut(effectsSpec) }, label = "p_copy") { done ->
                                        Icon(if (done) MonicaIcons.Action.check else MonicaIcons.Action.copy, label, Modifier.size(18.dp),
                                            tint = if (done) colors.primary else colors.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (onToggleGroupCover != null && !selectionMode) {
                val coverLabel = stringResource(Res.string.migration_password_set_cover)
                DesktopTooltip(coverLabel) {
                    IconButton(onClick = onToggleGroupCover, modifier = Modifier.size(36.dp).desktopPointerHand()) {
                        Icon(if (entry.isGroupCover) MonicaIcons.Action.check else MonicaIcons.Action.image, coverLabel, tint = colors.tertiary)
                    }
                }
            }
            if (selectionMode) {
                Checkbox(checked = selected, onCheckedChange = { onClick() }, modifier = Modifier.desktopPointerHand())
            } else {
                val favLabel = stringResource(if (entry.isFavorite) Res.string.remove_from_favorites else Res.string.add_to_favorites)
                DesktopTooltip(favLabel) {
                    IconToggleButton(checked = entry.isFavorite, onCheckedChange = { onToggleFavorite() }, modifier = Modifier.size(44.dp).desktopPointerHand()) {
                        Icon(
                            imageVector = if (entry.isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                            contentDescription = favLabel,
                            tint = if (entry.isFavorite) colors.primary else colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (showAuthenticator) {
            val otp = remember(entry.authenticatorKey) { parsePasswordCardAuthenticator(entry.authenticatorKey) }
            if (otp != null && otp.otpType != VaultOtpType.HOTP) {
                LinearProgressIndicator(
                    progress = { vaultOtpRemainingSeconds(otp, nowSeconds).toFloat() / otp.period.coerceAtLeast(1) },
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                    trackColor = colors.primary.copy(alpha = 0.1f),
                )
            }
        }
    }
}

@Composable
internal fun PasswordCardIcon(entry: VaultEntry, customization: UiCustomizationPreferences, active: Boolean = false) {
    ExpressiveEmblem(
        polygon = ExpressiveShapeTokens.Squircle,
        activePolygon = ExpressiveShapeTokens.Cookie9,
        active = active,
        size = 42.dp,
        containerColor = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer,
        contentColor = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        EntryIconContent(
            entry.customIconType, entry.customIconValue, entry.allWebsites.firstOrNull().orEmpty(), entry.title, entry.appPackageName,
            defaultIcon = when (entry.customIconType) {
                VaultEntry.ICON_TYPE_FAVICON -> MonicaIcons.Field.website
                VaultEntry.ICON_TYPE_UPLOADED -> MonicaIcons.Action.image
                VaultEntry.ICON_TYPE_SIMPLE -> MonicaIcons.Navigation.passwords
                else -> MonicaIcons.Field.key
            },
            size = 24.dp,
            initialWhenUnmatched = customization.unmatchedIconHandlingStrategy == UiCustomizationPreferences.UNMATCHED_INITIAL,
        )
    }
}

@Composable
private fun PasswordCardField(icon: androidx.compose.ui.graphics.vector.ImageVector, value: String) {
    if (value.isBlank()) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.8f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun formatCardAuthenticatorCode(code: String): String {
    val split = (code.length / 2).coerceAtLeast(1)
    return code.chunked(split).joinToString(" ")
}

internal fun visiblePasswordCardFields(customization: UiCustomizationPreferences, hasAuthenticator: Boolean): List<String> =
    if (hasAuthenticator && customization.passwordCardHideOtherContentWhenAuthenticator) emptyList()
    else customization.passwordCardDisplayFields

internal fun shouldShowPasswordPageCardIcon(customization: UiCustomizationPreferences, hasSourceIcon: Boolean): Boolean =
    customization.iconCardsEnabled && customization.passwordPageIconEnabled &&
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
