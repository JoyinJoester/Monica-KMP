package com.monicapass.kmp.ui.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.LocalNavigationPolicy
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopFeedback
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal val DESKTOP_SIDEBAR_COMPACT_WIDTH = 64.dp
internal val DESKTOP_SIDEBAR_EXPAND_MIN_VIEWPORT = 1020.dp

private val SidebarRowRadiusIdle = 10.dp
private val SidebarRowRadiusSelected = 14.dp
private val SidebarRowRadiusPressed = 8.dp
private val SidebarRowRadiusSelectedPressed = 11.dp
private val SidebarHeaderMinHeight = 52.dp
private val SidebarFocusBorderWidth = 1.5.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopSidebarHeader(
    expanded: Boolean,
    editing: Boolean,
    saving: Boolean,
    canToggleCollapse: Boolean,
    editLabel: String,
    doneLabel: String,
    onStartEdit: () -> Unit,
    onFinishEdit: () -> Unit,
    onToggleCollapse: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val appName = stringResource(Res.string.app_name)
    val collapseLabel = stringResource(Res.string.collapse)
    val expandLabel = stringResource(Res.string.expand)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = SidebarHeaderMinHeight)
            .padding(
                start = if (expanded) 12.dp else 6.dp,
                end = if (expanded) 8.dp else 6.dp,
                top = 8.dp,
                bottom = 6.dp,
            ),
        contentAlignment = Alignment.Center,
    ) {
        when {
            editing && expanded -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = MonicaIcons.Action.edit,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = editLabel,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                    SidebarDonePill(
                        label = doneLabel,
                        enabled = !saving,
                        compact = false,
                        onClick = onFinishEdit,
                    )
                }
            }

            editing -> {
                SidebarDonePill(
                    label = doneLabel,
                    enabled = !saving,
                    compact = true,
                    onClick = onFinishEdit,
                )
            }

            expanded -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SidebarBrandMark(size = 28.dp, iconSize = 15.dp)
                    Text(
                        text = appName,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        SidebarHeaderIconButton(
                            icon = MonicaIcons.Settings.tune,
                            label = editLabel,
                            enabled = !saving,
                            onClick = onStartEdit,
                            modifier = Modifier.testTag("dock_edit_button"),
                        )
                        if (canToggleCollapse) {
                            SidebarHeaderIconButton(
                                icon = MonicaIcons.Action.menuOpen,
                                label = collapseLabel,
                                enabled = true,
                                onClick = onToggleCollapse,
                                modifier = Modifier.testTag("dock_collapse_toggle"),
                            )
                        }
                    }
                }
            }

            canToggleCollapse -> {
                SidebarHeaderIconButton(
                    icon = MonicaIcons.Action.menu,
                    label = expandLabel,
                    enabled = true,
                    onClick = onToggleCollapse,
                    size = 36.dp,
                    iconSize = 19.dp,
                    tooltipBeside = true,
                    modifier = Modifier.testTag("dock_collapse_toggle"),
                )
            }

            else -> {
                SidebarBrandMark(size = 32.dp, iconSize = 17.dp)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SidebarBrandMark(size: androidx.compose.ui.unit.Dp, iconSize: androidx.compose.ui.unit.Dp) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.size(size),
        shape = MaterialShapes.Cookie9Sided.toShape(),
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = MonicaIcons.Field.security,
                contentDescription = null,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SidebarDonePill(
    label: String,
    enabled: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    val pressed by interactions.collectIsPressedAsState()
    val motion = desktopMotionEnabled()
    val targetBg = when {
        !enabled -> colors.surfaceContainerHigh
        pressed -> colors.onPrimaryContainer.copy(alpha = 0.14f).compositeOver(colors.primaryContainer)
        hovered || focused -> colors.onPrimaryContainer.copy(alpha = 0.08f).compositeOver(colors.primaryContainer)
        else -> colors.primaryContainer
    }
    val bg by animateColorAsState(
        targetValue = targetBg,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "SidebarDoneBg",
    )
    val pressScale = desktopFeedback(if (!enabled) 1f else if (pressed) 0.96f else 1f)
    Surface(
        shape = CircleShape,
        color = if (motion) bg else targetBg,
        contentColor = if (enabled) colors.onPrimaryContainer else colors.onSurfaceVariant,
        border = if (focused && enabled) BorderStroke(SidebarFocusBorderWidth, colors.primary) else null,
        modifier = Modifier
            .testTag("dock_done")
            .heightIn(min = 30.dp)
            .graphicsLayer {
                scaleX = pressScale.value
                scaleY = pressScale.value
            }
            .clip(CircleShape)
            .clickable(
                interactionSource = interactions,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = if (compact) 8.dp else 12.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SidebarHeaderIconButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 28.dp,
    iconSize: androidx.compose.ui.unit.Dp = 17.dp,
    tooltipBeside: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    val pressed by interactions.collectIsPressedAsState()
    val motion = desktopMotionEnabled()
    val targetBg = when {
        !enabled -> Color.Transparent
        pressed -> colors.surfaceContainerHighest
        hovered || focused -> colors.surfaceContainerHigh
        else -> Color.Transparent
    }
    val bg by animateColorAsState(
        targetValue = targetBg,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "SidebarHeaderBtnBg",
    )
    val targetTint = if (hovered || focused) colors.onSurface else colors.onSurfaceVariant
    val animatedTint by animateColorAsState(
        targetValue = targetTint,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "SidebarHeaderBtnTint",
    )
    val iconScale = desktopFeedback(if (!enabled) 1f else if (pressed) 0.90f else if (hovered) 1.06f else 1f)
    val buttonShape = RoundedCornerShape(9.dp)
    DesktopTooltip(label, beside = tooltipBeside) {
        Box(
            modifier = modifier
                .size(size)
                .clip(buttonShape)
                .background(if (motion) bg else targetBg)
                .then(
                    if (focused && enabled) {
                        Modifier.border(SidebarFocusBorderWidth, colors.primary.copy(alpha = 0.85f), buttonShape)
                    } else {
                        Modifier
                    },
                )
                .clickable(
                    interactionSource = interactions,
                    indication = null,
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                )
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (motion) animatedTint else targetTint,
                modifier = Modifier
                    .size(iconSize)
                    .alpha(if (enabled) 1f else 0.38f)
                    .graphicsLayer { scaleX = iconScale.value; scaleY = scaleX },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopSidebarItem(
    item: DestinationItem,
    current: VaultDestination,
    shown: Boolean,
    expanded: Boolean,
    editing: Boolean,
    isDragging: Boolean,
    shortcut: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    DesktopSidebarButton(
        fullLabel = stringResource(item.fullLabel),
        icon = item.icon,
        tabSelected = shown && LocalNavigationPolicy.dockDestination(current) == item.destination,
        shown = shown,
        expanded = expanded,
        editing = editing,
        isDragging = isDragging,
        shortcut = shortcut,
        modifier = modifier,
        enabled = enabled,
        onClick = onClick,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopSidebarButton(
    fullLabel: String,
    icon: ImageVector,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tabSelected: Boolean? = null,
    shown: Boolean = true,
    editing: Boolean = false,
    isDragging: Boolean = false,
    shortcut: String? = null,
    onClick: () -> Unit,
) {
    val selected = tabSelected == true
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    val pressed by interactions.collectIsPressedAsState()
    val motion = desktopMotionEnabled()
    val colors = MaterialTheme.colorScheme

    val targetContainer = when {
        isDragging -> colors.surfaceContainerHighest
        selected && pressed -> colors.onSecondaryContainer.copy(alpha = 0.12f).compositeOver(colors.secondaryContainer)
        selected && (hovered || focused) -> colors.onSecondaryContainer.copy(alpha = 0.08f).compositeOver(colors.secondaryContainer)
        selected -> colors.secondaryContainer
        pressed -> colors.surfaceContainerHighest
        hovered || focused -> colors.surfaceContainerHigh
        editing && shown -> colors.surfaceContainerHigh.copy(alpha = 0.45f)
        else -> Color.Transparent
    }
    val animatedContainer by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "SidebarItemBg",
    )
    val containerColor = if (motion) animatedContainer else targetContainer

    val targetRadius = when {
        isDragging -> SidebarRowRadiusSelected
        selected && pressed -> SidebarRowRadiusSelectedPressed
        selected -> SidebarRowRadiusSelected
        pressed -> SidebarRowRadiusPressed
        else -> SidebarRowRadiusIdle
    }
    val animatedRadius by animateDpAsState(
        targetValue = targetRadius,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastSpatialSpec() else snap(),
        label = "SidebarItemRadius",
    )
    val itemShape = RoundedCornerShape(if (motion) animatedRadius else targetRadius)

    val targetIconTint = when {
        selected -> colors.onSecondaryContainer
        hovered || focused -> colors.onSurface
        else -> colors.onSurfaceVariant
    }
    val animatedIconTint by animateColorAsState(
        targetValue = targetIconTint,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "SidebarItemIconTint",
    )
    val iconTint = if (motion) animatedIconTint else targetIconTint

    val targetLabelColor = when {
        selected -> colors.onSecondaryContainer
        hovered || focused -> colors.onSurface
        else -> colors.onSurface.copy(alpha = 0.86f)
    }
    val animatedLabelColor by animateColorAsState(
        targetValue = targetLabelColor,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "SidebarItemLabelColor",
    )
    val labelColor = if (motion) animatedLabelColor else targetLabelColor

    val targetMarkerProgress = if (selected && !editing) 1f else 0f
    val animatedMarkerProgress by animateFloatAsState(
        targetValue = targetMarkerProgress,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastSpatialSpec() else snap(),
        label = "SidebarMarkerProgress",
    )
    val markerProgress = if (motion) animatedMarkerProgress else targetMarkerProgress

    val iconScale = desktopFeedback(
        target = if (!enabled) 1f else if (pressed) 0.92f else if (hovered) 1.07f else 1f,
    )
    val focusBorder = if (focused && enabled) {
        BorderStroke(SidebarFocusBorderWidth, colors.primary.copy(alpha = 0.85f))
    } else {
        null
    }
    val tooltipText = if (!editing && shortcut != null) "$fullLabel · $shortcut" else fullLabel

    val action = if (tabSelected == null) {
        Modifier.clickable(interactions, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
    } else {
        Modifier.selectable(selected, interactions, indication = null, enabled = enabled, role = Role.Tab, onClick = onClick)
    }
    DesktopTooltip(tooltipText, beside = true) {
        if (expanded) {
            Surface(
                shape = itemShape,
                color = containerColor,
                border = focusBorder,
                shadowElevation = if (isDragging) 6.dp else 0.dp,
                modifier = modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        if (isDragging && motion) {
                            scaleX = 1.02f
                            scaleY = 1.02f
                        }
                    }
                    .alpha(if (shown) 1f else 0.52f)
                    .then(action),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 38.dp)
                        .sidebarLeadingMarker(
                            progress = markerProgress,
                            accent = colors.primary,
                        )
                        .padding(
                            start = 12.dp,
                            end = if (editing) 34.dp else 10.dp,
                            top = 7.dp,
                            bottom = 7.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = fullLabel,
                        tint = iconTint,
                        modifier = Modifier
                            .size(19.dp)
                            .graphicsLayer { scaleX = iconScale.value; scaleY = scaleX },
                    )
                    Text(
                        text = fullLabel,
                        modifier = Modifier.weight(1f),
                        color = labelColor,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Surface(
                shape = itemShape,
                color = containerColor,
                border = focusBorder,
                shadowElevation = if (isDragging) 6.dp else 0.dp,
                modifier = modifier
                    .size(width = 44.dp, height = 38.dp)
                    .graphicsLayer {
                        if (isDragging && motion) {
                            scaleX = 1.04f
                            scaleY = 1.04f
                        }
                    }
                    .alpha(if (shown) 1f else 0.52f)
                    .then(action),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = fullLabel,
                        tint = iconTint,
                        modifier = Modifier
                            .size(20.dp)
                            .graphicsLayer { scaleX = iconScale.value; scaleY = scaleX },
                    )
                }
            }
        }
    }
}

private fun Modifier.sidebarLeadingMarker(
    progress: Float,
    accent: Color,
): Modifier {
    if (progress <= 0.01f) return this
    return drawBehind {
        val barWidth = 3.dp.toPx()
        val maxHeight = 14.dp.toPx().coerceAtMost(size.height * 0.52f)
        val barHeight = maxHeight * progress.coerceIn(0f, 1f)
        val inset = 3.dp.toPx()
        val x = if (layoutDirection == LayoutDirection.Ltr) inset else size.width - inset - barWidth
        drawRoundRect(
            color = accent.copy(alpha = 0.92f * progress.coerceIn(0f, 1f)),
            topLeft = Offset(x, (size.height - barHeight) / 2f),
            size = Size(barWidth, barHeight),
            cornerRadius = CornerRadius(barWidth / 2f),
        )
    }
}

@Composable
internal fun SidebarEditActionButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 24.dp) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.size(24.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(15.dp),
                tint = if (enabled) colors.onSurfaceVariant else colors.onSurfaceVariant.copy(alpha = 0.38f),
            )
        }
    }
}

@Composable
internal fun DesktopSidebarHiddenDivider(
    expanded: Boolean,
    isEmpty: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val hiddenTitle = stringResource(Res.string.dock_hidden)
    val emptyHint = stringResource(Res.string.dock_hidden_empty)

    if (expanded) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = hiddenTitle,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
                HorizontalDivider(
                    modifier = Modifier.weight(1f),
                    color = colors.outlineVariant.copy(alpha = 0.28f),
                )
            }
            if (isEmpty) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = colors.surfaceContainerHigh.copy(alpha = 0.48f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = emptyHint,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    } else {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.35f))
            Text(
                text = hiddenTitle,
                modifier = Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (isEmpty) {
                Text(
                    text = emptyHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
