package com.monicapass.kmp.ui.providers

import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.desktopHeroContainer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.components.SensitiveSelectionContainer
import com.monicapass.kmp.ui.components.rowMarker
import com.monicapass.kmp.ui.components.vaultRowColor
import com.monicapass.kmp.ui.components.vaultRowShape
import com.monicapass.kmp.ui.components.vaultSelectionMark
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopHorizontalWheel
import com.monicapass.kmp.ui.desktop.desktopItemClickable
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.clear_search
import org.jetbrains.compose.resources.stringResource

private val LocalNativeToolbar = compositionLocalOf { false }

/** Compact M3E desktop utility ribbon for database maintenance actions (single-line, horizontally scrollable). */
@Composable
internal fun NativeWorkspaceTools(title: String, content: @Composable () -> Unit) {
    if (!isDesktopUi) {
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
        return
    }
    val colors = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Surface(
            modifier = Modifier.fillMaxWidth().testTag("native-workspace-tools"),
            shape = RoundedCornerShape(16.dp),
            color = colors.surfaceContainerLow,
            border = desktopCardBorder(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (title.isNotBlank()) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                    VerticalDivider(
                        modifier = Modifier.height(18.dp),
                        color = colors.outlineVariant.copy(alpha = 0.45f),
                    )
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .desktopHorizontalWheel(scroll)
                        .horizontalScroll(scroll),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CompositionLocalProvider(LocalNativeToolbar provides true) { content() }
                }
            }
        }
    }
}

/**
 * Compact M3E pill tool button for database/source actions inside [NativeWorkspaceTools] or headers.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NativeToolChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    emphasized: Boolean = false,
) {
    if (LocalNativeToolbar.current && !emphasized) {
        TextButton(
            onClick = onClick,
            modifier = modifier.heightIn(min = 36.dp),
            enabled = enabled,
            shapes = ButtonDefaults.shapes(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
            if (icon != null) {
                Icon(icon, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        return
    }
    val colors = MaterialTheme.colorScheme
    if (emphasized) {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.heightIn(min = if (isDesktopUi) 40.dp else 34.dp),
            shapes = ButtonDefaults.shapes(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    } else {
        FilledTonalButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.heightIn(min = if (isDesktopUi) 40.dp else 34.dp),
            shapes = ButtonDefaults.shapes(),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = colors.surfaceContainerHigh,
                contentColor = colors.onSurface,
                disabledContainerColor = colors.surfaceContainerLow,
                disabledContentColor = colors.onSurface.copy(alpha = 0.38f),
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
            if (icon != null) {
                Icon(
                    icon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = if (enabled) colors.primary else colors.onSurface.copy(alpha = 0.38f),
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Cohesive M3E desktop workspace header bar matching ExpressiveTopBar's pill-action cluster.
 */
