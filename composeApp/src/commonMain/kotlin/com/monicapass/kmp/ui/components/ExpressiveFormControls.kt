package com.monicapass.kmp.ui.components

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopFilledTextFieldColors
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons

/** Keep the mobile parent's spacing, join adjacent controls only in desktop forms. */
@Composable
internal fun FormFieldGroup(vararg fields: @Composable () -> Unit) {
    if (isDesktopUi) ConnectedFieldGroup(*fields) else fields.forEach { it() }
}

@Composable
internal fun ExpressiveFormField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    label: @Composable () -> Unit,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    supportingText: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    singleLine: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    shape: Shape = OutlinedTextFieldDefaults.shape,
) {
    if (!isDesktopUi) {
        OutlinedTextField(value, onValueChange, modifier, enabled = enabled, readOnly = readOnly,
            label = label, placeholder = placeholder, leadingIcon = leadingIcon, trailingIcon = trailingIcon,
            isError = isError, supportingText = supportingText, visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions, singleLine = singleLine, minLines = minLines, maxLines = maxLines, shape = shape)
        return
    }
    val colors = MaterialTheme.colorScheme
    val outline = connectedFieldShape(DesktopExpressive.banner)
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val ring = when {
        isError -> Modifier.border(2.dp, colors.error, outline)
        focused -> Modifier.border(2.dp, colors.primary, outline)
        else -> Modifier
    }
    TextField(value, onValueChange, modifier.then(ring), enabled = enabled, readOnly = readOnly,
        label = label, placeholder = placeholder, leadingIcon = leadingIcon, trailingIcon = trailingIcon,
        isError = isError, visualTransformation = visualTransformation, keyboardOptions = keyboardOptions,
        singleLine = singleLine, minLines = minLines, maxLines = maxLines, shape = outline, interactionSource = interactions,
        colors = desktopFilledTextFieldColors(if (focused) colors.surfaceContainerHighest else colors.surfaceContainerHigh))
    // Supporting text must stay outside the focus ring, including multi-line translations.
    if (supportingText != null && isError) {
        CompositionLocalProvider(LocalContentColor provides colors.error) {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                ProvideTextStyle(MaterialTheme.typography.bodySmall, supportingText)
            }
        }
    }
}

