package com.monicapass.kmp.ui.providers

import com.monicapass.kmp.ui.components.rowMarker
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Collection presentation never receives a token payload or custom-field value. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MdbxApiTokenCollection(state: MdbxWorkspaceState, modifier: Modifier = Modifier, reduceAnimations: Boolean = false) {
    var filters by remember { mutableStateOf(false) }
    val tokens = state.visibleTokens
    val stacks = state.tokenStacks.mapNotNull { stack ->
        val members = stack.ids.mapNotNull { id -> tokens.find { it.id == id } }
        if (members.size >= 2) stack to members else null
    }
    val stacked = stacks.flatMap { it.second }.map { it.id }.toSet()
    Column(modifier.onPreviewKeyEvent { event ->
        if (event.key == Key.Escape && event.type == KeyEventType.KeyDown && state.tokenSelection.isNotEmpty()) {
            state.clearTokenSelection(); true
        } else false
    }) {
        // Source is the currently authenticated native session; changing source requires its own unlock.
        Text(state.connection?.name.orEmpty(), style = MaterialTheme.typography.titleSmall)
        OutlinedButton(onClick = { filters = true }, enabled = !state.busy,
            modifier = Modifier.fillMaxWidth().then(if (reduceAnimations) Modifier else Modifier.animateContentSize())
                .testTag("mdbx-token-folder-filter"), shape = RoundedCornerShape(16.dp)) {
            Icon(MonicaIcons.Action.folder, null)
            Spacer(Modifier.width(12.dp))
            Text(state.tokenFolder?.let { folder ->
                MdbxFolderIndex(state.folders).ancestors(folder.id).joinToString(" / ") { it.title }
            } ?: stringResource(Res.string.mdbx_token_all_folders))
        }
        OutlinedTextField(state.query, { state.query = it }, enabled = !state.busy, singleLine = true,
            placeholder = { Text(stringResource(Res.string.providers_search)) }, leadingIcon = { Icon(MonicaIcons.Action.search, null) },
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("mdbx-search"), shape = RoundedCornerShape(28.dp))
        Text(stringResource(Res.string.mdbx_token_loaded, tokens.size), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.weight(1f).testTag("mdbx-token-list"), contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)) {
            items(stacks, key = { "stack:${it.first.ids.first()}" }) { (stack, members) ->
                var expanded by remember(stack.ids) { mutableStateOf(false) }
                Box(Modifier.fillMaxWidth().padding(bottom = if (expanded) 4.dp else 12.dp)) {
                    if (!expanded) for (layer in 2 downTo 1) Surface(
                        Modifier.fillMaxWidth().height(70.dp).padding(top = (layer * 4).dp).graphicsLayer {
                            scaleX = 1f - layer * .02f; translationY = (layer * 4).dp.toPx(); alpha = .7f - layer * .2f
                        }, shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {}
                    Surface(shape = RoundedCornerShape(if (expanded) 16.dp else 14.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = if (expanded) 4.dp else 6.dp) {
                        Column(Modifier.fillMaxWidth()) {
                            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth().testTag("mdbx-token-stack-${stack.ids.first()}")) {
                                Text(stringResource(Res.string.mdbx_token_stack_count, members.size))
                                Icon(if (expanded) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore, null)
                            }
                            (if (expanded) members else members.take(1)).forEach { token -> key(token.id) {
                                MdbxTokenRow(state, token)
                                if (expanded && stack.ids.size == members.size) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
                                    val index = stack.ids.indexOf(token.id)
                                    TextButton(onClick = {
                                        val next = stack.ids.toMutableList(); next.removeAt(index); next.add(index - 1, token.id)
                                        state.reorderTokenStack(stack, next)
                                    }, enabled = index > 0 && !state.busy, modifier = Modifier.testTag("mdbx-token-up-${token.id}")) {
                                        Text(stringResource(Res.string.mdbx_token_up))
                                    }
                                    TextButton(onClick = {
                                        val next = stack.ids.toMutableList(); next.removeAt(index); next.add(index + 1, token.id)
                                        state.reorderTokenStack(stack, next)
                                    }, enabled = index < stack.ids.lastIndex && !state.busy, modifier = Modifier.testTag("mdbx-token-down-${token.id}")) {
                                        Text(stringResource(Res.string.mdbx_token_down))
                                    }
                                }
                            } }
                        }
                    }
                }
            }
            items(tokens.filterNot { it.id in stacked }, key = { it.id }) { MdbxTokenRow(state, it) }
            if (state.hasMore) item {
                TextButton(onClick = state::more, enabled = !state.busy, modifier = Modifier.testTag("mdbx-token-more")) { Text(stringResource(Res.string.mdbx_pc_more)) }
            }
        }
        if (state.tokenSelection.isNotEmpty()) Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).testTag("mdbx-token-selection")) {
            Column(Modifier.padding(12.dp)) {
                Text(stringResource(Res.string.mdbx_token_selected, state.tokenSelection.size), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(state::clearTokenSelection, enabled = !state.busy, modifier = Modifier.testTag("mdbx-token-selection-exit")) { Text(stringResource(Res.string.mdbx_token_exit_selection)) }
                    TextButton(state::selectAllTokens, enabled = !state.busy, modifier = Modifier.testTag("mdbx-token-select-all")) { Text(stringResource(Res.string.mdbx_token_select_all)) }
                    if (!state.trash) {
                        TextButton(state::favoriteTokens, enabled = !state.busy, modifier = Modifier.testTag("mdbx-token-batch-favorite")) { Text(stringResource(Res.string.favorite)) }
                        TextButton({ state.stackTokens() }, enabled = state.tokenSelection.size >= 2 && !state.busy,
                            modifier = Modifier.testTag("mdbx-token-stack")) { Text(stringResource(Res.string.mdbx_token_stack)) }
                        TextButton({ state.stackTokens(true) }, enabled = !state.busy, modifier = Modifier.testTag("mdbx-token-ungroup")) { Text(stringResource(Res.string.mdbx_token_ungroup)) }
                        TextButton(state::reviewTokenMove, enabled = !state.busy, modifier = Modifier.testTag("mdbx-token-batch-move")) { Text(stringResource(Res.string.move)) }
                    }
                    TextButton(state::reviewTokenDeletion, enabled = !state.busy, modifier = Modifier.testTag("mdbx-token-batch-trash")) {
                        Text(stringResource(if (state.trash) Res.string.providers_restore else Res.string.delete))
                    }
                }
            }
        }
    }
    if (filters) AlertDialog(onDismissRequest = { filters = false }, title = { Text(stringResource(Res.string.providers_folder)) },
        confirmButton = { TextButton(onClick = { filters = false }) { Text(stringResource(Res.string.providers_close)) } },
        text = { Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
            TextButton(onClick = { filters = false; state.showTokenCollection(null) }, enabled = !state.busy,
                modifier = Modifier.testTag("mdbx-token-filter-all")) { Text(stringResource(Res.string.mdbx_token_all_folders)) }
            state.folders.forEach { folder -> TextButton(onClick = { filters = false; state.showTokenCollection(folder) }, enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().testTag("mdbx-token-filter-${folder.id}")) { Text(MdbxFolderIndex(state.folders).ancestors(folder.id).joinToString(" / ") { it.title }) } }
        } })
    state.tokenReview?.takeIf(state::tokenReviewCurrent)?.let { review ->
        var destination by remember(review) { mutableStateOf<MdbxFolder?>(null) }
        AlertDialog(onDismissRequest = state::dismissTokenReview, title = { Text(stringResource(if (review.moving) Res.string.move else if (review.restore) Res.string.providers_restore else Res.string.delete)) },
            text = { Column(Modifier.widthIn(max = 560.dp).heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.mdbx_token_review))
                review.targets.forEach { Text(it.title) }
                if (review.moving) {
                    Text(stringResource(Res.string.mdbx_token_move_scope))
                    state.folders.filter { folder -> review.targets.any { it.folderId != folder.id } }.forEach { folder ->
                        Surface(onClick = { destination = folder }, enabled = !state.busy, shape = RoundedCornerShape(12.dp),
                            color = if (destination == folder) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth().testTag("mdbx-token-move-target-${folder.id}")) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(destination == folder, null)
                                Text(MdbxFolderIndex(state.folders).ancestors(folder.id).joinToString(" / ") { it.title }, Modifier.padding(start = 12.dp))
                            }
                        }
                    }
                }
                state.problem?.let { MdbxError(it) }
            } }, dismissButton = { TextButton(state::dismissTokenReview, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
            confirmButton = { TextButton({ if (review.moving) destination?.let { state.confirmTokenMove(review, it) } else state.confirmTokenDeletion(review) },
                enabled = !state.busy && state.tokenReviewCurrent(review) && (!review.moving || destination != null),
                modifier = Modifier.testTag("mdbx-token-review-confirm")) { Text(stringResource(if (review.moving) Res.string.move else if (review.restore) Res.string.providers_restore else Res.string.delete)) } })
    }
}

@Composable
private fun MdbxTokenRow(state: MdbxWorkspaceState, item: MdbxItem) {
    val interactions = remember { MutableInteractionSource() }
    Surface(shape = RoundedCornerShape(16.dp), color = if (item.id in state.tokenSelection) MaterialTheme.colorScheme.secondaryContainer
        else MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth().testTag("mdbx-token-row-${item.id}")
            .rowMarker(interactions, !state.busy).combinedClickable(interactionSource = interactions, indication = null, enabled = !state.busy, onClick = {
                if (state.tokenSelection.isEmpty()) state.reveal(item) else state.toggleToken(item)
            }, onLongClick = { state.toggleToken(item) })) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(item.id in state.tokenSelection, { state.toggleToken(item) }, enabled = !state.busy,
                modifier = Modifier.testTag("mdbx-token-select-${item.id}"))
            Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium)
                Text(state.folders.find { it.id == item.folderId }?.title.orEmpty(), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (item.favorite) Icon(MonicaIcons.Action.favorite, stringResource(Res.string.favorite),
                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag("mdbx-token-favorite-${item.id}"))
        }
    }
}
