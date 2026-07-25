package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultNoteData
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.components.ActionStrip
import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.platform.decodeImageBitmap

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun NoteVaultScreen(state: VaultAppState, modifier: Modifier = Modifier) {
    var selectedTag by remember { mutableStateOf<String?>(null) }
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var itemToDelete by remember { mutableStateOf<VaultSecureItem?>(null) }
    var showBatchDelete by remember { mutableStateOf(false) }
    var showCategoryPicker by remember { mutableStateOf(false) }
    var showTopActionsMenu by remember { mutableStateOf(false) }
    val editorItem = state.secondaryEditorItemId?.let { id ->
        state.secureItems.firstOrNull { it.id == id }
    }
    if (state.isSecondaryEditorOpen) {
        NoteEditor(
            item = editorItem,
            state = state,
            createId = state::createItemId,
            onBack = {
                state.closeSecondaryEditor()
            },
            onSave = { item ->
                state.saveSecureItem(item)
            },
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
    val tags = notes.flatMap { it.note?.tags.orEmpty() }.filter(String::isNotBlank).distinct().sorted()
    val filteredNotes = notes.filter {
        (selectedTag == null || selectedTag in it.note?.tags.orEmpty()) &&
            (selectedCategoryId == null || it.categoryId == selectedCategoryId)
    }
    val topBarTitle = state.categoryRecords.firstOrNull { it.id == selectedCategoryId }?.name ?: "安全笔记"
    val selectionMode = selectedIds.isNotEmpty()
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
                        }) { Icon(MonicaIcons.Action.favorite, contentDescription = "收藏所选") }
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
                    title = topBarTitle,
                    searchHint = "搜索笔记",
                    actions = {
                        SecondaryCategoryAction(
                            categories = state.categoryRecords,
                            selectedCategoryId = selectedCategoryId,
                            onSelect = { selectedCategoryId = it },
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
                                        onClick = { selectedTag = null; showTopActionsMenu = false },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("笔记设置") },
                                    leadingIcon = { Icon(MonicaIcons.Navigation.settings, contentDescription = null) },
                                    onClick = {
                                        showTopActionsMenu = false
                                        state.selectDestination(com.monicapass.kmp.presentation.VaultDestination.SETTINGS)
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
        if (state.noteGridMode) {
            LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Adaptive(280.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
            verticalItemSpacing = 10.dp,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (tags.isNotEmpty()) {
                item("tags", span = StaggeredGridItemSpan.FullLine) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = selectedTag == null,
                                onClick = { selectedTag = null },
                                label = { Text("全部") },
                            )
                        }
                        items(tags.size) { index ->
                            val tag = tags[index]
                            FilterChip(
                                selected = selectedTag == tag,
                                onClick = { selectedTag = tag },
                                label = { Text(tag) },
                            )
                        }
                    }
                }
            }
            if (filteredNotes.isEmpty()) {
                item("empty", span = StaggeredGridItemSpan.FullLine) { SecondaryEmptyState("暂无安全笔记") }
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
                            selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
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
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (tags.isNotEmpty()) {
                    item("tags") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                FilterChip(
                                    selected = selectedTag == null,
                                    onClick = { selectedTag = null },
                                    label = { Text("全部") },
                                )
                            }
                            items(tags.size) { index ->
                                val tag = tags[index]
                                FilterChip(
                                    selected = selectedTag == tag,
                                    onClick = { selectedTag = tag },
                                    label = { Text(tag) },
                                )
                            }
                        }
                    }
                }
                if (filteredNotes.isEmpty()) item("empty") { SecondaryEmptyState("暂无安全笔记") }
                items(filteredNotes, key = VaultSecureItem::id) { item ->
                    NoteListCard(
                        item = item,
                        state = state,
                        showImagePreview = false,
                        selected = item.id in selectedIds,
                        selectionMode = selectionMode,
                        onClick = {
                            if (selectionMode) {
                                selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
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

    itemToDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { itemToDelete = null },
            title = { Text("删除笔记") },
            text = { Text("确定要把“${item.title}”移到回收站吗？") },
            confirmButton = {
                TextButton(onClick = {
                    state.deleteSecureItem(item.id)
                    itemToDelete = null
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { itemToDelete = null }) { Text("取消") } },
        )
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
    val note = checkNotNull(item.note)
    val imageAttachments = item.attachments.filter { it.mimeType.startsWith("image/") }
    val hasImages = item.imageReferences.isNotEmpty() || imageAttachments.isNotEmpty()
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
                    item.title.ifBlank { "未命名" },
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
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
            if (showImagePreview && imageAttachments.isNotEmpty()) {
                NoteCardPreviewImage(item.id, imageAttachments.first(), state)
            }
            if (note.content.isNotBlank()) {
                Text(
                    note.content,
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
                    if (hasImages) {
                        Icon(MonicaIcons.Action.image, contentDescription = "含照片", modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.secondary)
                        Spacer(Modifier.width(8.dp))
                    }
                    Icon(
                        MonicaIcons.Navigation.authenticator,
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
private fun NoteCardPreviewImage(
    itemId: String,
    attachment: VaultAttachment,
    state: VaultAppState,
    height: androidx.compose.ui.unit.Dp = 120.dp,
) {
    var preview by remember(itemId, attachment.id, attachment.updatedAtEpochMillis) {
        mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null)
    }
    LaunchedEffect(itemId, attachment.id, attachment.updatedAtEpochMillis) {
        val bytes = runCatching { state.loadSecureItemImageBytes(itemId, attachment.id) }.getOrNull()
        if (bytes != null) {
            try {
                preview = decodeImageBitmap(bytes)
            } finally {
                bytes.fill(0)
            }
        }
    }
    if (preview != null) {
        Image(
            bitmap = checkNotNull(preview),
            contentDescription = attachment.fileName,
            modifier = Modifier.fillMaxWidth().height(height).clip(MaterialTheme.shapes.medium),
            contentScale = ContentScale.Crop,
        )
    }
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
                    ActionStripItem(
                        icon = MonicaIcons.Action.edit,
                        contentDescription = "编辑",
                        onClick = onEdit,
                    ),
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
                item.title.ifBlank { note.content.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().ifBlank { "无标题" } },
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (note.content.isBlank()) {
                Text("暂无内容", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (note.isMarkdown) {
                MarkdownPreview(note.content)
            } else {
                Text(note.content, style = MaterialTheme.typography.bodyLarge)
            }
            if (imageAttachments.isNotEmpty()) {
                imageAttachments.forEach { attachment ->
                    NoteInlineImageAttachment(item.id, attachment, state)
                }
            }
        }
    }
}

@Composable
private fun NoteInlineImageAttachment(itemId: String, attachment: VaultAttachment, state: VaultAppState) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        NoteCardPreviewImage(itemId, attachment, state, height = 260.dp)
        Text(
            attachment.fileName,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun NoteImageAttachmentRow(
    itemId: String,
    attachment: VaultAttachment,
    state: VaultAppState,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NoteCardPreviewImage(itemId, attachment, state)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(attachment.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${(attachment.sizeBytes / 1024).coerceAtLeast(1)} KB",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { state.exportSecureItemImage(itemId, attachment.id) }) {
                    Icon(MonicaIcons.Action.exportFile, contentDescription = "导出照片")
                }
                IconButton(onClick = { state.deleteSecureItemImage(itemId, attachment.id) }) {
                    Icon(MonicaIcons.Action.delete, contentDescription = "删除照片", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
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
    modifier: Modifier = Modifier,
) {
    val initial = item?.note ?: VaultNoteData("")
    var title by remember(item?.id) { mutableStateOf(item?.title.orEmpty()) }
    var content by remember(item?.id) { mutableStateOf(initial.content) }
    var tags by remember(item?.id) { mutableStateOf(initial.tags.joinToString(", ")) }
    var isMarkdown by remember(item?.id) { mutableStateOf(initial.isMarkdown) }
    var previewMode by remember(item?.id) { mutableStateOf(false) }
    var showDeleteConfirm by remember(item?.id) { mutableStateOf(false) }

    fun save() {
        if (title.isBlank()) return
        val note = initial.copy(
            content = content,
            tags = tags.split(',').map(String::trim),
            isMarkdown = isMarkdown,
        )
        onSave(
            item?.copy(title = title, note = note)
                ?: VaultSecureItem(
                    id = createId(),
                    itemType = VaultSecureItemType.NOTE,
                    title = title,
                    note = note,
                ),
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(if (item == null) "新增笔记" else "编辑笔记") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(MonicaIcons.Navigation.back, contentDescription = "返回")
                    }
                },
                actions = {
                    if (item != null) {
                        IconButton(onClick = { state.toggleSecureItemFavorite(item.id) }) {
                            Icon(
                                if (item.isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                                contentDescription = if (item.isFavorite) "取消收藏" else "收藏",
                            )
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(MonicaIcons.Action.delete, contentDescription = "删除", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                    IconButton(onClick = { previewMode = !previewMode }) {
                        Icon(
                            if (previewMode) MonicaIcons.Action.edit else MonicaIcons.Action.visibility,
                            contentDescription = if (previewMode) "编辑模式" else "预览模式",
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = ::save,
                containerColor = if (title.isNotBlank()) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                contentColor = if (title.isNotBlank()) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Icon(MonicaIcons.Action.check, contentDescription = "保存")
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("标题") },
                    singleLine = true,
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !previewMode, onClick = { previewMode = false }, label = { Text("编辑") })
                    FilterChip(selected = previewMode, onClick = { previewMode = true }, label = { Text("预览") })
                    FilterChip(selected = isMarkdown, onClick = { isMarkdown = !isMarkdown }, label = { Text("Markdown") })
                }
            }
            item {
                if (previewMode) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            if (content.isBlank()) Text("暂无内容", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            else if (isMarkdown) MarkdownPreview(content) else Text(content)
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = content,
                        onValueChange = { content = it },
                        modifier = Modifier.fillMaxWidth().height(360.dp),
                        label = { Text("内容") },
                        placeholder = { Text("输入笔记内容…") },
                    )
                }
            }
            item {
                OutlinedTextField(
                    value = tags,
                    onValueChange = { tags = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("标签") },
                    placeholder = { Text("多个标签使用逗号分隔") },
                    singleLine = true,
                )
            }
            if (item != null) {
                item {
                    Text("照片", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                items(item.attachments.filter { it.mimeType.startsWith("image/") }, key = { "edit-image:${it.id}" }) { attachment ->
                    NoteImageAttachmentRow(item.id, attachment, state)
                }
                item {
                    OutlinedButton(onClick = { state.addSecureItemImage(item.id) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(MonicaIcons.Action.image, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("添加照片")
                    }
                }
            } else {
                item {
                    Text("保存笔记后即可添加加密照片。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
}
