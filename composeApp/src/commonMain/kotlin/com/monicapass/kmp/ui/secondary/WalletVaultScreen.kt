package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monicapass.kmp.domain.VaultBankCardData
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultBillingAddressData
import com.monicapass.kmp.domain.VaultCardType
import com.monicapass.kmp.domain.VaultDocumentData
import com.monicapass.kmp.domain.VaultDocumentType
import com.monicapass.kmp.domain.VaultPaymentAccountData
import com.monicapass.kmp.domain.VaultPaymentAccountType
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureField
import com.monicapass.kmp.domain.VaultSecureFieldType
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.WalletSourceFilter
import com.monicapass.kmp.domain.documentTypeLabel
import com.monicapass.kmp.domain.deriveWalletTitle
import com.monicapass.kmp.domain.formatWalletBillingAddress
import com.monicapass.kmp.domain.maskBankCardNumberForPreview
import com.monicapass.kmp.domain.maskDocumentNumberForPreview
import com.monicapass.kmp.domain.matchesWalletSource
import com.monicapass.kmp.domain.normalizedWalletFields
import com.monicapass.kmp.domain.paymentTypeLabel
import com.monicapass.kmp.domain.validateWalletDraft
import com.monicapass.kmp.domain.walletSourceLabel
import com.monicapass.kmp.domain.walletSyncLabel
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.components.ActionStrip
import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import com.monicapass.kmp.platform.decodeImageBitmap
import kotlinx.coroutines.launch

