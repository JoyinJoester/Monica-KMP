package com.monicapass.kmp.ui.components

import monica_kmp.composeapp.generated.resources.select
import androidx.compose.ui.text.style.TextOverflow
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import org.jetbrains.compose.resources.stringResource
import monica_kmp.composeapp.generated.resources.more_options
import monica_kmp.composeapp.generated.resources.Res
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.desktop.DesktopMenuDefaults
import com.monicapass.kmp.ui.desktop.isDesktopUi
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background

/** Keep secondary actions anchored to their owner, including in scrolling lists. */
@Composable
internal fun MoreActionsButton(actions: List<ActionStripItem>, modifier: Modifier = Modifier) {
    if (actions.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val label = stringResource(Res.string.more_options)
    Box {
        DesktopTooltip(label) {
            FilledTonalIconButton(onClick = { expanded = true }, modifier = modifier) {
                Icon(MonicaIcons.Action.more, label)
            }
        }
        MonicaDropdownMenu(expanded, { expanded = false }) {
            actions.forEach { action ->
                MonicaDropdownMenuItem(
                    text = { Text(action.contentDescription) },
                    leadingIcon = { Icon(action.icon, null) },
                    enabled = action.enabled,
                    destructive = action.tint == MaterialTheme.colorScheme.error,
                    modifier = action.modifier,
                    onClick = {
                        expanded = false
                        action.onClick()
                    },
                )
            }
        }
    }
}

/** One visible selection for long or variable lists. The popup owns scrolling and keyboard focus. */
@Composable
internal fun ChoiceMenu(
    labels: List<String>,
    selectedIndex: Int,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    placeholder: String = stringResource(Res.string.select),
    itemModifier: (Int) -> Modifier = { Modifier },
    onSelect: (Int) -> Unit,
) {
    val available = enabled && labels.isNotEmpty()
    var expanded by remember(available) { mutableStateOf(false) }
    Box(modifier) {
        FilledTonalButton(onClick = { expanded = true }, enabled = available) {
            Text(labels.getOrNull(selectedIndex) ?: placeholder, Modifier.weight(1f, fill = false),
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(8.dp))
            Icon(if (expanded) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore, null, Modifier.size(18.dp))
        }
        MonicaDropdownMenu(expanded, { expanded = false }, style = MonicaMenuStyle.CHOICE) {
            labels.forEachIndexed { index, label ->
                MonicaDropdownMenuItem(
                    text = { Text(label) },
                    selected = index == selectedIndex,
                    modifier = itemModifier(index),
                    onClick = {
                        expanded = false
                        onSelect(index)
                    },
                )
            }
        }
    }
}

enum class MonicaMenuStyle { ACTION, EDITOR, CHOICE }

/** Keep Material's positioning, focus handling and scrolling on both platforms. */
@Composable
fun MonicaDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    scrollState: ScrollState = rememberScrollState(),
    properties: PopupProperties = PopupProperties(focusable = true),
    style: MonicaMenuStyle = MonicaMenuStyle.ACTION,
    content: @Composable ColumnScope.() -> Unit,
) {
    val desktop = isDesktopUi
    DropdownMenu(
        expanded = expanded, onDismissRequest = onDismissRequest,
        modifier = if (desktop) modifier.widthIn(DesktopMenuDefaults.minWidth, DesktopMenuDefaults.scaledMaxWidth())
        else modifier.widthIn(min = if (style == MonicaMenuStyle.ACTION) 220.dp else 224.dp,
            max = if (style == MonicaMenuStyle.ACTION) 260.dp else 320.dp),
        offset = offset, scrollState = scrollState, properties = properties,
        shape = RoundedCornerShape(if (desktop) DesktopMenuDefaults.radius else if (style == MonicaMenuStyle.ACTION) 20.dp else 24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp, shadowElevation = if (desktop || style == MonicaMenuStyle.ACTION) 10.dp else 6.dp,
        content = content,
    )
}

/** Exposed fields keep the width of their anchor. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExposedDropdownMenuBoxScope.MonicaExposedDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    ExposedDropdownMenu(
        expanded = expanded, onDismissRequest = onDismissRequest, modifier = modifier,
        shape = RoundedCornerShape(if (isDesktopUi) DesktopMenuDefaults.radius else 24.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp, shadowElevation = if (isDesktopUi) 10.dp else 6.dp,
        content = content,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonicaDropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    colors: MenuItemColors? = null,
    contentPadding: PaddingValues = if (isDesktopUi) PaddingValues(horizontal = 10.dp, vertical = 4.dp)
        else PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    interactionSource: MutableInteractionSource? = null,
    destructive: Boolean = false,
    selected: Boolean? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val foreground = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    val itemColors = colors ?: MenuDefaults.itemColors(textColor = foreground, leadingIconColor = foreground)
    if (isDesktopUi) {
        val scheme = MaterialTheme.colorScheme
        val disabled = scheme.onSurface.copy(alpha = .38f)
        val label = if (enabled) itemColors.textColor else itemColors.disabledTextColor
        val icon = if (enabled) itemColors.leadingIconColor else itemColors.disabledLeadingIconColor
        val trailing = if (enabled) itemColors.trailingIconColor else itemColors.disabledTrailingIconColor
        Row(
            modifier.fillMaxWidth().padding(horizontal = DesktopMenuDefaults.padding)
                .clip(RoundedCornerShape(DesktopMenuDefaults.rowRadius))
                .background(if (selected == true) scheme.secondaryContainer else Color.Transparent)
                .then(if (selected == null) Modifier else Modifier.semantics { this.selected = selected })
                .rowAction(enabled, if (selected == null) Role.Button else Role.RadioButton, source, onClick)
                .heightIn(min = DesktopMenuDefaults.rowHeight).padding(contentPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DesktopMenuDefaults.gap),
        ) {
            if (leadingIcon != null) DesktopMenuIcon(icon, leadingIcon)
            Box(Modifier.weight(1f)) {
                CompositionLocalProvider(LocalContentColor provides label) { ProvideTextStyle(DesktopMenuDefaults.labelStyle(), text) }
            }
            if (trailingIcon != null) DesktopMenuIcon(trailing, trailingIcon)
            else if (selected == true) DesktopMenuIcon(if (enabled) scheme.primary else disabled) {
                Icon(MonicaIcons.Action.check, null)
            }
        }
        return
    }
    Surface(
        color = if (selected == true) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        shape = RoundedCornerShape(if (selected == true) 18.dp else 4.dp),
        modifier = if (selected != null) Modifier.padding(horizontal = 8.dp) else Modifier,
    ) {
        CompositionLocalProvider(LocalRippleConfiguration provides null) {
            DropdownMenuItem(
                text = { ProvideTextStyle(MaterialTheme.typography.bodyLarge, text) },
                onClick = onClick,
                modifier = modifier.rowMarker(source, enabled).then(if (selected == null) Modifier else Modifier.semantics {
                    this.selected = selected; role = Role.RadioButton
                }),
                leadingIcon = leadingIcon?.let { icon -> { MenuIcon(icon) } },
                trailingIcon = if (trailingIcon != null) {{ MenuIcon(trailingIcon) }} else if (selected == true) {
                    { Icon(MonicaIcons.Action.check, null, Modifier.size(22.dp)) }
                } else null,
                enabled = enabled, colors = itemColors, contentPadding = contentPadding,
                interactionSource = source,
            )
        }
    }
}

@Composable
private fun MenuIcon(content: @Composable () -> Unit) {
    Box(Modifier.size(22.dp), contentAlignment = androidx.compose.ui.Alignment.Center) { content() }
}

@Composable
private fun DesktopMenuIcon(tint: Color, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalContentColor provides tint) {
        Box(Modifier.size(DesktopMenuDefaults.iconSize), contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
fun MonicaMenuSurface(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = if (isDesktopUi) modifier.widthIn(DesktopMenuDefaults.minWidth, DesktopMenuDefaults.scaledMaxWidth())
            else modifier.widthIn(min = 220.dp, max = 260.dp),
        shape = RoundedCornerShape(if (isDesktopUi) DesktopMenuDefaults.radius else 20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp, shadowElevation = 10.dp,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = if (isDesktopUi) DesktopMenuDefaults.padding else 8.dp), content = content)
    }
}
