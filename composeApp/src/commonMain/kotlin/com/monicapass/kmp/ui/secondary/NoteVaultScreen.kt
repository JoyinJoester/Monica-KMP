package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.domain.VaultNoteData
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.platform.decodeImageBitmap
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.components.ActionStrip
import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun NoteVaultScreen(state: VaultAppState, modifier: Modifier = Modifier) {
    var selectedFilter by remember { mutableStateOf<NoteFilter>(NoteFilter.All) }
    var selectedTag by remember { mutableStateOf<String?>(null) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBatchDelete by remember { mutableStateOf(false) }
    var showCategoryPicker by remember { mutableStateOf(false) }
    var showTopActionsMenu by remember { mutableStateOf(false) }

    val editorItem = state.secondaryEditorItemId?.let { id ->
        state.secureItems.firstOrNull { it.id == id && it.itemType == VaultSecureItemType.NOTE }
    }
    if (state.isSecondaryEditorOpen) {
        NoteEditor(
            item = editorItem,
            state = state,
            createId = state::createItemId,
            onBack = state::closeSecondaryEditor,
            onSave = { item -> state.saveSecureItem(item) },
            onSaveAndStay = { item -> state.saveSecureItem(item, closeEditorAfterSave = false) },
            modifier = modifier,
        )
        return
    }

    val detailItem = state.secondaryDetailItemId?.let { id ->
        state.secureItems.firstOrNull { it.id == id && it.itemType == VaultSecureItemType.NOTE }
    }
    if (detailItem != null) {
        NoteDetailPage(
            item = detailItem,
            state = state,
            onBack = state::closeSecondaryDetail,
            onEdit = { state.openSecondaryEditor(detailItem.id) },
            modifier = modifier,
        )
        return
    }

    val notes = state.visibleSecureItems(VaultSecureItemType.NOTE)
    val tags = notes.flatMap { it.note?.tags.orEmpty() }
        .filter(String::isNotBlank)
        .distinct()
        .sorted()
    val filteredNotes = notes.filter { item ->
        matchesNoteFilter(item, selectedFilter) &&
            (selectedTag == null || selectedTag in item.note?.tags.orEmpty())
    }
    val selectionMode = selectedIds.isNotEmpty()
    val title = noteFilterTitle(selectedFilter, state.categoryRecords)

    LaunchedEffect(state.secureItems) {
        val visibleIds = state.secureItems.map(VaultSecureItem::id).toSet()
        selectedIds = selectedIds.intersect(visibleIds)
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            if (selectionMode) {
                TopAppBar(
                    title = { Text("已选择 ${selectedIds.size} 项") },
                    navigationIcon = {
                        IconButton(onClick = { selectedIds = emptySet() }) {
                            Icon(MonicaIcons.Navigation.back, contentDescription = "取消选择")
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            state.toggleSecureItemsFavorite(selectedIds)
                            selectedIds = emptySet()
                        }) {
                            Icon(MonicaIcons.Action.favorite, contentDescription = "收藏所选")
                        }
                        IconButton(onClick = { showCategoryPicker = true }) {
                            Icon(MonicaIcons.Action.folder, contentDescription = "移动到分类")
                        }
                        IconButton(onClick = { showBatchDelete = true }) {
                            Icon(MonicaIcons.Action.delete, contentDescription = "删除所选")
                        }
                    },
                )
            } else {
                SecondaryExpressiveTopBar(
                    state = state,
                    title = title,
        searchHint = stringResource(Res.string.search_notes),
                    actions = {
                        NoteFilterAction(
                            notes = notes,
                            categories = state.categoryRecords,
                            selected = selectedFilter,
                            onSelect = {
                                selectedFilter = it
                                selectedTag = null
                            },
                        )
                        Box {
                            IconButton(onClick = { showTopActionsMenu = true }) {
                                Icon(MonicaIcons.Action.more, contentDescription = "更多选项")
                            }
                            DropdownMenu(
                                expanded = showTopActionsMenu,
                                onDismissRequest = { showTopActionsMenu = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(if (state.noteGridMode) "切换到列表" else "切换到网格") },
                                    leadingIcon = {
                                        Icon(
                                            if (state.noteGridMode) MonicaIcons.Action.list else MonicaIcons.Action.grid,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        state.updateNoteGridMode(!state.noteGridMode)
                                        showTopActionsMenu = false
                                    },
                                )
                                if (selectedTag != null) {
                                    DropdownMenuItem(
                                        text = { Text("清除标签筛选") },
                                        leadingIcon = { Icon(MonicaIcons.Action.clear, contentDescription = null) },
                                        onClick = {
                                            selectedTag = null
                                            showTopActionsMenu = false
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("笔记设置") },
                                    leadingIcon = { Icon(MonicaIcons.Navigation.settings, contentDescription = null) },
                                    onClick = {
                                        showTopActionsMenu = false
                                        state.selectDestination(VaultDestination.SETTINGS)
                                    },
                                )
                            }
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { state.openSecondaryEditor(null) }) {
                Icon(MonicaIcons.Action.add, contentDescription = "新增笔记")
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (tags.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        FilterChip(
                            selected = selectedTag == null,
                            onClick = { selectedTag = null },
                            label = { Text("全部") },
                        )
                    }
                    items(tags) { tag ->
                        FilterChip(
                            selected = selectedTag == tag,
                            onClick = { selectedTag = tag },
                            label = { Text("#$tag") },
                        )
                    }
                }
            }
            if (state.noteGridMode) {
                LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 96.dp),
                    verticalItemSpacing = 12.dp,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (filteredNotes.isEmpty()) {
                        item("empty", span = StaggeredGridItemSpan.FullLine) { NoteEmptyState() }
                    }
                    staggeredItems(filteredNotes, key = VaultSecureItem::id) { item ->
                        NoteListCard(
                            item = item,
                            state = state,
                            showImagePreview = true,
                            selected = item.id in selectedIds,
                            selectionMode = selectionMode,
                            onClick = {
                                if (selectionMode) {
                                    selectedIds = selectedIds.toggle(item.id)
                                } else {
                                    state.openSecondaryDetail(item.id)
                                }
                            },
                            onLongClick = { selectedIds = selectedIds + item.id },
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (filteredNotes.isEmpty()) item("empty") { NoteEmptyState() }
                    items(filteredNotes, key = VaultSecureItem::id) { item ->
                        NoteListCard(
                            item = item,
                            state = state,
                            showImagePreview = false,
                            selected = item.id in selectedIds,
                            selectionMode = selectionMode,
                            onClick = {
                                if (selectionMode) {
                                    selectedIds = selectedIds.toggle(item.id)
                                } else {
                                    state.openSecondaryDetail(item.id)
                                }
                            },
                            onLongClick = { selectedIds = selectedIds + item.id },
                        )
                    }
                }
            }
        }
    }

    if (showBatchDelete) {
        AlertDialog(
            onDismissRequest = { showBatchDelete = false },
            title = { Text("删除所选笔记") },
            text = { Text("确定要把 ${selectedIds.size} 个笔记移到回收站吗？") },
            confirmButton = {
                TextButton(onClick = {
                    state.deleteSecureItems(selectedIds)
                    selectedIds = emptySet()
                    showBatchDelete = false
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showBatchDelete = false }) { Text("取消") } },
        )
    }

    if (showCategoryPicker) {
        AlertDialog(
            onDismissRequest = { showCategoryPicker = false },
            title = { Text("移动笔记到分类") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        state.moveSecureItemsToCategory(selectedIds, null)
                        selectedIds = emptySet()
                        showCategoryPicker = false
                    }) { Text("未分类") }
                    state.categoryRecords.forEach { category ->
                        TextButton(onClick = {
                            state.moveSecureItemsToCategory(selectedIds, category.id)
                            selectedIds = emptySet()
                            showCategoryPicker = false
                        }) { Text(category.name) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCategoryPicker = false }) { Text("取消") } },
        )
    }
}

