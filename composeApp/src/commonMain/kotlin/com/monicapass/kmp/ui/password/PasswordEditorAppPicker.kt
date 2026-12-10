package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.platform.DiscoveredApp
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun PasswordEditorAppPicker(
    onDiscoverApps: suspend (String) -> List<DiscoveredApp>,
    onDismiss: () -> Unit,
    onSelected: (DiscoveredApp) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<DiscoveredApp>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun search() {
        if (busy) return
        busy = true
        scope.launch {
            try { apps = runCatching { onDiscoverApps(query) }.getOrDefault(emptyList()) }
            finally { busy = false }
        }
    }
    LaunchedEffect(Unit) { search() }
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        title = { Text(stringResource(Res.string.select_app)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        query,
                        { query = it },
                        label = { Text(stringResource(Res.string.search)) },
                        singleLine = true,
                        shape = if (desktop) com.monicapass.kmp.ui.desktop.DesktopExpressive.field else OutlinedTextFieldDefaults.shape,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = ::search, enabled = !busy) { Icon(MonicaIcons.Action.search, stringResource(Res.string.search)) }
                }
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(if (desktop) 6.dp else 0.dp),
                ) {
                    items(apps, key = DiscoveredApp::packageName) { app ->
                        if (desktop) {
                            Surface(
                                onClick = { onSelected(app) },
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                                color = colors.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(app.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(app.packageName, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                }
                            }
                        } else {
                            TextButton(onClick = { onSelected(app) }, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.fillMaxWidth()) {
                                    Text(app.label, fontWeight = FontWeight.SemiBold)
                                    Text(app.packageName, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
}
