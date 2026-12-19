package com.monicapass.kmp.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.layout.Layout
import com.monicapass.kmp.ui.desktop.DesktopCommand
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.RegisterDesktopCommand
import com.monicapass.kmp.ui.desktop.desktopHairlineColor
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal val DesktopToolbarControlSize = 40.dp
internal val DesktopToolbarControlShape = RoundedCornerShape(12.dp)

/** Shared desktop page chrome. Search stays centered while the title and page actions occupy balanced rails. */
@Composable
internal fun DesktopPageToolbar(
    modifier: Modifier = Modifier,
    tag: String = "desktop-page-toolbar",
    leading: @Composable RowScope.(compact: Boolean, wide: Boolean) -> Unit = { _, _ -> },
    search: (@Composable BoxScope.(wide: Boolean) -> Unit)? = null,
    actions: @Composable RowScope.(compact: Boolean, wide: Boolean) -> Unit = { _, _ -> },
) {
    BoxWithConstraints(modifier.fillMaxWidth().testTag(tag)) {
        val effectiveWidth = maxWidth / LocalDensity.current.fontScale.coerceAtLeast(1f)
        val compact = effectiveWidth < 510.dp
        val wide = effectiveWidth >= 740.dp
        val inset = if (compact) 10.dp else 16.dp
        val gap = if (compact) 6.dp else 12.dp
        Surface(color = MaterialTheme.colorScheme.surface) {
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides DesktopToolbarControlSize, LocalToolbarWide provides wide) {
                Box {
                    Layout(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 10.dp),
                        content = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ProvideTextStyle(MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)) {
                                    leading(compact, wide)
                                }
                            }
                            Box(contentAlignment = Alignment.Center) { search?.invoke(this, wide) }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                actions(compact, wide)
                            }
                        },
                    ) { children, constraints ->
                        val width = constraints.maxWidth
                        val loose = constraints.copy(minWidth = 0, minHeight = 0)
                        val end = children[2].measure(loose)
                        val titleSpace = (width - end.width - gap.roundToPx()).coerceAtLeast(0)
                        val start = children[0].measure(loose.copy(maxWidth = if (search == null) titleSpace else minOf(width / 4, titleSpace)))
                        val left = if (start.width == 0) 0 else start.width + gap.roundToPx()
                        val right = if (end.width == 0) 0 else end.width + gap.roundToPx()
                        val available = (width - left - right).coerceAtLeast(0)
                        val target = if (wide) minOf(680.dp.roundToPx(), width / 2 + inset.roundToPx()) else available
                        val fieldWidth = if (search == null) 0 else minOf(target, available)
                        val field = children[1].measure(loose.copy(minWidth = fieldWidth, maxWidth = fieldWidth))
                        val x = ((width - fieldWidth) / 2).coerceIn(left, left + available - fieldWidth)
                        val height = maxOf(DesktopToolbarControlSize.roundToPx(), start.height, field.height, end.height)
                        layout(width, height) {
                            start.placeRelative(0, (height - start.height) / 2)
                            field.placeRelative(x, (height - field.height) / 2)
                            end.placeRelative(width - end.width, (height - end.height) / 2)
                        }
                    }
                    androidx.compose.material3.HorizontalDivider(
                        Modifier.align(Alignment.BottomCenter), color = desktopHairlineColor(),
                    )
                }
            }
        }
    }
}

