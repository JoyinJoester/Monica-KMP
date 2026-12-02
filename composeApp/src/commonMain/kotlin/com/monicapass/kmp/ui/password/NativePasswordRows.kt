package com.monicapass.kmp.ui.password

import androidx.compose.runtime.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.*
import kotlinx.coroutines.CancellationException

internal class NativePasswordRow(val source: NativeLoginSource, val summary: LoginSummary)
internal class NativePasswordFolder(val source: NativeLoginSource, val folder: LoginFolder, val descendants: Set<String>, val path: String = folder.name)
internal class NativePasswordIndex(val rows: List<NativePasswordRow> = emptyList(),
    val folders: List<NativePasswordFolder> = emptyList(), val loading: Boolean = false, val failures: Set<Pair<ProviderSearchKind, String>> = emptySet(), val sources: List<NativeLoginSource> = emptyList()) {
    fun hasFailureFor(state: VaultAppState): Boolean {
        val selected = state.passwordFolderFilter?.sourceKey ?: state.selectedPasswordSourceKey
        return failures.any { (kind, key) ->
            (selected == null || selected == key) &&
                (state.selectedPasswordSource == PasswordSourceFilter.ALL || state.selectedPasswordSource.name == kind.name)
        }
    }
}

@Composable
internal fun rememberNativePasswordIndex(state: VaultAppState, retry: Int = 0): NativePasswordIndex {
    val providers = state.providers
    val observation = providers.loginObservation()
    val withFacts = state.passwordFilterOptions.quick.isNotEmpty() || state.passwordCredentialTypes.isNotEmpty() || state.searchQuery.isNotBlank()
    var loaded by remember(observation, withFacts, retry) { mutableStateOf(NativePasswordIndex(loading = true)) }
    LaunchedEffect(providers, observation, withFacts, retry) {
        val rows = mutableListOf<NativePasswordRow>()
        val folders = mutableListOf<NativePasswordFolder>()
        val failures = mutableSetOf<Pair<ProviderSearchKind, String>>()
        val sources = providers.loginSources()
        for (source in sources) {
            try {
                val tree = source.folders()
                val summaries = source.passwordSummaries(withFacts)
                check(source.current())
                folders += tree.map { parent ->
                    val ids = hashSetOf(parent.id)
                    var changed: Boolean
                    do { changed = ids.addAll(tree.filter { it.parentId in ids }.map { it.id }) } while (changed)
                    val names = mutableListOf(parent.name); val seen = hashSetOf(parent.id)
                    var next = parent.parentId
                    while (next != null && seen.add(next)) {
                        val ancestor = tree.singleOrNull { it.id == next } ?: break
                        names.add(0, ancestor.name); next = ancestor.parentId
                    }
                    NativePasswordFolder(source, parent, ids, names.joinToString(" / "))
                }
                rows += summaries.map { NativePasswordRow(source, it) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failures += source.kind to source.sourceKey }
        }
        loaded = NativePasswordIndex(rows, folders, failures = failures, sources = sources)
    }
    return NativePasswordIndex(loaded.rows.filter { it.source.current() }, loaded.folders.filter { it.source.current() },
        loaded.loading, loaded.failures, loaded.sources.filter { it.current() })
}

internal fun nativePasswordRows(state: VaultAppState, index: NativePasswordIndex): List<NativePasswordRow> =
    index.rows.filter { row ->
        val folder = state.passwordFolderFilter
        row.source.current() && state.selectedCategory == null &&
            (state.selectedPasswordSourceKey == null || state.selectedPasswordSourceKey == row.source.sourceKey) &&
            (state.selectedPasswordSource == PasswordSourceFilter.ALL || state.selectedPasswordSource.name == row.source.kind.name) &&
            (folder == null || folder.sourceKey == row.source.sourceKey && row.summary.folderId in index.folders.firstOrNull { it.source.sourceKey == folder.sourceKey && it.folder.id == folder.id }?.descendants.orEmpty()) &&
            state.passwordFilterOptions.matches(row.summary.facts) &&
            (state.searchQuery.isBlank() || (listOf(row.source.name, row.summary.title, row.summary.username) + row.summary.urls)
                .any { it.contains(state.searchQuery.trim(), true) })
    }
