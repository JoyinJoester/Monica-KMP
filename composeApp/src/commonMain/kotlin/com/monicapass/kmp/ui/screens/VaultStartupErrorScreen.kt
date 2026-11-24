package com.monicapass.kmp.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** A failed storage check must never masquerade as a new empty vault. */
@Composable
fun VaultStartupErrorScreen(onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text(stringResource(Res.string.local_startup_failed), style = MaterialTheme.typography.titleLarge)
            Button(onClick = onRetry) { Text(stringResource(Res.string.local_retry)) }
        }
    }
}