@Composable
internal fun NativeWorkspaceHeaderBar(
    title: String,
    subtitle: String? = null,
    badge: String? = null,
    icon: ImageVector? = null,
    navigationIcon: @Composable () -> Unit,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    if (isDesktopUi) {
        val colors = MaterialTheme.colorScheme
        Surface(color = colors.surface) {
            Column {
                TopAppBar(
                    windowInsets = WindowInsets(0),
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surface),
                    navigationIcon = navigationIcon,
                    title = {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    title,
                                    Modifier.weight(1f, fill = false),
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (!badge.isNullOrBlank()) NativeBadgePill(badge)
                            }
                            if (!subtitle.isNullOrBlank()) Text(
                                subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    actions = {
                        if (actions != null) {
                            Surface(
                                modifier = Modifier.padding(end = 10.dp),
                                shape = CircleShape,
                                color = colors.surfaceContainerHigh,
                                contentColor = colors.onSurface,
                                border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.28f)),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    content = actions,
                                )
                            }
                        }
                    },
                )
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.22f))
            }
        }
        return
    }
    val colors = MaterialTheme.colorScheme
    Surface(color = if (isDesktopUi) colors.surfaceContainerLow else colors.surface) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (isDesktopUi) 80.dp else 60.dp)
                    .padding(horizontal = if (isDesktopUi) 16.dp else 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                navigationIcon()
                if (icon != null) {
                    Surface(
                        modifier = Modifier.size(if (isDesktopUi) 48.dp else 38.dp),
                        shape = if (isDesktopUi) DesktopExpressive.badge else RoundedCornerShape(12.dp),
                        color = colors.primary,
                        contentColor = colors.onPrimary,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
                        }
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = title,
                            style = if (isDesktopUi) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (!badge.isNullOrBlank()) {
                            NativeBadgePill(
                                label = badge,
                                containerColor = colors.secondaryContainer,
                                contentColor = colors.onSecondaryContainer,
                            )
                        }
                    }
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (actions != null) {
                    Surface(
                        shape = CircleShape,
                        color = colors.secondaryContainer,
                        contentColor = colors.onSecondaryContainer,
                        tonalElevation = 0.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            content = actions,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun NativeBadgePill(
    label: String,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(13.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

internal enum class NativeBannerTone { INFO, POSITIVE, WARNING, ERROR }

/**
 * Compact M3E tonal callout banner for read-only status, errors, recovery notices, or confirmations.
 */
@Composable
internal fun NativeStatusBanner(
    text: String,
    tone: NativeBannerTone = NativeBannerTone.INFO,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val container = when (tone) {
        NativeBannerTone.INFO -> colors.surfaceContainerHigh
        NativeBannerTone.POSITIVE -> colors.secondaryContainer.copy(alpha = 0.72f)
        NativeBannerTone.WARNING -> colors.tertiaryContainer
        NativeBannerTone.ERROR -> colors.errorContainer
    }
    val content = when (tone) {
        NativeBannerTone.INFO -> colors.onSurfaceVariant
        NativeBannerTone.POSITIVE -> colors.onSecondaryContainer
        NativeBannerTone.WARNING -> colors.onTertiaryContainer
        NativeBannerTone.ERROR -> colors.onErrorContainer
    }
    val border = when (tone) {
        NativeBannerTone.ERROR -> BorderStroke(1.dp, colors.error.copy(alpha = 0.28f))
        NativeBannerTone.WARNING -> BorderStroke(1.dp, colors.tertiary.copy(alpha = 0.28f))
        else -> null
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = container,
        contentColor = content,
        border = border,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = content)
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = content,
                modifier = Modifier.weight(1f),
            )
            trailing?.invoke()
        }
    }
}

/**
 * Compact M3E desktop pill search input using tonal fill rather than heavy outlined chrome.
 */
@Composable
internal fun NativeSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    focusRequester: FocusRequester? = null,
    tag: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    var fieldModifier = modifier.fillMaxWidth()
    if (tag != null) fieldModifier = fieldModifier.testTag(tag)
    if (focusRequester != null) fieldModifier = fieldModifier.focusRequester(focusRequester)
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = fieldModifier,
        enabled = enabled,
        singleLine = true,
        shape = CircleShape,
        placeholder = {
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingIcon = {
            Icon(
                MonicaIcons.Action.search,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = colors.onSurfaceVariant,
            )
        },
        trailingIcon = if (value.isNotEmpty() && enabled) {
            {
                DesktopTooltip(stringResource(monica_kmp.composeapp.generated.resources.Res.string.clear_search)) {
                    IconButton(onClick = { onValueChange("") }) {
                        Icon(
                            MonicaIcons.Action.clear,
                            contentDescription = stringResource(monica_kmp.composeapp.generated.resources.Res.string.clear_search),
                            modifier = Modifier.size(18.dp),
                            tint = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        } else null,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = colors.surfaceContainerHigh,
            unfocusedContainerColor = colors.surfaceContainerHigh,
            disabledContainerColor = colors.surfaceContainerLow,
            focusedBorderColor = colors.primary.copy(alpha = 0.65f),
            unfocusedBorderColor = colors.outlineVariant.copy(alpha = 0.28f),
            disabledBorderColor = colors.outlineVariant.copy(alpha = 0.16f),
        ),
    )
}

/**
 * Expressive selectable list row aligned with Monica's primary Vault list items:
 * uses [vaultRowColor], [vaultSelectionMark], and [rowMarker] for crisp desktop pointer & keyboard states.
 */
@Composable
internal fun NativeSelectableRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    onDoubleClick: (() -> Unit)? = onClick,
    modifier: Modifier = Modifier,
    iconContainerColor: Color? = null,
    iconTint: Color? = null,
    badge: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val container = vaultRowColor(selected = selected, hovered = hovered)
    val rowShape = if (isDesktopUi) vaultRowShape(selected) else RoundedCornerShape(16.dp)
    val badgeContainer = iconContainerColor ?: if (selected) colors.primaryContainer else colors.surfaceContainerHigh
    val badgeContent = iconTint ?: if (selected) colors.onPrimaryContainer else colors.primary
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(rowShape)
            .rowMarker(interactions, enabled)
            .semantics { this.selected = selected }
            .desktopItemClickable(
                onClick = onClick,
                onDoubleClick = onDoubleClick,
                enabled = enabled,
                desktopInteractionSource = interactions,
            ),
        shape = rowShape,
        color = container,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .vaultSelectionMark(selected)
                .padding(start = if (selected) 16.dp else 14.dp, end = 10.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(38.dp),
                shape = RoundedCornerShape(12.dp),
                color = badgeContainer,
                contentColor = badgeContent,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(19.dp))
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) colors.onSecondaryContainer else colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (!badge.isNullOrBlank()) {
                        NativeBadgePill(
                            label = badge,
                            containerColor = colors.surfaceContainerHighest,
                            contentColor = colors.onSurfaceVariant,
                        )
                    }
                }
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selected) colors.onSecondaryContainer.copy(alpha = 0.8f) else colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            trailing?.invoke()
        }
    }
}