@Composable
internal fun DesktopDetailToolbar(
    title: String,
    onBack: (() -> Unit)?,
    tag: String = "desktop-detail-toolbar",
    backLabel: String = stringResource(Res.string.back),
    backEnabled: Boolean = true,
    backModifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    DesktopPageToolbar(
        tag = tag,
        leading = { _, _ ->
            if (onBack != null) DesktopTooltip(backLabel) {
                IconButton(onClick = onBack, enabled = backEnabled, modifier = backModifier.size(DesktopToolbarControlSize)) {
                    Icon(MonicaIcons.Navigation.back, backLabel, Modifier.size(20.dp))
                }
            }
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        actions = { _, _ -> actions() },
    )
}

private val LocalToolbarWide = compositionLocalOf { false }

@Composable
internal fun DesktopToolbarSearch(
    query: String,
    onQueryChange: (String) -> Unit,
    label: String,
    wide: Boolean,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester = remember { FocusRequester() },
    enabled: Boolean = true,
    searchTag: String = "topbar-search-input",
    clearTag: String = "topbar-search-clear",
    clearLabel: String = stringResource(Res.string.clear_search),
    hint: String = label,
    limit: Int = Int.MAX_VALUE,
    registerShortcut: Boolean = true,
    onExpandedChange: (Boolean) -> Unit = {},
    backEnabled: Boolean = true,
    onSubmit: (() -> Unit)? = null,
    submitLabel: String = stringResource(Res.string.search),
) {
    val colors = MaterialTheme.colorScheme
    val focusManager = LocalFocusManager.current
    val startupSearch = LocalStartupSearchRequest.current
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    var focused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(initialSearchTextFieldValue(query)) }
    val value = reconcileSearchTextFieldValue(editing, query)
    SideEffect { if (editing != value) editing = value }
    if (registerShortcut) RegisterDesktopCommand(DesktopCommand.SEARCH, enabled) {
        editing = value.copy(selection = TextRange(0, query.length))
        focusRequester.requestFocus()
    }
    LaunchedEffect(startupSearch, windowFocused) {
        if (registerShortcut && enabled && windowFocused && startupSearch?.invoke() == true) focusRequester.requestFocus()
    }
    BasicTextField(
        value = value,
        onValueChange = { incoming ->
            val text = incoming.text.take(limit)
            editing = if (text == incoming.text) incoming else initialSearchTextFieldValue(text)
            if (query != text) onQueryChange(text)
        },
        enabled = enabled,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit?.invoke() }, onDone = { onSubmit?.invoke() }),
        modifier = modifier.fillMaxWidth().focusRequester(focusRequester).onFocusChanged {
            if (it.isFocused && !focused) onExpandedChange(true)
            focused = it.isFocused
        }
            .semantics { contentDescription = label }.testTag(searchTag)
            .onPreviewKeyEvent { event ->
                if (!backEnabled || event.key != Key.Escape || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (query.isNotEmpty()) onQueryChange("") else { focusManager.clearFocus(); onExpandedChange(false) }
                true
            },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        decorationBox = { input ->
            Surface(shape = DesktopToolbarControlShape,
                color = if (focused) colors.secondaryContainer else colors.surfaceContainerHigh) {
                Row(Modifier.fillMaxWidth().heightIn(min = DesktopToolbarControlSize).padding(start = 12.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DesktopTooltip(hint) {
                        Icon(MonicaIcons.Action.search, null, Modifier.size(19.dp), tint = if (focused) colors.primary else colors.onSurfaceVariant)
                    }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) Text(label, style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        input()
                    }
                    if (onSubmit != null) {
                        IconButton(onSubmit, Modifier.size(32.dp).testTag("topbar-search-submit"), enabled = enabled) {
                            Icon(MonicaIcons.Action.search, submitLabel, Modifier.size(18.dp))
                        }
                    }
                    if (query.isNotEmpty()) {
                        IconButton({ onQueryChange(""); focusRequester.requestFocus() },
                            Modifier.size(32.dp).testTag(clearTag), enabled = enabled) {
                            Icon(MonicaIcons.Action.clear, clearLabel, Modifier.size(18.dp))
                        }
                    } else if (wide && !focused) {
                        Text(DesktopCommand.SEARCH.shortcut, Modifier.padding(end = 8.dp),
                            style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    }
                }
            }
        },
    )
}

@Composable
internal fun DesktopToolbarAdd(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    compact: Boolean = !LocalToolbarWide.current,
    tooltip: String = label,
    onClick: () -> Unit,
) {
    DesktopTooltip(tooltip) {
        if (compact) {
            FilledIconButton(onClick, modifier.size(DesktopToolbarControlSize), enabled = enabled, shape = DesktopToolbarControlShape) {
                Icon(MonicaIcons.Action.add, label, Modifier.size(20.dp))
            }
        } else {
            Button(onClick, modifier.widthIn(max = 156.dp).height(DesktopToolbarControlSize).semantics { contentDescription = label },
                enabled = enabled, shape = DesktopToolbarControlShape,
                contentPadding = PaddingValues(horizontal = 14.dp)) {
                Icon(MonicaIcons.Action.add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