/** A mutually exclusive desktop choice. Fall back to whole rows when translated labels won't fit. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ConnectedChoiceGroup(
    labels: List<String>,
    selectedIndex: Int,
    enabled: (Int) -> Boolean = { true },
    itemModifier: (Int) -> Modifier = { Modifier },
    compact: Boolean = false,
    prominent: Boolean = false,
    onSelect: (Int) -> Unit,
) {
    if (labels.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    val activeColor = if (prominent) colors.primary else colors.secondaryContainer
    val activeContent = if (prominent) colors.onPrimary else colors.onSecondaryContainer
    val style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge
    val inset = if (compact) 6.dp else 10.dp
    val iconSize = if (compact) 14.dp else 16.dp
    val iconGap = if (compact) 4.dp else 6.dp
    val measurer = rememberTextMeasurer()
    val focus = remember(labels.size) { List(labels.size) { FocusRequester() } }
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        val padding = with(LocalDensity.current) {
            (inset * 2 + iconSize + iconGap + ButtonGroupDefaults.ConnectedSpaceBetween).roundToPx() + 2
        }
        val widths = labels.map { measurer.measure(it, style, maxLines = 1).size.width + padding }
        val equalWidths = widths.max() * labels.size <= constraints.maxWidth
        val stacked = labels.size == 1 || widths.sum() > constraints.maxWidth
        fun control(i: Int) = itemModifier(i).focusRequester(focus[i]).onPreviewKeyEvent { event ->
            val step = when (event.key) {
                Key.DirectionLeft -> if (!stacked) -direction else 0
                Key.DirectionRight -> if (!stacked) direction else 0
                Key.DirectionUp -> if (stacked) -1 else 0
                Key.DirectionDown -> if (stacked) 1 else 0
                else -> 0
            }
            if (step == 0 || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            for (offset in 1 until labels.size) {
                val next = (i + offset * step + labels.size) % labels.size
                if (enabled(next)) {
                    focus[next].requestFocus()
                    onSelect(next)
                    break
                }
            }
            true
        }
        if (stacked) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                labels.forEachIndexed { i, label ->
                    val checked = selectedIndex == i
                    val shape = connectedRowShape(i == 0, i == labels.lastIndex)
                    Surface(shape = shape, color = if (checked) activeColor else colors.surfaceContainerHigh,
                        contentColor = if (checked) activeContent else colors.onSurfaceVariant) {
                        Row(control(i).fillMaxWidth().clip(shape).selectable(checked, enabled(i), Role.RadioButton) { onSelect(i) }
                            .heightIn(min = 44.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            RadioButton(checked, onClick = null, enabled = enabled(i),
                                colors = RadioButtonDefaults.colors(selectedColor = activeContent))
                            Text(label, style = style, color = if (enabled(i)) LocalContentColor.current else colors.onSurface.copy(alpha = 0.38f))
                        }
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                labels.forEachIndexed { i, label ->
                    val checked = selectedIndex == i
                    ToggleButton(checked, { onSelect(i) }, enabled = enabled(i),
                        modifier = control(i).weight(if (equalWidths) 1f else widths[i].toFloat()).fillMaxHeight().heightIn(min = 44.dp).semantics { role = Role.RadioButton; selected = checked },
                        shapes = when (i) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            labels.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                        colors = ToggleButtonDefaults.colors(containerColor = colors.surfaceContainerHigh,
                            contentColor = colors.onSurfaceVariant, checkedContainerColor = activeColor,
                            checkedContentColor = activeContent),
                        contentPadding = PaddingValues(horizontal = inset, vertical = 8.dp)) {
                        if (checked) {
                            Icon(MonicaIcons.Action.check, null, Modifier.size(iconSize))
                            Spacer(Modifier.width(iconGap))
                        }
                        Text(label, textAlign = TextAlign.Center, style = style)
                    }
                }
            }
        }
    }
}

/** Keep a summary of the current settings visible while optional fields are folded. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun OptionsDisclosure(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    summary: String = "",
    hasError: Boolean = false,
    reduceAnimations: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(hasError) }
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxWidth().monicaContentSizeMotion(reduceAnimations), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            onClick = { expanded = !expanded },
            modifier = modifier.fillMaxWidth(),
            interactionSource = interactions,
            shape = rememberConnectedRowShape(0, 1, interactions, selected = expanded, reduceAnimations = reduceAnimations),
            color = if (expanded) colors.secondaryContainer else colors.surfaceContainer,
        ) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MonicaMorphingMedallion(
                    icon = if (hasError) MonicaIcons.Field.warning else icon, active = expanded,
                    idlePolygon = MaterialShapes.Circle, activePolygon = MaterialShapes.Cookie7Sided,
                    containerColor = when {
                        hasError -> colors.errorContainer
                        expanded -> colors.primary
                        else -> colors.primaryContainer
                    },
                    contentColor = when {
                        hasError -> colors.onErrorContainer
                        expanded -> colors.onPrimary
                        else -> colors.onPrimaryContainer
                    },
                    size = 36.dp, iconSize = 18.dp, rotationDegrees = 0f, reduceAnimations = reduceAnimations,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (!expanded && summary.isNotBlank()) {
                        Text(summary, style = MaterialTheme.typography.bodySmall,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = if (hasError) colors.error else colors.onSurfaceVariant)
                    }
                }
                DisclosureIcon(interactions, if (expanded) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore)
            }
        }
        if (expanded) content()
    }
}

@Composable
internal fun FormChoiceRow(
    label: String,
    options: List<Pair<String, String>>,
    value: String,
    select: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    Box {
        Surface(
            onClick = { open = true },
            enabled = options.isNotEmpty(),
            shape = connectedFieldShape(RoundedCornerShape(16.dp)),
            color = colors.surfaceContainerLowest,
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    Text(options.firstOrNull { it.first == value }?.second ?: "—", style = MaterialTheme.typography.bodyLarge)
                }
                Icon(if (open) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore, null, tint = colors.primary)
            }
        }
        MonicaDropdownMenu(open, { open = false }, style = MonicaMenuStyle.CHOICE) {
            options.forEach { (id, name) ->
                MonicaDropdownMenuItem(
                    text = { Text(name) }, selected = id == value,
                    onClick = { open = false; select(id) },
                )
            }
        }
    }
}
