package com.monicapass.kmp.ui.password

import androidx.compose.runtime.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.*
import kotlinx.coroutines.CancellationException

internal class NativePasswordRow(val source: NativeLoginSource, val summary: LoginSummary)

@Composable
internal fun nativePasswordRows(state: VaultAppState): List<NativePasswordRow> {
    val providers = state.providers
    val observation = providers.loginObservation()
    var loaded by remember(observation) { mutableStateOf(emptyList<NativePasswordRow>()) }
    LaunchedEffect(providers, observation) {
        val rows = mutableListOf<NativePasswordRow>()
        for (source in providers.loginSources()) {
            try { rows += source.summaries().map { NativePasswordRow(source, it) } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* A changed, locked or unreadable source contributes no stale rows. */ }
        }
        loaded = rows
    }
    return loaded.filter { row -> row.source.current() &&
        (state.selectedPasswordSource == PasswordSourceFilter.ALL || state.selectedPasswordSource.name == row.source.kind.name) &&
        (state.searchQuery.isBlank() || (listOf(row.source.name, row.summary.title, row.summary.username) + row.summary.urls)
            .any { it.contains(state.searchQuery.trim(), true) }) }
}
