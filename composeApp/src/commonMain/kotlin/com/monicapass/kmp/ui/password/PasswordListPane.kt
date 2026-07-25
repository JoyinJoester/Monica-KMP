package com.monicapass.kmp.ui.password

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.components.ExpressiveTopBar
import com.monicapass.kmp.ui.icons.MonicaIcons

@Composable
fun PasswordListPane(
    state: VaultAppState,
    onEntrySelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var searchExpanded by remember { mutableStateOf(false) }
    var categoryMenuExpanded by remember { mutableStateOf(false) }
    var actionsMenuExpanded by remember { mutableStateOf(false) }

    Column(modifier.fillMaxSize()) {
        ExpressiveTopBar(
            title = state.selectedCategory ?: "ALL",
            searchQuery = state.searchQuery,
            onSearchQueryChange = { state.searchQuery = it },
            searchExpanded = searchExpanded,
            onSearchExpandedChange = { searchExpanded = it },
        ) {
            Box {
                IconButton(onClick = { categoryMenuExpanded = true }) {
                    Icon(MonicaIcons.Action.folder, contentDescription = "分类")
                }
                DropdownMenu(
                    expanded = categoryMenuExpanded,
                    onDismissRequest = { categoryMenuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("全部") },
                        onClick = {
                            state.selectedCategory = null
                            categoryMenuExpanded = false
                        },
                    )
                    state.categories.forEach { category ->
                        DropdownMenuItem(
                            text = { Text(category) },
                            onClick = {
                                state.selectedCategory = category
                                categoryMenuExpanded = false
                            },
                        )
                    }
                }
            }
            IconButton(onClick = { searchExpanded = true }) {
                Icon(MonicaIcons.Action.search, contentDescription = "搜索")
            }
            Box {
                IconButton(onClick = { actionsMenuExpanded = true }) {
                    Icon(MonicaIcons.Action.more, contentDescription = "更多选项")
                }
                DropdownMenu(
                    expanded = actionsMenuExpanded,
                    onDismissRequest = { actionsMenuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("清除筛选") },
                        onClick = {
                            state.clearFilters()
                            actionsMenuExpanded = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("设置") },
                        onClick = {
                            state.selectDestination(VaultDestination.SETTINGS)
                            actionsMenuExpanded = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("锁定保险库") },
                        onClick = {
                            state.lock()
                            actionsMenuExpanded = false
                        },
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = state.favoriteOnly,
                onClick = { state.favoriteOnly = !state.favoriteOnly },
                label = { Text("收藏") },
                leadingIcon = { Icon(MonicaIcons.Action.favorite, contentDescription = null) },
            )
            FilterChip(
                selected = state.authenticatorOnly,
                onClick = { state.authenticatorOnly = !state.authenticatorOnly },
                label = { Text("2FA") },
                leadingIcon = { Icon(MonicaIcons.Field.security, contentDescription = null) },
            )
            FilterChip(
                selected = state.notesOnly,
                onClick = { state.notesOnly = !state.notesOnly },
                label = { Text("备注") },
                leadingIcon = { Icon(MonicaIcons.Field.notes, contentDescription = null) },
            )
        }
        Spacer(Modifier.height(8.dp))

        if (state.visibleEntries.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        MonicaIcons.Action.search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "没有匹配的项目",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item("count") {
                    Text(
                        text = "${state.visibleEntries.size} 个项目",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Medium,
                    )
                }
                items(state.visibleEntries, key = VaultEntry::id) { entry ->
                    PasswordEntryCard(
                        entry = entry,
                        selected = entry.id == state.selectedEntryId,
                        onClick = { onEntrySelected(entry.id) },
                        onToggleFavorite = {
                            state.select(entry.id)
                            state.toggleFavorite()
                        },
                    )
                }
            }
        }
    }
}
