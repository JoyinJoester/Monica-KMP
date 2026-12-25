package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.MonicaMenuStyle
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.monicapass.kmp.domain.VaultCardFaceLayout
import com.monicapass.kmp.domain.VaultCardType
import com.monicapass.kmp.domain.VaultDocumentData
import com.monicapass.kmp.domain.VaultDocumentType
import com.monicapass.kmp.domain.VaultPaymentAccountData
import com.monicapass.kmp.domain.VaultPaymentAccountType
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureField
import com.monicapass.kmp.domain.VaultSecureFieldType
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.WALLET_CARD_ASPECT_RATIO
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
import com.monicapass.kmp.ui.desktop.*

internal val walletTypes = listOf(
    VaultSecureItemType.BANK_CARD,
    VaultSecureItemType.DOCUMENT,
    VaultSecureItemType.BILLING_ADDRESS,
    VaultSecureItemType.PAYMENT_ACCOUNT,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WalletVaultScreen(state: VaultAppState, modifier: Modifier = Modifier) {
    val editorItem = state.secondaryEditorItemId?.let { id ->
        state.secureItems.firstOrNull { it.id == id }
    }
    val layoutModifier = if (isDesktopUi) modifier else {
        val route = when {
            state.isSecondaryEditorOpen -> "edit:${state.secondaryEditorItemId}"
            state.secondaryDetailItemId != null -> "detail:${state.secondaryDetailItemId}"
            else -> "list"
        }
        modifier.then(com.monicapass.kmp.ui.navigation.rememberCurrentPageMotion(route))
    }
    val detailItem = state.secondaryDetailItemId?.let { id ->
        state.secureItems.firstOrNull { it.id == id && !it.isDeleted && it.itemType in walletTypes }
    }
    val detail: (@Composable (Modifier) -> Unit)? = if (state.isSecondaryEditorOpen) { contentModifier ->
        if (editorItem?.itemType == VaultSecureItemType.PAYMENT_ACCOUNT) {
            WalletEditor(editorItem, state, state::createItemId, state::closeSecondaryEditor,
                { state.saveSecureItem(it) }, contentModifier)
        } else MigratedWalletEditor(editorItem, state, contentModifier)
    } else if (detailItem != null) { contentModifier ->
        if (detailItem.itemType != VaultSecureItemType.PAYMENT_ACCOUNT) MigratedWalletDetail(detailItem, state, contentModifier)
        else WalletDetailPage(
            item = detailItem,
            state = state,
            onBack = state::closeSecondaryDetail,
            onEdit = { state.openSecondaryEditor(detailItem.id) },
            modifier = contentModifier,
        )
    } else null
    MigratedWalletList(state, layoutModifier,
        detail = nativeCatalogDetail(state) ?: detail,
        emptyDetail = { contentModifier ->
            com.monicapass.kmp.ui.components.DesktopEmptyDetailPane(
                icon = MonicaIcons.Navigation.wallet,
                title = stringResource(Res.string.desktop_wallet_select_hint),
                modifier = contentModifier,
            )
        })
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun WalletListCard(
    item: VaultSecureItem,
    selected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onSelectionChange: (Boolean) -> Unit,
    onFavorite: () -> Unit,
    onDelete: () -> Unit,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    state: VaultAppState? = null,
    onDoubleClick: (() -> Unit)? = null,
    onModifiedClick: ((Boolean, Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val desktop = isDesktopUi
    val isActiveDetail = desktop && !selectionMode && state?.secondaryDetailItemId == item.id
    val highlighted = selected || isActiveDetail
    val bankCard = item.bankCard
    val document = item.document
    val cardBrand = bankCard?.let { walletCardBrand(it, item.title) }
    val containerColor = when {
        selected -> MaterialTheme.colorScheme.primaryContainer
        isActiveDetail -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
        desktop -> MaterialTheme.colorScheme.surfaceContainerLow
        else -> MaterialTheme.colorScheme.surfaceContainer
    }
    val contentColor = when {
        selected -> MaterialTheme.colorScheme.onPrimaryContainer
        isActiveDetail -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    var menuExpanded by remember(item.id) { mutableStateOf(false) }
    @Composable
    fun WalletCardActions(typeIcon: ImageVector? = null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (typeIcon != null) Icon(typeIcon, contentDescription = null, tint = contentColor.copy(alpha = 0.7f), modifier = Modifier.size(24.dp))
            if (typeIcon != null) WalletSourceStatus(item, contentColor)
            if (typeIcon == null && selectionMode) Spacer(Modifier.width(32.dp))
            if (!selectionMode && item.isFavorite) {
                Spacer(Modifier.width(8.dp))
                Icon(MonicaIcons.Action.favorite, contentDescription = stringResource(Res.string.kmp_ui_favorited), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            }
            if (selectionMode) {
                Checkbox(checked = selected, onCheckedChange = onSelectionChange)
            } else {
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(MonicaIcons.Action.more, contentDescription = stringResource(Res.string.kmp_ui_more_actions), tint = contentColor)
                    }
                    MonicaDropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        if (onMoveUp != null) MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_wallet_move_up)) }, onClick = { menuExpanded = false; onMoveUp() },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.expandLess, null) })
                        if (onMoveDown != null) MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_wallet_move_down)) }, onClick = { menuExpanded = false; onMoveDown() },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.expandMore, null) })
                        MonicaDropdownMenuItem(
                            text = { Text(if (item.isFavorite) stringResource(Res.string.migration_notes_remove_from_favorites) else stringResource(if (typeIcon == null) Res.string.desktop_note_favorite else Res.string.add_to_favorites)) },
                            leadingIcon = {
                                Icon(
                                    if (item.isFavorite) MonicaIcons.Action.favoriteBorder else MonicaIcons.Action.favorite,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            },
                            onClick = { menuExpanded = false; onFavorite() })
                        MonicaDropdownMenuItem(
                            text = { Text(stringResource(if (typeIcon == null) Res.string.kmp_move_to_trash else Res.string.migration_notes_delete)) },
                            leadingIcon = { Icon(MonicaIcons.Action.delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                            onClick = { menuExpanded = false; onDelete() })
                    }
                }
            }
        }
    }
    Card(
        modifier = modifier.fillMaxWidth().widthIn(max = 720.dp).desktopItemClickable(
            onClick = onClick,
            onLongClick = onLongClick,
            onDoubleClick = onDoubleClick, onModifiedClick = onModifiedClick,
        ),
        shape = when {
            item.walletCardFace() != null -> RoundedCornerShape(percent = 6)
            desktop -> DesktopExpressive.pane
            bankCard != null -> androidx.compose.foundation.shape.RoundedCornerShape(percent = 6)
            else -> androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
        },
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = if (desktop) {
            if (highlighted) androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
            else null
        } else null,
        elevation = CardDefaults.cardElevation(defaultElevation = if (desktop) 0.dp else if (selected) 4.dp else 2.dp),
    ) {
        if (state != null && item.walletCardFace() != null) {
            WalletStackFace(item, state, Modifier.fillMaxWidth().aspectRatio(WALLET_CARD_ASPECT_RATIO),
                elevation = 0.dp, actions = {
                    Surface(shape = RoundedCornerShape(24.dp), color = containerColor, contentColor = contentColor) {
                        WalletCardActions()
                    }
                })
        } else if (desktop && bankCard != null && cardBrand != null) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp)) {
                // Reserve the thumbnail, both gaps and the widest action group before fitting the masked number.
                val stacked = maxWidth < 64.dp + 20.dp + 80.dp + 92.dp * LocalDensity.current.fontScale
                val metadata: @Composable () -> Unit = {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val numberWidth = if (stacked) Modifier.fillMaxWidth() else Modifier
                        Text(walletCardSuffix(bankCard.cardNumber), numberWidth.testTag("wallet-tail-${item.id}"),
                            style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace,
                            color = contentColor, maxLines = 1, overflow = TextOverflow.StartEllipsis)
                        if (bankCard.expiryMonth.isNotBlank() && bankCard.expiryYear.isNotBlank()) {
                            Text("${bankCard.expiryMonth}/${bankCard.expiryYear}", style = MaterialTheme.typography.bodyMedium,
                                color = contentColor.copy(alpha = .76f), maxLines = 1)
                        }
                    }
                    WalletSourceStatus(item, contentColor)
                }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(64.dp, 42.dp).clip(RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                            WalletFaceBackdrop(cardBrand, VaultCardFaceLayout.CLASSIC, Modifier.fillMaxSize())
                            CardBrandIcon(cardBrand, MaterialTheme.colorScheme.onPrimaryContainer, Modifier.size(42.dp, 26.dp))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                                color = contentColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (!stacked) metadata()
                        }
                        WalletCardActions()
                    }
                    if (stacked) metadata()
                }
            }
        } else if (bankCard != null) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        if (item.isFavorite) Icon(MonicaIcons.Action.favorite, contentDescription = stringResource(Res.string.kmp_ui_favorited), tint = contentColor, modifier = Modifier.padding(end = 8.dp))
                        Box {
                            IconButton(onClick = { menuExpanded = true }) { Icon(MonicaIcons.Action.more, contentDescription = stringResource(Res.string.kmp_ui_more_actions), tint = contentColor) }
                            MonicaDropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        if (onMoveUp != null) MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_wallet_move_up)) }, onClick = { menuExpanded = false; onMoveUp() },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.expandLess, null) })
                        if (onMoveDown != null) MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_wallet_move_down)) }, onClick = { menuExpanded = false; onMoveDown() },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.expandMore, null) })
                                MonicaDropdownMenuItem(
                                    text = { Text(if (item.isFavorite) stringResource(Res.string.migration_notes_remove_from_favorites) else stringResource(Res.string.desktop_note_favorite)) },
                                    leadingIcon = { Icon(if (item.isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder, contentDescription = null) },
                                    onClick = { menuExpanded = false; onFavorite() })
                                MonicaDropdownMenuItem(
                                    text = { Text(stringResource(Res.string.kmp_move_to_trash)) },
                                    leadingIcon = { Icon(MonicaIcons.Action.delete, contentDescription = null) },
                                    onClick = { menuExpanded = false; onDelete() })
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
                        Text(stringResource(Res.string.gpg_expiry), style = MaterialTheme.typography.labelSmall, color = contentColor.copy(alpha = 0.72f))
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
                        Text(stringResource(Res.string.migration_wallet_billing_address), style = MaterialTheme.typography.labelSmall, color = contentColor.copy(alpha = 0.72f))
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
                Text(stringResource(Res.string.migration_wallet_document_number), style = MaterialTheme.typography.bodySmall, color = contentColor.copy(alpha = 0.7f), fontWeight = FontWeight.Medium)
                Text(maskDocumentNumberForPreview(document.documentNumber, document.documentType), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = contentColor)
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    if (document.fullName.isNotBlank()) {
                        Column {
                            Text(stringResource(Res.string.holder_label), style = MaterialTheme.typography.bodySmall, color = contentColor.copy(alpha = 0.7f), fontWeight = FontWeight.Medium)
                            Text(document.fullName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = contentColor)
                        }
                    }
                    if (document.expiryDate.isNotBlank()) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(stringResource(Res.string.migration_wallet_expiry_date_label), style = MaterialTheme.typography.bodySmall, color = contentColor.copy(alpha = 0.7f), fontWeight = FontWeight.Medium)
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
                            listOf(address.fullName, address.company).filter(String::isNotBlank).joinToString(" / ").ifBlank { stringResource(Res.string.migration_wallet_billing_address) },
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

    val detailActions = listOf(
        ActionStripItem(
            icon = if (item.isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
            contentDescription = if (item.isFavorite) stringResource(Res.string.migration_notes_remove_from_favorites) else stringResource(Res.string.desktop_note_favorite),
            onClick = { state.toggleSecureItemFavorite(item.id) },
            tint = if (item.isFavorite) MaterialTheme.colorScheme.primary else null,
        ),
        ActionStripItem(MonicaIcons.Action.edit, stringResource(Res.string.independent_choose), onClick = onEdit),
        ActionStripItem(
            icon = MonicaIcons.Action.delete,
            contentDescription = stringResource(Res.string.migration_notes_delete),
            onClick = { showDeleteConfirm = true },
            tint = MaterialTheme.colorScheme.error,
        ),
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(MonicaIcons.Navigation.back, contentDescription = stringResource(Res.string.desktop_shortcut_back)) }
                },
            )
        },
        bottomBar = {
            if (isDesktopUi) {
                com.monicapass.kmp.ui.components.DesktopDetailActionBar(
                    actions = detailActions,
                    primaryAction = detailActions[1],
                )
            }
        },
        floatingActionButton = {
            if (!isDesktopUi) ActionStrip(
                actions = detailActions,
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
                WalletDetailSection(stringResource(Res.string.migration_notes_section_photos)) {
                    imageAttachments.forEach { attachment ->
                        WalletImageAttachmentCard(item.id, attachment, state)
                    }
                }
            }
            if (item.notes.isNotBlank()) {
                WalletDetailSection(stringResource(Res.string.kmp_sync_field_notes)) { Text(item.notes) }
            }
            Spacer(Modifier.height(72.dp))
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
            title = { Text(stringResource(Res.string.delete_item_title, walletTypeLabel(item.itemType))) },
            text = { Text(stringResource(Res.string.kmp_ui_are_you_sure_you_want_to_move_value_to_the_trash, item.title)) },
            confirmButton = {
                TextButton(onClick = {
                    state.requestSecureItemsDeletion(setOf(item.id))
                    showDeleteConfirm = false
                    onBack()
                }) { Text(stringResource(Res.string.migration_notes_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text(stringResource(Res.string.migration_notes_cancel)) } },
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
    WalletDetailSection(stringResource(Res.string.kmp_ui_card_details)) {
        WalletBankNumberField(card.cardNumber)
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.weight(1f)) { WalletDetailRow(stringResource(Res.string.gpg_expiry), listOf(card.expiryMonth, card.expiryYear).filter(String::isNotBlank).joinToString("/")) }
            Box(Modifier.weight(1f)) { WalletSensitiveCopyField("CVV", card.cvv) }
        }
        WalletCopyField(stringResource(Res.string.cardholder_label), card.cardholderName)
        WalletCopyField(stringResource(Res.string.nav_bank_cards_short), card.bankName)
    }
    if (card.billingAddress.isNotBlank()) WalletDetailSection(stringResource(Res.string.migration_wallet_billing_address)) { Text(formatWalletBillingAddress(card.billingAddress)) }
    if (listOf(card.nickname, card.brand, card.validFromMonth, card.validFromYear, card.pin, card.iban, card.swiftBic, card.routingNumber, card.accountNumber, card.branchCode, card.currency, card.customerServicePhone).any(String::isNotBlank)) {
        WalletDetailSection(stringResource(Res.string.migration_wallet_extended_fields_title)) {
            WalletCopyField(stringResource(Res.string.kmp_ui_nickname), card.nickname)
            WalletCopyField(stringResource(Res.string.kmp_ui_card_network), card.brand)
            WalletDetailRow(stringResource(Res.string.bank_card_valid_from_date), listOf(card.validFromMonth, card.validFromYear).filter(String::isNotBlank).joinToString("/"))
            WalletSensitiveCopyField("PIN", card.pin)
            WalletCopyField("IBAN", card.iban)
            WalletCopyField("SWIFT / BIC", card.swiftBic)
            WalletSensitiveCopyField(stringResource(Res.string.payment_account_numbers), card.accountNumber)
            WalletSensitiveCopyField(stringResource(Res.string.migration_wallet_bank_card_routing_number_label), card.routingNumber)
            WalletCopyField(stringResource(Res.string.migration_wallet_bank_card_branch_code_label), card.branchCode)
            WalletCopyField(stringResource(Res.string.migration_wallet_bank_card_currency_label), card.currency)
            WalletCopyField(stringResource(Res.string.migration_wallet_bank_card_customer_service_phone_label), card.customerServicePhone)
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
            WalletSensitiveCopyField(stringResource(Res.string.migration_wallet_document_number), document.documentNumber)
            WalletCopyField(stringResource(Res.string.gpg_name), document.fullName)
        }
    }
    WalletDetailSection(stringResource(Res.string.migration_entry_content_details)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.weight(1f)) { WalletDetailRow(stringResource(Res.string.migration_wallet_issued_date), document.issuedDate) }
            Box(Modifier.weight(1f)) { WalletDetailRow(stringResource(Res.string.gpg_expiry), document.expiryDate) }
        }
        WalletDetailRow(stringResource(Res.string.migration_wallet_issued_by), document.issuedBy)
        WalletDetailRow(stringResource(Res.string.migration_wallet_nationality), document.nationality)
    }
    if (listOf(document.title, document.company, document.email, document.phone, document.username, document.address1, document.address2, document.address3, document.city, document.stateProvince, document.postalCode, document.country, document.ssn, document.passportNumber, document.licenseNumber, document.additionalInfo).any(String::isNotBlank)) {
        WalletDetailSection(stringResource(Res.string.migration_wallet_extended_fields_title)) {
            WalletDetailRow(stringResource(Res.string.migration_wallet_document_title_prefix_label), document.title)
            WalletDetailRow(stringResource(Res.string.migration_settings_company), document.company)
            WalletCopyField(stringResource(Res.string.migration_wallet_email), document.email)
            WalletCopyField(stringResource(Res.string.document_phone_label), document.phone)
            WalletCopyField(stringResource(Res.string.migration_wallet_username), document.username)
            WalletDetailRow(stringResource(Res.string.migration_wallet_document_address_line_1), document.address1)
            WalletDetailRow(stringResource(Res.string.migration_wallet_document_address_line_2), document.address2)
            WalletDetailRow(stringResource(Res.string.migration_wallet_document_address_line_3), document.address3)
            WalletDetailRow(stringResource(Res.string.migration_settings_city), document.city)
            WalletDetailRow(stringResource(Res.string.kmp_ui_province_or_state), document.stateProvince)
            WalletDetailRow(stringResource(Res.string.field_postal_code), document.postalCode)
            WalletDetailRow(stringResource(Res.string.migration_settings_country), document.country)
            WalletSensitiveCopyField(stringResource(Res.string.kmp_ui_social_security_number), document.ssn)
            WalletSensitiveCopyField(stringResource(Res.string.migration_wallet_document_passport_number_label), document.passportNumber)
            WalletSensitiveCopyField(stringResource(Res.string.migration_wallet_document_license_number_label), document.licenseNumber)
            WalletDetailRow(stringResource(Res.string.kmp_ui_other_information), document.additionalInfo)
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
    WalletDetailSection(stringResource(Res.string.migration_wallet_billing_address)) {
        WalletCopyField(stringResource(Res.string.gpg_name), address.fullName)
        WalletCopyField(stringResource(Res.string.migration_settings_company), address.company)
        WalletCopyField(stringResource(Res.string.migration_settings_street), address.streetAddress)
        WalletCopyField(stringResource(Res.string.kmp_ui_apartment_or_unit), address.apartment)
        WalletCopyField(stringResource(Res.string.migration_settings_city), address.city)
        WalletCopyField(stringResource(Res.string.kmp_ui_province_or_state), address.stateProvince)
        WalletCopyField(stringResource(Res.string.field_postal_code), address.postalCode)
        WalletCopyField(stringResource(Res.string.migration_settings_country), address.country)
    }
    if (address.email.isNotBlank() || address.phone.isNotBlank()) {
        WalletDetailSection(stringResource(Res.string.migration_wallet_billing_address_contact_title)) {
            WalletCopyField(stringResource(Res.string.migration_wallet_email), address.email)
            WalletCopyField(stringResource(Res.string.document_phone_label), address.phone)
        }
    }
    WalletCustomFields(address.customFields)
}

@Composable
private fun WalletPaymentDetail(account: VaultPaymentAccountData) {
    WalletDetailSection(stringResource(Res.string.kmp_ui_payment_account)) {
        WalletDetailRow(stringResource(Res.string.common_account_template_type), paymentTypeLabel(account.paymentType))
        WalletCopyField(stringResource(Res.string.migration_content_block_provider), account.provider)
        WalletCopyField(stringResource(Res.string.kmp_ui_account_name), account.accountName)
        WalletCopyField(stringResource(Res.string.payment_account_holder), account.accountHolderName)
        WalletCopyField(stringResource(Res.string.migration_wallet_username), account.username)
        WalletSensitiveCopyField(stringResource(Res.string.payment_account_id), account.accountId)
        WalletCopyField(stringResource(Res.string.payment_account_masked_number), account.maskedAccountNumber)
        WalletCopyField(stringResource(Res.string.kmp_ui_linked_card_s_last_four_digits), account.linkedCardLast4)
        WalletCopyField(stringResource(Res.string.migration_wallet_email), account.email)
        WalletCopyField(stringResource(Res.string.document_phone_label), account.phone)
        WalletSensitiveCopyField(stringResource(Res.string.migration_wallet_bank_card_routing_number_label), account.routingNumber)
        WalletCopyField("IBAN", account.iban)
        WalletCopyField("SWIFT / BIC", account.swiftBic)
        WalletCopyField(stringResource(Res.string.migration_wallet_billing_address), formatWalletBillingAddress(account.billingAddress), account.billingAddress)
        WalletCopyField(stringResource(Res.string.migration_wallet_wallet_pass_website), account.website)
        WalletCopyField(stringResource(Res.string.migration_wallet_bank_card_currency_label), account.currency)
        WalletCopyField(stringResource(Res.string.kmp_ui_account_notes), account.notes)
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
            Icon(MonicaIcons.Action.copy, contentDescription = stringResource(Res.string.autofill_otp_copy_action, label))
        }
    }
}

