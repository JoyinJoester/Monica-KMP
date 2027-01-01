package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.components.monicaContentSizeMotion
import com.monicapass.kmp.ui.icons.MonicaIcons
import java.io.File
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private enum class Workflow(val label: StringResource, val icon: ImageVector, val service: String? = null) {
    ASSISTANT(Res.string.workflow_assistant, MonicaIcons.Settings.quickSetup),
    MODELS(Res.string.workflow_models, MonicaIcons.Field.key, "openai"),
    GITHUB(Res.string.version_info_github_label, MonicaIcons.Action.code, "github"),
    ENVIRONMENT(Res.string.workflow_development, MonicaIcons.Settings.terminal),
    CONNECTED(Res.string.workflow_connected, MonicaIcons.Action.link),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AgentWorkflows(bridge: DesktopLoginBridge, binary: File) {
    val manager = LocalClientAccess.current
    val agents = bridge.agents
    var current by remember { mutableStateOf(Workflow.ASSISTANT) }
    var adding by remember { mutableStateOf<String?>(null) }
    val approvals = manager?.sessions.orEmpty().sumOf { it.approvals.size }
    val connections = agents.pairings.entries.size + agents.active.size + agents.paused.size +
        manager?.sessions.orEmpty().count { !it.stopped }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Workflow.entries.forEach { item ->
            ExpressiveFilterChip(selected = current == item, onClick = {
                if (item.service != null) adding = item.service else current = item
            }, enabled = item.service == null || manager != null, modifier = Modifier.testTag("agent-flow-$item"),
                label = {
                    val count = if (item == Workflow.CONNECTED && connections > 0) " · $connections" else ""
                    Text(stringResource(item.label) + count)
                }, leadingIcon = { Icon(item.icon, null, Modifier.size(18.dp)) })
        }
    }
    if (approvals > 0 && current != Workflow.CONNECTED) {
        FilledTonalButton({ current = Workflow.CONNECTED }) {
            Text(stringResource(Res.string.ca_approval) + " · $approvals")
        }
    }
    Column(Modifier.fillMaxWidth().monicaContentSizeMotion(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (current) {
            Workflow.CONNECTED -> {
                AgentCenter(bridge, binary, connectionsOnly = true)
                ClientAccessDashboard()
            }
            Workflow.ENVIRONMENT -> EnvironmentSettings(bridge)
            else -> AgentCenter(bridge, binary, connectionsOnly = false)
        }
    }
    adding?.let { service ->
        if (manager != null) ClientAccessForm(manager, dismiss = { adding = null }, done = {
            adding = null
            current = Workflow.CONNECTED
        }, initialService = service)
    }
}
