package com.monicapass.kmp.ui.secondary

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
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.components.LocalStartupSearchRequest
import com.monicapass.kmp.ui.components.initialSearchTextFieldValue
import com.monicapass.kmp.ui.components.reconcileSearchTextFieldValue
import com.monicapass.kmp.ui.desktop.DesktopCommand
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.RegisterDesktopCommand
import com.monicapass.kmp.ui.desktop.desktopHairlineColor
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DesktopVaultToolbar(state: VaultAppState, onBack: (() -> Unit)?) {
    var newItem by remember(state.desktopSessionVersion) { mutableStateOf(false) }
    val enabled = !state.editorSaveBusy
    RegisterDesktopCommand(DesktopCommand.NEW, enabled) { newItem = true }
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("vault-toolbar")) {
        val toolbarWidth = maxWidth
        val effectiveWidth = toolbarWidth / LocalDensity.current.fontScale.coerceAtLeast(1f)
        val compact = effectiveWidth < 510.dp
        val wide = effectiveWidth >= 740.dp
        Row(
            Modifier.fillMaxWidth().padding(horizontal = if (compact) 12.dp else 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
        ) {
            if (wide || onBack != null) {
                Row(if (wide) Modifier.weight(1f) else Modifier, verticalAlignment = Alignment.CenterVertically) {
                    if (onBack != null) {
                        val back = stringResource(Res.string.nav_v2_vault_short)
                        DesktopTooltip(back) {
                            IconButton(onBack, Modifier.size(38.dp).testTag("return-to-unified-vault"), enabled = enabled) {
                                Icon(MonicaIcons.Navigation.back, back, Modifier.size(20.dp))
                            }
                        }
                    }
                    if (wide) {
                        val prefs = state.vaultV2Preferences
                        val folder = state.categoryRecords.firstOrNull { it.id == prefs.categoryId }
                        val source = state.unifiedVaultSource
                        val heading = folder?.name ?: when (source) {
                            null -> stringResource(Res.string.providers_all)
                            "local" -> stringResource(Res.string.category_selection_menu_local_database)
                            else -> state.providers.sourceTiles().firstOrNull { it.key == source }?.name
                                ?: stringResource(Res.string.providers_all)
                        }
                        Text(heading, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            val searchSize = if (wide) Modifier.width((toolbarWidth * .5f).coerceAtMost(680.dp)) else Modifier.weight(1f)
            VaultToolbarSearch(state, wide, searchSize)
            Row(if (wide) Modifier.weight(1f) else Modifier,
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.widthIn(max = if (wide) toolbarWidth / 4 - 60.dp else toolbarWidth * .42f)) {
                    val label = stringResource(Res.string.providers_new_entry)
                    DesktopTooltip("$label · ${DesktopCommand.NEW.shortcut}") {
                        val shape = RoundedCornerShape(12.dp)
                        if (compact) {
                            FilledIconButton({ newItem = true }, Modifier.size(40.dp).testTag("vault-new"),
                                enabled = enabled, shape = shape) {
                                Icon(MonicaIcons.Action.add, label, Modifier.size(20.dp))
                            }
                        } else {
                            Button({ newItem = true }, Modifier.height(40.dp).testTag("vault-new"),
                                enabled = enabled, shape = shape, contentPadding = PaddingValues(horizontal = 14.dp)) {
                                Icon(MonicaIcons.Action.add, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    VaultCreateMenu(state, newItem) { newItem = false }
                }
                VaultMoreButton(state)
            }
        }
        HorizontalDivider(Modifier.align(Alignment.BottomCenter), color = desktopHairlineColor())
    }
}

@Composable
private fun VaultToolbarSearch(state: VaultAppState, wide: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val startupSearch = LocalStartupSearchRequest.current
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    var focused by remember { mutableStateOf(false) }
    val query = state.unifiedVaultQuery
    var editing by remember(state.desktopSessionVersion) { mutableStateOf(initialSearchTextFieldValue(query)) }
    val value = reconcileSearchTextFieldValue(editing, query)
    SideEffect { if (editing != value) editing = value }
    RegisterDesktopCommand(DesktopCommand.SEARCH) {
        editing = value.copy(selection = TextRange(0, query.length))
        focusRequester.requestFocus()
    }
    LaunchedEffect(startupSearch, windowFocused) {
        if (windowFocused && startupSearch?.invoke() == true) focusRequester.requestFocus()
    }
    val label = stringResource(Res.string.search)
    BasicTextField(
        value = value,
        onValueChange = { incoming ->
            val text = incoming.text.take(256)
            editing = if (text == incoming.text) incoming else initialSearchTextFieldValue(text)
            if (query != text) state.unifiedVaultQuery = text
        },
        modifier = modifier.focusRequester(focusRequester).onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = label }.testTag("topbar-search-input")
            .onPreviewKeyEvent { event ->
                if (event.key != Key.Escape || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (query.isNotEmpty()) state.unifiedVaultQuery = "" else focusManager.clearFocus()
                true
            },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        decorationBox = { input ->
            Surface(shape = RoundedCornerShape(12.dp),
                color = if (focused) colors.secondaryContainer else colors.surfaceContainerHigh) {
                Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).padding(start = 12.dp, end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DesktopTooltip(stringResource(Res.string.vault_search_syntax)) {
                        Icon(MonicaIcons.Action.search, null, Modifier.size(19.dp), tint = if (focused) colors.primary else colors.onSurfaceVariant)
                    }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) Text(label, style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        input()
                    }
                    if (query.isNotEmpty()) {
                        IconButton({ state.unifiedVaultQuery = ""; focusRequester.requestFocus() },
                            Modifier.size(32.dp).testTag("vault-search-clear")) {
                            Icon(MonicaIcons.Action.clear, stringResource(Res.string.clear_search), Modifier.size(18.dp))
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