@Composable
private fun WalletSensitiveCopyField(label: String, value: String) {
    if (value.isBlank()) return
    var visible by remember(value, com.monicapass.kmp.ui.platform.LocalAppResumed.current, androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused) { mutableStateOf(false) }
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(if (visible) value else "•".repeat(value.length.coerceAtLeast(4)))
        }
        IconButton(onClick = { visible = !visible }) { Icon(if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility, contentDescription = stringResource(Res.string.kmp_ui_show_value, label)) }
        IconButton(onClick = { scope.launch { clipboard.copySensitive(value) } }) { Icon(MonicaIcons.Action.copy, contentDescription = stringResource(Res.string.autofill_otp_copy_action, label)) }
    }
}

@Composable
private fun WalletCustomFields(fields: List<com.monicapass.kmp.domain.VaultSecureField>) {
    if (fields.isEmpty()) return
    WalletDetailSection(stringResource(Res.string.kmp_sync_field_fields)) {
        fields.forEach { field ->
            if (field.type == com.monicapass.kmp.domain.VaultSecureFieldType.HIDDEN) WalletSensitiveCopyField(field.label, field.value)
            else WalletCopyField(field.label, field.value)
        }
    }
}

@Composable
internal fun WalletImageAttachmentCard(
    itemId: String,
    attachment: VaultAttachment,
    state: VaultAppState,
) {
    var preview by remember(itemId, attachment.id, attachment.updatedAtEpochMillis) {
        mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null)
    }
    var loadFailed by remember(itemId, attachment.id, attachment.updatedAtEpochMillis) { mutableStateOf(false) }
    LaunchedEffect(itemId, attachment.id, attachment.updatedAtEpochMillis) {
        try {
            val bytes = state.loadSecureItemDraftAttachmentBytes(itemId, attachment.id)
            preview = if (bytes == null) null else try {
                com.monicapass.kmp.platform.preparePhotoImport(bytes)?.preview
            } finally { bytes.fill(0) }
            loadFailed = preview == null
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { loadFailed = true }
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
                        Text(stringResource(Res.string.photo_preview_failed), color = MaterialTheme.colorScheme.error)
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
                    Icon(MonicaIcons.Action.exportFile, contentDescription = stringResource(Res.string.kmp_ui_export_image))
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

internal fun walletCardBrand(card: VaultBankCardData, itemTitle: String = ""): CardBrand =
    CardBrandDetector.detectStoredCard(
        number = card.cardNumber,
        storedBrand = listOf(card.brand, itemTitle, card.nickname, card.bankName).joinToString(" "),
    )

@Composable
private fun walletTypeLabel(type: VaultSecureItemType): String = when (type) {
    VaultSecureItemType.BANK_CARD -> stringResource(Res.string.migration_wallet_bank_card_default_title)
    VaultSecureItemType.DOCUMENT -> stringResource(Res.string.migration_password_content_document)
    VaultSecureItemType.BILLING_ADDRESS -> stringResource(Res.string.migration_wallet_billing_address)
    VaultSecureItemType.PAYMENT_ACCOUNT -> stringResource(Res.string.kmp_ui_payment_account)
    else -> type.name
}

@Composable
private fun walletSourceFilterLabel(filter: WalletSourceFilter): String = when (filter) {
    WalletSourceFilter.ALL -> stringResource(Res.string.dedup_scope_all)
    WalletSourceFilter.MONICA -> "Monica"
    WalletSourceFilter.FAVORITES -> stringResource(Res.string.desktop_note_favorite)
    WalletSourceFilter.UNCATEGORIZED -> stringResource(Res.string.migration_notes_filter_uncategorized)
    WalletSourceFilter.KEEPASS -> "KeePass"
    WalletSourceFilter.MDBX -> "MDBX"
    WalletSourceFilter.BITWARDEN -> "Bitwarden"
}

@Composable
private fun walletFilterTitle(categoryName: String?, sourceFilter: WalletSourceFilter): String {
    val source = when (sourceFilter) {
        WalletSourceFilter.ALL -> null
        else -> walletSourceFilterLabel(sourceFilter)
    }
    return listOfNotNull(categoryName, source).joinToString(" · ").ifBlank { stringResource(Res.string.kmp_ui_wallet) }
}

@Composable
private fun WalletSourceAction(
    selected: WalletSourceFilter,
    onSelect: (WalletSourceFilter) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(MonicaIcons.Action.sync, contentDescription = stringResource(Res.string.kmp_ui_filter_by_source))
        }
        MonicaDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
            style = MonicaMenuStyle.CHOICE) {
            WalletSourceFilter.entries.forEach { filter ->
                MonicaDropdownMenuItem(
                    text = { Text(walletSourceFilterLabel(filter)) },
                    leadingIcon = if (filter == WalletSourceFilter.FAVORITES) {
                        { Icon(MonicaIcons.Action.favorite, contentDescription = null) }
                    } else null,
                    trailingIcon = if (selected == filter) {
                        { Icon(MonicaIcons.Action.check, contentDescription = stringResource(Res.string.local_settings_selected)) }
                    } else null,
                    onClick = {
                        onSelect(filter)
                        expanded = false
                    },
                    selected = selected == filter)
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
    val selectedName = categories.firstOrNull { it.id == selectedCategoryId }?.name ?: stringResource(Res.string.migration_notes_filter_uncategorized)
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Icon(MonicaIcons.Action.folder, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(Res.string.kmp_ui_category_value, selectedName), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(MonicaIcons.Action.expandMore, contentDescription = stringResource(Res.string.kmp_ui_expand_category))
        }
        MonicaDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
            style = MonicaMenuStyle.CHOICE) {
            MonicaDropdownMenuItem(
                text = { Text(stringResource(Res.string.migration_notes_filter_uncategorized)) },
                trailingIcon = if (selectedCategoryId == null) {
                    { Icon(MonicaIcons.Action.check, contentDescription = stringResource(Res.string.local_settings_selected)) }
                } else null,
                onClick = {
                    onSelect(null)
                    expanded = false
                },
                selected = selectedCategoryId == null)
            categories.forEach { category ->
                MonicaDropdownMenuItem(
                    text = { Text(category.name) },
                    trailingIcon = if (selectedCategoryId == category.id) {
                        { Icon(MonicaIcons.Action.check, contentDescription = stringResource(Res.string.local_settings_selected)) }
                    } else null,
                    onClick = {
                        onSelect(category.id)
                        expanded = false
                    },
                    selected = selectedCategoryId == category.id,
                    leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.folder, null) })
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
                title = { Text(if (item == null) stringResource(Res.string.kmp_ui_add_wallet_item) else stringResource(Res.string.kmp_ui_edit_wallet_item)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(MonicaIcons.Navigation.back, contentDescription = stringResource(Res.string.desktop_shortcut_back))
                    }
                },
                actions = {
                    if (item != null) {
                        IconButton(onClick = {
                            isFavorite = !isFavorite
                        }) {
                            Icon(
                                if (isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                                contentDescription = if (isFavorite) stringResource(Res.string.migration_notes_remove_from_favorites) else stringResource(Res.string.desktop_note_favorite),
                            )
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(MonicaIcons.Action.delete, contentDescription = stringResource(Res.string.migration_notes_delete), tint = MaterialTheme.colorScheme.error)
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
                Icon(MonicaIcons.Action.check, contentDescription = stringResource(Res.string.migration_notes_save))
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SecondaryEditorSection(stringResource(Res.string.kmp_ui_item_type), if (item == null) stringResource(Res.string.kmp_ui_select_the_type_of_wallet_item_to_save) else stringResource(Res.string.kmp_ui_the_type_cannot_be_changed_for_an_existing_item)) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(walletTypes) { type ->
                            FilterChip(
                                selected = selectedType == type,
                                onClick = { if (item == null) selectedType = type },
                                label = { Text(walletTypeLabel(type)) },
                            )
                        }
                    }
                    SecondaryTextField(title, { title = it }, stringResource(Res.string.kmp_ui_name_optional))
                    if (item != null) {
                        WalletSourceStatus(item, MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item {
                SecondaryEditorSection(stringResource(Res.string.kmp_ui_storage_and_status), stringResource(Res.string.kmp_ui_category_source_and_favorite_status_are_stored_encrypted_with_the_item)) {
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
                        Text(stringResource(Res.string.add_to_favorites))
                    }
                }
            }
            when (selectedType) {
                VaultSecureItemType.BANK_CARD -> item {
                    SecondaryEditorSection(stringResource(Res.string.kmp_ui_bank_card_information), stringResource(Res.string.kmp_ui_sensitive_fields_will_be_encrypted_and_saved_and_will_be_automatically_clea)) {
                        BankCardFields(bankCard) { bankCard = it }
                    }
                }
                VaultSecureItemType.DOCUMENT -> item {
                    SecondaryEditorSection(stringResource(Res.string.kmp_ui_id_information), stringResource(Res.string.kmp_ui_record_number_issuing_authority_and_validity_period)) {
                        DocumentFields(document) { document = it }
                    }
                }
                VaultSecureItemType.BILLING_ADDRESS -> item {
                    SecondaryEditorSection(stringResource(Res.string.address_info), stringResource(Res.string.kmp_ui_used_for_billing_delivery_or_identity_information_filling)) {
                        AddressFields(address) { address = it }
                    }
                }
                VaultSecureItemType.PAYMENT_ACCOUNT -> item {
                    SecondaryEditorSection(stringResource(Res.string.kmp_ui_payment_account), stringResource(Res.string.kmp_ui_save_service_provider_account_identification_and_contact_information)) {
                        PaymentFields(payment) { payment = it }
                    }
                }
                else -> Unit
            }
            item {
                SecondaryEditorSection(stringResource(Res.string.kmp_sync_field_fields), stringResource(Res.string.kmp_ui_field_names_and_values_are_stored_encrypted_with_the_wallet_item)) {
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
                SecondaryEditorSection(stringResource(Res.string.kmp_sync_field_notes)) {
                    SecondaryTextField(notes, { notes = it }, stringResource(Res.string.kmp_sync_field_notes), 4)
                }
            }
            validationMessage?.let { message ->
                item {
                    Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (item != null) {
                item { Text(stringResource(Res.string.migration_notes_section_photos), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                items(item.attachments.filter { it.mimeType.startsWith("image/") }, key = { "wallet-edit-image:${it.id}" }) { attachment ->
                    WalletImageAttachmentCard(item.id, attachment, state)
                }
                item {
                    OutlinedButton(onClick = { state.addSecureItemImage(item.id) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(MonicaIcons.Action.image, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(Res.string.migration_notes_note_add_image))
                    }
                }
            } else {
                item { Text(stringResource(Res.string.kmp_ui_you_can_add_encrypted_images_after_saving_the_wallet_item), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }

    if (showDeleteConfirm && item != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
            title = { Text(stringResource(Res.string.delete_item_title, walletTypeLabel(item.itemType))) },
            text = { Text(stringResource(Res.string.kmp_ui_are_you_sure_you_want_to_move_value_to_the_trash, item.title)) },
            confirmButton = {
                TextButton(onClick = {
                    state.requestSecureItemsDeletion(setOf(item.id))
                    showDeleteConfirm = false
                    onBack()
                }) { Text(stringResource(Res.string.migration_notes_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text(stringResource(Res.string.migration_notes_cancel)) } },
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
                    label = { Text(when (type) { VaultCardType.CREDIT -> stringResource(Res.string.migration_wallet_credit_card); VaultCardType.DEBIT -> stringResource(Res.string.migration_wallet_debit_card); VaultCardType.PREPAID -> stringResource(Res.string.migration_wallet_prepaid_card) }) },
                )
            }
        }
        OutlinedTextField(
            value = value.cardNumber,
            onValueChange = { onChange(value.copy(cardNumber = it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(Res.string.migration_wallet_card_number)) },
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
                        contentDescription = if (numberVisible) stringResource(Res.string.kmp_ui_hide_card_number) else stringResource(Res.string.kmp_ui_display_card_number),
                    )
                }
            },
            singleLine = true,
        )
        SecondaryTextField(value.cardholderName, { onChange(value.copy(cardholderName = it)) }, stringResource(Res.string.cardholder_label))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WalletInlineField(value.expiryMonth, { onChange(value.copy(expiryMonth = it)) }, stringResource(Res.string.migration_wallet_month), Modifier.weight(1f))
            WalletInlineField(value.expiryYear, { onChange(value.copy(expiryYear = it)) }, stringResource(Res.string.migration_wallet_year), Modifier.weight(1f))
        }
        SensitiveEditorField(value.cvv, { onChange(value.copy(cvv = it)) }, stringResource(Res.string.kmp_ui_security_code))
        SecondaryTextField(value.bankName, { onChange(value.copy(bankName = it)) }, stringResource(Res.string.nav_bank_cards_short))
        SecondaryTextField(value.brand, { onChange(value.copy(brand = it)) }, stringResource(Res.string.kmp_ui_card_network))
        SecondaryTextField(value.nickname, { onChange(value.copy(nickname = it)) }, stringResource(Res.string.kmp_ui_nickname))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WalletInlineField(value.validFromMonth, { onChange(value.copy(validFromMonth = it)) }, stringResource(Res.string.kmp_ui_starting_month), Modifier.weight(1f))
            WalletInlineField(value.validFromYear, { onChange(value.copy(validFromYear = it)) }, stringResource(Res.string.kmp_ui_starting_year), Modifier.weight(1f))
        }
        SecondaryTextField(value.pin, { onChange(value.copy(pin = it)) }, "PIN")
        SecondaryTextField(value.iban, { onChange(value.copy(iban = it)) }, "IBAN")
        SecondaryTextField(value.swiftBic, { onChange(value.copy(swiftBic = it)) }, "SWIFT / BIC")
        SensitiveEditorField(value.accountNumber, { onChange(value.copy(accountNumber = it)) }, stringResource(Res.string.payment_account_numbers))
        SensitiveEditorField(value.routingNumber, { onChange(value.copy(routingNumber = it)) }, stringResource(Res.string.migration_wallet_bank_card_routing_number_label))
        SecondaryTextField(value.branchCode, { onChange(value.copy(branchCode = it)) }, stringResource(Res.string.migration_wallet_bank_card_branch_code_label))
        SecondaryTextField(value.currency, { onChange(value.copy(currency = it)) }, stringResource(Res.string.migration_wallet_bank_card_currency_label))
        SecondaryTextField(value.customerServicePhone, { onChange(value.copy(customerServicePhone = it)) }, stringResource(Res.string.migration_wallet_bank_card_customer_service_phone_label))
        SecondaryTextField(value.billingAddress, { onChange(value.copy(billingAddress = it)) }, stringResource(Res.string.migration_wallet_billing_address), 3)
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
        SensitiveEditorField(value.documentNumber, { onChange(value.copy(documentNumber = it)) }, stringResource(Res.string.migration_wallet_document_number))
        SecondaryTextField(value.fullName, { onChange(value.copy(fullName = it)) }, stringResource(Res.string.gpg_name))
        SecondaryTextField(value.issuedDate, { onChange(value.copy(issuedDate = it)) }, stringResource(Res.string.migration_wallet_issued_date))
        SecondaryTextField(value.expiryDate, { onChange(value.copy(expiryDate = it)) }, stringResource(Res.string.gpg_expiry))
        SecondaryTextField(value.issuedBy, { onChange(value.copy(issuedBy = it)) }, stringResource(Res.string.migration_wallet_issued_by))
        SecondaryTextField(value.nationality, { onChange(value.copy(nationality = it)) }, stringResource(Res.string.migration_wallet_nationality))
        SecondaryTextField(value.title, { onChange(value.copy(title = it)) }, stringResource(Res.string.migration_wallet_document_title_prefix_label))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WalletInlineField(value.firstName, { onChange(value.copy(firstName = it)) }, stringResource(Res.string.migration_wallet_document_first_name_label), Modifier.weight(1f))
            WalletInlineField(value.middleName, { onChange(value.copy(middleName = it)) }, stringResource(Res.string.migration_wallet_document_middle_name_label), Modifier.weight(1f))
            WalletInlineField(value.lastName, { onChange(value.copy(lastName = it)) }, stringResource(Res.string.migration_wallet_document_last_name_label), Modifier.weight(1f))
        }
        SecondaryTextField(value.company, { onChange(value.copy(company = it)) }, stringResource(Res.string.migration_settings_company))
        SecondaryTextField(value.email, { onChange(value.copy(email = it)) }, stringResource(Res.string.migration_wallet_email))
        SecondaryTextField(value.phone, { onChange(value.copy(phone = it)) }, stringResource(Res.string.document_phone_label))
        SecondaryTextField(value.username, { onChange(value.copy(username = it)) }, stringResource(Res.string.migration_wallet_username))
        SecondaryTextField(value.address1, { onChange(value.copy(address1 = it)) }, stringResource(Res.string.migration_wallet_document_address_line_1))
        SecondaryTextField(value.address2, { onChange(value.copy(address2 = it)) }, stringResource(Res.string.migration_wallet_document_address_line_2))
        SecondaryTextField(value.address3, { onChange(value.copy(address3 = it)) }, stringResource(Res.string.migration_wallet_document_address_line_3))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WalletInlineField(value.city, { onChange(value.copy(city = it)) }, stringResource(Res.string.migration_settings_city), Modifier.weight(1f))
            WalletInlineField(value.stateProvince, { onChange(value.copy(stateProvince = it)) }, stringResource(Res.string.kmp_ui_province_or_state), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WalletInlineField(value.postalCode, { onChange(value.copy(postalCode = it)) }, stringResource(Res.string.field_postal_code), Modifier.weight(1f))
            WalletInlineField(value.country, { onChange(value.copy(country = it)) }, stringResource(Res.string.migration_settings_country), Modifier.weight(1f))
        }
        SecondaryTextField(value.ssn, { onChange(value.copy(ssn = it)) }, stringResource(Res.string.kmp_ui_social_security_number))
        SecondaryTextField(value.passportNumber, { onChange(value.copy(passportNumber = it)) }, stringResource(Res.string.migration_wallet_document_passport_number_label))
        SecondaryTextField(value.licenseNumber, { onChange(value.copy(licenseNumber = it)) }, stringResource(Res.string.migration_wallet_document_license_number_label))
        SecondaryTextField(value.additionalInfo, { onChange(value.copy(additionalInfo = it)) }, stringResource(Res.string.kmp_ui_other_information), 3)
    }
}

@Composable
private fun AddressFields(value: VaultBillingAddressData, onChange: (VaultBillingAddressData) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SecondaryTextField(value.fullName, { onChange(value.copy(fullName = it)) }, stringResource(Res.string.gpg_name))
        SecondaryTextField(value.company, { onChange(value.copy(company = it)) }, stringResource(Res.string.migration_settings_company))
        SecondaryTextField(value.streetAddress, { onChange(value.copy(streetAddress = it)) }, stringResource(Res.string.migration_settings_street))
        SecondaryTextField(value.apartment, { onChange(value.copy(apartment = it)) }, stringResource(Res.string.kmp_ui_apartment_or_unit))
        SecondaryTextField(value.city, { onChange(value.copy(city = it)) }, stringResource(Res.string.migration_settings_city))
        SecondaryTextField(value.stateProvince, { onChange(value.copy(stateProvince = it)) }, stringResource(Res.string.kmp_ui_province_or_state))
        SecondaryTextField(value.postalCode, { onChange(value.copy(postalCode = it)) }, stringResource(Res.string.field_postal_code))
        SecondaryTextField(value.country, { onChange(value.copy(country = it)) }, stringResource(Res.string.migration_settings_country))
        SecondaryTextField(value.phone, { onChange(value.copy(phone = it)) }, stringResource(Res.string.document_phone_label))
        SecondaryTextField(value.email, { onChange(value.copy(email = it)) }, stringResource(Res.string.migration_wallet_email))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = value.isDefault, onCheckedChange = { onChange(value.copy(isDefault = it)) })
            Text(stringResource(Res.string.kmp_ui_set_as_default_address))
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
        SecondaryTextField(value.provider, { onChange(value.copy(provider = it)) }, stringResource(Res.string.migration_content_block_provider))
        SecondaryTextField(value.accountName, { onChange(value.copy(accountName = it)) }, stringResource(Res.string.kmp_ui_account_name))
        SecondaryTextField(value.accountHolderName, { onChange(value.copy(accountHolderName = it)) }, stringResource(Res.string.payment_account_holder))
        SecondaryTextField(value.username, { onChange(value.copy(username = it)) }, stringResource(Res.string.migration_wallet_username))
        SecondaryTextField(value.accountId, { onChange(value.copy(accountId = it)) }, stringResource(Res.string.payment_account_id))
        SecondaryTextField(value.maskedAccountNumber, { onChange(value.copy(maskedAccountNumber = it)) }, stringResource(Res.string.payment_account_masked_number))
        SecondaryTextField(value.linkedCardLast4, { onChange(value.copy(linkedCardLast4 = it)) }, stringResource(Res.string.kmp_ui_linked_card_s_last_four_digits))
        SecondaryTextField(value.email, { onChange(value.copy(email = it)) }, stringResource(Res.string.migration_wallet_email))
        SecondaryTextField(value.phone, { onChange(value.copy(phone = it)) }, stringResource(Res.string.document_phone_label))
        SecondaryTextField(value.iban, { onChange(value.copy(iban = it)) }, "IBAN")
        SecondaryTextField(value.swiftBic, { onChange(value.copy(swiftBic = it)) }, "SWIFT / BIC")
        SensitiveEditorField(value.routingNumber, { onChange(value.copy(routingNumber = it)) }, stringResource(Res.string.migration_wallet_bank_card_routing_number_label))
        SecondaryTextField(value.billingAddress, { onChange(value.copy(billingAddress = it)) }, stringResource(Res.string.migration_wallet_billing_address), 3)
        SecondaryTextField(value.website, { onChange(value.copy(website = it)) }, stringResource(Res.string.migration_wallet_wallet_pass_website))
        SecondaryTextField(value.currency, { onChange(value.copy(currency = it)) }, stringResource(Res.string.migration_wallet_bank_card_currency_label))
        SecondaryTextField(value.notes, { onChange(value.copy(notes = it)) }, stringResource(Res.string.kmp_sync_field_notes), 3)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = value.isDefault, onCheckedChange = { onChange(value.copy(isDefault = it)) })
            Text(stringResource(Res.string.kmp_ui_set_as_default_payment_account))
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
                        Text(stringResource(Res.string.kmp_ui_field_value, index + 1), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            onChange(fields.filterIndexed { fieldIndex, _ -> fieldIndex != index })
                        }) {
                            Icon(MonicaIcons.Action.delete, contentDescription = stringResource(Res.string.kmp_ui_delete_field), tint = MaterialTheme.colorScheme.error)
                        }
                    }
                    SecondaryTextField(
                        value = field.label,
                        onValueChange = { value ->
                            onChange(fields.mapIndexed { fieldIndex, current ->
                                if (fieldIndex == index) current.copy(label = value) else current
                            })
                        },
                        label = stringResource(Res.string.migration_notes_custom_field_name),
                    )
                    SecondaryTextField(
                        value = field.value,
                        onValueChange = { value ->
                            onChange(fields.mapIndexed { fieldIndex, current ->
                                if (fieldIndex == index) current.copy(value = value) else current
                            })
                        },
                        label = stringResource(Res.string.migration_notes_custom_field_value),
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
                        Text(stringResource(Res.string.kmp_ui_sensitive_fields))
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
            Text(stringResource(Res.string.migration_notes_custom_field_add))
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
