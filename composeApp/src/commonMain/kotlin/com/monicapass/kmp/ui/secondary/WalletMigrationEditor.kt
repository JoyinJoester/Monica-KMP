package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.DesktopDetailToolbar
import com.monicapass.kmp.ui.AdaptiveModalPanel

import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import com.monicapass.kmp.ui.components.MonicaMenuStyle
import com.monicapass.kmp.ui.platform.rememberDesktopEditorValue
import com.monicapass.kmp.ui.platform.LocalDesktopWorkspace
import com.monicapass.kmp.ui.platform.TrackDesktopEditorChanges
import com.monicapass.kmp.ui.platform.rememberDesktopLeave
import com.monicapass.kmp.ui.desktop.DesktopCommand
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.RegisterDesktopCommand
import com.monicapass.kmp.ui.desktop.isDesktopUi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.navigation.rememberCurrentPageMotion
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

internal data class WalletMigrationField(val label: StringResource, val value: String, val update: (String) -> Unit, val hidden: Boolean = false)
private data class WalletMigrationSection(val key: String, val title: StringResource, val fields: List<WalletMigrationField> = emptyList())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MigratedWalletEditor(item: VaultSecureItem?, state: VaultAppState, modifier: Modifier = Modifier) {
    val workspace = LocalDesktopWorkspace.current
    val id = rememberDesktopEditorValue("wallet.host.id", item?.id) { item?.id ?: state.createItemId() }
    val initial = rememberDesktopEditorValue("wallet.host.initial", id) { item ?: VaultSecureItem(id, VaultSecureItemType.BANK_CARD, "") }
    var saved by remember(id) { mutableStateOf(false) }
    val access = remember(id, item?.attachments, state) {
        secureWalletAttachmentAccess(id, state, item?.attachments?.mapTo(hashSetOf()) { it.id }.orEmpty())
    }
    DisposableEffect(id) { onDispose { if (!saved && workspace?.retainsOnDispose != true) state.discardSecureItemAttachmentDrafts(id) } }
    MigratedWalletDraftEditor(initial, id, state, access,
        onConfirm = { updated -> saved = true; state.saveSecureItem(updated) },
        onCancel = { if (!state.editorSaveBusy) { state.discardSecureItemAttachmentDrafts(id); state.closeSecondaryEditor() } },
        modifier = modifier, allowTypeChange = item == null, showItemMetadata = true, busy = state.editorSaveBusy,
        persistFace = item != null && isDesktopUi, confirmLabel = Res.string.migration_wallet_save)
}

