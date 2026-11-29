package com.monicapass.kmp.ui.navigation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.ProviderWorkspaceState
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.ui.password.NativeSourceTiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Native rows display labels only; the provider owns disclosure, editing, re-authentication and navigation. */
@Composable
internal fun NativeCatalogPane(state: ProviderWorkspaceState, page: NativeItemPage) {
    val observation = state.loginObservation()
    var rows by remember(observation, page) { mutableStateOf(emptyList<Pair<NativeItemCatalog, NativeItemSummary>>()) }
    var failed by remember(observation, page) { mutableStateOf(false) }
    var query by remember(page) { mutableStateOf("") }
    var refresh by remember(page) { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(state, page, observation, refresh) {
        val next = mutableListOf<Pair<NativeItemCatalog,NativeItemSummary>>(); failed = false
        for (source in state.itemCatalogs()) try { next += source.rows(page).map { source to it } }
        catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { failed = true }
        rows = next
    }
    NativeSourceTiles(state)
    val current = rows.filter { it.first.current() }
    if (current.size > 6 || query.isNotEmpty()) OutlinedTextField(query, { query = it.take(256) }, singleLine = true,
        label = { Text(stringResource(Res.string.providers_search)) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp))
    if (current.isNotEmpty()) {
        val filtered = current.filter { (source,item) -> source.name.contains(query,true) || item.title.contains(query,true) }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 172.dp).testTag("native-catalog-" + page.name)) {
            items(filtered, key = { (source,item) -> source.key.length.toString() + ":" + source.key + item.id }) { (source,item) ->
                Surface(onClick = {
                    scope.launch {
                        try { source.open(item) } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { rows = emptyList(); refresh++ }
                    }
                }, modifier = Modifier.fillMaxWidth().testTag("native-catalog-item-" + item.id)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(item.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(source.name, Modifier.widthIn(max = 160.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            if (filtered.isEmpty()) item { Text(stringResource(Res.string.no_results),Modifier.padding(12.dp)) }
        }
    }
    if (failed) TextButton({ refresh++ }) { Text(stringResource(Res.string.local_retry)) }
}
