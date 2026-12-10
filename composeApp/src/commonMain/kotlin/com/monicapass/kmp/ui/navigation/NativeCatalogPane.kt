package com.monicapass.kmp.ui.navigation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.ProviderWorkspaceState
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.ui.components.requestOpenProviderSource
import com.monicapass.kmp.ui.icons.MonicaIcons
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
        shape = if (com.monicapass.kmp.ui.desktop.isDesktopUi) com.monicapass.kmp.ui.desktop.DesktopExpressive.field else OutlinedTextFieldDefaults.shape,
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

/** Desktop native-catalog rows positioned inside a page list, filtered by quick-filter database & search. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NativeCatalogItemsSection(
    state: VaultAppState,
    page: NativeItemPage,
    sourceFilter: String?,
    searchQuery: String,
    modifier: Modifier = Modifier,
    onVisibleCountChange: (Int) -> Unit = {},
) {
    val provider = state.providers
    val suppressed = state.isSecondaryEditorOpen || state.secondaryDetailItemId != null ||
        state.passkeyDetailItemId != null
    val observation = provider.loginObservation()
    var rows by remember(observation, page) { mutableStateOf(emptyList<Pair<NativeItemCatalog, NativeItemSummary>>()) }
    var failed by remember(observation, page) { mutableStateOf(false) }
    var refresh by remember(page) { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(provider, page, observation, refresh, suppressed, sourceFilter) {
        if (suppressed || sourceFilter == "local") {
            rows = emptyList(); failed = false; return@LaunchedEffect
        }
        val next = mutableListOf<Pair<NativeItemCatalog, NativeItemSummary>>(); failed = false
        for (source in provider.itemCatalogs()) try { next += source.rows(page).map { source to it } }
        catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { failed = true }
        rows = next
    }
    if (suppressed || sourceFilter == "local") {
        LaunchedEffect(suppressed, sourceFilter) { onVisibleCountChange(0) }
        return
    }
    val current = rows.filter { (source, _) -> source.current() && (sourceFilter == null || source.key == sourceFilter) }
    val trimmed = searchQuery.trim()
    val filtered = if (trimmed.isEmpty()) current else current.filter { (source, item) ->
        source.name.contains(trimmed, ignoreCase = true) || item.title.contains(trimmed, ignoreCase = true)
    }
    val lockedSelected = sourceFilter?.let { key -> provider.sourceTiles().firstOrNull { it.key == key && !it.open } }
    LaunchedEffect(filtered.size, lockedSelected != null) {
        onVisibleCountChange(if (lockedSelected != null) 1 else filtered.size)
    }
    if (lockedSelected != null) {
        Surface(
            modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = com.monicapass.kmp.ui.desktop.desktopCardBorder(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(MonicaIcons.Navigation.passwords, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Text(lockedSelected.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                FilledTonalButton(
                    onClick = { requestOpenProviderSource(state, lockedSelected) },
                    enabled = !provider.busy,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("native-catalog-unlock-" + page.name),
                ) { Text(stringResource(Res.string.unlock)) }
            }
        }
        return
    }
    if (filtered.isNotEmpty()) {
        Surface(
            modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = com.monicapass.kmp.ui.desktop.desktopCardBorder(),
        ) {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 172.dp).testTag("native-catalog-" + page.name)) {
                items(filtered, key = { (source, item) -> source.key.length.toString() + ":" + source.key + item.id }) { (source, item) ->
                    com.monicapass.kmp.ui.providers.NativeSelectableRow(
                        title = item.title,
                        subtitle = source.name,
                        icon = when (page) {
                            NativeItemPage.NOTES -> MonicaIcons.Navigation.notes
                            NativeItemPage.WALLET -> MonicaIcons.Navigation.wallet
                            NativeItemPage.AUTHENTICATOR -> MonicaIcons.Navigation.authenticator
                            NativeItemPage.PASSKEY -> MonicaIcons.Navigation.passkey
                            NativeItemPage.STEAM -> MonicaIcons.Navigation.steam
                            NativeItemPage.VAULT_V2 -> MonicaIcons.Navigation.passwords
                        },
                        selected = state.currentNativeRecord?.let { it.sourceKey == source.key && it.itemId == item.id } == true,
                        onClick = {
                            state.desktopWorkspace.requestLeave {
                                state.desktopWorkspace.resetEditors()
                                scope.launch {
                                    try { state.openNativeRecord(source, item) }
                                    catch (cancel: CancellationException) { throw cancel }
                                    catch (_: Exception) { refresh++ }
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("native-catalog-item-" + item.id),
                    )
                }
            }
        }
    }
    if (failed) TextButton({ refresh++ }, Modifier.padding(horizontal = 12.dp)) { Text(stringResource(Res.string.local_retry)) }
}
