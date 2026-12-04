package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.components.MonicaExpressiveLoader
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Smartphone
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.ui.ReferenceModalBottomSheet
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.secondary.CardBrandIcon
import com.monicapass.kmp.ui.secondary.CardBrandDetector
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal data class PasswordWalletCopyActions(val items: List<VaultSecureItem>, val busy: Boolean,
    val copy: (VaultSecureItem) -> Unit)
internal val LocalPasswordWalletCopyActions = staticCompositionLocalOf<PasswordWalletCopyActions?> { null }

internal fun walletCopyFieldName(source: VaultSecureItem) = EmbeddedWalletContent.fieldName(when (source.itemType) {
    VaultSecureItemType.BANK_CARD -> EmbeddedWalletContent.Kind.BANK_CARD
    VaultSecureItemType.DOCUMENT -> EmbeddedWalletContent.Kind.DOCUMENT
    VaultSecureItemType.BILLING_ADDRESS -> EmbeddedWalletContent.Kind.ADDRESS
    VaultSecureItemType.NOTE -> EmbeddedWalletContent.Kind.NOTE
    else -> error("Unsupported wallet type")
})

/** The captured slot may not have been edited/replaced while the asynchronous copy was preparing. */
internal fun applyPreparedWalletCopy(draft: PasswordEntryDraft, copy: PreparedLocalWalletCopy,
    expectedSlot: List<VaultCustomField>): PasswordEntryDraft {
    require(draft.customFields.filter { it.title == copy.fieldName } == expectedSlot) { "Wallet draft changed during copying" }
    val snapshot = (EmbeddedWalletContent.read(copy.snapshotJson) as? EmbeddedWalletContent.ReadResult.Available)?.snapshot
        ?: error("Unreadable prepared wallet copy")
    require(EmbeddedWalletContent.fieldName(snapshot.kind) == copy.fieldName)
    val updated = applyPasswordWallet(draft, snapshot)
    return updated.copy(attachments = completeEmbeddedWalletAttachments(updated.customFields,
        draft.attachments, copy.attachments, draft.customFields), attachmentDraftOwnerId = copy.ownerId)
}

