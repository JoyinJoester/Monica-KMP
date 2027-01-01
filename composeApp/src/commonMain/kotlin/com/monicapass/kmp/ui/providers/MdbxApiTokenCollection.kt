package com.monicapass.kmp.ui.providers

import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.Icons
import com.monicapass.kmp.ui.components.DesktopConnectedAction
import com.monicapass.kmp.ui.components.ActionStripItem
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.components.monicaContentSizeMotion
import com.monicapass.kmp.ui.components.rowMarker
import com.monicapass.kmp.ui.components.vaultRowColor
import com.monicapass.kmp.ui.components.vaultSelectionMark
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.desktopFeedback
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MdbxTokenTrashFilter(state: MdbxWorkspaceState, reduceAnimations: Boolean) {
    ExpressiveFilterChip(
        selected = state.trash,
        onClick = state::toggleTrash,
        enabled = !state.busy,
        animated = !reduceAnimations,
        leadingIcon = { Icon(MonicaIcons.Action.delete, null, Modifier.size(16.dp)) },
        modifier = Modifier.testTag("mdbx-token-trash-filter"),
        label = { Text(stringResource(Res.string.providers_trash)) },
    )
}

/** Collection presentation never receives a token payload or custom-field value. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MdbxApiTokenCollection(state: MdbxWorkspaceState, modifier: Modifier = Modifier, reduceAnimations: Boolean = false) {
    var filters by remember { mutableStateOf(false) }
    val tokens = state.visibleTokens
    val stacks = state.tokenStacks.mapNotNull { stack ->
        val members = stack.ids.mapNotNull { id -> tokens.find { it.id == id } }
        if (members.size >= 2) stack to members else null
    }
    val stacked = stacks.flatMap { it.second }.map { it.id }.toSet()
    val colors = MaterialTheme.colorScheme
    val listState = rememberLazyListState()

    Column(
        modifier = modifier.onPreviewKeyEvent { event ->
            if (event.key == Key.Escape && event.type == KeyEventType.KeyDown && state.tokenSelection.isNotEmpty()) {
                state.clearTokenSelection(); true
            } else false
        },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        NativeSearchField(
            value = state.query,
            onValueChange = { state.query = it },
            placeholder = stringResource(Res.string.providers_search),
            enabled = !state.busy,
            tag = "mdbx-search",
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth().monicaContentSizeMotion(reduceAnimations || !isDesktopUi),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(
                onClick = { filters = true },
                enabled = !state.busy,
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = colors.surfaceContainerHigh,
                    contentColor = colors.onSurface,
                ),
                modifier = Modifier.testTag("mdbx-token-folder-filter"),
            ) {
                Icon(MonicaIcons.Action.folder, null, modifier = Modifier.size(16.dp), tint = colors.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    state.tokenFolder?.let { folder ->
                        MdbxFolderIndex(state.folders).ancestors(folder.id).joinToString(" / ") { it.title }
                    } ?: stringResource(Res.string.mdbx_token_all_folders),
                    modifier = Modifier.weight(1f, fill = false),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(MonicaIcons.Action.expandMore, null, modifier = Modifier.size(16.dp))
            }
            val loaded = stringResource(Res.string.mdbx_token_loaded, tokens.size)
            if (isDesktopUi) {
                MdbxTokenTrashFilter(state, reduceAnimations)
                Text(
                    text = loaded,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
            } else {
                NativeBadgePill(
                    label = loaded,
                    containerColor = colors.surfaceContainerLow,
                    contentColor = colors.onSurfaceVariant,
                )
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(end = if (isDesktopUi) 10.dp else 0.dp).testTag("mdbx-token-list"),
                contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(stacks, key = { "stack:${it.first.ids.first()}" }) { (stack, members) ->
                    var expanded by remember(stack.ids) { mutableStateOf(false) }
                    val rotation = desktopFeedback(if (expanded) 180f else 0f, enabled = !reduceAnimations)
                    Box(Modifier.fillMaxWidth().testTag("mdbx-token-group-${stack.ids.first()}")
                        .monicaContentSizeMotion(reduceAnimations || !isDesktopUi)
                        .padding(bottom = if (expanded) 4.dp else 12.dp)) {
                        if (!expanded) for (layer in 2 downTo 1) Surface(
                            Modifier.fillMaxWidth().height(70.dp).padding(top = (layer * 4).dp).graphicsLayer {
                                scaleX = 1f - layer * .02f; translationY = (layer * 4).dp.toPx(); alpha = .7f - layer * .2f
                            }, shape = RoundedCornerShape(16.dp), color = colors.surfaceContainerHigh,
                        ) {}
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = colors.surfaceContainerLow,
                            tonalElevation = if (expanded) 2.dp else 4.dp,
                        ) {
                            Column(Modifier.fillMaxWidth().padding(bottom = if (expanded) 6.dp else 0.dp)) {
                                TextButton(
                                    onClick = { expanded = !expanded },
                                    modifier = Modifier.fillMaxWidth().testTag("mdbx-token-stack-${stack.ids.first()}"),
                                ) {
                                    Text(stringResource(Res.string.mdbx_token_stack_count, members.size), fontWeight = FontWeight.SemiBold)
                                    Spacer(Modifier.width(4.dp))
                                    Icon(MonicaIcons.Action.expandMore, null, Modifier.graphicsLayer { rotationZ = rotation.value })
                                }
                                (if (expanded) members else members.take(1)).forEach { token ->
                                    key(token.id) {
                                        MdbxTokenRow(state, token)
                                        if (expanded && stack.ids.size == members.size) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.End) {
                                            val index = stack.ids.indexOf(token.id)
                                            TextButton(
                                                onClick = {
                                                    val next = stack.ids.toMutableList(); next.removeAt(index); next.add(index - 1, token.id)
                                                    state.reorderTokenStack(stack, next)
                                                },
                                                enabled = index > 0 && !state.busy,
                                                modifier = Modifier.testTag("mdbx-token-up-${token.id}"),
                                            ) { Text(stringResource(Res.string.mdbx_token_up)) }
                                            TextButton(
                                                onClick = {
                                                    val next = stack.ids.toMutableList(); next.removeAt(index); next.add(index + 1, token.id)
                                                    state.reorderTokenStack(stack, next)
                                                },
                                                enabled = index < stack.ids.lastIndex && !state.busy,
                                                modifier = Modifier.testTag("mdbx-token-down-${token.id}"),
                                            ) { Text(stringResource(Res.string.mdbx_token_down)) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                items(tokens.filterNot { it.id in stacked }, key = { it.id }) { MdbxTokenRow(state, it) }
                if (state.hasMore) item {
                    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                        FilledTonalButton(onClick = state::more, enabled = !state.busy, shapes = ButtonDefaults.shapes(), modifier = Modifier.testTag("mdbx-token-more")) {
                            Text(stringResource(Res.string.mdbx_pc_more))
                        }
                    }
                }
            }
            if (isDesktopUi) {
                DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
        if (state.tokenSelection.isNotEmpty()) Surface(
            shape = RoundedCornerShape(22.dp),
            color = colors.surfaceContainerHigh,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).testTag("mdbx-token-selection"),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.mdbx_token_selected, state.tokenSelection.size),
                        Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    DesktopConnectedAction(ActionStripItem(MonicaIcons.Action.checklist, stringResource(Res.string.mdbx_token_select_all),
                        state::selectAllTokens, enabled = !state.busy && tokens.any(state::canSelectToken),
                        modifier = Modifier.testTag("mdbx-token-select-all")), first = true, last = false)
                    Spacer(Modifier.width(2.dp))
                    DesktopConnectedAction(ActionStripItem(MonicaIcons.Action.clear, stringResource(Res.string.mdbx_token_exit_selection),
                        state::clearTokenSelection, enabled = !state.busy, modifier = Modifier.testTag("mdbx-token-selection-exit")),
                        first = false, last = true)
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!state.trash) {
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            DesktopConnectedAction(ActionStripItem(MonicaIcons.Action.favorite, stringResource(Res.string.favorite),
                                state::favoriteTokens, enabled = !state.busy, modifier = Modifier.testTag("mdbx-token-batch-favorite")),
                                first = true, last = false)
                            DesktopConnectedAction(ActionStripItem(Icons.AutoMirrored.Rounded.DriveFileMove, stringResource(Res.string.move),
                                state::reviewTokenMove, enabled = !state.busy, modifier = Modifier.testTag("mdbx-token-batch-move")),
                                first = false, last = true)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            DesktopConnectedAction(ActionStripItem(Icons.Rounded.Layers, stringResource(Res.string.mdbx_token_stack),
                                { state.stackTokens() }, enabled = state.tokenSelection.size >= 2 && !state.busy,
                                modifier = Modifier.testTag("mdbx-token-stack")), first = true, last = false)
                            DesktopConnectedAction(ActionStripItem(Icons.Rounded.LayersClear, stringResource(Res.string.mdbx_token_ungroup),
                                { state.stackTokens(true) }, enabled = !state.busy, modifier = Modifier.testTag("mdbx-token-ungroup")),
                                first = false, last = true)
                        }
                    }
                    DesktopConnectedAction(ActionStripItem(
                        if (state.trash) MonicaIcons.Action.history else MonicaIcons.Action.delete,
                        stringResource(if (state.trash) Res.string.providers_restore else Res.string.delete),
                        state::reviewTokenDeletion, enabled = !state.busy, tint = if (state.trash) colors.primary else colors.error,
                        modifier = Modifier.testTag("mdbx-token-batch-trash")), first = true, last = true)
                }
            }
        }
    }
    if (filters) AlertDialog(
        onDismissRequest = { filters = false },
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = { Text(stringResource(Res.string.providers_folder)) },
        confirmButton = { TextButton(onClick = { filters = false }) { Text(stringResource(Res.string.providers_close)) } },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                NativeSelectableRow(
                    title = stringResource(Res.string.mdbx_token_all_folders),
                    subtitle = "",
                    icon = MonicaIcons.Action.folder,
                    selected = state.tokenFolder == null,
                    enabled = !state.busy,
                    onClick = { filters = false; state.showTokenCollection(null) },
                    modifier = Modifier.testTag("mdbx-token-filter-all"),
                )
                state.folders.forEach { folder ->
                    NativeSelectableRow(
                        title = MdbxFolderIndex(state.folders).ancestors(folder.id).joinToString(" / ") { it.title },
                        subtitle = "",
                        icon = MonicaIcons.Action.folder,
                        selected = state.tokenFolder?.id == folder.id,
                        enabled = !state.busy,
                        onClick = { filters = false; state.showTokenCollection(folder) },
                        modifier = Modifier.testTag("mdbx-token-filter-${folder.id}"),
                    )
                }
            }
        },
    )
    state.tokenReview?.takeIf(state::tokenReviewCurrent)?.let { review ->
        var destination by remember(review) { mutableStateOf<MdbxFolder?>(null) }
        AlertDialog(
            onDismissRequest = state::dismissTokenReview,
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(if (review.moving) Res.string.move else if (review.restore) Res.string.providers_restore else Res.string.delete)) },
            text = {
                Column(Modifier.widthIn(max = 560.dp).heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(Res.string.mdbx_token_review), style = MaterialTheme.typography.bodyMedium)
                    review.targets.forEach { Text("• ${it.title}", style = MaterialTheme.typography.titleSmall) }
                    if (review.moving) {
                        Text(stringResource(Res.string.mdbx_token_move_scope), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            state.folders.filter { folder -> folder.writeAllowed && review.targets.any { it.folderId != folder.id } }.forEach { folder ->
                                val isSelected = destination == folder
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isSelected) colors.secondaryContainer else colors.surfaceContainerLow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("mdbx-token-move-target-${folder.id}")
                                        .selectable(selected = isSelected, enabled = !state.busy, role = Role.RadioButton) { destination = folder },
                                ) {
                                    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        RadioButton(isSelected, null, enabled = !state.busy)
                                        Text(MdbxFolderIndex(state.folders).ancestors(folder.id).joinToString(" / ") { it.title }, Modifier.padding(start = 12.dp))
                                    }
                                }
                            }
                        }
                    }
                    state.problem?.let { MdbxError(it) }
                }
            },
            dismissButton = { TextButton(state::dismissTokenReview, enabled = !state.busy) { Text(stringResource(Res.string.providers_cancel)) } },
            confirmButton = {
                val destructive = !review.moving && !review.restore
                Button(
                    onClick = { if (review.moving) destination?.let { state.confirmTokenMove(review, it) } else state.confirmTokenDeletion(review) },
                    enabled = !state.busy && state.tokenReviewCurrent(review) && (!review.moving || destination != null),
                    shapes = ButtonDefaults.shapes(),
                    colors = if (destructive) ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError) else ButtonDefaults.buttonColors(),
                    modifier = Modifier.testTag("mdbx-token-review-confirm"),
                ) { Text(stringResource(if (review.moving) Res.string.move else if (review.restore) Res.string.providers_restore else Res.string.delete)) }
            },
        )
    }
}

@Composable
private fun MdbxTokenRow(state: MdbxWorkspaceState, item: MdbxItem) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val selectable = !state.busy && state.canSelectToken(item)
    val readable = !state.busy && item.knownSchema() && (state.tokenSelection.isEmpty() || selectable)
    val checked = item.id in state.tokenSelection
    val active = checked || state.detail?.item?.id == item.id
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = vaultRowColor(selected = active, hovered = hovered),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .testTag("mdbx-token-row-${item.id}")
            .rowMarker(interactions, readable)
            .combinedClickable(
                interactionSource = interactions,
                indication = null,
                enabled = readable,
                onClick = { if (state.tokenSelection.isEmpty()) state.reveal(item) else state.toggleToken(item) },
                onLongClick = { state.toggleToken(item) },
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .vaultSelectionMark(active)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = { state.toggleToken(item) },
                enabled = selectable,
                modifier = Modifier.testTag("mdbx-token-select-${item.id}"),
            )
            Column(Modifier.weight(1f).padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val subtitle = when {
                    !item.knownSchema() -> stringResource(Res.string.providers_read_only)
                    !state.canSelectToken(item) && !state.identityRecovery -> stringResource(Res.string.mdbx_policy_read_only)
                    else -> state.folders.find { it.id == item.folderId }?.title.orEmpty()
                }
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (item.favorite) {
                Icon(
                    MonicaIcons.Action.favorite,
                    stringResource(Res.string.favorite),
                    tint = colors.primary,
                    modifier = Modifier.size(18.dp).testTag("mdbx-token-favorite-${item.id}"),
                )
            }
        }
    }
}