/**
 * Matches PasswordDetailPane's expressive detail header: 48dp squircle icon badge + bold title + badges.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NativeDetailHeader(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    badges: @Composable FlowRowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth()
            .then(if (isDesktopUi) Modifier.desktopHeroContainer().padding(20.dp) else Modifier.padding(vertical = 4.dp)),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier.size(if (isDesktopUi) 54.dp else 48.dp),
            shape = if (isDesktopUi) DesktopExpressive.badge else RoundedCornerShape(16.dp),
            color = colors.primaryContainer,
            contentColor = colors.onPrimaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = title,
                style = if (isDesktopUi) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                content = badges,
            )
        }
    }
}

/**
 * Grouped tonal detail/form card matching Monica's desktop PasswordDetailPane cards.
 */
@Composable
internal fun NativeDetailSectionCard(
    title: String? = null,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    shape: Shape = if (isDesktopUi) DesktopExpressive.pane else RoundedCornerShape(24.dp),
    headerTrailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        border = if (isDesktopUi) desktopCardBorder() else null,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!title.isNullOrBlank() || headerTrailing != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (icon != null) {
                        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.primary)
                    }
                    if (!title.isNullOrBlank()) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.primary,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    headerTrailing?.invoke()
                }
            }
            content()
        }
    }
}

/**
 * Unified field row inside a [NativeDetailSectionCard] for KeePass, Bitwarden, and MDBX details.
 */
@Composable
internal fun NativeDetailFieldRow(
    label: String,
    value: String,
    masked: Boolean,
    maskText: String = "••••••••",
    modifier: Modifier = Modifier,
    valueModifier: Modifier = Modifier,
    maskedModifier: Modifier = Modifier,
    rawExpression: String? = null,
    rawModifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = colors.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(Modifier.weight(1f)) {
                when {
                    masked -> Text(
                        text = maskText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.onSurface,
                        modifier = maskedModifier,
                    )
                    value.isEmpty() -> Text(
                        text = "—",
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.onSurfaceVariant.copy(alpha = 0.45f),
                    )
                    else -> SensitiveSelectionContainer {
                        Text(
                            text = value,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.onSurface,
                            modifier = valueModifier,
                        )
                    }
                }
            }
            actions()
        }
        if (!rawExpression.isNullOrBlank()) {
            Text(
                text = rawExpression,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = rawModifier,
            )
        }
    }
}

/**
 * Docked bottom action bar for native provider detail panes.
 * Keeps secondary/destructive actions cleanly on the leading side and the labeled primary Edit pill
 * on the trailing side — always keeping text visible even at large font scales.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NativeDetailActionBar(
    primaryLabel: String?,
    primaryIcon: ImageVector? = MonicaIcons.Action.edit,
    primaryEnabled: Boolean = true,
    primaryTag: String? = null,
    onPrimary: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    secondaryActions: @Composable FlowRowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.26f))
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
                val stacked = fontScale > 1.25f || maxWidth < 400.dp
                val primaryButton: @Composable () -> Unit = {
                    if (primaryLabel != null && onPrimary != null) {
                        val primaryMod = if (primaryTag != null) Modifier.testTag(primaryTag) else Modifier
                        FilledTonalButton(
                            onClick = onPrimary,
                            enabled = primaryEnabled,
                            modifier = primaryMod.heightIn(min = 40.dp),
                            shapes = ButtonDefaults.shapes(),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = colors.primaryContainer,
                                contentColor = colors.onPrimaryContainer,
                            ),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                        ) {
                            if (primaryIcon != null) {
                                Icon(primaryIcon, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(primaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (stacked) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            secondaryActions()
                        }
                        if (primaryLabel != null && onPrimary != null) {
                            Box(Modifier.align(Alignment.End)) { primaryButton() }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        FlowRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            secondaryActions()
                        }
                        primaryButton()
                    }
                }
            }
        }
    }
}