private sealed interface NoteFilter {
    data object All : NoteFilter
    data object Monica : NoteFilter
    data object Favorite : NoteFilter
    data object Uncategorized : NoteFilter
    data class Category(val id: String) : NoteFilter
    data class Bitwarden(val vaultId: Long) : NoteFilter
    data class KeePass(val databaseId: Long) : NoteFilter
    data class Mdbx(val databaseId: Long) : NoteFilter
}

private data class NoteFilterOption(
    val filter: NoteFilter,
    val label: String,
)

private fun Set<String>.toggle(id: String): Set<String> = if (id in this) this - id else this + id

private fun matchesNoteFilter(item: VaultSecureItem, filter: NoteFilter): Boolean = when (filter) {
    NoteFilter.All -> true
    NoteFilter.Monica -> item.bitwardenVaultId == null && item.keepassDatabaseId == null && item.mdbxDatabaseId == null
    NoteFilter.Favorite -> item.isFavorite
    NoteFilter.Uncategorized -> item.categoryId == null
    is NoteFilter.Category -> item.categoryId == filter.id
    is NoteFilter.Bitwarden -> item.bitwardenVaultId == filter.vaultId
    is NoteFilter.KeePass -> item.keepassDatabaseId == filter.databaseId
    is NoteFilter.Mdbx -> item.mdbxDatabaseId == filter.databaseId
}

private fun noteFilterTitle(filter: NoteFilter, categories: List<VaultCategory>): String = when (filter) {
    NoteFilter.All -> "安全笔记"
    NoteFilter.Monica -> "Monica"
    NoteFilter.Favorite -> "收藏"
    NoteFilter.Uncategorized -> "未分类"
    is NoteFilter.Category -> categories.firstOrNull { it.id == filter.id }?.name ?: "未知分类"
    is NoteFilter.Bitwarden -> "Bitwarden · ${filter.vaultId}"
    is NoteFilter.KeePass -> "KeePass · ${filter.databaseId}"
    is NoteFilter.Mdbx -> "MDBX · ${filter.databaseId}"
}

