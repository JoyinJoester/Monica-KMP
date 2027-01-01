package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.ui.components.connectedRowShape
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun OrganizationDialog(agents: DesktopAgentConnections, preview: OrganizationPreview) {
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var target by remember { mutableStateOf(preview.suggested) }
    val selected = remember { mutableStateMapOf<String, Boolean>() }
    var start by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf<Boolean?>(null) }
    val ready = !busy && finished == null && preview.current() && preview.source.current()
    fun dismiss() { if (!busy) agents.dismissOrganization() }
    AgentDialog("agent-organization", 560.dp, ::dismiss, title = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(shape = RoundedCornerShape(18.dp), color = colors.tertiaryContainer) {
                Icon(MonicaIcons.Action.folder, null, Modifier.padding(14.dp).size(26.dp))
            }
            Column {
                Text(stringResource(Res.string.workflow_organize), style = MaterialTheme.typography.headlineSmall)
                Text(preview.source.displayName(), style = MaterialTheme.typography.labelLarge, color = colors.primary)
            }
        }
    }, text = {
        when {
            busy -> LinearProgressIndicator(Modifier.fillMaxWidth())
            finished == true -> Text(stringResource(Res.string.workflow_moved, selected.size), Modifier.testTag("agent-moved"))
            !ready -> Text(stringResource(Res.string.kmp_ui_operation_failed), color = colors.error)
            preview.rows.isEmpty() -> Text(stringResource(Res.string.no_results))
            preview.targets.isEmpty() -> Text(stringResource(Res.string.workflow_no_destination))
            else -> {
                Text(preview.request.site + " → " + preview.request.group, style = MaterialTheme.typography.titleMedium)
                ClientChoice(stringResource(Res.string.kp_tools_destination), target, preview.targets.toList(), true) {
                    target = it
                    selected.clear()
                }
                Text(preview.root + " → " + (preview.targets[target] ?: "—"), color = colors.primary,
                    style = MaterialTheme.typography.labelLarge)
                val page = preview.rows.drop(start).take(12)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    page.forEachIndexed { index, row ->
                        val checked = row.id in selected
                        Surface(color = if (checked) colors.secondaryContainer else colors.surfaceContainerHigh,
                            shape = connectedRowShape(index == 0, index == page.lastIndex, outer = 20.dp)) {
                            Row(Modifier.fillMaxWidth().testTag("agent-organize-$index")
                                .toggleable(checked, role = Role.Checkbox) {
                                    if (it) selected[row.id] = true else selected.remove(row.id)
                                }.padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Checkbox(checked, null)
                                Column(Modifier.weight(1f)) {
                                    Text(row.title, style = MaterialTheme.typography.titleMedium)
                                    Text(listOfNotNull(maskedAccount(row.username), preview.request.site).joinToString(" · "),
                                        style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
                if (preview.rows.size > 12) FlowRow {
                    if (start > 0) TextButton({ start -= 12 }) { Text(stringResource(Res.string.desktop_shortcut_previous_page)) }
                    if (start + 12 < preview.rows.size) TextButton({ start += 12 }) { Text(stringResource(Res.string.desktop_shortcut_next_page)) }
                }
            }
        }
    }, dismissButton = {
        if (finished == null && !busy) TextButton(::dismiss) { Text(stringResource(Res.string.cancel)) }
    }, confirmButton = {
        if (finished != null) Button(::dismiss) { Text(stringResource(Res.string.confirm)) }
        else Button({
            val ids = selected.keys.toSet()
            val destination = checkNotNull(target)
            busy = true
            scope.launch {
                try {
                    agents.moveSelected(preview, ids, destination)
                    finished = true
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { finished = false }
                finally { busy = false }
            }
        }, Modifier.testTag("agent-move"), enabled = ready && selected.isNotEmpty() && target != null) {
            Text(stringResource(Res.string.move) + " · " + selected.size)
        }
    })
}
