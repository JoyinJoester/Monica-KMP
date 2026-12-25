package com.monicapass.kmp.ui.secondary

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pin
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.WALLET_CARD_ASPECT_RATIO
import com.monicapass.kmp.domain.VaultCardFaceConfig
import com.monicapass.kmp.domain.VaultCardFaceDisplayMode
import com.monicapass.kmp.domain.VaultCardFaceLayout
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.ui.components.MonicaSlider
import com.monicapass.kmp.ui.components.connectedRowShape
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

internal val WalletCardCornerShape = RoundedCornerShape(percent = 9)

internal enum class WalletFaceTab(
    val title: StringResource,
    val icon: ImageVector,
    val tag: String,
) {
    Design(Res.string.wallet_face_tab_design, Icons.Rounded.Palette, "wallet_face_tab_design"),
    Effects(Res.string.wallet_face_tab_effects, Icons.Rounded.BlurOn, "wallet_face_tab_effects"),
    Info(Res.string.wallet_face_tab_info, Icons.Rounded.Tune, "wallet_face_tab_info"),
}

@Composable
internal fun WalletFaceTabs(
    selected: WalletFaceTab,
    showIcons: Boolean,
    animated: Boolean,
    onSelect: (WalletFaceTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup()
            .height(IntrinsicSize.Min)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val entries = WalletFaceTab.entries
                val index = entries.indexOf(selected)
                when (event.key) {
                    Key.DirectionLeft -> {
                        onSelect(entries[(index - 1 + entries.size) % entries.size])
                        true
                    }
                    Key.DirectionRight -> {
                        onSelect(entries[(index + 1) % entries.size])
                        true
                    }
                    else -> false
                }
            },
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        WalletFaceTab.entries.forEach { item ->
            val active = selected == item
            val interaction = remember { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            val bg by animateColorAsState(
                targetValue = when {
                    active -> colors.primaryContainer
                    hovered -> colors.surfaceContainerHighest
                    else -> colors.surfaceContainerHigh
                },
                animationSpec = if (animated) spring() else snap(),
                label = "wallet face tab bg",
            )
            val ink = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant
            val start = if (item == WalletFaceTab.Design) 28.dp else 6.dp
            val end = if (item == WalletFaceTab.Info) 28.dp else 6.dp
            val shape = RoundedCornerShape(start, end, end, start)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(shape)
                    .background(bg)
                    .hoverable(interaction)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .selectable(
                        selected = active,
                        interactionSource = interaction,
                        indication = LocalIndication.current,
                        role = Role.Tab,
                        onClick = { onSelect(item) },
                    )
                    .testTag(item.tag)
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showIcons) {
                    Icon(item.icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = ink)
                }
                Text(
                    text = stringResource(item.title),
                    color = ink,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun WalletFaceStackPreviewButton(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    labeled: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val label = stringResource(Res.string.wallet_face_stack_preview)
    val icon = if (checked) Icons.Rounded.CreditCard else Icons.Rounded.Layers
    val colors = MaterialTheme.colorScheme
    if (labeled) {
        val interaction = remember { MutableInteractionSource() }
        val hovered by interaction.collectIsHoveredAsState()
        val container = when {
            checked -> colors.secondaryContainer
            hovered -> colors.surfaceContainerHighest
            else -> colors.surfaceContainerHigh
        }
        val content = if (checked) colors.onSecondaryContainer else colors.onSurfaceVariant
        Surface(
            modifier = modifier
                .clip(CircleShape)
                .hoverable(interaction)
                .pointerHoverIcon(PointerIcon.Hand)
                .toggleable(
                    value = checked,
                    enabled = enabled,
                    interactionSource = interaction,
                    indication = LocalIndication.current,
                    role = Role.Switch,
                    onValueChange = onCheckedChange,
                )
                .testTag("wallet_face_stack_preview"),
            shape = CircleShape,
            color = container,
        ) {
            Row(
                modifier = Modifier.heightIn(min = 38.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = content)
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = content,
                    fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    } else {
        FilledTonalIconToggleButton(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = modifier
                .pointerHoverIcon(PointerIcon.Hand)
                .testTag("wallet_face_stack_preview"),
        ) {
            Icon(icon, contentDescription = label)
        }
    }
}

@Composable
internal fun WalletFacePreviewCard(
    item: VaultSecureItem,
    config: VaultCardFaceConfig,
    bitmap: ImageBitmap?,
    stackPreview: Boolean,
    animated: Boolean,
    modifier: Modifier = Modifier,
    onCropChange: ((VaultCardFaceConfig) -> Unit)? = null,
) {
    val progress by animateFloatAsState(
        targetValue = if (stackPreview) 1f else 0f,
        animationSpec = if (animated) spring(.86f, 280f) else snap(),
        label = "wallet stack preview",
    )
    Box(
        modifier = modifier
            .aspectRatio(WALLET_CARD_ASPECT_RATIO)
            .clip(WalletCardCornerShape)
            .testTag("wallet_face_preview"),
    ) {
        WalletFaceArtwork(
            item = item,
            config = config,
            bitmap = bitmap,
            modifier = Modifier.fillMaxSize(),
            onCropChange = if (stackPreview) null else onCropChange,
            compact = progress >= .5f,
        )
        if (progress > 0.001f) {
            WalletFaceTemplate.Transit.Background(
                Modifier.fillMaxSize().graphicsLayer {
                    translationY = size.height + (WalletLayeredHeaderHeight.toPx() - size.height) * progress
                }.clip(WalletCardCornerShape),
            )
        }
    }
}

@Composable
internal fun WalletFaceTemplateGrid(
    selectedKey: String,
    animated: Boolean,
    columns: Int,
    onSelect: (WalletFaceTemplate) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val entries = WalletFaceTemplate.entries
    Column(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        entries.chunked(columns.coerceAtLeast(2)).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEach { template ->
                    val key = template.name
                    val selected = selectedKey.isNotBlank() && selectedKey.equals(key, ignoreCase = true)
                    val interaction = remember { MutableInteractionSource() }
                    val hovered by interaction.collectIsHoveredAsState()
                    val borderColor by animateColorAsState(
                        targetValue = when {
                            selected -> colors.primary
                            hovered -> colors.outline
                            else -> Color.Transparent
                        },
                        animationSpec = if (animated) spring() else snap(),
                        label = "template border",
                    )
                    val label = stringResource(Res.string.wallet_face_template_number, template.ordinal + 1)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(WALLET_CARD_ASPECT_RATIO)
                            .clip(WalletCardCornerShape)
                            .hoverable(interaction)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .selectable(
                                selected = selected,
                                interactionSource = interaction,
                                indication = LocalIndication.current,
                                role = Role.RadioButton,
                                onClick = { onSelect(template) },
                            )
                            .border(if (selected) 2.5.dp else 1.dp, borderColor, WalletCardCornerShape)
                            .semantics { contentDescription = label }
                            .testTag("wallet_template_${template.ordinal}"),
                    ) {
                        template.Background(Modifier.fillMaxSize())
                        if (selected) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .size(22.dp)
                                    .background(colors.primary, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = colors.onPrimary,
                                )
                            }
                        }
                    }
                }
                repeat(columns.coerceAtLeast(2) - row.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
internal fun WalletFaceDisplayModeSelector(
    previewItem: VaultSecureItem,
    current: VaultCardFaceDisplayMode,
    animated: Boolean,
    onSelect: (VaultCardFaceDisplayMode) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val modes = VaultCardFaceDisplayMode.entries
    val icons = listOf(Icons.Rounded.CreditCard, Icons.Rounded.Pin, Icons.Rounded.Image)
    val shortLabels = listOf(
        stringResource(Res.string.wallet_face_all),
        stringResource(
            if (previewItem.billingAddress != null) Res.string.wallet_face_street_only
            else Res.string.wallet_face_number,
        ),
        stringResource(Res.string.wallet_face_hidden),
    )
    val fullDescriptions = listOf(
        stringResource(Res.string.migration_wallet_card_face_display_all),
        stringResource(
            if (previewItem.billingAddress != null) Res.string.wallet_face_street_only
            else Res.string.migration_wallet_card_face_display_number,
        ),
        stringResource(Res.string.migration_wallet_card_face_display_hidden),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        modes.forEachIndexed { index, mode ->
            val active = current == mode
            val interaction = remember { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            val weight by animateFloatAsState(
                targetValue = if (active) 1.12f else .94f,
                animationSpec = if (animated) spring(.8f, 380f) else snap(),
                label = "display mode width",
            )
            val radius by animateDpAsState(
                targetValue = if (active) 22.dp else 6.dp,
                animationSpec = if (animated) spring(.8f, 380f) else snap(),
                label = "display mode radius",
            )
            val bg by animateColorAsState(
                targetValue = when {
                    active -> colors.primaryContainer
                    hovered -> colors.surfaceContainerHigh
                    else -> colors.surfaceContainer
                },
                animationSpec = if (animated) spring() else snap(),
                label = "display mode bg",
            )
            val start = if (index == 0) 22.dp else radius
            val end = if (index == modes.lastIndex) 22.dp else radius
            val ink = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant
            Column(
                modifier = Modifier
                    .weight(weight)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(start, end, end, start))
                    .background(bg)
                    .hoverable(interaction)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .selectable(
                        selected = active,
                        interactionSource = interaction,
                        indication = LocalIndication.current,
                        role = Role.RadioButton,
                        onClick = { onSelect(mode) },
                    )
                    .semantics { contentDescription = fullDescriptions[index] }
                    .padding(vertical = 10.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            ) {
                Icon(icons[index], contentDescription = null, modifier = Modifier.size(21.dp), tint = ink)
                Text(
                    text = shortLabels[index],
                    style = MaterialTheme.typography.labelLarge,
                    color = ink,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val OrderedFaceLayouts = listOf(
    VaultCardFaceLayout.BRAND,
    VaultCardFaceLayout.CLASSIC,
    VaultCardFaceLayout.TICKET,
    VaultCardFaceLayout.POSTER,
    VaultCardFaceLayout.BADGE,
    VaultCardFaceLayout.RAIL,
)

private val VaultCardFaceLayout.labelRes: StringResource
    get() = when (this) {
        VaultCardFaceLayout.BRAND -> Res.string.wallet_face_brand
        VaultCardFaceLayout.CLASSIC -> Res.string.wallet_face_classic
        VaultCardFaceLayout.TICKET -> Res.string.wallet_face_ticket
        VaultCardFaceLayout.POSTER -> Res.string.wallet_face_poster
        VaultCardFaceLayout.BADGE -> Res.string.wallet_face_badge
        VaultCardFaceLayout.RAIL -> Res.string.wallet_face_rail
    }

@Composable
internal fun WalletFaceLayoutPicker(
    previewItem: VaultSecureItem,
    draft: VaultCardFaceConfig,
    animated: Boolean,
    onSelect: (VaultCardFaceLayout) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(Res.string.wallet_face_layout),
            color = colors.onSurface,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
            val columns = if (maxWidth < 312.dp || LocalDensity.current.fontScale > 1.35f) 2 else 3
            val rows = OrderedFaceLayouts.chunked(columns)
            val gap = 4.dp
            val thumbWidth = minOf(112.dp, (maxWidth - gap * (columns - 1)) / columns - 16.dp).coerceAtLeast(64.dp)
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                rows.forEachIndexed { rowIndex, items ->
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        items.forEachIndexed { colIndex, layout ->
                            val selected = draft.layout == layout
                            val interaction = remember { MutableInteractionSource() }
                            val pressed by interaction.collectIsPressedAsState()
                            val hovered by interaction.collectIsHoveredAsState()
                            val corner by animateDpAsState(
                                targetValue = when {
                                    pressed -> 13.dp
                                    selected -> 20.dp
                                    else -> 6.dp
                                },
                                animationSpec = if (animated) spring(.85f, 540f) else snap(),
                                label = "layout tile corner",
                            )
                            fun radius(outside: Boolean) = if (outside) 22.dp else corner
                            val shape = RoundedCornerShape(
                                topStart = radius(rowIndex == 0 && colIndex == 0),
                                topEnd = radius(rowIndex == 0 && colIndex == items.lastIndex),
                                bottomEnd = radius(rowIndex == rows.lastIndex && colIndex == items.lastIndex),
                                bottomStart = radius(rowIndex == rows.lastIndex && colIndex == 0),
                            )
                            val surface by animateColorAsState(
                                targetValue = when {
                                    selected -> colors.primaryContainer
                                    hovered -> colors.surfaceContainerHigh
                                    else -> colors.surfaceContainer
                                },
                                animationSpec = if (animated) spring() else snap(),
                                label = "layout tile bg",
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(shape)
                                    .background(surface)
                                    .then(if (selected) Modifier.border(2.dp, colors.primary, shape) else Modifier)
                                    .hoverable(interaction)
                                    .pointerHoverIcon(PointerIcon.Hand)
                                    .selectable(
                                        selected = selected,
                                        interactionSource = interaction,
                                        indication = LocalIndication.current,
                                        role = Role.RadioButton,
                                        onClick = { onSelect(layout) },
                                    )
                                    .padding(8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                WalletFaceArtwork(
                                    item = previewItem,
                                    config = draft.copy(layout = layout, autoMatch = true),
                                    bitmap = null,
                                    modifier = Modifier
                                        .width(thumbWidth)
                                        .aspectRatio(WALLET_CARD_ASPECT_RATIO)
                                        .clip(RoundedCornerShape(9.dp))
                                        .clearAndSetSemantics {},
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = stringResource(layout.labelRes),
                                    textAlign = TextAlign.Center,
                                    color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        repeat(columns - items.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun WalletFaceEffectSlider(
    label: String,
    icon: ImageVector,
    value: Int,
    range: IntRange,
    first: Boolean,
    last: Boolean,
    percent: Boolean = true,
    hapticStep: Int = 10,
    onChange: (Int) -> Unit,
) {
    val current = value.coerceIn(range)
    val display = if (percent) "$current%" else current.toString()
    val colors = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    Surface(
        shape = connectedRowShape(first, last),
        color = colors.surfaceContainer,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = colors.primary)
                Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Text(
                    text = display,
                    color = colors.primary,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            MonicaSlider(
                value = current.toFloat(),
                valueRange = range.first.toFloat()..range.last.toFloat(),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        contentDescription = label
                        stateDescription = display
                    },
                onValueChange = { position ->
                    val next = position.roundToInt().coerceIn(range)
                    if (next != current) {
                        if (next / hapticStep != current / hapticStep) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        onChange(next)
                    }
                },
            )
        }
    }
}

@Composable
internal fun WalletFaceArtworkRow(
    icon: ImageVector,
    title: String,
    hint: String?,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = connectedRowShape(true, true)
    val container = if (hovered && enabled) colors.surfaceContainerHigh else colors.surfaceContainer
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .hoverable(interaction)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onClick,
            ),
        shape = shape,
        color = container,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .background(
                        color = colors.secondaryContainer,
                        shape = RoundedCornerShape(13.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(21.dp),
                    tint = colors.onSecondaryContainer,
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (!hint.isNullOrBlank()) {
                    Text(hint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun WalletFaceSwitchRow(
    label: String,
    checked: Boolean,
    first: Boolean,
    last: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = connectedRowShape(first, last)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .hoverable(interaction)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .toggleable(
                value = checked,
                enabled = enabled,
                interactionSource = interaction,
                indication = LocalIndication.current,
                role = Role.Switch,
                onValueChange = onChange,
            ),
        color = if (hovered && enabled) colors.surfaceContainerHigh else colors.surfaceContainer,
        shape = shape,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        }
    }
}