private fun noteFilterOptions(notes: List<VaultSecureItem>, categories: List<VaultCategory>): List<NoteFilterOption> = buildList {
    add(NoteFilterOption(NoteFilter.All, "全部笔记"))
    add(NoteFilterOption(NoteFilter.Monica, "Monica 本地"))
    add(NoteFilterOption(NoteFilter.Favorite, "收藏"))
    add(NoteFilterOption(NoteFilter.Uncategorized, "未分类"))
    categories.sortedBy(VaultCategory::sortOrder).forEach { category ->
        add(NoteFilterOption(NoteFilter.Category(category.id), category.name))
    }
    notes.mapNotNull { it.bitwardenVaultId }.distinct().sorted().forEach { id ->
        add(NoteFilterOption(NoteFilter.Bitwarden(id), "Bitwarden · $id"))
    }
    notes.mapNotNull { it.keepassDatabaseId }.distinct().sorted().forEach { id ->
        add(NoteFilterOption(NoteFilter.KeePass(id), "KeePass · $id"))
    }
    notes.mapNotNull { it.mdbxDatabaseId }.distinct().sorted().forEach { id ->
        add(NoteFilterOption(NoteFilter.Mdbx(id), "MDBX · $id"))
    }
}

@Composable
private fun NoteFilterAction(
    notes: List<VaultSecureItem>,
    categories: List<VaultCategory>,
    selected: NoteFilter,
    onSelect: (NoteFilter) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                when (selected) {
                    NoteFilter.Favorite -> MonicaIcons.Action.favorite
                    NoteFilter.Uncategorized,
                    is NoteFilter.Category,
                    is NoteFilter.KeePass,
                    is NoteFilter.Mdbx,
                    is NoteFilter.Bitwarden,
                    -> MonicaIcons.Action.folder
                    else -> MonicaIcons.Action.filter
                },
                contentDescription = "筛选笔记",
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            noteFilterOptions(notes, categories).forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    leadingIcon = {
                        Icon(
                            when (option.filter) {
                                NoteFilter.Favorite -> MonicaIcons.Action.favorite
                                NoteFilter.Uncategorized,
                                is NoteFilter.Category,
                                is NoteFilter.KeePass,
                                is NoteFilter.Mdbx,
                                is NoteFilter.Bitwarden,
                                -> MonicaIcons.Action.folder
                                else -> MonicaIcons.Navigation.notes
                            },
                            contentDescription = null,
                        )
                    },
                    trailingIcon = if (option.filter == selected) {
                        { Icon(MonicaIcons.Action.check, contentDescription = "已选择") }
                    } else null,
                    onClick = {
                        onSelect(option.filter)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun NoteEmptyState() {
    Box(
        modifier = Modifier.fillMaxWidth().padding(top = 56.dp, bottom = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                MonicaIcons.Navigation.notes,
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            )
            Text("暂无安全笔记", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NoteListCard(
    item: VaultSecureItem,
    state: VaultAppState,
    showImagePreview: Boolean,
    selected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val note = item.note ?: return
    val imageAttachments = item.attachments.filter { it.mimeType.startsWith("image/") }
    val hasImages = item.imageReferences.isNotEmpty() || imageAttachments.isNotEmpty()
    val previewAttachments = imageAttachments.take(3)
    val imageBitmaps = rememberSecureItemImageBitmaps(item.id, previewAttachments, state)
    val markdownPreview = appendMissingNoteImageReferences(note.content, previewAttachments.map(VaultAttachment::id))
    val plainPreview = notePlainPreview(markdownPreview)
    Card(
        modifier = Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (selected) 4.dp else 1.dp),
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(36.dp).clip(CircleShape).background(
                        MaterialTheme.colorScheme.primary.copy(alpha = if (selected) 0.2f else 0.1f),
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        MonicaIcons.Navigation.notes,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    resolveNoteTitle(item.title, note.content),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = if (showImagePreview) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!selectionMode && hasImages) {
                    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.secondaryContainer) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(MonicaIcons.Action.image, contentDescription = null, modifier = Modifier.size(12.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("照片", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            if (showImagePreview && markdownPreview.isNotBlank()) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(120.dp).clipToBounds(),
                ) {
                    MarkdownPreview(
                        content = markdownPreview,
                        imageBitmaps = imageBitmaps,
                        onInlineImageClick = { onClick() },
                        maxBlocks = 5,
                        imageHeight = 120.dp,
                    )
                }
            } else if (!showImagePreview && plainPreview.isNotBlank()) {
                Text(
                    plainPreview,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (note.tags.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    note.tags.take(2).forEach { tag ->
                        FilterChip(
                            selected = false,
                            onClick = {},
                            enabled = false,
                            label = { Text("#$tag", style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    formatEpochDate(item.updatedAtEpochMillis),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (item.syncStatus.isNotBlank() && item.syncStatus.uppercase() != "NONE") {
                        NoteSyncStatusIcon(item.syncStatus)
                        Spacer(Modifier.width(8.dp))
                    }
                    if (hasImages) {
                        Icon(
                            MonicaIcons.Action.image,
                            contentDescription = "含照片",
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.secondary,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Icon(
                        MonicaIcons.Field.security,
                        contentDescription = "加密存储",
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                    )
                }
            }
        }
    }
}

@Composable
private fun NoteSyncStatusIcon(status: String) {
    val tint = when (status.uppercase()) {
        "FAILED", "CONFLICT" -> MaterialTheme.colorScheme.error
        "PENDING" -> MaterialTheme.colorScheme.tertiary
        "SYNCING" -> MaterialTheme.colorScheme.primary
        "SYNCED" -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Icon(
        MonicaIcons.Action.sync,
        contentDescription = "同步状态：$status",
        modifier = Modifier.size(14.dp),
        tint = tint,
    )
}

@Composable
private fun rememberSecureItemImageBitmaps(
    itemId: String,
    attachments: List<VaultAttachment>,
    state: VaultAppState,
): Map<String, ImageBitmap> {
    val bitmaps = remember(itemId) { mutableStateMapOf<String, ImageBitmap>() }
    val attachmentKeys = attachments.map { "${it.id}:${it.updatedAtEpochMillis}" }
    LaunchedEffect(itemId, attachmentKeys) {
        val ids = attachments.map(VaultAttachment::id).toSet()
        (bitmaps.keys - ids).forEach(bitmaps::remove)
        attachments.forEach { attachment ->
            if (attachment.id in bitmaps) return@forEach
            val bytes = runCatching { state.loadSecureItemImageBytes(itemId, attachment.id) }.getOrNull()
            if (bytes != null) {
                try {
                    decodeImageBitmap(bytes)?.let { bitmaps[attachment.id] = it }
                } finally {
                    bytes.fill(0)
                }
            }
        }
    }
    return bitmaps
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NoteDetailPage(
    item: VaultSecureItem,
    state: VaultAppState,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val note = item.note ?: return
    val imageAttachments = item.attachments.filter { it.mimeType.startsWith("image/") }
    val imageBitmaps = rememberSecureItemImageBitmaps(item.id, imageAttachments, state)
    val markdownSource = appendMissingNoteImageReferences(note.content, imageAttachments.map(VaultAttachment::id))
    var selectedImageId by remember(item.id) { mutableStateOf<String?>(null) }
    val searchQuery = state.searchQuery.trim()
    var showSearchHighlight by remember(item.id, searchQuery) { mutableStateOf(searchQuery.isNotBlank()) }
    val legacyImageCount = item.imageReferences.count { legacy -> imageAttachments.none { it.fileName == legacy || it.id == legacy } }

    LaunchedEffect(item.id, searchQuery) {
        if (searchQuery.isBlank()) return@LaunchedEffect
        delay(3000)
        showSearchHighlight = false
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(MonicaIcons.Navigation.back, contentDescription = "返回") }
                },
            )
        },
        floatingActionButton = {
            ActionStrip(
                actions = listOf(
                    ActionStripItem(
                        icon = MonicaIcons.Navigation.send,
                        contentDescription = "发送",
                        onClick = { state.selectDestination(VaultDestination.SEND) },
                    ),
                    ActionStripItem(icon = MonicaIcons.Action.edit, contentDescription = "编辑", onClick = onEdit),
                ),
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                highlightSearchText(
                    resolveNoteTitle(item.title, note.content),
                    searchQuery,
                    showSearchHighlight,
                ),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (markdownSource.isBlank()) {
                Text("暂无内容", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                MarkdownPreview(
                    content = markdownSource,
                    imageBitmaps = imageBitmaps,
                    onInlineImageClick = { selectedImageId = it },
                    searchQuery = if (showSearchHighlight) searchQuery else "",
                    onTaskItemToggle = { lineIndex, checked ->
                        val updated = toggleNoteTaskLine(note.content, lineIndex, checked)
                        if (updated != null && updated != note.content) {
                            state.saveSecureItem(
                                item.copy(note = note.copy(content = updated)),
                                closeEditorAfterSave = false,
                            )
                        }
                    },
                )
            }
            if (note.tags.isNotEmpty()) {
                Text(
                    note.tags.joinToString("  ") { "#$it" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                "更新于 ${formatEpochDate(item.updatedAtEpochMillis).ifBlank { "未知时间" }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (legacyImageCount > 0) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(MonicaIcons.Action.image, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            "检测到 $legacyImageCount 个 Android 外部图片引用，原文件可用时再导入加密附件。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(72.dp))
        }
    }

    selectedImageId?.let { imageId ->
        val attachment = imageAttachments.firstOrNull { it.id == imageId }
        AlertDialog(
            onDismissRequest = { selectedImageId = null },
            title = { Text(attachment?.fileName ?: "笔记图片") },
            text = {
                val bitmap = imageBitmaps[imageId]
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = attachment?.fileName,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                        contentScale = ContentScale.Fit,
                    )
                } else {
                    Text("图片数据暂不可用", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                if (attachment != null) {
                    TextButton(onClick = {
                        state.exportSecureItemImage(item.id, attachment.id)
                        selectedImageId = null
                    }) { Text("导出") }
                }
            },
            dismissButton = { TextButton(onClick = { selectedImageId = null }) { Text("关闭") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NoteEditor(
    item: VaultSecureItem?,
    state: VaultAppState,
    createId: () -> String,
    onBack: () -> Unit,
    onSave: (VaultSecureItem) -> Unit,
    onSaveAndStay: (VaultSecureItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val initial = item?.note ?: VaultNoteData(content = "", isMarkdown = true)
    var title by remember(item?.id) { mutableStateOf(item?.title.orEmpty()) }
    var contentField by remember(item?.id) { mutableStateOf(TextFieldValue(initial.content)) }
    var tags by remember(item?.id) { mutableStateOf(initial.tags.joinToString(", ")) }
    var isFavorite by remember(item?.id) { mutableStateOf(item?.isFavorite == true) }
    var categoryId by remember(item?.id) { mutableStateOf(item?.categoryId) }
    var previewMode by remember(item?.id) { mutableStateOf(false) }
    var fullScreen by remember(item?.id) { mutableStateOf(false) }
    var showDeleteConfirm by remember(item?.id) { mutableStateOf(false) }
    var showImageBeforeSave by remember(item?.id) { mutableStateOf(false) }
    var selectedImageId by remember(item?.id) { mutableStateOf<String?>(null) }
    var pendingImageInsertionIndex by remember(item?.id) { mutableStateOf<Int?>(null) }
    var addImageAfterFirstSave by remember { mutableStateOf(false) }
    var knownAttachmentIds by remember(item?.id) {
        mutableStateOf(item?.attachments?.filter { it.mimeType.startsWith("image/") }?.map { it.id }?.toSet().orEmpty())
    }
    val imageAttachments = item?.attachments?.filter { it.mimeType.startsWith("image/") }.orEmpty()
    val imageBitmaps = rememberSecureItemImageBitmaps(item?.id ?: "new-note", imageAttachments, state)

    LaunchedEffect(item?.id, imageAttachments.map(VaultAttachment::id)) {
        val currentIds = imageAttachments.map(VaultAttachment::id).toSet()
        val added = currentIds.firstOrNull { it !in knownAttachmentIds }
        if (added != null) {
            val insertion = insertNoteImageReference(contentField.text, added, pendingImageInsertionIndex)
            contentField = contentField.copy(text = insertion.text, selection = TextRange(insertion.cursor))
            pendingImageInsertionIndex = null
        }
        knownAttachmentIds = currentIds
    }

    LaunchedEffect(item?.id, addImageAfterFirstSave) {
        if (item != null && addImageAfterFirstSave) {
            addImageAfterFirstSave = false
            pendingImageInsertionIndex = contentField.selection.start.coerceIn(0, contentField.text.length)
            state.addSecureItemImage(item.id)
        }
    }

    fun save(closeAfterSave: Boolean = true) {
        val normalizedContent = contentField.text.trimEnd()
        val normalizedTitle = resolveNoteTitle(title, normalizedContent)
        val normalizedTags = tags.split(',', '\n')
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
        if (normalizedContent.isBlank() && title.isBlank() && imageAttachments.isEmpty()) return
        val note = initial.copy(
            content = normalizedContent,
            tags = normalizedTags,
            isMarkdown = true,
        )
        val updatedItem = item?.copy(
            title = normalizedTitle,
            note = note,
            isFavorite = isFavorite,
            categoryId = categoryId,
        ) ?: VaultSecureItem(
            id = createId(),
            itemType = VaultSecureItemType.NOTE,
            title = normalizedTitle,
            note = note,
            isFavorite = isFavorite,
            categoryId = categoryId,
        )
        if (closeAfterSave) onSave(updatedItem) else onSaveAndStay(updatedItem)
    }

    fun requestImage() {
        if (item == null) {
            showImageBeforeSave = true
        } else {
            pendingImageInsertionIndex = contentField.selection.start.coerceIn(0, contentField.text.length)
            state.addSecureItemImage(item.id)
        }
    }

    fun removeImage(attachment: VaultAttachment) {
        contentField = contentField.copy(
            text = removeNoteImageReference(contentField.text, attachment.id),
            selection = TextRange(removeNoteImageReference(contentField.text, attachment.id).length),
        )
        knownAttachmentIds = knownAttachmentIds - attachment.id
        state.deleteSecureItemImage(item?.id ?: return, attachment.id)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            if (fullScreen) {
                TopAppBar(
                    title = {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = { previewMode = false },
                                colors = ButtonDefaults.textButtonColors(
                                    containerColor = if (!previewMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer,
                                    contentColor = if (!previewMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            ) { Text("编辑") }
                            TextButton(
                                onClick = { previewMode = true },
                                colors = ButtonDefaults.textButtonColors(
                                    containerColor = if (previewMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer,
                                    contentColor = if (previewMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            ) { Text("预览") }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = { fullScreen = false }) {
                            Icon(MonicaIcons.Navigation.back, contentDescription = "退出全屏")
                        }
                    },
                    actions = {
                        IconButton(onClick = { save() }) { Icon(MonicaIcons.Action.check, contentDescription = "保存") }
                    },
                )
            } else {
                TopAppBar(
                    title = { Text(if (item == null) "新增笔记" else "编辑笔记") },
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(MonicaIcons.Navigation.back, contentDescription = "返回") }
                    },
                    actions = {
                        IconButton(onClick = { isFavorite = !isFavorite }) {
                            Icon(
                                if (isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                                contentDescription = if (isFavorite) "取消收藏" else "收藏",
                            )
                        }
                        if (item != null) {
                            IconButton(onClick = { showDeleteConfirm = true }) {
                                Icon(MonicaIcons.Action.delete, contentDescription = "删除", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                        IconButton(onClick = { fullScreen = true }) {
                            Icon(MonicaIcons.Action.fullScreen, contentDescription = "全屏编辑")
                        }
                    },
                )
            }
        },
        floatingActionButton = if (fullScreen) {
            {}
        } else {
            {
                FloatingActionButton(
                    onClick = { save() },
                    containerColor = if (canSaveNote(title, contentField.text, imageAttachments)) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    contentColor = if (canSaveNote(title, contentField.text, imageAttachments)) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                ) { Icon(MonicaIcons.Action.check, contentDescription = "保存") }
            }
        },
        bottomBar = {
            if (!previewMode) {
                MarkdownQuickToolbar(onAction = { action ->
                    if (action == MarkdownEditorAction.IMAGE) {
                        requestImage()
                    } else {
                        contentField = applyMarkdownAction(contentField, action)
                    }
                })
            }
        },
    ) { padding ->
        if (fullScreen) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).imePadding().padding(horizontal = 16.dp),
            ) {
                NoteEditorFields(
                    modifier = Modifier.weight(1f),
                    title = title,
                    onTitleChange = { title = it },
                    content = contentField,
                    onContentChange = { contentField = it },
                    previewMode = previewMode,
                    onPreviewModeChange = { previewMode = it },
                    imageBitmaps = imageBitmaps,
                    onPreviewImage = { selectedImageId = it },
                    onTaskToggle = { lineIndex, checked ->
                        toggleNoteTaskLine(contentField.text, lineIndex, checked)?.let { updated ->
                            contentField = contentField.copy(text = updated)
                        }
                    },
                    showModeSwitcher = false,
                    showTags = false,
                    fillRemaining = true,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    NoteStorageSection(
                        item = item,
                        categoryId = categoryId,
                        categories = state.categoryRecords,
                        onCategoryChange = { categoryId = it },
                    )
                }
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        tonalElevation = 1.dp,
                    ) {
                        NoteEditorFields(
                            modifier = Modifier.padding(14.dp),
                            title = title,
                            onTitleChange = { title = it },
                            content = contentField,
                            onContentChange = { contentField = it },
                            previewMode = previewMode,
                            onPreviewModeChange = { previewMode = it },
                            imageBitmaps = imageBitmaps,
                            onPreviewImage = { selectedImageId = it },
                            onTaskToggle = { lineIndex, checked ->
                                toggleNoteTaskLine(contentField.text, lineIndex, checked)?.let { updated ->
                                    contentField = contentField.copy(text = updated)
                                }
                            },
                            showModeSwitcher = true,
                            showTags = true,
                            tags = tags,
                            onTagsChange = { tags = it },
                        )
                    }
                }
                item {
                    NoteImagesSection(
                        item = item,
                        attachments = imageAttachments,
                        imageBitmaps = imageBitmaps,
                        onAdd = ::requestImage,
                        onPreview = { selectedImageId = it },
                        onExport = { attachmentId -> item?.id?.let { itemId -> state.exportSecureItemImage(itemId, attachmentId) } },
                        onRemove = ::removeImage,
                    )
                }
            }
        }
    }

    if (showDeleteConfirm && item != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除笔记") },
            text = { Text("确定要将这条笔记移至回收站吗？") },
            confirmButton = {
                TextButton(onClick = {
                    state.deleteSecureItem(item.id)
                    showDeleteConfirm = false
                    onBack()
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") } },
        )
    }

    if (showImageBeforeSave) {
        AlertDialog(
            onDismissRequest = { showImageBeforeSave = false },
            title = { Text("先保存笔记") },
            text = {
                Text(
                    if (canSaveNote(title, contentField.text, imageAttachments)) {
                        "加密照片需要关联到已保存的笔记。保存后会继续打开图片选择器。"
                    } else {
                        "请先输入标题或内容，再保存并添加加密照片。"
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showImageBeforeSave = false
                    addImageAfterFirstSave = true
                    save(closeAfterSave = false)
                }, enabled = canSaveNote(title, contentField.text, imageAttachments)) { Text("保存并添加") }
            },
            dismissButton = { TextButton(onClick = { showImageBeforeSave = false }) { Text("取消") } },
        )
    }

    selectedImageId?.let { imageId ->
        val attachment = imageAttachments.firstOrNull { it.id == imageId }
        AlertDialog(
            onDismissRequest = { selectedImageId = null },
            title = { Text(attachment?.fileName ?: "笔记图片") },
            text = {
                imageBitmaps[imageId]?.let { bitmap ->
                    Image(
                        bitmap = bitmap,
                        contentDescription = attachment?.fileName,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                        contentScale = ContentScale.Fit,
                    )
                } ?: Text("图片数据暂不可用", color = MaterialTheme.colorScheme.onSurfaceVariant)
            },
            confirmButton = {
                if (attachment != null && item != null) {
                    TextButton(onClick = {
                        state.exportSecureItemImage(item.id, attachment.id)
                        selectedImageId = null
                    }) { Text("导出") }
                }
            },
            dismissButton = { TextButton(onClick = { selectedImageId = null }) { Text("关闭") } },
        )
    }
}

private fun canSaveNote(title: String, content: String, attachments: List<VaultAttachment>): Boolean =
    title.isNotBlank() || content.isNotBlank() || attachments.isNotEmpty()

@Composable
private fun NoteStorageSection(
    item: VaultSecureItem?,
    categoryId: String?,
    categories: List<VaultCategory>,
    onCategoryChange: (String?) -> Unit,
) {
    val isLocal = item == null || (item.bitwardenVaultId == null && item.keepassDatabaseId == null && item.mdbxDatabaseId == null)
    var expanded by remember(item?.id) { mutableStateOf(false) }
    val sourceDescription = when {
        item?.bitwardenVaultId != null -> "Bitwarden · ${item.bitwardenVaultId} · ${item.bitwardenFolderId ?: "未分类"}"
        item?.keepassDatabaseId != null -> "KeePass · ${item.keepassDatabaseId} · ${item.keepassGroupPath ?: "根目录"}"
        item?.mdbxDatabaseId != null -> "MDBX · ${item.mdbxDatabaseId}"
        else -> "Monica 本地加密存储"
    }
    SecondaryEditorSection(title = "存储位置", subtitle = sourceDescription) {
        if (isLocal) {
            Box {
                OutlinedButton(onClick = { expanded = true }) {
                    Icon(MonicaIcons.Action.folder, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(categories.firstOrNull { it.id == categoryId }?.name ?: "未分类")
                    Spacer(Modifier.width(4.dp))
                    Icon(MonicaIcons.Action.expandMore, contentDescription = null)
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    DropdownMenuItem(
                        text = { Text("未分类") },
                        trailingIcon = if (categoryId == null) {
                            { Icon(MonicaIcons.Action.check, contentDescription = "已选择") }
                        } else null,
                        onClick = {
                            onCategoryChange(null)
                            expanded = false
                        },
                    )
                    categories.sortedBy(VaultCategory::sortOrder).forEach { category ->
                        DropdownMenuItem(
                            text = { Text(category.name) },
                            trailingIcon = if (categoryId == category.id) {
                                { Icon(MonicaIcons.Action.check, contentDescription = "已选择") }
                            } else null,
                            onClick = {
                                onCategoryChange(category.id)
                                expanded = false
                            },
                        )
                    }
                }
            }
        } else {
            Text(
                "来源元数据会在保存时保留；当前 Windows 端不提供该提供方的文件夹编辑器。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NoteEditorFields(
    modifier: Modifier = Modifier,
    title: String,
    onTitleChange: (String) -> Unit,
    content: TextFieldValue,
    onContentChange: (TextFieldValue) -> Unit,
    previewMode: Boolean,
    onPreviewModeChange: (Boolean) -> Unit,
    imageBitmaps: Map<String, ImageBitmap>,
    onPreviewImage: (String) -> Unit,
    onTaskToggle: (Int, Boolean) -> Unit,
    showModeSwitcher: Boolean,
    showTags: Boolean,
    tags: String = "",
    onTagsChange: (String) -> Unit = {},
    fillRemaining: Boolean = false,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (showModeSwitcher) {
            EditorModeCapsule(previewMode = previewMode, onPreviewModeChange = onPreviewModeChange)
        }
        OutlinedTextField(
            value = title,
            onValueChange = onTitleChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = {
                Text(
                    "标题",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                )
            },
            textStyle = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            singleLine = true,
            colors = noteEditorFieldColors,
        )
        Box(
            modifier = if (fillRemaining) {
                Modifier.fillMaxWidth().weight(1f)
            } else {
                Modifier.fillMaxWidth().heightIn(min = 220.dp, max = 440.dp)
            },
        ) {
            if (previewMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(Modifier.fillMaxSize().padding(14.dp).verticalScroll(rememberScrollState())) {
                        if (content.text.isBlank()) {
                            Text("暂无内容", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            MarkdownPreview(
                                content = content.text,
                                imageBitmaps = imageBitmaps,
                                onInlineImageClick = onPreviewImage,
                                onTaskItemToggle = onTaskToggle,
                            )
                        }
                    }
                }
            } else {
                OutlinedTextField(
                    value = content,
                    onValueChange = onContentChange,
                    modifier = Modifier.fillMaxSize(),
                    placeholder = { Text("输入笔记内容…") },
                    minLines = if (fillRemaining) 1 else 8,
                    maxLines = Int.MAX_VALUE,
                    colors = noteEditorFieldColors,
                )
            }
        }
        if (showTags) {
            OutlinedTextField(
                value = tags,
                onValueChange = onTagsChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("标签，多个标签使用逗号分隔") },
                singleLine = true,
                colors = noteEditorFieldColors,
            )
        }
    }
}

private val noteEditorFieldColors
    @Composable
    get() = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Color.Transparent,
        unfocusedBorderColor = Color.Transparent,
        disabledBorderColor = Color.Transparent,
        errorBorderColor = Color.Transparent,
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
        disabledContainerColor = Color.Transparent,
        errorContainerColor = Color.Transparent,
    )

@Composable
private fun EditorModeCapsule(previewMode: Boolean, onPreviewModeChange: (Boolean) -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
    ) {
        Row(modifier = Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(
                onClick = { onPreviewModeChange(false) },
                colors = ButtonDefaults.textButtonColors(
                    containerColor = if (!previewMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0f),
                    contentColor = if (!previewMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) { Text("编辑") }
            TextButton(
                onClick = { onPreviewModeChange(true) },
                colors = ButtonDefaults.textButtonColors(
                    containerColor = if (previewMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0f),
                    contentColor = if (previewMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) { Text("预览") }
        }
    }
}

@Composable
private fun MarkdownQuickToolbar(onAction: (MarkdownEditorAction) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
    ) {
        LazyRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val actions = listOf(
                MarkdownEditorAction.LIST to MonicaIcons.Action.bulletList,
                MarkdownEditorAction.CHECKBOX to MonicaIcons.Action.checklist,
                MarkdownEditorAction.HEADING to MonicaIcons.Action.heading,
                MarkdownEditorAction.BOLD to MonicaIcons.Action.bold,
                MarkdownEditorAction.ITALIC to MonicaIcons.Action.italic,
                MarkdownEditorAction.UNDERLINE to MonicaIcons.Action.underline,
                MarkdownEditorAction.STRIKE to MonicaIcons.Action.strike,
                MarkdownEditorAction.QUOTE to MonicaIcons.Action.quote,
                MarkdownEditorAction.CODE_BLOCK to MonicaIcons.Action.code,
                MarkdownEditorAction.IMAGE to MonicaIcons.Action.image,
            )
            items(actions) { (action, icon) ->
                IconButton(onClick = { onAction(action) }) {
                    Icon(icon, contentDescription = action.name, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun NoteImagesSection(
    item: VaultSecureItem?,
    attachments: List<VaultAttachment>,
    imageBitmaps: Map<String, ImageBitmap>,
    onAdd: () -> Unit,
    onPreview: (String) -> Unit,
    onExport: (String) -> Unit,
    onRemove: (VaultAttachment) -> Unit,
) {
    SecondaryEditorSection(
        title = "照片",
        subtitle = if (item == null) "保存笔记后可以添加加密照片" else "图片内容在保险库中加密保存",
    ) {
        if (item == null) {
            Text("保存笔记后可以添加加密照片。", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            if (attachments.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(attachments, key = VaultAttachment::id) { attachment ->
                        Box(
                            modifier = Modifier.size(112.dp).clip(MaterialTheme.shapes.medium)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            val bitmap = imageBitmaps[attachment.id]
                            if (bitmap != null) {
                                Image(
                                    bitmap = bitmap,
                                    contentDescription = attachment.fileName,
                                    modifier = Modifier.fillMaxSize().clickable { onPreview(attachment.id) },
                                    contentScale = ContentScale.Crop,
                                )
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxSize().clickable { onPreview(attachment.id) },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Icon(MonicaIcons.Action.image, contentDescription = null)
                                    Text("加载中", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            Row(
                                modifier = Modifier.align(Alignment.TopEnd).background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f)),
                            ) {
                                IconButton(onClick = { onExport(attachment.id) }, modifier = Modifier.size(30.dp)) {
                                    Icon(MonicaIcons.Action.exportFile, contentDescription = "导出", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
                                }
                                IconButton(onClick = { onRemove(attachment) }, modifier = Modifier.size(30.dp)) {
                                    Icon(MonicaIcons.Action.delete, contentDescription = "删除", modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
                                }
                            }
                        }
                    }
                }
            }
            OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
                Icon(MonicaIcons.Action.add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("添加照片")
            }
        }
    }
}
