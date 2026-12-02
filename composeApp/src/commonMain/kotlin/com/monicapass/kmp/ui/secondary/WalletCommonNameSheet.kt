package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.AdaptiveModalPanel

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.CommonNameSuggestions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun WalletCommonNameSheet(suggestions: CommonNameSuggestions, currentName: String,
    onDismiss: () -> Unit, onSelect: (String) -> Unit, onSave: suspend (String) -> Boolean) {
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(confirmValueChange = { !busy })
    AdaptiveModalPanel(onDismissRequest = { if (!busy) onDismiss() }, sheetState = sheet,
        modifier = Modifier.testTag("common_name_sheet"),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.AutoAwesome, null, tint = MaterialTheme.colorScheme.secondary)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(Res.string.common_name_fill_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(Res.string.common_name_fill_empty_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NameCount(suggestions.templates.size, Icons.Default.Person, MaterialTheme.colorScheme.secondaryContainer,
                    MaterialTheme.colorScheme.onSecondaryContainer, "common_name_template_count")
                NameCount(suggestions.analyzed.size, Icons.Default.AutoAwesome, MaterialTheme.colorScheme.tertiaryContainer,
                    MaterialTheme.colorScheme.onTertiaryContainer, "common_name_analyzed_count")
            }
            if (suggestions.templates.isEmpty() && suggestions.analyzed.isEmpty()) {
                Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(Res.string.common_name_fill_empty), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                        Text(stringResource(Res.string.common_name_fill_empty_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            suggestions.templates.forEachIndexed { index, template ->
                NameCard(template.content, false, !busy, "common_name_template_$index") { onSelect(template.content) }
            }
            suggestions.analyzed.forEachIndexed { index, candidate ->
                NameCard(candidate.value, true, !busy, "common_name_analyzed_$index") { onSelect(candidate.value) }
            }
            if (failed) Text(stringResource(Res.string.save_failed), color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("common_name_save_error"))
            if (currentName.isNotBlank() && !suggestions.hasTemplate(currentName)) {
                Button(onClick = {
                    if (!busy) {
                        busy = true; failed = false
                        scope.launch {
                            try { failed = !onSave(currentName.trim()) }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { failed = true }
                            finally { busy = false }
                        }
                    }
                }, enabled = !busy, modifier = Modifier.fillMaxWidth().testTag("common_name_save"), shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer)) {
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp).testTag("common_name_save_busy"), strokeWidth = 2.dp)
                    else Icon(Icons.Default.Save, null)
                    Spacer(Modifier.width(8.dp)); Text(stringResource(Res.string.common_name_fill_save_template))
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun NameCount(count: Int, icon: ImageVector, container: Color, content: Color, tag: String) {
    Surface(shape = RoundedCornerShape(18.dp), color = container) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = content)
            Text(count.toString(), color = content, style = MaterialTheme.typography.labelLarge, modifier = Modifier.testTag(tag))
        }
    }
}

@Composable
private fun NameCard(name: String, analyzed: Boolean, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val content = if (analyzed) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSecondaryContainer
    Card(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().testTag(tag), shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = if (analyzed) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.secondaryContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp, pressedElevation = 3.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (analyzed) Icons.Default.AutoAwesome else Icons.Default.Person, null, tint = content)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (analyzed) Text(stringResource(Res.string.common_name_fill_from_analysis), style = MaterialTheme.typography.labelMedium,
                    color = content.copy(alpha = .76f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (analyzed) Text(stringResource(Res.string.common_name_fill_from_analysis), style = MaterialTheme.typography.bodySmall,
                    color = content.copy(alpha = .8f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