/** Embedded items always commit through their parent. Existing desktop cards can save a face separately. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MigratedWalletDraftEditor(initial: VaultSecureItem, ownerId: String, state: VaultAppState,
    attachmentAccess: WalletEditorAttachmentAccess, onConfirm: (VaultSecureItem) -> Unit, onCancel: () -> Unit,
    modifier: Modifier = Modifier, allowTypeChange: Boolean = false, showItemMetadata: Boolean = false,
    busy: Boolean = false, confirmLabel: StringResource = Res.string.migration_wallet_confirm,
    embeddedContent: Boolean = false, embeddedCopyContent: (@Composable () -> Unit)? = null,
    attachmentBusy: Boolean = false, persistFace: Boolean = false) {
    require(attachmentAccess.ownerId == ownerId)
    var item by rememberDesktopEditorValue("wallet.draft.original", initial.id) { mutableStateOf(initial) }
    val id = item.id
    var kind by rememberDesktopEditorValue("wallet.draft.kind", item.id) { mutableStateOf(MigratedWalletType.entries.firstOrNull { it != MigratedWalletType.ALL && it.matches(item) } ?: (if (item.itemType == VaultSecureItemType.DOCUMENT) MigratedWalletType.DOCUMENT else MigratedWalletType.BANK)) }
    var title by rememberDesktopEditorValue("wallet.draft.title", item.id) { mutableStateOf(item.title.orEmpty()) }
    var bank by rememberDesktopEditorValue("wallet.draft.bank", item.id) { mutableStateOf(item.bankCard ?: VaultBankCardData("", "", "", "", cardType = VaultCardType.DEBIT)) }
    var doc by rememberDesktopEditorValue("wallet.draft.doc", item.id) { mutableStateOf(item.document ?: VaultDocumentData(VaultDocumentType.ID_CARD, "", "")) }
    var address by rememberDesktopEditorValue("wallet.draft.address", item.id) { mutableStateOf(item.billingAddress ?: VaultBillingAddressData()) }
    var notes by rememberDesktopEditorValue("wallet.draft.notes", item.id) { mutableStateOf(item.notes.orEmpty()) }
    var favorite by rememberDesktopEditorValue("wallet.draft.favorite", item.id) { mutableStateOf(item.isFavorite == true) }
    var category by rememberDesktopEditorValue("wallet.draft.category", item.id) { mutableStateOf(item.categoryId) }
    var attachments by rememberDesktopEditorValue("wallet.draft.attachments", item.id) { mutableStateOf(item.attachments.orEmpty()) }
    var order by rememberDesktopEditorValue("wallet.draft.order", item.id) { mutableStateOf(item.bankCard?.editorSectionOrder ?: item.document?.editorSectionOrder ?: item.billingAddress?.editorSectionOrder.orEmpty()) }
    var added by rememberDesktopEditorValue("wallet.draft.added", item.id) { mutableStateOf<Set<String>>(emptySet()) }
    var editing by rememberDesktopEditorValue("wallet.draft.editing", item.id) { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    var typeMenu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val custom = when (kind.type) { VaultSecureItemType.BANK_CARD -> bank.customFields; VaultSecureItemType.BILLING_ADDRESS -> address.customFields; else -> doc.customFields }
    val face = when (kind.type) { VaultSecureItemType.BANK_CARD -> bank.cardFace; VaultSecureItemType.BILLING_ADDRESS -> address.cardFace; else -> doc.cardFace }
    fun setCustom(fields: List<VaultSecureField>) { when(kind.type) { VaultSecureItemType.BANK_CARD -> bank = bank.copy(customFields = fields); VaultSecureItemType.BILLING_ADDRESS -> address = address.copy(customFields = fields); else -> doc = doc.copy(customFields = fields) } }
    fun setFace(value: VaultCardFaceConfig?) { when(kind.type) { VaultSecureItemType.BANK_CARD -> bank = bank.copy(cardFace = value); VaultSecureItemType.BILLING_ADDRESS -> address = address.copy(cardFace = value); else -> doc = doc.copy(cardFace = value) } }
    val bankFields = walletBankFields(bank) { bank = it }
    val documentFields = walletDocumentFields(doc) { doc = it }
    val addressFields = walletAddressFields(address) { address = it }
    val fields = when(kind.type) { VaultSecureItemType.BANK_CARD -> bankFields; VaultSecureItemType.BILLING_ADDRESS -> addressFields; else -> documentFields }
    val sectionTitles = mapOf(
        "name_parts" to Res.string.migration_wallet_wallet_name_parts, "billing" to Res.string.migration_wallet_billing_address,
        "extended" to Res.string.migration_wallet_extended_fields_title, "identity" to Res.string.migration_wallet_document_identity_extended_title,
        "address" to Res.string.migration_wallet_document_address_extra_title, "address_extra" to Res.string.migration_wallet_wallet_address_extra,
        "home_contact" to Res.string.migration_wallet_wallet_home_contact, "work_contact" to Res.string.migration_wallet_wallet_work_contact,
        "contact" to Res.string.migration_wallet_billing_address_contact_title,
    )
    val sections = fields.filterKeys { it != "primary" }.map { (key, values) -> WalletMigrationSection(key, sectionTitles.getValue(key), values) } + listOf(
        WalletMigrationSection("custom", Res.string.migration_wallet_custom_field_title),
        WalletMigrationSection("photos", Res.string.migration_wallet_section_photos),
        WalletMigrationSection("attachments", Res.string.migration_wallet_attachments),
        WalletMigrationSection("notes", Res.string.migration_wallet_notes),
    )
    val available = sections.filter { section -> section.key in added || section.fields.any { it.value.isNotBlank() } || when(section.key) {
        "custom" -> custom.isNotEmpty(); "notes" -> notes.isNotBlank(); "photos" -> attachments.any { it.mimeType.startsWith("image/") }; "attachments" -> !allowTypeChange || attachments.any { !it.mimeType.startsWith("image/") }; else -> false
    } }.map { it.key }
    val keys = (order.filter { it in available } + available).distinct()
    fun move(from: String, to: String) {
        if (busy || attachmentBusy) return
        val reordered = keys.toMutableList(); val a = reordered.indexOf(from); val b = reordered.indexOf(to)
        if (a >= 0 && b >= 0 && a != b) { reordered.add(b, reordered.removeAt(a)); order = reordered + order.filterNot { it in reordered } }
    }
    val defaultTitle = stringResource(if (kind == MigratedWalletType.BANK) Res.string.migration_wallet_bank_card_default_title else kind.label)
    val canSave = when(kind.type) {
        VaultSecureItemType.BANK_CARD -> bank.cardNumber.isNotBlank() || embeddedContent
        VaultSecureItemType.BILLING_ADDRESS -> addressFields.values.flatten().any { it.value.isNotBlank() } || custom.isNotEmpty()
        else -> doc.documentNumber.isNotBlank() || (kind.template != null && title.isNotBlank()) || embeddedContent
    }
    fun save() {
        if (!canSave || busy || attachmentBusy) return
        val base = item
        val updated = base.copy(title = title.trim().ifBlank { defaultTitle }, notes = notes, categoryId = category, isFavorite = favorite,
            attachments = attachments,
            bankCard = if (kind.type == VaultSecureItemType.BANK_CARD) bank.copy(editorSectionOrder = order) else null,
            document = if (kind.type == VaultSecureItemType.DOCUMENT) doc.copy(editorSectionOrder = order, walletTemplate = kind.template?.name ?: doc.walletTemplate) else null,
            billingAddress = if (kind.type == VaultSecureItemType.BILLING_ADDRESS) address.copy(editorSectionOrder = order) else null,
            paymentAccount = if (kind.type == VaultSecureItemType.PAYMENT_ACCOUNT) item.paymentAccount else null,
            itemType = kind.type ?: VaultSecureItemType.BANK_CARD)
        onConfirm(updated)
    }
    val guardedCancel = rememberDesktopLeave(onCancel)
    fun cancelEditor() { if (!busy) guardedCancel() }
    val baselineKind = rememberDesktopEditorValue("wallet.baselineKind", item.id) { kind }
    val baselineBank = remember(item) { item.bankCard ?: VaultBankCardData("", "", "", "", cardType = VaultCardType.DEBIT) }
    val baselineDoc = remember(item) { item.document ?: VaultDocumentData(VaultDocumentType.ID_CARD, "", "") }
    val baselineAddress = remember(item) { item.billingAddress ?: VaultBillingAddressData() }
    TrackDesktopEditorChanges("wallet:$ownerId", title != item.title || notes != item.notes || favorite != item.isFavorite || category != item.categoryId || attachments != item.attachments || bank != baselineBank || doc != baselineDoc || address != baselineAddress || kind != baselineKind || order != (item.bankCard?.editorSectionOrder ?: item.document?.editorSectionOrder ?: item.billingAddress?.editorSectionOrder.orEmpty()))
    RegisterDesktopCommand(DesktopCommand.SAVE, editing == null && canSave && !busy && !attachmentBusy) { save() }
    com.monicapass.kmp.ui.platform.PlatformBackHandler(editing == null && !adding) { cancelEditor() }
    val list = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(list) { from, to -> move(from.key.toString(), to.key.toString()) }
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    val editorBg = if (desktop) colors.surfaceContainerLowest else colors.surface
    EditorInteractionGate(busy) {
    Scaffold(
        modifier = modifier,
        containerColor = editorBg,
        topBar = {
            val backLabel = stringResource(Res.string.migration_wallet_back)
            val editorActions: @Composable RowScope.() -> Unit = {
                if (allowTypeChange) Box {
                    FilledTonalButton(
                        onClick = { typeMenu = true },
                        shapes = ButtonDefaults.shapes(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier.height(36.dp),
                    ) {
                        Icon(MonicaIcons.Navigation.wallet, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp))
                        Text(defaultTitle); Icon(MonicaIcons.Action.expandMore, null, Modifier.size(18.dp))
                    }
                    MonicaDropdownMenu(typeMenu, { typeMenu = false }, style = MonicaMenuStyle.CHOICE) {
                        MigratedWalletType.entries.filter { it != MigratedWalletType.ALL }.forEach { value ->
                            val label = if (value == MigratedWalletType.BANK) {
                                Res.string.migration_wallet_bank_card_default_title
                            } else value.label
                            MonicaDropdownMenuItem(
                                text = { Text(stringResource(label)) },
                                onClick = {
                                    kind = value
                                    if (value.type == VaultSecureItemType.DOCUMENT) {
                                        doc = doc.copy(walletTemplate = value.template?.name.orEmpty())
                                    }
                                    typeMenu = false
                                },
                                selected = kind == value,
                            )
                        }
                        if (typeMenu && !embeddedContent) {
                            com.monicapass.kmp.ui.LocalExtensions.current?.WalletMenu { preset ->
                                kind = MigratedWalletType.MEMBERSHIP
                                if (title.isBlank()) title = preset.name
                                doc = preset.applyTo(doc)
                                typeMenu = false
                                editing = "custom"
                            }
                        }
                    }
                }
                if (showItemMetadata || embeddedContent) IconButton(onClick = { favorite = !favorite }) { Icon(if (favorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder, stringResource(Res.string.migration_wallet_favorite)) }
            }
            if (desktop) {
                DesktopDetailToolbar(defaultTitle, ::cancelEditor, backLabel = backLabel, actions = editorActions)
            } else {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = editorBg),
                    title = { Text(defaultTitle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium) },
                    navigationIcon = { IconButton(onClick = ::cancelEditor) { Icon(MonicaIcons.Navigation.back, backLabel) } },
                    actions = editorActions,
                )
            }
        },
        bottomBar = {
            if (desktop) {
                Surface(color = colors.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth()) {
                        HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.24f))
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(onClick = ::cancelEditor, enabled = !busy) {
                                Text(stringResource(Res.string.migration_wallet_cancel))
                            }
                            Button(
                                onClick = ::save,
                                enabled = canSave && !busy && !attachmentBusy,
                                shapes = ButtonDefaults.shapes(),
                                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                            ) {
                                Icon(MonicaIcons.Action.check, stringResource(confirmLabel), Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(confirmLabel))
                            }
                        }
                    }
                }
            }
        },
        floatingActionButton = {
            if (!desktop) {
                FloatingActionButton(
                    onClick = ::save,
                    shape = FloatingActionButtonDefaults.shape,
                    containerColor = if (canSave && !attachmentBusy) colors.primaryContainer else colors.surfaceVariant,
                ) { Icon(MonicaIcons.Action.check, stringResource(confirmLabel)) }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.fillMaxHeight().then(if (desktop) Modifier.widthIn(max = 760.dp) else Modifier).fillMaxWidth().testTag("wallet_editor_list"),
            state = list,
            contentPadding = PaddingValues(if (desktop) 24.dp else 12.dp, if (desktop) 18.dp else 12.dp, if (desktop) 24.dp else 12.dp, if (desktop) 28.dp else 96.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item("primary") {
                Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val preview = item.copy(itemType = kind.type ?: item.itemType, title = title.ifBlank { defaultTitle }, attachments = attachments,
                        bankCard = if (kind.type == VaultSecureItemType.BANK_CARD) bank else null,
                        document = if (kind.type == VaultSecureItemType.DOCUMENT) doc else null,
                        billingAddress = if (kind.type == VaultSecureItemType.BILLING_ADDRESS) address else null)
                    val name = WalletMigrationField(
                        if (kind == MigratedWalletType.BANK) Res.string.migration_wallet_card_name else Res.string.migration_wallet_title,
                        title, { title = it },
                    )
                    if (desktop && !embeddedContent) {
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val wide = maxWidth >= 510.dp
                            val cardWidth = if (wide) (maxWidth * .4f).coerceAtMost(254.dp) else 272.dp
                            val card: @Composable () -> Unit = {
                                Column(Modifier.widthIn(max = cardWidth).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                    val customizeLabel = stringResource(Res.string.migration_wallet_card_face_customize)
                                    WalletStackFace(preview, state,
                                        Modifier.fillMaxWidth().aspectRatio(WALLET_CARD_ASPECT_RATIO).clip(WalletCardCornerShape)
                                            .testTag("wallet_editor_card_face").clickable(enabled = !busy) { editing = "face" }
                                            .clearAndSetSemantics { contentDescription = customizeLabel },
                                        elevation = 0.dp, compact = true, readAttachment = attachmentAccess.read)
                                    TextButton(onClick = { editing = "face" }, enabled = !busy) {
                                        Icon(MonicaIcons.Action.edit, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(customizeLabel)
                                    }
                                }
                            }
                            val identity: @Composable () -> Unit = {
                                if (showItemMetadata) WalletMigrationStorage(state, category, { category = it })
                                embeddedCopyContent?.invoke()
                                WalletMigrationInput(name)
                            }
                            if (wide) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                                    card()
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) { identity() }
                                }
                            } else {
                                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    card()
                                    identity()
                                }
                            }
                        }
                    } else {
                        if (showItemMetadata) WalletMigrationStorage(state, category, { category = it })
                        embeddedCopyContent?.invoke()
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                                Box(Modifier.size(54.dp), contentAlignment = Alignment.Center) { Icon(MonicaIcons.Navigation.wallet, null, tint = MaterialTheme.colorScheme.onSecondaryContainer) }
                            }
                            Box(Modifier.weight(1f)) { WalletMigrationInput(name) }
                        }
                        if (embeddedContent) WalletStackFace(preview, state,
                            Modifier.fillMaxWidth().aspectRatio(WALLET_CARD_ASPECT_RATIO).clip(WalletCardCornerShape)
                                .testTag("embedded_wallet_card_face").clickable(enabled = !busy) { editing = "face" },
                            elevation = 0.dp, readAttachment = attachmentAccess.read)
                        else Surface(
                            onClick = { editing = "face" },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) {
                            Row(Modifier.heightIn(min = 76.dp).padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                if (face == null) {
                                    Icon(Icons.Default.Palette, null, Modifier.size(44.dp).padding(10.dp), tint = MaterialTheme.colorScheme.primary)
                                } else {
                                    val bitmap = rememberWalletFaceBitmap(ownerId, face, attachments, state, attachmentAccess.read)
                                    WalletFaceArtwork(preview, face.copy(displayMode = VaultCardFaceDisplayMode.HIDDEN), bitmap,
                                        Modifier.width(72.dp).aspectRatio(WALLET_CARD_ASPECT_RATIO))
                                }
                                Text(stringResource(Res.string.migration_wallet_card_face_customize), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Res.string.migration_wallet_section_basic_info), Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (kind.type == VaultSecureItemType.DOCUMENT && kind.template == null) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(VaultDocumentType.entries) { value -> FilterChip(doc.documentType == value, onClick = { doc = doc.copy(documentType = value) }, label = { Text(walletDocumentTypeText(value)) }) }
                    }
                    if (kind.type == VaultSecureItemType.BANK_CARD) WalletBankPrimaryFields(bank, { bank = it }, state)
                    else if (kind.template != null) WalletPassEditor(kind.template!!, doc, state, { updated -> if (title.isBlank() && updated.boardingPassBarcode != doc.boardingPassBarcode) title = "${updated.walletFields["origin"].orEmpty()} → ${updated.walletFields["destination"].orEmpty()}"; doc = updated })
                    else Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { fields["primary"].orEmpty().forEach {
                        if (kind.type == VaultSecureItemType.DOCUMENT && it.label == Res.string.migration_wallet_full_name) WalletCommonNameInput(it, state)
                        else WalletMigrationInput(it)
                    } }
                    }
                }
            }
            items(keys, key = { it }) { key ->
                val section = sections.first { it.key == key }; val index = keys.indexOf(key)
                ReorderableItem(reorder, key = key) { dragging ->
                    var menu by remember { mutableStateOf(false) }
                    Card(onClick = { editing = key }, modifier = Modifier.fillMaxWidth()
                        .then(if (!isDesktopUi) Modifier.longPressDraggableHandle(enabled = !busy && !attachmentBusy) else Modifier)
                        .testTag("wallet_editor_content_$key"),
                        shape = RoundedCornerShape(topStart = if (index == 0) 24.dp else 4.dp, topEnd = if (index == 0) 24.dp else 4.dp, bottomStart = if (index == keys.lastIndex) 24.dp else 4.dp, bottomEnd = if (index == keys.lastIndex) 24.dp else 4.dp),
                        colors = CardDefaults.cardColors(containerColor = if (dragging) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer)) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 80.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(if (key == "photos") MonicaIcons.Action.image else MonicaIcons.Field.document, null, tint = MaterialTheme.colorScheme.primary)
                            Text(stringResource(section.title), Modifier.weight(1f))
                            if (isDesktopUi) Box(Modifier.size(36.dp).testTag("wallet_editor_drag_$key")
                                .draggableHandle(enabled = !busy && !attachmentBusy), contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.DragHandle, stringResource(Res.string.desktop_drag_reorder), Modifier.size(20.dp))
                            }
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(MonicaIcons.Action.more, stringResource(Res.string.migration_wallet_more_options)) }
                                MonicaDropdownMenu(menu, { menu = false },
                                    style = MonicaMenuStyle.EDITOR) {
                                    MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_wallet_edit)) }, onClick = { menu = false; editing = key },
                                        leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.edit, null) })
                                    if (index > 0) MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_wallet_move_up)) }, onClick = { menu = false; move(key, keys[index - 1]) },
                                        leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.expandLess, null) })
                                    if (index < keys.lastIndex) MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_wallet_move_down)) }, onClick = { menu = false; move(key, keys[index + 1]) },
                                        leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.expandMore, null) })
                                }
                            }
                        }
                    }
                }
            }
            item("add") {
                FilledTonalButton(
                    onClick = { adding = true },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                ) { Icon(MonicaIcons.Action.add, null); Spacer(Modifier.width(8.dp)); Text(stringResource(Res.string.migration_wallet_password_content_add)) }
            }
        }
        }
        if (desktop) DesktopListScrollbar(list, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
    }
    if (adding) AdaptiveModalPanel(onDismissRequest = { adding = false }) {
        Column(Modifier.padding(if (desktop) 20.dp else 16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(if (desktop) 6.dp else 0.dp)) {
            if (desktop) {
                Text(
                    stringResource(Res.string.migration_wallet_password_content_add),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            sections.filterNot { it.key in available }.forEach { section ->
                if (desktop) {
                    Surface(
                        onClick = { added = added + section.key; editing = section.key; adding = false },
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(section.title), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            Icon(Icons.Default.ChevronRight, null, tint = colors.onSurfaceVariant)
                        }
                    }
                } else {
                    TextButton(onClick = { added = added + section.key; editing = section.key; adding = false }) { Text(stringResource(section.title)) }
                }
            }
            if ("custom" in available) {
                if (desktop) {
                    Surface(
                        onClick = { editing = "custom"; adding = false },
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(Res.string.migration_wallet_custom_field_add), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            Icon(Icons.Default.ChevronRight, null, tint = colors.onSurfaceVariant)
                        }
                    }
                } else {
                    TextButton(onClick = { editing = "custom"; adding = false }) { Text(stringResource(Res.string.migration_wallet_custom_field_add)) }
                }
            }
        }
    }
    editing?.let { key ->
        var faceDraft by remember(key) { mutableStateOf(face) }
        var faceAttachments by remember(key) { mutableStateOf(attachments) }
        val section = sections.firstOrNull { it.key == key }
        val childScroll = rememberScrollState()
        val saveFace = key == "face" && persistFace && !embeddedContent
        fun close() { if (!busy) editing = null }
        fun confirm() {
            if (busy || attachmentBusy) return
            if (key != "face") {
                close()
                return
            }
            if (!saveFace) {
                setFace(faceDraft)
                attachments = faceAttachments
                close()
                return
            }
            val image = faceAttachments.singleOrNull { it.id == faceDraft?.imageAttachmentName }
            val files = (item.attachments + listOfNotNull(image)).distinctBy { it.id }
            val updated = item.withWalletFace(faceDraft, files)
            state.saveSecureItem(updated, closeEditorAfterSave = false, faceOriginal = item) { saved ->
                if (saved) {
                    item = state.secureItems.single { it.id == id }
                    setFace(faceDraft)
                    attachments = (attachments + listOfNotNull(image)).distinctBy { it.id }
                    editing = null
                }
            }
        }
        Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            EditorInteractionGate(busy) {
            Scaffold(
                Modifier.fillMaxSize().then(rememberCurrentPageMotion(key)).onPreviewKeyEvent { event ->
                    if (!desktop || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when {
                        event.key == Key.Escape -> { close(); true }
                        event.key == Key.S && (event.isCtrlPressed || event.isMetaPressed) -> { confirm(); true }
                        else -> false
                    }
                },
                containerColor = if (desktop) colors.surfaceContainerLowest else colors.surface,
                topBar = {
                    Column(Modifier.fillMaxWidth()) {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = if (desktop) colors.surfaceContainerLowest else colors.surface),
                            title = {
                                Text(
                                    stringResource(section?.title ?: Res.string.migration_wallet_card_face_customize),
                                    style = if (desktop) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                                    fontWeight = if (desktop) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                            navigationIcon = { IconButton(onClick = ::close, enabled = !busy) { Icon(MonicaIcons.Navigation.back, stringResource(Res.string.migration_wallet_back)) } },
                            actions = {
                                if (saveFace) {
                                    Button(onClick = ::confirm, enabled = !busy && !attachmentBusy, modifier = Modifier.padding(end = 16.dp)) {
                                        Text(stringResource(Res.string.migration_wallet_save))
                                    }
                                } else IconButton(onClick = ::confirm, enabled = !busy && !attachmentBusy) {
                                    Icon(MonicaIcons.Action.check, stringResource(Res.string.migration_wallet_confirm))
                                }
                            },
                        )
                        if (desktop) HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.24f))
                    }
                },
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding)) {
                    Column(
                        Modifier.fillMaxSize().imePadding().then(if (key == "face") Modifier else Modifier.verticalScroll(childScroll))
                            .padding(horizontal = if (desktop) 24.dp else 12.dp, vertical = if (desktop) 20.dp else 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Column(
                            Modifier.then(if (desktop) Modifier.widthIn(max = if (key == "face") 1120.dp else 720.dp) else Modifier).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            when (key) {
                                "face" -> WalletFaceEditor(ownerId, faceDraft, faceAttachments, state, { faceDraft = it }, { faceAttachments = it },
                                    VaultSecureItem(id, kind.type ?: VaultSecureItemType.BANK_CARD, title.ifBlank { defaultTitle },
                                        bankCard = if (kind.type == VaultSecureItemType.BANK_CARD) bank else null,
                                        document = if (kind.type == VaultSecureItemType.DOCUMENT) doc else null,
                                        billingAddress = if (kind.type == VaultSecureItemType.BILLING_ADDRESS) address else null), attachmentAccess)
                                "billing" -> WalletBillingEditor(bank.billingAddress, state.commonBillingAddress, { bank = bank.copy(billingAddress = it) })
                                "custom" -> NoteCustomFieldEditor(custom, ::setCustom)
                                "notes" -> WalletMigrationInput(WalletMigrationField(Res.string.migration_wallet_notes, notes, { notes = it }), singleLine = false)
                                "photos" -> WalletPhotoPicker(ownerId, attachments, state, kind.type == VaultSecureItemType.BANK_CARD,
                                    doc.documentType, onChange = { attachments = it }, access = attachmentAccess)
                                "attachments" -> {
                                    NoteFileAttachments(attachments.filterNot { it.mimeType.startsWith("image/") },
                                        onExport = attachmentAccess.onExport,
                                        exportableIds = attachmentAccess.exportableIds,
                                        onRemove = { attachmentId -> attachments = attachments.filterNot { it.id == attachmentId } },
                                        onAdd = { scope.launch { attachmentAccess.pick(false)?.let { attachments = attachments + it } } })
                                }
                                else -> section?.fields?.forEach { WalletMigrationInput(it) }
                            }
                        }
                    }
                    if (desktop && key != "face") DesktopContentScrollbar(childScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
            }
            }
        }
    }
}

@Composable
private fun WalletMigrationStorage(state: VaultAppState, category: String?, onCategory: (String?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = { expanded = !expanded },
        shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(20.dp),
        color = if (desktop) colors.surfaceContainerLow else colors.secondaryContainer,
        tonalElevation = if (desktop) 0.dp else 2.dp,
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (desktop) colors.primaryContainer else colors.secondary,
            ) {
                Icon(
                    MonicaIcons.Navigation.authenticator,
                    null,
                    Modifier.size(40.dp).padding(10.dp),
                    tint = if (desktop) colors.onPrimaryContainer else colors.onSecondary,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(Res.string.migration_wallet_storage_location),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (desktop) colors.onSurface else colors.onSecondaryContainer,
                )
                Text(
                    "Monica · " + (state.categoryRecords.firstOrNull { it.id == category }?.name ?: stringResource(Res.string.migration_wallet_filter_uncategorized)),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (desktop) colors.onSurfaceVariant else colors.onSecondaryContainer.copy(alpha = 0.78f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.Default.UnfoldMore, null, tint = if (desktop) colors.onSurfaceVariant else colors.onSecondaryContainer)
            MonicaDropdownMenu(expanded, { expanded = false },
                style = MonicaMenuStyle.CHOICE) {
                MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_wallet_filter_uncategorized)) }, onClick = { onCategory(null); expanded = false }, selected = category == null,
                    leadingIcon = { Icon(MonicaIcons.Action.folder, null) })
                state.categoryRecords.forEach { value -> MonicaDropdownMenuItem(text = { Text(value.name) }, onClick = { onCategory(value.id); expanded = false }, selected = category == value.id,
                    leadingIcon = { Icon(MonicaIcons.Action.folder, null) }) }
            }
        }
    }
}

@Composable
internal fun WalletMigrationInput(field: WalletMigrationField, singleLine: Boolean = true, icon: ImageVector? = null, trailing: (@Composable () -> Unit)? = null, keyboardOptions: KeyboardOptions = KeyboardOptions.Default) {
    var show by remember(field.label) { mutableStateOf(false) }
    TextField(field.value, field.update, Modifier.fillMaxWidth(), placeholder = { Text(stringResource(field.label)) }, label = if (field.value.isNotEmpty()) {{ Text(stringResource(field.label)) }} else null, singleLine = singleLine, minLines = if (singleLine) 1 else 3,
        textStyle = MaterialTheme.typography.bodyMedium,
        keyboardOptions = keyboardOptions,
        leadingIcon = icon?.let { value -> { Icon(value, null) } },
        visualTransformation = if (field.hidden && !show) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = if (field.hidden) {{ IconButton(onClick = { show = !show }) { Icon(if (show) MonicaIcons.Action.visibility else MonicaIcons.Action.visibilityOff, stringResource(if (show) Res.string.migration_wallet_hide else Res.string.migration_wallet_show)) } }} else trailing,
        colors = TextFieldDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent),
        shape = walletInputShape())
}

@Composable
internal fun walletDocumentTypeText(type: VaultDocumentType): String = stringResource(when(type) {
    VaultDocumentType.ID_CARD -> Res.string.migration_wallet_document_type_id_card
    VaultDocumentType.PASSPORT -> Res.string.migration_wallet_document_type_passport
    VaultDocumentType.DRIVER_LICENSE -> Res.string.migration_wallet_document_type_driver_license
    VaultDocumentType.SOCIAL_SECURITY -> Res.string.migration_wallet_document_type_social_security
    VaultDocumentType.OTHER -> Res.string.migration_wallet_document_type_other
})
