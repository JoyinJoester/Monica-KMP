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
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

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
                title = stringResource(Res.string.send_screen_title),
                searchHint = stringResource(Res.string.send_search_hint),
                actions = {
                    IconButton(onClick = {}, enabled = false) {
                        Icon(MonicaIcons.Action.refresh, contentDescription = stringResource(Res.string.refresh))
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
                    Text(
                        stringResource(Res.string.kmp_send_unavailable_title),
                        style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(Res.string.kmp_send_unavailable_message),
                        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
