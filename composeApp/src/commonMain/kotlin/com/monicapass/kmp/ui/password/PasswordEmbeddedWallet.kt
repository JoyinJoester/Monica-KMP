package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.FullScreenDialog
import com.monicapass.kmp.ui.secondary.*
import kotlinx.serialization.json.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private val embeddedJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

internal fun embeddedPasswordKind(section: PasswordContentSection): EmbeddedWalletContent.Kind? = when (section) {
    PasswordContentSection.PAYMENT -> EmbeddedWalletContent.Kind.BANK_CARD
    PasswordContentSection.DOCUMENT -> EmbeddedWalletContent.Kind.DOCUMENT
    PasswordContentSection.ADDRESS -> EmbeddedWalletContent.Kind.ADDRESS
    PasswordContentSection.NOTES -> EmbeddedWalletContent.Kind.NOTE
    else -> null
}

internal fun readPasswordWallet(fields: List<VaultCustomField>, kind: EmbeddedWalletContent.Kind): EmbeddedWalletContent.ReadResult {
    val candidates = fields.filter { it.title == EmbeddedWalletContent.fieldName(kind) }
    if (candidates.size > 1) return EmbeddedWalletContent.ReadResult.Unavailable(candidates.first().value)
    val read = EmbeddedWalletContent.read(candidates.singleOrNull()?.value)
    return if (read is EmbeddedWalletContent.ReadResult.Available && read.snapshot.kind != kind)
        EmbeddedWalletContent.ReadResult.Unavailable(candidates.single().value) else read
}

internal fun defaultPasswordWallet(draft: PasswordEntryDraft, kind: EmbeddedWalletContent.Kind, title: String): EmbeddedWalletContent.Snapshot {
    val data = when (kind) {
        EmbeddedWalletContent.Kind.BANK_CARD -> embeddedJson.encodeToJsonElement(VaultBankCardData(
            draft.creditCardNumber, draft.creditCardHolder, draft.creditCardExpiry.substringBefore('/', ""),
            draft.creditCardExpiry.substringAfter('/', ""), draft.creditCardCVV)).jsonObject
        EmbeddedWalletContent.Kind.DOCUMENT -> embeddedJson.encodeToJsonElement(VaultDocumentData(VaultDocumentType.ID_CARD, "", "")).jsonObject
        EmbeddedWalletContent.Kind.ADDRESS -> embeddedJson.encodeToJsonElement(VaultBillingAddressData(
            streetAddress = draft.addressLine, city = draft.city, stateProvince = draft.state, postalCode = draft.zipCode,
            country = draft.country, phone = draft.phone, email = draft.email)).jsonObject
        EmbeddedWalletContent.Kind.NOTE -> embeddedJson.encodeToJsonElement(VaultNoteData(draft.notes, isMarkdown = true)).jsonObject
    }
    return EmbeddedWalletContent.create(kind, title, data)
}

internal fun applyPasswordWallet(draft: PasswordEntryDraft, snapshot: EmbeddedWalletContent.Snapshot): PasswordEntryDraft {
    val updated = draft.copy(customFields = EmbeddedWalletContent.put(draft.customFields, snapshot))
    return when (snapshot.kind) {
        EmbeddedWalletContent.Kind.BANK_CARD -> embeddedJson.decodeFromJsonElement<VaultBankCardData>(snapshot.itemData).let {
            updated.copy(creditCardNumber = it.cardNumber, creditCardHolder = it.cardholderName, creditCardCVV = it.cvv,
                creditCardExpiry = listOf(it.expiryMonth, it.expiryYear).filter(String::isNotBlank).joinToString("/"))
        }
        EmbeddedWalletContent.Kind.ADDRESS -> embeddedJson.decodeFromJsonElement<VaultBillingAddressData>(snapshot.itemData).let {
            updated.copy(addressLine = it.streetAddress, city = it.city, state = it.stateProvince, zipCode = it.postalCode,
                country = it.country, email = it.email, phone = it.phone)
        }
        EmbeddedWalletContent.Kind.NOTE -> updated.copy(boundNoteId = null)
        EmbeddedWalletContent.Kind.DOCUMENT -> updated
    }
}