private val walletTypes = listOf(
    VaultSecureItemType.BANK_CARD,
    VaultSecureItemType.DOCUMENT,
    VaultSecureItemType.BILLING_ADDRESS,
    VaultSecureItemType.PAYMENT_ACCOUNT,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletVaultScreen(state: VaultAppState, modifier: Modifier = Modifier) {
    var selectedType by remember { mutableStateOf<VaultSecureItemType?>(null) }
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }
    var selectedSourceFilter by remember { mutableStateOf(WalletSourceFilter.ALL) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var itemToDelete by remember { mutableStateOf<VaultSecureItem?>(null) }
    var showBatchDelete by remember { mutableStateOf(false) }
    var showCategoryPicker by remember { mutableStateOf(false) }
    var showTypeMenu by remember { mutableStateOf(false) }
    val editorItem = state.secondaryEditorItemId?.let { id ->
        state.secureItems.firstOrNull { it.id == id }
    }
    if (state.isSecondaryEditorOpen) {
        WalletEditor(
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
        state.secureItems.firstOrNull { it.id == id && it.itemType in walletTypes }
    }
    if (detailItem != null) {
        WalletDetailPage(
            item = detailItem,
            state = state,
            onBack = state::closeSecondaryDetail,
            onEdit = { state.openSecondaryEditor(detailItem.id) },
            modifier = modifier,
        )
        return
    }

    val items = state.visibleSecureItems(*walletTypes.toTypedArray())
        .filter {
            (selectedType == null || it.itemType == selectedType) &&
                (selectedCategoryId == null || it.categoryId == selectedCategoryId) &&
                it.matchesWalletSource(selectedSourceFilter)
        }
    val topBarTitle = walletFilterTitle(
        categoryName = state.categoryRecords.firstOrNull { it.id == selectedCategoryId }?.name,
        sourceFilter = selectedSourceFilter,
    )
    val selectionMode = selectedIds.isNotEmpty()
    LaunchedEffect(items) {
        selectedIds = selectedIds.intersect(items.map(VaultSecureItem::id).toSet())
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
        searchHint = stringResource(Res.string.kmp_search_wallet),
                    actions = {
                        SecondaryCategoryAction(
                            categories = state.categoryRecords,
                            selectedCategoryId = selectedCategoryId,
                            onSelect = { selectedCategoryId = it },
                        )
                        WalletSourceAction(
                            selected = selectedSourceFilter,
                            onSelect = { selectedSourceFilter = it },
                        )
                        Box {
                            IconButton(onClick = { showTypeMenu = true }) {
                                Icon(MonicaIcons.Action.more, contentDescription = "更多钱包筛选")
                            }
                            DropdownMenu(
                                expanded = showTypeMenu,
                                onDismissRequest = { showTypeMenu = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("全部类型") },
                                    trailingIcon = if (selectedType == null) {
                                        { Icon(MonicaIcons.Action.check, contentDescription = "已选择") }
                                    } else null,
                                    onClick = { selectedType = null; showTypeMenu = false },
                                )
                                walletTypes.forEach { type ->
                                    DropdownMenuItem(
                                        text = { Text(walletTypeLabel(type)) },
                                        trailingIcon = if (selectedType == type) {
                                            { Icon(MonicaIcons.Action.check, contentDescription = "已选择") }
                                        } else null,
                                        onClick = { selectedType = type; showTypeMenu = false },
                                    )
                                }
                            }
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { state.openSecondaryEditor(null) }) {
                Icon(MonicaIcons.Action.add, contentDescription = "新增钱包项目")
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (items.isEmpty()) item("empty") { SecondaryEmptyState("暂无钱包项目") }
            items(items, key = VaultSecureItem::id) { item ->
                WalletListCard(
                    item = item,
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
                    onSelectionChange = { checked ->
                        selectedIds = if (checked) selectedIds + item.id else selectedIds - item.id
                    },
                    onFavorite = { state.toggleSecureItemFavorite(item.id) },
                    onDelete = { itemToDelete = item },
                )
            }
        }
    }

    itemToDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { itemToDelete = null },
            title = { Text("删除钱包项目") },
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
            title = { Text("删除所选钱包项目") },
            text = { Text("确定要把 ${selectedIds.size} 个项目移到回收站吗？") },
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
            title = { Text("移动钱包项目到分类") },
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

@Composable
private fun WalletListCard(
    item: VaultSecureItem,
    selected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onSelectionChange: (Boolean) -> Unit,
    onFavorite: () -> Unit,
    onDelete: () -> Unit,
) {
    val bankCard = item.bankCard
    val document = item.document
    val cardBrand = bankCard?.let { walletCardBrand(it, item.title) }
    val containerColor = when {
        selected -> MaterialTheme.colorScheme.primaryContainer
        bankCard?.cardType == VaultCardType.CREDIT -> MaterialTheme.colorScheme.primaryContainer
        bankCard?.cardType == VaultCardType.DEBIT -> MaterialTheme.colorScheme.secondaryContainer
        bankCard?.cardType == VaultCardType.PREPAID -> MaterialTheme.colorScheme.tertiaryContainer
        document?.documentType == VaultDocumentType.ID_CARD -> MaterialTheme.colorScheme.primaryContainer
        document?.documentType == VaultDocumentType.PASSPORT -> MaterialTheme.colorScheme.secondaryContainer
        document?.documentType == VaultDocumentType.DRIVER_LICENSE -> MaterialTheme.colorScheme.tertiaryContainer
        item.itemType == VaultSecureItemType.BILLING_ADDRESS -> MaterialTheme.colorScheme.secondaryContainer
        item.itemType == VaultSecureItemType.PAYMENT_ACCOUNT -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = when {
        selected -> MaterialTheme.colorScheme.onPrimaryContainer
        bankCard?.cardType == VaultCardType.CREDIT -> MaterialTheme.colorScheme.onPrimaryContainer
        bankCard?.cardType == VaultCardType.DEBIT -> MaterialTheme.colorScheme.onSecondaryContainer
        bankCard?.cardType == VaultCardType.PREPAID -> MaterialTheme.colorScheme.onTertiaryContainer
        document?.documentType == VaultDocumentType.ID_CARD -> MaterialTheme.colorScheme.onPrimaryContainer
        document?.documentType == VaultDocumentType.PASSPORT -> MaterialTheme.colorScheme.onSecondaryContainer
        document?.documentType == VaultDocumentType.DRIVER_LICENSE -> MaterialTheme.colorScheme.onTertiaryContainer
        item.itemType == VaultSecureItemType.BILLING_ADDRESS -> MaterialTheme.colorScheme.onSecondaryContainer
        item.itemType == VaultSecureItemType.PAYMENT_ACCOUNT -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    var menuExpanded by remember(item.id) { mutableStateOf(false) }
    @Composable
    fun WalletCardActions(typeIcon: ImageVector) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(typeIcon, contentDescription = null, tint = contentColor.copy(alpha = 0.7f), modifier = Modifier.size(24.dp))
            WalletSourceStatus(item, contentColor)
            if (!selectionMode && item.isFavorite) {
                Spacer(Modifier.width(8.dp))
                Icon(MonicaIcons.Action.favorite, contentDescription = "已收藏", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            }
            if (selectionMode) {
                Checkbox(checked = selected, onCheckedChange = onSelectionChange)
            } else {
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(MonicaIcons.Action.more, contentDescription = "更多操作", tint = contentColor)
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text(if (item.isFavorite) "取消收藏" else "添加到收藏") },
                            leadingIcon = {
                                Icon(
                                    if (item.isFavorite) MonicaIcons.Action.favoriteBorder else MonicaIcons.Action.favorite,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            },
                            onClick = { menuExpanded = false; onFavorite() },
                        )
                        DropdownMenuItem(
                            text = { Text("删除") },
                            leadingIcon = { Icon(MonicaIcons.Action.delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                            onClick = { menuExpanded = false; onDelete() },
                        )
                    }
                }
            }
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth().widthIn(max = 720.dp).combinedClickable(
            onClick = onClick,
            onLongClick = onLongClick,
        ),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = if (selected) 4.dp else 2.dp),
    ) {
        if (bankCard != null) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = contentColor)
                        if (bankCard.bankName.isNotBlank()) {
                            Text(bankCard.bankName, style = MaterialTheme.typography.bodySmall, color = contentColor.copy(alpha = 0.72f))
                        }
                    }
                    if (selectionMode) {
                        Checkbox(checked = selected, onCheckedChange = onSelectionChange)
                    } else {
                        WalletSourceStatus(item, contentColor)
                        if (item.isFavorite) Icon(MonicaIcons.Action.favorite, contentDescription = "已收藏", tint = contentColor, modifier = Modifier.padding(end = 8.dp))
                        Box {
                            IconButton(onClick = { menuExpanded = true }) { Icon(MonicaIcons.Action.more, contentDescription = "更多操作", tint = contentColor) }
                            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                DropdownMenuItem(
                                    text = { Text(if (item.isFavorite) "取消收藏" else "收藏") },
                                    leadingIcon = { Icon(if (item.isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder, contentDescription = null) },
                                    onClick = { menuExpanded = false; onFavorite() },
                                )
                                DropdownMenuItem(
                                    text = { Text("移至回收站") },
                                    leadingIcon = { Icon(MonicaIcons.Action.delete, contentDescription = null) },
                                    onClick = { menuExpanded = false; onDelete() },
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    maskBankCardNumberForPreview(bankCard.cardNumber),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp,
                    color = contentColor,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    if (cardBrand != null) {
                        CardBrandIcon(
                            brand = cardBrand,
                            tint = contentColor,
                            modifier = Modifier.size(width = 52.dp, height = 34.dp),
                        )
                    }
                    if (bankCard.expiryMonth.isNotBlank() && bankCard.expiryYear.isNotBlank()) {
                        Column(horizontalAlignment = Alignment.End) {
                        Text("有效期", style = MaterialTheme.typography.labelSmall, color = contentColor.copy(alpha = 0.72f))
                            Text(
                                "${bankCard.expiryMonth}/${bankCard.expiryYear}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = contentColor,
                            )
                        }
                    }
                }
                if (bankCard.billingAddress.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Column {
                        Text("账单地址", style = MaterialTheme.typography.labelSmall, color = contentColor.copy(alpha = 0.72f))
                        Text(formatWalletBillingAddress(bankCard.billingAddress), style = MaterialTheme.typography.bodyMedium, color = contentColor)
                    }
                }
            }
        } else if (document != null) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = contentColor)
                        Text(
                            document.fullName.ifBlank { documentTypeLabel(document.documentType) },
                            style = MaterialTheme.typography.bodySmall,
                            color = contentColor.copy(alpha = 0.7f),
                        )
                    }
                    WalletCardActions(documentTypeIcon(document.documentType))
                }
                Spacer(Modifier.height(12.dp))
                Text("证件号码", style = MaterialTheme.typography.bodySmall, color = contentColor.copy(alpha = 0.7f), fontWeight = FontWeight.Medium)
                Text(maskDocumentNumberForPreview(document.documentNumber, document.documentType), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = contentColor)
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    if (document.fullName.isNotBlank()) {
                        Column {
                            Text("持有人", style = MaterialTheme.typography.bodySmall, color = contentColor.copy(alpha = 0.7f), fontWeight = FontWeight.Medium)
                            Text(document.fullName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = contentColor)
                        }
                    }
                    if (document.expiryDate.isNotBlank()) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text("有效期至", style = MaterialTheme.typography.bodySmall, color = contentColor.copy(alpha = 0.7f), fontWeight = FontWeight.Medium)
                            Text(document.expiryDate, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = contentColor)
                        }
                    }
                }
            }
        } else if (item.billingAddress != null) {
            val address = checkNotNull(item.billingAddress)
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = contentColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOf(address.fullName, address.company).filter(String::isNotBlank).joinToString(" / ").ifBlank { "账单地址" },
                            style = MaterialTheme.typography.bodySmall,
                            color = contentColor.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    WalletCardActions(MonicaIcons.Field.source)
                }
                val addressDisplay = listOf(
                    listOf(address.streetAddress, address.apartment).filter(String::isNotBlank).joinToString(" "),
                    listOf(address.city, address.stateProvince, address.postalCode).filter(String::isNotBlank).joinToString(" "),
                    address.country,
                ).filter(String::isNotBlank).joinToString(" · ")
                if (addressDisplay.isNotBlank()) {
                    Text(addressDisplay, style = MaterialTheme.typography.bodyMedium, color = contentColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                val contactDisplay = listOf(address.email, address.phone).filter(String::isNotBlank).joinToString(" · ")
                if (contactDisplay.isNotBlank()) {
                    Text(contactDisplay, style = MaterialTheme.typography.labelMedium, color = contentColor.copy(alpha = 0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    val preview = walletPreview(item)
                    Text(item.title, fontWeight = FontWeight.Bold, color = contentColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(preview.first, style = MaterialTheme.typography.bodyLarge, color = contentColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(preview.second, maxLines = 2, overflow = TextOverflow.Ellipsis, color = contentColor.copy(alpha = 0.72f))
                }
                WalletCardActions(MonicaIcons.Navigation.wallet)
            }
        }
    }
}

private fun walletPreview(item: VaultSecureItem): Pair<String, String> = when (item.itemType) {
    VaultSecureItemType.DOCUMENT -> item.document?.let { document ->
        document.fullName to listOf(maskDocumentNumberForPreview(document.documentNumber, document.documentType), document.expiryDate, document.nationality)
            .filter(String::isNotBlank).joinToString(" · ")
    } ?: ("" to "")
    VaultSecureItemType.BILLING_ADDRESS -> item.billingAddress?.let { address ->
        address.fullName to listOf(address.streetAddress, address.city, address.stateProvince, address.country)
            .filter(String::isNotBlank).joinToString(" · ")
    } ?: ("" to "")
    VaultSecureItemType.PAYMENT_ACCOUNT -> item.paymentAccount?.let { account ->
        listOf(account.provider, account.accountName).filter(String::isNotBlank).joinToString(" · ") to
            listOf(account.username, account.website, formatWalletBillingAddress(account.billingAddress))
                .filter(String::isNotBlank).joinToString(" · ")
    } ?: ("" to "")
    else -> walletSummary(item) to ""
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WalletDetailPage(
    item: VaultSecureItem,
    state: VaultAppState,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showDeleteConfirm by remember(item.id) { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(MonicaIcons.Navigation.back, contentDescription = "返回") }
                },
            )
        },
        floatingActionButton = {
            ActionStrip(
                actions = listOf(
                    ActionStripItem(
                        icon = if (item.isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                        contentDescription = if (item.isFavorite) "取消收藏" else "收藏",
                        onClick = { state.toggleSecureItemFavorite(item.id) },
                        tint = if (item.isFavorite) MaterialTheme.colorScheme.primary else null,
                    ),
                    ActionStripItem(MonicaIcons.Action.edit, "编辑", onClick = onEdit),
                    ActionStripItem(
                        icon = MonicaIcons.Action.delete,
                        contentDescription = "删除",
                        onClick = { showDeleteConfirm = true },
                        tint = MaterialTheme.colorScheme.error,
                    ),
                ),
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (item.itemType) {
                VaultSecureItemType.BANK_CARD -> item.bankCard?.let { WalletBankCardDetail(item, it) }
                VaultSecureItemType.DOCUMENT -> item.document?.let { WalletDocumentDetail(it) }
                VaultSecureItemType.BILLING_ADDRESS -> item.billingAddress?.let { WalletAddressDetail(item, it) }
                VaultSecureItemType.PAYMENT_ACCOUNT -> item.paymentAccount?.let { WalletPaymentDetail(it) }
                else -> Unit
            }
            val imageAttachments = item.attachments.filter { it.mimeType.startsWith("image/") }
            if (imageAttachments.isNotEmpty()) {
                WalletDetailSection("照片") {
                    imageAttachments.forEach { attachment ->
                        WalletImageAttachmentCard(item.id, attachment, state)
                    }
                }
            }
            if (item.notes.isNotBlank()) {
                WalletDetailSection("备注") { Text(item.notes) }
            }
            Spacer(Modifier.height(72.dp))
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除${walletTypeLabel(item.itemType)}") },
            text = { Text("确定要将“${item.title}”移至回收站吗？") },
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

@Composable
private fun WalletBankCardDetail(item: VaultSecureItem, card: VaultBankCardData) {
    val containerColor = when (card.cardType) {
        VaultCardType.CREDIT -> MaterialTheme.colorScheme.primaryContainer
        VaultCardType.DEBIT -> MaterialTheme.colorScheme.secondaryContainer
        VaultCardType.PREPAID -> MaterialTheme.colorScheme.tertiaryContainer
    }
    val contentColor = when (card.cardType) {
        VaultCardType.CREDIT -> MaterialTheme.colorScheme.onPrimaryContainer
        VaultCardType.DEBIT -> MaterialTheme.colorScheme.onSecondaryContainer
        VaultCardType.PREPAID -> MaterialTheme.colorScheme.onTertiaryContainer
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = contentColor)
            Text(maskBankCardNumberForPreview(card.cardNumber), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, color = contentColor)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                CardBrandIcon(
                    brand = walletCardBrand(card, item.title),
                    tint = contentColor,
                    modifier = Modifier.size(width = 52.dp, height = 34.dp),
                )
                if (card.expiryMonth.isNotBlank() || card.expiryYear.isNotBlank()) {
                    Text(listOf(card.expiryMonth, card.expiryYear).filter(String::isNotBlank).joinToString("/"), color = contentColor, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
    WalletDetailSection("卡片详情") {
        WalletCopyField("卡号", card.cardNumber.chunked(4).joinToString(" "), card.cardNumber)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.weight(1f)) { WalletDetailRow("有效期", listOf(card.expiryMonth, card.expiryYear).filter(String::isNotBlank).joinToString("/")) }
            Box(Modifier.weight(1f)) { WalletSensitiveCopyField("CVV", card.cvv) }
        }
        WalletCopyField("持卡人", card.cardholderName)
        WalletCopyField("银行", card.bankName)
    }
    if (card.billingAddress.isNotBlank()) WalletDetailSection("账单地址") { Text(formatWalletBillingAddress(card.billingAddress)) }
    if (listOf(card.nickname, card.brand, card.validFromMonth, card.validFromYear, card.pin, card.iban, card.swiftBic, card.routingNumber, card.accountNumber, card.branchCode, card.currency, card.customerServicePhone).any(String::isNotBlank)) {
        WalletDetailSection("扩展字段") {
            WalletCopyField("昵称", card.nickname)
            WalletCopyField("卡组织", card.brand)
            WalletDetailRow("起始日期", listOf(card.validFromMonth, card.validFromYear).filter(String::isNotBlank).joinToString("/"))
            WalletSensitiveCopyField("PIN", card.pin)
            WalletCopyField("IBAN", card.iban)
            WalletCopyField("SWIFT / BIC", card.swiftBic)
            WalletCopyField("账户号码", card.accountNumber)
            WalletCopyField("路由号码", card.routingNumber)
            WalletCopyField("分行代码", card.branchCode)
            WalletCopyField("币种", card.currency)
            WalletCopyField("客服电话", card.customerServicePhone)
        }
    }
    WalletCustomFields(card.customFields)
}

@Composable
private fun WalletDocumentDetail(document: VaultDocumentData) {
    val container = when (document.documentType) {
        VaultDocumentType.ID_CARD -> MaterialTheme.colorScheme.primaryContainer
        VaultDocumentType.PASSPORT -> MaterialTheme.colorScheme.secondaryContainer
        VaultDocumentType.DRIVER_LICENSE -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    Card(Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = container)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(documentTypeIcon(document.documentType), contentDescription = null)
                Text(documentTypeLabel(document.documentType), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            HorizontalDivider(color = androidx.compose.material3.LocalContentColor.current.copy(alpha = 0.2f))
            WalletCopyField("证件号码", document.documentNumber)
            WalletCopyField("姓名", document.fullName)
        }
    }
    WalletDetailSection("详情") {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.weight(1f)) { WalletDetailRow("签发日期", document.issuedDate) }
            Box(Modifier.weight(1f)) { WalletDetailRow("有效期", document.expiryDate) }
        }
        WalletDetailRow("签发机关", document.issuedBy)
        WalletDetailRow("国籍", document.nationality)
    }
    if (listOf(document.title, document.company, document.email, document.phone, document.username, document.address1, document.address2, document.address3, document.city, document.stateProvince, document.postalCode, document.country, document.ssn, document.passportNumber, document.licenseNumber, document.additionalInfo).any(String::isNotBlank)) {
        WalletDetailSection("扩展字段") {
            WalletDetailRow("称谓", document.title)
            WalletDetailRow("公司", document.company)
            WalletCopyField("电子邮箱", document.email)
            WalletCopyField("电话", document.phone)
            WalletCopyField("用户名", document.username)
            WalletDetailRow("地址 1", document.address1)
            WalletDetailRow("地址 2", document.address2)
            WalletDetailRow("地址 3", document.address3)
            WalletDetailRow("城市", document.city)
            WalletDetailRow("省或州", document.stateProvince)
            WalletDetailRow("邮编", document.postalCode)
            WalletDetailRow("国家", document.country)
            WalletSensitiveCopyField("社会保障号", document.ssn)
            WalletSensitiveCopyField("护照号码", document.passportNumber)
            WalletSensitiveCopyField("驾照号码", document.licenseNumber)
            WalletDetailRow("其他信息", document.additionalInfo)
        }
    }
    WalletCustomFields(document.customFields)
}

@Composable
private fun WalletAddressDetail(item: VaultSecureItem, address: VaultBillingAddressData) {
    Card(Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(MonicaIcons.Field.source, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(
                listOf(address.fullName, address.streetAddress, address.city, address.country).filter(String::isNotBlank).joinToString("\n").ifBlank { item.title },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
    WalletDetailSection("账单地址") {
        WalletCopyField("姓名", address.fullName)
        WalletCopyField("公司", address.company)
        WalletCopyField("街道地址", address.streetAddress)
        WalletCopyField("公寓或单元", address.apartment)
        WalletCopyField("城市", address.city)
        WalletCopyField("省或州", address.stateProvince)
        WalletCopyField("邮编", address.postalCode)
        WalletCopyField("国家", address.country)
    }
    if (address.email.isNotBlank() || address.phone.isNotBlank()) {
        WalletDetailSection("联系方式") {
            WalletCopyField("电子邮箱", address.email)
            WalletCopyField("电话", address.phone)
        }
    }
    WalletCustomFields(address.customFields)
}

@Composable
private fun WalletPaymentDetail(account: VaultPaymentAccountData) {
    WalletDetailSection("支付账户") {
        WalletDetailRow("类型", paymentTypeLabel(account.paymentType))
        WalletCopyField("服务商", account.provider)
        WalletCopyField("账户名称", account.accountName)
        WalletCopyField("账户持有人", account.accountHolderName)
        WalletCopyField("用户名", account.username)
        WalletSensitiveCopyField("账户 ID", account.accountId)
        WalletCopyField("掩码账户号码", account.maskedAccountNumber)
        WalletCopyField("关联卡后四位", account.linkedCardLast4)
        WalletCopyField("电子邮箱", account.email)
        WalletCopyField("电话", account.phone)
        WalletSensitiveCopyField("路由号码", account.routingNumber)
        WalletCopyField("IBAN", account.iban)
        WalletCopyField("SWIFT / BIC", account.swiftBic)
        WalletCopyField("账单地址", formatWalletBillingAddress(account.billingAddress), account.billingAddress)
        WalletCopyField("网站", account.website)
        WalletCopyField("币种", account.currency)
        WalletCopyField("账户备注", account.notes)
    }
    WalletCustomFields(account.customFields)
}

@Composable
private fun WalletDetailSection(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun WalletCopyField(label: String, value: String, copyValue: String = value) {
    if (value.isBlank()) return
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value)
        }
        IconButton(onClick = { scope.launch { clipboard.copySensitive(copyValue) } }) {
            Icon(MonicaIcons.Action.copy, contentDescription = "复制$label")
        }
    }
}

@Composable
private fun WalletSensitiveCopyField(label: String, value: String) {
    if (value.isBlank()) return
    var visible by remember(value) { mutableStateOf(false) }
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(if (visible) value else "•".repeat(value.length.coerceAtLeast(4)))
        }
        IconButton(onClick = { visible = !visible }) { Icon(if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility, contentDescription = "显示$label") }
        IconButton(onClick = { scope.launch { clipboard.copySensitive(value) } }) { Icon(MonicaIcons.Action.copy, contentDescription = "复制$label") }
    }
}

@Composable
private fun WalletCustomFields(fields: List<com.monicapass.kmp.domain.VaultSecureField>) {
    if (fields.isEmpty()) return
    WalletDetailSection("自定义字段") {
        fields.forEach { field ->
            if (field.type == com.monicapass.kmp.domain.VaultSecureFieldType.HIDDEN) WalletSensitiveCopyField(field.label, field.value)
            else WalletCopyField(field.label, field.value)
        }
    }
}

@Composable
private fun WalletImageAttachmentCard(
    itemId: String,
    attachment: VaultAttachment,
    state: VaultAppState,
) {
    var preview by remember(itemId, attachment.id, attachment.updatedAtEpochMillis) {
        mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null)
    }
    var loadFailed by remember(itemId, attachment.id, attachment.updatedAtEpochMillis) { mutableStateOf(false) }
    LaunchedEffect(itemId, attachment.id, attachment.updatedAtEpochMillis) {
        val bytes = runCatching { state.loadSecureItemImageBytes(itemId, attachment.id) }
            .onFailure { loadFailed = true }
            .getOrNull() ?: return@LaunchedEffect
        try {
            preview = decodeImageBitmap(bytes)
            loadFailed = preview == null
        } finally {
            bytes.fill(0)
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column {
            if (preview != null) {
                Image(
                    bitmap = preview!!,
                    contentDescription = attachment.fileName,
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.large),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                    contentAlignment = Alignment.Center,
                ) {
                    if (loadFailed) {
                        Text("图片无法预览", color = MaterialTheme.colorScheme.error)
                    } else {
                        androidx.compose.material3.CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(MonicaIcons.Action.image, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(attachment.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(formatAttachmentSize(attachment.sizeBytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { state.exportSecureItemImage(itemId, attachment.id) }) {
                    Icon(MonicaIcons.Action.exportFile, contentDescription = "导出图片")
                }
                IconButton(onClick = { state.deleteSecureItemImage(itemId, attachment.id) }) {
                    Icon(MonicaIcons.Action.delete, contentDescription = "删除图片", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

private fun formatAttachmentSize(sizeBytes: Long): String = when {
    sizeBytes >= 1024L * 1024L -> "${sizeBytes / (1024L * 1024L)} MB"
    sizeBytes >= 1024L -> "${sizeBytes / 1024L} KB"
    else -> "$sizeBytes B"
}

@Composable
private fun WalletDetailRow(label: String, value: String) {
    if (value.isBlank()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value)
    }
}

private fun walletSummary(item: VaultSecureItem): String = when (item.itemType) {
    VaultSecureItemType.BANK_CARD -> item.bankCard?.let { card ->
        listOf(card.bankName, card.cardholderName, maskBankCardNumberForPreview(card.cardNumber))
            .filter(String::isNotBlank).joinToString(" · ")
    }.orEmpty()
    VaultSecureItemType.DOCUMENT -> item.document?.let { document ->
        listOf(document.fullName, maskDocumentNumberForPreview(document.documentNumber, document.documentType), document.expiryDate)
            .filter(String::isNotBlank).joinToString(" · ")
    }.orEmpty()
    VaultSecureItemType.BILLING_ADDRESS -> item.billingAddress?.let { address ->
        listOf(address.fullName, address.streetAddress, address.city, address.country)
            .filter(String::isNotBlank).joinToString(" · ")
    }.orEmpty()
    VaultSecureItemType.PAYMENT_ACCOUNT -> item.paymentAccount?.let { account ->
        listOf(account.provider, account.accountName, account.username)
            .filter(String::isNotBlank).joinToString(" · ")
    }.orEmpty()
    else -> ""
}

private fun walletCardBrand(card: VaultBankCardData, itemTitle: String = ""): CardBrand =
    CardBrandDetector.detectStoredCard(
        number = card.cardNumber,
        storedBrand = listOf(card.brand, itemTitle, card.nickname, card.bankName).joinToString(" "),
    )

private fun walletTypeLabel(type: VaultSecureItemType): String = when (type) {
    VaultSecureItemType.BANK_CARD -> "银行卡"
    VaultSecureItemType.DOCUMENT -> "证件"
    VaultSecureItemType.BILLING_ADDRESS -> "账单地址"
    VaultSecureItemType.PAYMENT_ACCOUNT -> "支付账户"
    else -> type.name
}

private fun walletSourceFilterLabel(filter: WalletSourceFilter): String = when (filter) {
    WalletSourceFilter.ALL -> "全部来源"
    WalletSourceFilter.MONICA -> "Monica"
    WalletSourceFilter.FAVORITES -> "收藏"
    WalletSourceFilter.UNCATEGORIZED -> "未分类"
    WalletSourceFilter.KEEPASS -> "KeePass"
    WalletSourceFilter.MDBX -> "MDBX"
    WalletSourceFilter.BITWARDEN -> "Bitwarden"
}

private fun walletFilterTitle(categoryName: String?, sourceFilter: WalletSourceFilter): String {
    val source = when (sourceFilter) {
        WalletSourceFilter.ALL -> null
        else -> walletSourceFilterLabel(sourceFilter)
    }
    return listOfNotNull(categoryName, source).joinToString(" · ").ifBlank { "钱包" }
}

@Composable
private fun WalletSourceAction(
    selected: WalletSourceFilter,
    onSelect: (WalletSourceFilter) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(MonicaIcons.Action.sync, contentDescription = "来源筛选")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            WalletSourceFilter.entries.forEach { filter ->
                DropdownMenuItem(
                    text = { Text(walletSourceFilterLabel(filter)) },
                    leadingIcon = if (filter == WalletSourceFilter.FAVORITES) {
                        { Icon(MonicaIcons.Action.favorite, contentDescription = null) }
                    } else null,
                    trailingIcon = if (selected == filter) {
                        { Icon(MonicaIcons.Action.check, contentDescription = "已选择") }
                    } else null,
                    onClick = {
                        onSelect(filter)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun WalletSourceStatus(item: VaultSecureItem, contentColor: androidx.compose.ui.graphics.Color) {
    val sync = item.walletSyncLabel()
    if (sync == null && item.walletSourceLabel() == "Monica") return
    Row(
        modifier = Modifier.padding(start = 6.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            imageVector = if (sync == null) MonicaIcons.Navigation.home else MonicaIcons.Action.sync,
            contentDescription = null,
            tint = contentColor.copy(alpha = 0.68f),
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = listOf(item.walletSourceLabel(), sync).filterNotNull().joinToString(" · "),
            style = MaterialTheme.typography.labelSmall,
            color = contentColor.copy(alpha = 0.72f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun documentTypeIcon(type: VaultDocumentType): ImageVector = when (type) {
    VaultDocumentType.ID_CARD -> MonicaIcons.Field.identityDocument
    VaultDocumentType.PASSPORT -> MonicaIcons.Field.passport
    VaultDocumentType.DRIVER_LICENSE -> MonicaIcons.Field.driverLicense
    VaultDocumentType.SOCIAL_SECURITY -> MonicaIcons.Field.socialSecurity
    VaultDocumentType.OTHER -> MonicaIcons.Field.document
}

@Composable
private fun WalletCategoryPicker(
    categories: List<com.monicapass.kmp.domain.VaultCategory>,
    selectedCategoryId: String?,
    onSelect: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedName = categories.firstOrNull { it.id == selectedCategoryId }?.name ?: "未分类"
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Icon(MonicaIcons.Action.folder, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("分类：$selectedName", modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(MonicaIcons.Action.expandMore, contentDescription = "展开分类")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("未分类") },
                trailingIcon = if (selectedCategoryId == null) {
                    { Icon(MonicaIcons.Action.check, contentDescription = "已选择") }
                } else null,
                onClick = {
                    onSelect(null)
                    expanded = false
                },
            )
            categories.forEach { category ->
                DropdownMenuItem(
                    text = { Text(category.name) },
                    trailingIcon = if (selectedCategoryId == category.id) {
                        { Icon(MonicaIcons.Action.check, contentDescription = "已选择") }
                    } else null,
                    onClick = {
                        onSelect(category.id)
                        expanded = false
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WalletEditor(
    item: VaultSecureItem?,
    state: VaultAppState,
    createId: () -> String,
    onBack: () -> Unit,
    onSave: (VaultSecureItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedType by remember(item?.id) {
        mutableStateOf(item?.itemType ?: VaultSecureItemType.BANK_CARD)
    }
    var title by remember(item?.id) { mutableStateOf(item?.title.orEmpty()) }
    var bankCard by remember(item?.id) {
        mutableStateOf(item?.bankCard ?: VaultBankCardData("", "", "", "", cardType = VaultCardType.DEBIT))
    }
    var document by remember(item?.id) {
        mutableStateOf(item?.document ?: VaultDocumentData(VaultDocumentType.ID_CARD, "", ""))
    }
    var address by remember(item?.id) {
        mutableStateOf(item?.billingAddress ?: VaultBillingAddressData())
    }
    var payment by remember(item?.id) {
        mutableStateOf(item?.paymentAccount ?: VaultPaymentAccountData())
    }
    var notes by remember(item?.id) { mutableStateOf(item?.notes.orEmpty()) }
    var isFavorite by remember(item?.id) { mutableStateOf(item?.isFavorite == true) }
    var selectedCategoryId by remember(item?.id) { mutableStateOf(item?.categoryId) }
    var validationMessage by remember(item?.id) { mutableStateOf<String?>(null) }
    var showDeleteConfirm by remember(item?.id) { mutableStateOf(false) }

    val validation = validateWalletDraft(selectedType, bankCard, document, address, payment)

    fun save() {
        if (!validation.canSave) {
            validationMessage = validation.message
            return
        }
        validationMessage = null
        val effectiveTitle = deriveWalletTitle(selectedType, title, bankCard, document, address, payment)
        val normalizedBankCard = bankCard.copy(customFields = bankCard.customFields.normalizedWalletFields())
        val normalizedDocument = document.copy(customFields = document.customFields.normalizedWalletFields())
        val normalizedAddress = address.copy(customFields = address.customFields.normalizedWalletFields())
        val normalizedPayment = payment.copy(customFields = payment.customFields.normalizedWalletFields())
        val saved = when (selectedType) {
            VaultSecureItemType.BANK_CARD -> baseWalletItem(item, createId, effectiveTitle, selectedType).copy(bankCard = normalizedBankCard)
            VaultSecureItemType.DOCUMENT -> baseWalletItem(item, createId, effectiveTitle, selectedType).copy(document = normalizedDocument)
            VaultSecureItemType.BILLING_ADDRESS -> baseWalletItem(item, createId, effectiveTitle, selectedType).copy(billingAddress = normalizedAddress)
            VaultSecureItemType.PAYMENT_ACCOUNT -> baseWalletItem(item, createId, effectiveTitle, selectedType).copy(paymentAccount = normalizedPayment)
            else -> error("Unsupported wallet type")
        }
        onSave(
            saved.copy(
                title = effectiveTitle,
                notes = notes,
                isFavorite = isFavorite,
                categoryId = selectedCategoryId,
            ),
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(if (item == null) "新增钱包项目" else "编辑钱包项目") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(MonicaIcons.Navigation.back, contentDescription = "返回")
                    }
                },
                actions = {
                    if (item != null) {
                        IconButton(onClick = {
                            state.toggleSecureItemFavorite(item.id)
                            isFavorite = !isFavorite
                        }) {
                            Icon(
                                if (isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                                contentDescription = if (isFavorite) "取消收藏" else "收藏",
                            )
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(MonicaIcons.Action.delete, contentDescription = "删除", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = ::save,
                containerColor = if (validation.canSave) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                contentColor = if (validation.canSave) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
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
                SecondaryEditorSection("项目类型", if (item == null) "选择要保存的钱包项目类型" else "编辑现有项目时不能更改类型") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(walletTypes) { type ->
                            FilterChip(
                                selected = selectedType == type,
                                onClick = { if (item == null) selectedType = type },
                                label = { Text(walletTypeLabel(type)) },
                            )
                        }
                    }
                    SecondaryTextField(title, { title = it }, "名称（可选）")
                    if (item != null) {
                        WalletSourceStatus(item, MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item {
                SecondaryEditorSection("存储与状态", "分类、来源和收藏状态会随项目加密保存") {
                    WalletCategoryPicker(
                        categories = state.categoryRecords,
                        selectedCategoryId = selectedCategoryId,
                        onSelect = { selectedCategoryId = it },
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = isFavorite,
                            onCheckedChange = { isFavorite = it },
                        )
                        Text("添加到收藏")
                    }
                }
            }
            when (selectedType) {
                VaultSecureItemType.BANK_CARD -> item {
                    SecondaryEditorSection("银行卡信息", "敏感字段会加密保存，复制后按设置自动清除") {
                        BankCardFields(bankCard) { bankCard = it }
                    }
                }
                VaultSecureItemType.DOCUMENT -> item {
                    SecondaryEditorSection("证件信息", "记录号码、签发机关和有效期") {
                        DocumentFields(document) { document = it }
                    }
                }
                VaultSecureItemType.BILLING_ADDRESS -> item {
                    SecondaryEditorSection("地址信息", "用于账单、配送或身份资料填写") {
                        AddressFields(address) { address = it }
                    }
                }
                VaultSecureItemType.PAYMENT_ACCOUNT -> item {
                    SecondaryEditorSection("支付账户", "保存服务商、账户标识和联系信息") {
                        PaymentFields(payment) { payment = it }
                    }
                }
                else -> Unit
            }
            item {
                SecondaryEditorSection("自定义字段", "字段名称和内容会随钱包项目加密保存") {
                    val fields = when (selectedType) {
                        VaultSecureItemType.BANK_CARD -> bankCard.customFields
                        VaultSecureItemType.DOCUMENT -> document.customFields
                        VaultSecureItemType.BILLING_ADDRESS -> address.customFields
                        VaultSecureItemType.PAYMENT_ACCOUNT -> payment.customFields
                        else -> emptyList()
                    }
                    WalletCustomFieldEditor(
                        fields = fields,
                        onChange = { updated ->
                            when (selectedType) {
                                VaultSecureItemType.BANK_CARD -> bankCard = bankCard.copy(customFields = updated)
                                VaultSecureItemType.DOCUMENT -> document = document.copy(customFields = updated)
                                VaultSecureItemType.BILLING_ADDRESS -> address = address.copy(customFields = updated)
                                VaultSecureItemType.PAYMENT_ACCOUNT -> payment = payment.copy(customFields = updated)
                                else -> Unit
                            }
                        },
                    )
                }
            }
            item {
                SecondaryEditorSection("备注") {
                    SecondaryTextField(notes, { notes = it }, "备注", 4)
                }
            }
            validationMessage?.let { message ->
                item {
                    Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (item != null) {
                item { Text("照片", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                items(item.attachments.filter { it.mimeType.startsWith("image/") }, key = { "wallet-edit-image:${it.id}" }) { attachment ->
                    WalletImageAttachmentCard(item.id, attachment, state)
                }
                item {
                    OutlinedButton(onClick = { state.addSecureItemImage(item.id) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(MonicaIcons.Action.image, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("添加图片")
                    }
                }
            } else {
                item { Text("保存钱包项目后即可添加加密图片。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }

    if (showDeleteConfirm && item != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除${walletTypeLabel(item.itemType)}") },
            text = { Text("确定要将“${item.title}”移至回收站吗？") },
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

private fun baseWalletItem(
    existing: VaultSecureItem?,
    createId: () -> String,
    title: String,
    type: VaultSecureItemType,
): VaultSecureItem = existing?.copy(title = title) ?: VaultSecureItem(
    id = createId(),
    itemType = type,
    title = title,
    bankCard = if (type == VaultSecureItemType.BANK_CARD) VaultBankCardData("", "", "", "", cardType = VaultCardType.DEBIT) else null,
    document = if (type == VaultSecureItemType.DOCUMENT) VaultDocumentData(VaultDocumentType.ID_CARD, "", "") else null,
    billingAddress = if (type == VaultSecureItemType.BILLING_ADDRESS) VaultBillingAddressData() else null,
    paymentAccount = if (type == VaultSecureItemType.PAYMENT_ACCOUNT) VaultPaymentAccountData() else null,
)

@Composable
private fun BankCardFields(value: VaultBankCardData, onChange: (VaultBankCardData) -> Unit) {
    var numberVisible by remember { mutableStateOf(false) }
    val detectedBrand = CardBrandDetector.detect(
        number = value.cardNumber,
        storedBrand = value.brand,
    )
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(VaultCardType.entries) { type ->
                FilterChip(
                    selected = value.cardType == type,
                    onClick = { onChange(value.copy(cardType = type)) },
                    label = { Text(when (type) { VaultCardType.CREDIT -> "信用卡"; VaultCardType.DEBIT -> "借记卡"; VaultCardType.PREPAID -> "预付卡" }) },
                )
            }
        }
        OutlinedTextField(
            value = value.cardNumber,
            onValueChange = { onChange(value.copy(cardNumber = it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("卡号") },
            leadingIcon = {
                CardBrandIcon(
                    brand = detectedBrand,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(width = 32.dp, height = 20.dp),
                )
            },
            visualTransformation = if (numberVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { numberVisible = !numberVisible }) {
                    Icon(
                        if (numberVisible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                        contentDescription = if (numberVisible) "隐藏卡号" else "显示卡号",
                    )
                }
            },
            singleLine = true,
        )
        SecondaryTextField(value.cardholderName, { onChange(value.copy(cardholderName = it)) }, "持卡人")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WalletInlineField(value.expiryMonth, { onChange(value.copy(expiryMonth = it)) }, "月份", Modifier.weight(1f))
            WalletInlineField(value.expiryYear, { onChange(value.copy(expiryYear = it)) }, "年份", Modifier.weight(1f))
        }
        SecondaryTextField(value.cvv, { onChange(value.copy(cvv = it)) }, "安全码")
        SecondaryTextField(value.bankName, { onChange(value.copy(bankName = it)) }, "银行")
        SecondaryTextField(value.brand, { onChange(value.copy(brand = it)) }, "卡组织")
        SecondaryTextField(value.nickname, { onChange(value.copy(nickname = it)) }, "昵称")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WalletInlineField(value.validFromMonth, { onChange(value.copy(validFromMonth = it)) }, "起始月份", Modifier.weight(1f))
            WalletInlineField(value.validFromYear, { onChange(value.copy(validFromYear = it)) }, "起始年份", Modifier.weight(1f))
        }
        SecondaryTextField(value.pin, { onChange(value.copy(pin = it)) }, "PIN")
        SecondaryTextField(value.iban, { onChange(value.copy(iban = it)) }, "IBAN")
        SecondaryTextField(value.swiftBic, { onChange(value.copy(swiftBic = it)) }, "SWIFT / BIC")
        SecondaryTextField(value.accountNumber, { onChange(value.copy(accountNumber = it)) }, "账户号码")
        SecondaryTextField(value.routingNumber, { onChange(value.copy(routingNumber = it)) }, "路由号码")
        SecondaryTextField(value.branchCode, { onChange(value.copy(branchCode = it)) }, "分行代码")
        SecondaryTextField(value.currency, { onChange(value.copy(currency = it)) }, "币种")
        SecondaryTextField(value.customerServicePhone, { onChange(value.copy(customerServicePhone = it)) }, "客服电话")
        SecondaryTextField(value.billingAddress, { onChange(value.copy(billingAddress = it)) }, "账单地址", 3)
    }
}

@Composable
private fun DocumentFields(value: VaultDocumentData, onChange: (VaultDocumentData) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(VaultDocumentType.entries) { type ->
                FilterChip(
                    selected = value.documentType == type,
                    onClick = { onChange(value.copy(documentType = type)) },
                    label = { Text(documentTypeLabel(type)) },
                    leadingIcon = { Icon(documentTypeIcon(type), contentDescription = null) },
                )
            }
        }
        SecondaryTextField(value.documentNumber, { onChange(value.copy(documentNumber = it)) }, "证件号码")
        SecondaryTextField(value.fullName, { onChange(value.copy(fullName = it)) }, "姓名")
        SecondaryTextField(value.issuedDate, { onChange(value.copy(issuedDate = it)) }, "签发日期")
        SecondaryTextField(value.expiryDate, { onChange(value.copy(expiryDate = it)) }, "有效期")
        SecondaryTextField(value.issuedBy, { onChange(value.copy(issuedBy = it)) }, "签发机关")
        SecondaryTextField(value.nationality, { onChange(value.copy(nationality = it)) }, "国籍")
        SecondaryTextField(value.title, { onChange(value.copy(title = it)) }, "称谓")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WalletInlineField(value.firstName, { onChange(value.copy(firstName = it)) }, "名", Modifier.weight(1f))
            WalletInlineField(value.middleName, { onChange(value.copy(middleName = it)) }, "中间名", Modifier.weight(1f))
            WalletInlineField(value.lastName, { onChange(value.copy(lastName = it)) }, "姓", Modifier.weight(1f))
        }
        SecondaryTextField(value.company, { onChange(value.copy(company = it)) }, "公司")
        SecondaryTextField(value.email, { onChange(value.copy(email = it)) }, "电子邮箱")
        SecondaryTextField(value.phone, { onChange(value.copy(phone = it)) }, "电话")
        SecondaryTextField(value.username, { onChange(value.copy(username = it)) }, "用户名")
        SecondaryTextField(value.address1, { onChange(value.copy(address1 = it)) }, "地址 1")
        SecondaryTextField(value.address2, { onChange(value.copy(address2 = it)) }, "地址 2")
        SecondaryTextField(value.address3, { onChange(value.copy(address3 = it)) }, "地址 3")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WalletInlineField(value.city, { onChange(value.copy(city = it)) }, "城市", Modifier.weight(1f))
            WalletInlineField(value.stateProvince, { onChange(value.copy(stateProvince = it)) }, "省或州", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WalletInlineField(value.postalCode, { onChange(value.copy(postalCode = it)) }, "邮编", Modifier.weight(1f))
            WalletInlineField(value.country, { onChange(value.copy(country = it)) }, "国家", Modifier.weight(1f))
        }
        SecondaryTextField(value.ssn, { onChange(value.copy(ssn = it)) }, "社会保障号")
        SecondaryTextField(value.passportNumber, { onChange(value.copy(passportNumber = it)) }, "护照号码")
        SecondaryTextField(value.licenseNumber, { onChange(value.copy(licenseNumber = it)) }, "驾照号码")
        SecondaryTextField(value.additionalInfo, { onChange(value.copy(additionalInfo = it)) }, "其他信息", 3)
    }
}

@Composable
private fun AddressFields(value: VaultBillingAddressData, onChange: (VaultBillingAddressData) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SecondaryTextField(value.fullName, { onChange(value.copy(fullName = it)) }, "姓名")
        SecondaryTextField(value.company, { onChange(value.copy(company = it)) }, "公司")
        SecondaryTextField(value.streetAddress, { onChange(value.copy(streetAddress = it)) }, "街道地址")
        SecondaryTextField(value.apartment, { onChange(value.copy(apartment = it)) }, "公寓或单元")
        SecondaryTextField(value.city, { onChange(value.copy(city = it)) }, "城市")
        SecondaryTextField(value.stateProvince, { onChange(value.copy(stateProvince = it)) }, "省或州")
        SecondaryTextField(value.postalCode, { onChange(value.copy(postalCode = it)) }, "邮编")
        SecondaryTextField(value.country, { onChange(value.copy(country = it)) }, "国家")
        SecondaryTextField(value.phone, { onChange(value.copy(phone = it)) }, "电话")
        SecondaryTextField(value.email, { onChange(value.copy(email = it)) }, "电子邮箱")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = value.isDefault, onCheckedChange = { onChange(value.copy(isDefault = it)) })
            Text("设为默认地址")
        }
    }
}

@Composable
private fun PaymentFields(value: VaultPaymentAccountData, onChange: (VaultPaymentAccountData) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(VaultPaymentAccountType.entries) { type ->
                FilterChip(
                    selected = value.paymentType == type,
                    onClick = { onChange(value.copy(paymentType = type)) },
                    label = { Text(paymentTypeLabel(type)) },
                )
            }
        }
        SecondaryTextField(value.provider, { onChange(value.copy(provider = it)) }, "服务商")
        SecondaryTextField(value.accountName, { onChange(value.copy(accountName = it)) }, "账户名称")
        SecondaryTextField(value.accountHolderName, { onChange(value.copy(accountHolderName = it)) }, "账户持有人")
        SecondaryTextField(value.username, { onChange(value.copy(username = it)) }, "用户名")
        SecondaryTextField(value.accountId, { onChange(value.copy(accountId = it)) }, "账户 ID")
        SecondaryTextField(value.maskedAccountNumber, { onChange(value.copy(maskedAccountNumber = it)) }, "掩码账户号码")
        SecondaryTextField(value.linkedCardLast4, { onChange(value.copy(linkedCardLast4 = it)) }, "关联卡后四位")
        SecondaryTextField(value.email, { onChange(value.copy(email = it)) }, "电子邮箱")
        SecondaryTextField(value.phone, { onChange(value.copy(phone = it)) }, "电话")
        SecondaryTextField(value.iban, { onChange(value.copy(iban = it)) }, "IBAN")
        SecondaryTextField(value.swiftBic, { onChange(value.copy(swiftBic = it)) }, "SWIFT / BIC")
        SecondaryTextField(value.routingNumber, { onChange(value.copy(routingNumber = it)) }, "路由号码")
        SecondaryTextField(value.billingAddress, { onChange(value.copy(billingAddress = it)) }, "账单地址", 3)
        SecondaryTextField(value.website, { onChange(value.copy(website = it)) }, "网站")
        SecondaryTextField(value.currency, { onChange(value.copy(currency = it)) }, "币种")
        SecondaryTextField(value.notes, { onChange(value.copy(notes = it)) }, "备注", 3)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = value.isDefault, onCheckedChange = { onChange(value.copy(isDefault = it)) })
            Text("设为默认支付账户")
        }
    }
}

@Composable
private fun WalletCustomFieldEditor(
    fields: List<VaultSecureField>,
    onChange: (List<VaultSecureField>) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        fields.forEachIndexed { index, field ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("字段 ${index + 1}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            onChange(fields.filterIndexed { fieldIndex, _ -> fieldIndex != index })
                        }) {
                            Icon(MonicaIcons.Action.delete, contentDescription = "删除字段", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                    SecondaryTextField(
                        value = field.label,
                        onValueChange = { value ->
                            onChange(fields.mapIndexed { fieldIndex, current ->
                                if (fieldIndex == index) current.copy(label = value) else current
                            })
                        },
                        label = "字段名称",
                    )
                    SecondaryTextField(
                        value = field.value,
                        onValueChange = { value ->
                            onChange(fields.mapIndexed { fieldIndex, current ->
                                if (fieldIndex == index) current.copy(value = value) else current
                            })
                        },
                        label = "字段内容",
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = field.type == VaultSecureFieldType.HIDDEN,
                            onCheckedChange = { hidden ->
                                onChange(fields.mapIndexed { fieldIndex, current ->
                                    if (fieldIndex == index) current.copy(
                                        type = if (hidden) VaultSecureFieldType.HIDDEN else VaultSecureFieldType.TEXT,
                                    ) else current
                                })
                            },
                        )
                        Text("敏感字段")
                    }
                }
            }
        }
        OutlinedButton(
            onClick = { onChange(fields + VaultSecureField(label = "", value = "")) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(MonicaIcons.Action.add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("添加自定义字段")
        }
    }
}

@Composable
private fun WalletInlineField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = { Text(label) },
        singleLine = true,
    )
}
