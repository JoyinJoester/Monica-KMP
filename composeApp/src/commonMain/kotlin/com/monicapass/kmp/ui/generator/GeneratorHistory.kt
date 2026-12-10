package com.monicapass.kmp.ui.generator

import com.monicapass.kmp.ui.AdaptiveModalPanel

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.isDesktopUi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun GeneratorHistorySheet(state: VaultAppState, onDismiss: () -> Unit, onFilter: () -> Unit) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalSensitiveClipboard.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val records = state.generatorHistory.filter { it.mode !in state.generatorPreferences.historyHiddenModes }
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    fun close(after: () -> Unit = {}) { scope.launch { if (!isDesktopUi) sheet.hide(); onDismiss(); after() } }
    AdaptiveModalPanel(onDismissRequest = { close() }, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().padding(if (desktop) 20.dp else 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(Res.string.history),
                    style = if (desktop) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                )
                IconButton(onClick = { close(onFilter) }) { Icon(MonicaIcons.Action.filter, stringResource(Res.string.filter_history)) }
            }
            if (records.isEmpty()) Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = if (desktop) MaterialShapes.Cookie9Sided.toShape() else RoundedCornerShape(18.dp),
                    color = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                ) {
                    Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                        Icon(MonicaIcons.Action.history, null, Modifier.size(28.dp))
                    }
                }
                Text(stringResource(Res.string.no_history), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(Res.string.generator_history_description), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
            } else {
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(records, key = { it.id }) { record ->
                        var visible by remember(record.id) { mutableStateOf(false) }
                        var copied by remember(record.id) { mutableStateOf(false) }
                        var saved by remember(record.id) { mutableStateOf(false) }
                        var saving by remember(record.id) { mutableStateOf(false) }
                        val mode = GeneratorMode.entries.firstOrNull { it.name == record.mode }
                        val title = mode?.let { stringResource(it.title) } ?: record.mode
                        val date = remember(record.createdAtEpochMillis) { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(record.createdAtEpochMillis)) }
                        val notes = stringResource(Res.string.saved_from_generator_history, date)
                        Card(
                            shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(16.dp),
                            border = if (desktop) desktopCardBorder() else null,
                            colors = CardDefaults.cardColors(containerColor = if (desktop) colors.surfaceContainerLow else colors.surfaceVariant.copy(alpha = .5f)),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (desktop) {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp),
                                        color = colors.surfaceContainerLowest,
                                        border = desktopCardBorder(),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                if (visible) record.value else "••••••••••",
                                                Modifier.weight(1f),
                                                style = MaterialTheme.typography.titleMedium,
                                                fontFamily = FontFamily.Monospace,
                                            )
                                            IconButton(onClick = { visible = !visible }) { Icon(if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility, stringResource(if (visible) Res.string.hide_password else Res.string.show_password)) }
                                            IconButton(onClick = { scope.launch { clipboard.copySensitive(record.value); copied = true } }) { Icon(if (copied) MonicaIcons.Action.check else MonicaIcons.Action.copy, stringResource(Res.string.copy)) }
                                            IconButton(onClick = { state.deleteGeneratedHistory(record.id) }) { Icon(MonicaIcons.Action.delete, stringResource(Res.string.delete), tint = colors.error) }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium, color = colors.onSurface)
                                            Text(date, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                        }
                                        FilledTonalButton(
                                            enabled = !saved && !saving,
                                            onClick = {
                                                saving = true
                                                scope.launch {
                                                    try { saved = state.saveGeneratedPasswordDraft(PasswordEntryDraft(title = title, password = record.value, notes = notes)) } finally { saving = false }
                                                }
                                            },
                                            shapes = ButtonDefaults.shapes(),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        ) {
                                            if (saving) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Icon(if (saved) MonicaIcons.Action.check else MonicaIcons.Action.save, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(stringResource(if (saved) Res.string.saved_to_vault else Res.string.save_to_vault))
                                        }
                                    }
                                } else {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            if (visible) record.value else "••••••••••",
                                            Modifier.weight(1f),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontFamily = FontFamily.Monospace,
                                        )
                                        IconButton(onClick = { visible = !visible }) { Icon(if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility, stringResource(if (visible) Res.string.hide_password else Res.string.show_password)) }
                                        IconButton(onClick = { scope.launch { clipboard.copySensitive(record.value); copied = true } }) { Icon(if (copied) MonicaIcons.Action.check else MonicaIcons.Action.copy, stringResource(Res.string.copy)) }
                                        IconButton(onClick = { state.deleteGeneratedHistory(record.id) }) { Icon(MonicaIcons.Action.delete, stringResource(Res.string.delete), tint = colors.error) }
                                    }
                                    Column {
                                        Text(title, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                        Text(date, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
                                    }
                                    Button(
                                        enabled = !saved && !saving,
                                        onClick = {
                                            saving = true
                                            scope.launch {
                                                try { saved = state.saveGeneratedPasswordDraft(PasswordEntryDraft(title = title, password = record.value, notes = notes)) } finally { saving = false }
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        shapes = ButtonDefaults.shapes(),
                                        colors = ButtonDefaults.buttonColors(containerColor = colors.secondaryContainer, contentColor = colors.onSecondaryContainer),
                                    ) {
                                        if (saving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(if (saved) MonicaIcons.Action.check else MonicaIcons.Action.save, null)
                                        Spacer(Modifier.width(8.dp)); Text(stringResource(if (saved) Res.string.saved_to_vault else Res.string.save_to_vault))
                                    }
                                }
                            }
                        }
                    }
                }
                Button(
                    onClick = state::clearGeneratedHistory,
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.errorContainer, contentColor = colors.onErrorContainer),
                ) { Text(stringResource(Res.string.clear_history)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun GeneratorHistoryFilter(state: VaultAppState, onDismiss: () -> Unit) {
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    AdaptiveModalPanel(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(if (desktop) 20.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                stringResource(Res.string.select_history_types),
                style = if (desktop) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(stringResource(Res.string.history_filter_description), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            if (desktop) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = DesktopExpressive.pane,
                    color = colors.surfaceContainerLow,
                    border = desktopCardBorder(),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        val modes = GeneratorMode.entries.filter { it != GeneratorMode.SSH_KEY && it != GeneratorMode.GPG_KEY }
                        modes.forEachIndexed { index, mode ->
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(mode.icon, null, Modifier.size(18.dp), tint = colors.primary)
                                Text(stringResource(mode.label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Switch(mode.name !in state.generatorPreferences.historyHiddenModes, { enabled ->
                                    val current = state.generatorPreferences
                                    state.updateGeneratorPreferences(current.copy(historyHiddenModes = if (enabled) current.historyHiddenModes - mode.name else (current.historyHiddenModes + mode.name).distinct()))
                                })
                            }
                            if (index < modes.lastIndex) {
                                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.22f))
                            }
                        }
                    }
                }
                Button(
                    onClick = onDismiss,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.align(Alignment.End),
                ) { Text(stringResource(Res.string.confirm)) }
            } else {
                GeneratorMode.entries.filter { it != GeneratorMode.SSH_KEY && it != GeneratorMode.GPG_KEY }.forEach { mode ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(mode.label), Modifier.weight(1f))
                        Switch(mode.name !in state.generatorPreferences.historyHiddenModes, { enabled ->
                            val current = state.generatorPreferences
                            state.updateGeneratorPreferences(current.copy(historyHiddenModes = if (enabled) current.historyHiddenModes - mode.name else (current.historyHiddenModes + mode.name).distinct()))
                        })
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text(stringResource(Res.string.confirm)) }
            }
        }
    }
}
