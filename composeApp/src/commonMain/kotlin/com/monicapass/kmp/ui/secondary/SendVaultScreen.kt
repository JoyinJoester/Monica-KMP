package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons

/**
 * Android's Send page is backed by Bitwarden Send. Monica Server currently
 * contains only a WebUI mock and no API implementation, so Windows exposes the
 * real entry point and an explicit unavailable state instead of pretending a
 * share was created.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendVaultScreen(state: VaultAppState, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = {
            SecondaryExpressiveTopBar(
                state = state,
                title = "Send",
                searchHint = "搜索 Send",
                actions = {
                    IconButton(onClick = {}, enabled = false) {
                        Icon(MonicaIcons.Action.refresh, contentDescription = "刷新")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(PaddingValues(20.dp)),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(MonicaIcons.Action.cloudOff, contentDescription = null, modifier = Modifier.size(48.dp), tint = androidx.compose.material3.MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(14.dp))
                    Text("尚未连接 Send 服务", style = androidx.compose.material3.MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Android 版依赖 Bitwarden Send；当前 Monica Server 没有可调用的 Send API，Windows 端不会伪造创建或同步成功。",
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
