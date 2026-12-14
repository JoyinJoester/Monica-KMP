package com.monicapass.kmp.platform

import androidx.compose.runtime.*
import com.monicapass.kmp.presentation.ProviderWorkspaceState
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.platform.globalfill.GlobalFillAccount
import kotlinx.coroutines.CancellationException

internal class DesktopNativeFillRow(val account: GlobalFillAccount, val source: NativeLoginSource, val entryId: String,
    private val summary: LoginSummary) {
    fun matches(query: com.monicapass.kmp.presentation.VaultSearchQuery, latin: String?) = source.current() &&
        query.matches(summary.title, source.name, summary.username, summary.urls, latin)
}

@Composable
internal fun desktopNativeFillRows(state: ProviderWorkspaceState): List<DesktopNativeFillRow> {
    val observation = state.loginObservation()
    var rows by remember(observation) { mutableStateOf(emptyList<DesktopNativeFillRow>()) }
    LaunchedEffect(state, observation) {
        val list = mutableListOf<DesktopNativeFillRow>()
        for (source in state.loginSources()) {
            try {
                for (summary in source.summaries()) {
                    val key = listOf(source.kind.name,source.id,summary.id).joinToString(prefix = "native:", separator = "") { "${it.length}:$it" }
                    list += DesktopNativeFillRow(GlobalFillAccount(key, summary.title.take(160),
                        summary.urls.firstOrNull().orEmpty().take(160), summary.username.isNotEmpty() || source.kind == ProviderSearchKind.MDBX,
                        true, false, source.name.take(100)), source, summary.id, summary)
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { /* Unavailable sources cannot fill. */ }
        }
        rows = list
    }
    return rows.filter { it.source.current() }
}