/** Independent encrypted content draft: Save returns to the password; no standalone item write. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PasswordEmbeddedWalletSection(draft: PasswordEntryDraft, kind: EmbeddedWalletContent.Kind, onChange: (PasswordEntryDraft) -> Unit) {
    val read = remember(draft.customFields, kind) { readPasswordWallet(draft.customFields, kind) }
    var editing by remember(kind) { mutableStateOf<EmbeddedWalletContent.Snapshot?>(null) }
    var failed by remember(kind) { mutableStateOf(false) }
    val label = embeddedWalletLabel(kind)
    val editorContext = LocalPasswordEmbeddedEditorContext.current
    if (read is EmbeddedWalletContent.ReadResult.Unavailable) {
        Text(stringResource(Res.string.migration_content_block_preserved), color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        val snapshot = (read as? EmbeddedWalletContent.ReadResult.Available)?.snapshot
        if (kind == EmbeddedWalletContent.Kind.NOTE) {
            Text(stringResource(Res.string.embedded_wallet_copy_note), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { editing = EmbeddedWalletContent.create(kind, "",
                    embeddedJson.encodeToJsonElement(VaultNoteData("", isMarkdown = true)).jsonObject) },
                    enabled = editorContext?.busy != true, modifier = Modifier.testTag("embedded_wallet_edit_NOTE"), shape = RoundedCornerShape(24.dp)) {
                    Icon(MonicaIcons.Action.add, null); Spacer(Modifier.width(8.dp)); Text(stringResource(Res.string.add))
                }
                PasswordEmbeddedCopyAction(kind, Modifier)
            }
            if (snapshot != null) Card(
                onClick = { if (editorContext?.busy != true) editing = snapshot },
                modifier = Modifier.fillMaxWidth().testTag("embedded_wallet_preview_NOTE"),
                shape = if (com.monicapass.kmp.ui.desktop.isDesktopUi) com.monicapass.kmp.ui.desktop.DesktopExpressive.pane else RoundedCornerShape(24.dp),
                border = if (com.monicapass.kmp.ui.desktop.isDesktopUi) com.monicapass.kmp.ui.desktop.desktopCardBorder() else null,
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                colors = CardDefaults.cardColors(containerColor = if (com.monicapass.kmp.ui.desktop.isDesktopUi) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainer),
            ) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(MonicaIcons.Field.notes, null)
                    Column(Modifier.weight(1f)) {
                        Text(snapshot.title.ifBlank { label }, style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(Res.string.embedded_wallet_independent_assets, snapshot.assets.size),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        } else {
        Card(
            onClick = { if (editorContext?.busy != true) editing = snapshot ?: defaultPasswordWallet(draft, kind, label) },
            modifier = Modifier.testTag("embedded_wallet_edit_${kind.name}"),
            shape = if (com.monicapass.kmp.ui.desktop.isDesktopUi) com.monicapass.kmp.ui.desktop.DesktopExpressive.pane else RoundedCornerShape(24.dp),
            border = if (com.monicapass.kmp.ui.desktop.isDesktopUi) com.monicapass.kmp.ui.desktop.desktopCardBorder() else null,
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            colors = CardDefaults.cardColors(containerColor = if (com.monicapass.kmp.ui.desktop.isDesktopUi) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainer),
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(snapshot?.title?.ifBlank { label } ?: label, style = MaterialTheme.typography.titleSmall)
                Text(stringResource(if (snapshot == null) Res.string.add else Res.string.edit), color = MaterialTheme.colorScheme.primary)
            }
        }
        PasswordEmbeddedCopyAction(kind)
        }
    }
    if (failed) Text(stringResource(Res.string.migration_content_block_save_error), color = MaterialTheme.colorScheme.error)
    editing?.let { snapshot ->
        if (editorContext != null) key(snapshot.id) { PasswordEmbeddedWalletEditor(snapshot,
            draft.attachments, draft.customFields.filter { it.title == EmbeddedWalletContent.fieldName(kind) },
            editorContext, onDismiss = { editing = null }) }
        else PasswordEmbeddedWalletDialog(snapshot, onDismiss = { editing = null }, onSave = { saved ->
        runCatching { applyPasswordWallet(draft, saved) }.onSuccess { onChange(it); editing = null; failed = false }.onFailure { failed = true }
    }) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PasswordEmbeddedWalletDialog(snapshot: EmbeddedWalletContent.Snapshot, onDismiss: () -> Unit, onSave: (EmbeddedWalletContent.Snapshot) -> Unit) {
    var title by remember(snapshot.id) { mutableStateOf(snapshot.title) }
    var notes by remember(snapshot.id) { mutableStateOf(snapshot.notes) }
    var data by remember(snapshot.id) { mutableStateOf(snapshot.itemData) }
    val decoded = remember(data, snapshot.kind) { runCatching {
        when (snapshot.kind) {
            EmbeddedWalletContent.Kind.BANK_CARD -> embeddedJson.decodeFromJsonElement<VaultBankCardData>(data)
            EmbeddedWalletContent.Kind.DOCUMENT -> embeddedJson.decodeFromJsonElement<VaultDocumentData>(data)
            EmbeddedWalletContent.Kind.ADDRESS -> embeddedJson.decodeFromJsonElement<VaultBillingAddressData>(data)
            EmbeddedWalletContent.Kind.NOTE -> embeddedJson.decodeFromJsonElement<VaultNoteData>(data)
        }
    } }
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val canvasColor = if (desktop) MaterialTheme.colorScheme.surfaceContainerLowest else MaterialTheme.colorScheme.surface
    FullScreenDialog(onDismissRequest = onDismiss) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = canvasColor,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = canvasColor),
                    title = {
                        Text(
                            embeddedWalletLabel(snapshot.kind),
                            style = if (desktop) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                            fontWeight = if (desktop) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Normal,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) { Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back)) }
                    },
                    actions = { TextButton(enabled = decoded.isSuccess, onClick = { onSave(snapshot.edited(title, notes, data)) }) { Text(stringResource(Res.string.save)) } },
                )
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(), contentAlignment = androidx.compose.ui.Alignment.TopCenter) {
                Column(
                    Modifier.fillMaxHeight()
                        .then(if (desktop) Modifier.widthIn(max = 720.dp) else Modifier)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(if (desktop) 20.dp else 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
            PasswordCredentialField(title, { title = it }, stringResource(Res.string.title))
            when (val value = decoded.getOrNull()) {
                is VaultBankCardData -> {
                    walletBankFields(value) { data = embeddedJson.encodeToJsonElement(it).jsonObject }.values.flatten().forEach { WalletMigrationInput(it) }
                    NoteCustomFieldEditor(value.customFields) { data = embeddedJson.encodeToJsonElement(value.copy(customFields = it)).jsonObject }
                }
                is VaultDocumentData -> {
                    walletDocumentFields(value) { data = embeddedJson.encodeToJsonElement(it).jsonObject }.values.flatten().forEach { WalletMigrationInput(it) }
                    NoteCustomFieldEditor(value.customFields) { data = embeddedJson.encodeToJsonElement(value.copy(customFields = it)).jsonObject }
                }
                is VaultBillingAddressData -> {
                    walletAddressFields(value) { data = embeddedJson.encodeToJsonElement(it).jsonObject }.values.flatten().forEach { WalletMigrationInput(it) }
                    NoteCustomFieldEditor(value.customFields) { data = embeddedJson.encodeToJsonElement(value.copy(customFields = it)).jsonObject }
                }
                is VaultNoteData -> {
                    PasswordCredentialField(value.content, { data = embeddedJson.encodeToJsonElement(value.copy(content = it)).jsonObject }, stringResource(Res.string.notes), minLines = 8)
                    NoteCustomFieldEditor(value.customFields) { data = embeddedJson.encodeToJsonElement(value.copy(customFields = it)).jsonObject }
                }
                else -> Text(stringResource(Res.string.migration_content_block_preserved))
            }
            if (snapshot.kind != EmbeddedWalletContent.Kind.NOTE) PasswordCredentialField(notes, { notes = it }, stringResource(Res.string.notes), minLines = 3)
            snapshot.assets.forEach { asset -> Text(asset.displayName, style = MaterialTheme.typography.bodySmall) }
        }
        }
        }
    }
}

@Composable
internal fun PasswordEmbeddedWalletFieldDetails(fields: List<VaultCustomField>) {
    fields.filter { EmbeddedWalletContent.isMetadata(it.title) }.forEach { field ->
        val read = EmbeddedWalletContent.read(field.value)
        if (read is EmbeddedWalletContent.ReadResult.Available) {
            val snapshot = read.snapshot
            PasswordDetailSurface(snapshot.title.ifBlank { embeddedWalletLabel(snapshot.kind) }) {
                val decoded = runCatching { when (snapshot.kind) {
                    EmbeddedWalletContent.Kind.BANK_CARD -> walletBankFields(embeddedJson.decodeFromJsonElement<VaultBankCardData>(snapshot.itemData)) {}
                    EmbeddedWalletContent.Kind.DOCUMENT -> walletDocumentFields(embeddedJson.decodeFromJsonElement<VaultDocumentData>(snapshot.itemData)) {}
                    EmbeddedWalletContent.Kind.ADDRESS -> walletAddressFields(embeddedJson.decodeFromJsonElement<VaultBillingAddressData>(snapshot.itemData)) {}
                    EmbeddedWalletContent.Kind.NOTE -> emptyMap()
                } }.getOrNull()
                if (snapshot.kind == EmbeddedWalletContent.Kind.NOTE) {
                    (snapshot.itemData["content"] as? JsonPrimitive)?.content?.let { PasswordDetailField(stringResource(Res.string.notes), it, protected = true) }
                } else if (decoded == null) Text(stringResource(Res.string.migration_content_block_preserved))
                decoded?.values?.flatten()?.filter { it.value.isNotBlank() }?.forEach { PasswordDetailField(stringResource(it.label), it.value, protected = it.hidden) }
                if (snapshot.notes.isNotBlank()) PasswordDetailField(stringResource(Res.string.notes), snapshot.notes)
                snapshot.assets.forEach { asset -> Text(asset.displayName, style = MaterialTheme.typography.bodySmall) }
            }
        } else PasswordDetailSurface(stringResource(Res.string.migration_content_block_unavailable)) { Text(stringResource(Res.string.migration_content_block_preserved)) }
    }
}

@Composable
internal fun embeddedWalletLabel(kind: EmbeddedWalletContent.Kind): String = stringResource(when (kind) {
    EmbeddedWalletContent.Kind.BANK_CARD -> Res.string.payment_info
    EmbeddedWalletContent.Kind.DOCUMENT -> Res.string.migration_password_content_document
    EmbeddedWalletContent.Kind.ADDRESS -> Res.string.address_info
    EmbeddedWalletContent.Kind.NOTE -> Res.string.notes
})