@Composable
internal fun PasswordEmbeddedCopyAction(kind: EmbeddedWalletContent.Kind, modifier: Modifier = Modifier.fillMaxWidth()) {
    val actions = LocalPasswordWalletCopyActions.current ?: return
    var open by remember(kind) { mutableStateOf(false) }
    FilledTonalButton(onClick = { open = true }, enabled = !actions.busy,
        modifier = modifier.testTag("wallet_copy_open_${kind.name}")) {
        if (actions.busy) MonicaExpressiveLoader(size = 18.dp)
        else Icon(MonicaIcons.Action.copy, null, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(embeddedWalletCopyLabel(kind))
    }
    if (open) PasswordEmbeddedSourcePicker(kind,
        actions.items.filter { it.itemType == kind.itemType && it.canCopyLocalWallet() },
        onDismiss = { open = false }, onSelect = { item -> open = false; actions.copy(item) })
}

/** The caller supplies accessible local sources; selecting an item never navigates to or modifies it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PasswordEmbeddedSourcePicker(kind: EmbeddedWalletContent.Kind, items: List<VaultSecureItem>,
    onDismiss: () -> Unit, onSelect: (VaultSecureItem) -> Unit) {
    var query by remember { mutableStateOf("") }
    val localLabel = stringResource(Res.string.embedded_wallet_copy_local)
    val filtered = items.filter { matchesEmbeddedWalletQuery(it, query, localLabel) }
        .sortedWith(compareByDescending<VaultSecureItem> { it.isFavorite }.thenBy { it.title.lowercase() }.thenBy { it.id })
    ReferenceModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.92f).testTag("wallet_copy_picker_${kind.name}")) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(embeddedWalletCopyLabel(kind), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) { Icon(MonicaIcons.Action.clear, stringResource(Res.string.close)) }
            }
            Spacer(Modifier.height(12.dp))
            TextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("wallet_copy_search"),
                placeholder = { Text(stringResource(if (kind == EmbeddedWalletContent.Kind.BANK_CARD) Res.string.embedded_wallet_copy_card_search else Res.string.search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(MonicaIcons.Action.search, null, Modifier.size(20.dp)) }, singleLine = true,
                trailingIcon = if (query.isNotEmpty()) ({ IconButton(onClick = { query = "" }) { Icon(MonicaIcons.Action.clear, stringResource(Res.string.clear_search), Modifier.size(20.dp)) } }) else null,
                shape = RoundedCornerShape(24.dp), colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Smartphone, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(Res.string.embedded_wallet_copy_local), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                Text(stringResource(Res.string.embedded_wallet_copy_results, filtered.size), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("wallet_copy_results"))
            }
            if (filtered.isEmpty()) Text(stringResource(Res.string.embedded_wallet_copy_empty), Modifier.padding(vertical = 16.dp))
            LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
                items(filtered, key = VaultSecureItem::id) { item ->
                    val index = filtered.indexOf(item)
                    Surface(onClick = { onSelect(item) }, shape = RoundedCornerShape(
                        topStart = if (index == 0) 24.dp else 4.dp, topEnd = if (index == 0) 24.dp else 4.dp,
                        bottomStart = if (index == filtered.lastIndex) 24.dp else 4.dp, bottomEnd = if (index == filtered.lastIndex) 24.dp else 4.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier.fillMaxWidth().testTag("wallet_copy_source_${item.id}")) {
                        Row(Modifier.heightIn(min = 80.dp).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                                val bank = item.bankCard
                                if (bank != null) CardBrandIcon(CardBrandDetector.detectStoredCard(bank.cardNumber, listOf(bank.brand, item.title, bank.nickname, bank.bankName).joinToString(" ")),
                                    MaterialTheme.colorScheme.primary, Modifier.size(44.dp, 30.dp))
                                else Icon(if (kind == EmbeddedWalletContent.Kind.NOTE) MonicaIcons.Field.notes else MonicaIcons.Field.identityDocument, null, Modifier.size(26.dp))
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(embeddedWalletCopyDetail(item).ifBlank { embeddedWalletLabel(kind) }, Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    item.bankCard?.cardNumber?.filter(Char::isDigit)?.takeLast(4)?.takeIf(String::isNotEmpty)?.let {
                                        Text("•••• $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(Icons.Default.Smartphone, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(stringResource(Res.string.embedded_wallet_copy_local), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun embeddedWalletCopyLabel(kind: EmbeddedWalletContent.Kind): String = stringResource(when (kind) {
    EmbeddedWalletContent.Kind.BANK_CARD -> Res.string.embedded_wallet_copy_card
    EmbeddedWalletContent.Kind.DOCUMENT -> Res.string.embedded_wallet_copy_document
    EmbeddedWalletContent.Kind.NOTE -> Res.string.embedded_wallet_copy_note
    else -> Res.string.embedded_wallet_copy_existing
})

internal fun embeddedWalletCopyDetail(item: VaultSecureItem): String = when (item.itemType) {
    VaultSecureItemType.BANK_CARD -> item.bankCard?.let { listOf(it.bankName, it.cardholderName).filter(String::isNotBlank).distinct().joinToString(" · ") }.orEmpty()
    else -> ""
}

internal fun matchesEmbeddedWalletQuery(item: VaultSecureItem, query: String, localLabel: String = "Monica local"): Boolean {
    val value = query.trim()
    if (value.isEmpty()) return true
    val bank = item.bankCard
    // Match the source picker's deliberately narrow index: title, source, bank and last four.
    val searchable = listOf(item.title, localLabel, bank?.bankName.orEmpty(),
        bank?.cardNumber?.filter(Char::isDigit)?.takeLast(4).orEmpty())
    return searchable.any { it.contains(value, ignoreCase = true) }
}
