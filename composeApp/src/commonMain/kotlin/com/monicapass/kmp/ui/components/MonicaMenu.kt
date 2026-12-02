package com.monicapass.kmp.ui.components

import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.BorderStroke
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

enum class MonicaMenuStyle { ACTION, EDITOR, CHOICE }

/** Android menu tokens; Material's popup retains anchor, dismissal, focus and scrolling. */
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
    DropdownMenu(
        expanded = expanded, onDismissRequest = onDismissRequest,
        modifier = modifier.widthIn(min = if (style == MonicaMenuStyle.ACTION) 220.dp else 224.dp,
            max = if (style == MonicaMenuStyle.ACTION) 260.dp else 320.dp),
        offset = offset, scrollState = scrollState, properties = properties,
        shape = RoundedCornerShape(if (style == MonicaMenuStyle.ACTION) 20.dp else 24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp, shadowElevation = if (style == MonicaMenuStyle.ACTION) 10.dp else 6.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .28f)),
        content = content,
    )
}

/** Keep exposed-field width/anchor behavior while sharing Android's choice surface. */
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
        shape = RoundedCornerShape(24.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp, shadowElevation = 6.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .28f)),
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
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    interactionSource: MutableInteractionSource? = null,
    destructive: Boolean = false,
    selected: Boolean? = null,
) {
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val foreground = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    val itemColors = colors ?: MenuDefaults.itemColors(textColor = foreground, leadingIconColor = foreground)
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

/** Pointer-anchored desktop menus share the same Android surface and item components. */
@Composable
fun MonicaMenuSurface(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.widthIn(min = 220.dp, max = 260.dp),
        shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp, shadowElevation = 10.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .28f)),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp), content = content)
    }
}
