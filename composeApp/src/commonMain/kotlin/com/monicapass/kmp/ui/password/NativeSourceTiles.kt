package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.desktop.desktopHorizontalWheelScroll
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.ProviderWorkspaceState
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Identity, never row index, determines which vault unlocks or moves. */
@Composable
internal fun NativeSourceTiles(state: ProviderWorkspaceState) {
    val tiles = state.sourceTiles()
    if (tiles.isEmpty()) return
    val keys = tiles.map { it.key }; val list = rememberLazyListState()
    LazyRow(state = list, modifier = Modifier.desktopHorizontalWheelScroll(list), contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(tiles, key = { it.key }) { tile ->
            var target by remember { mutableStateOf<String?>(null) }
            InputChip(selected = tile.open || target != null, onClick = { state.openSourceTile(tile) }, enabled = !state.busy,
                leadingIcon = { Icon(if (tile.open) MonicaIcons.Action.folder else MonicaIcons.Navigation.passwords,
                    stringResource(if (tile.open) Res.string.providers_open else Res.string.unlock), Modifier.size(16.dp)) },
                label = { Text(tile.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp)) },
                modifier = Modifier.pointerInput(keys) {
                    var center = 0f
                    detectDragGesturesAfterLongPress(
                        onDragStart = { val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == tile.key }
                            if (item != null) { center = item.offset + item.size / 2f; target = tile.key } },
                        onDragCancel = { target = null },
                        onDragEnd = { target?.let { state.reorderSourceTiles(keys, tile.key, it) }; target = null },
                        onDrag = { change, amount ->
                            change.consume(); center += amount.x
                            list.layoutInfo.visibleItemsInfo.minByOrNull { kotlin.math.abs(it.offset + it.size / 2f - center) }
                                ?.let { target = it.key as? String }
                        })
                })
        }
    }
}
