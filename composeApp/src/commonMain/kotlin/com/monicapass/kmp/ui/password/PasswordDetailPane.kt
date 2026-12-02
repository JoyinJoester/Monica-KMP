package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import com.monicapass.kmp.ui.desktop.isDesktopUi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import com.monicapass.kmp.platform.keys.PasswordTemplateCodec
import com.monicapass.kmp.domain.PasswordEntryDraft
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultPasswordOwnership
import com.monicapass.kmp.domain.PasswordSecurityIssue
import com.monicapass.kmp.domain.PasswordSecurityReport
import com.monicapass.kmp.ui.components.ActionStrip
import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import com.monicapass.kmp.ui.attachments.AttachmentPreviewDialog
import com.monicapass.kmp.ui.attachments.AttachmentCarousel
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PasswordDetailPane(
    entry: VaultEntry?,
    onBack: (() -> Unit)?,
    onToggleFavorite: () -> Unit,
    onEdit: () -> Unit,
    onToggleArchive: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    securityReport: PasswordSecurityReport? = null,
    showSecurityAnalysis: Boolean = true,
    separateUsernameAccountEnabled: Boolean = false,
    projectEntries: List<VaultEntry> = emptyList(),
    relatedEntries: List<VaultEntry> = emptyList(),
    availableNotes: List<VaultSecureItem> = emptyList(),
    onClearPasswordHistory: () -> Unit = {},
    onDeletePasswordHistory: (String) -> Unit = {},
    onOpenRelatedEntry: (String) -> Unit = {},
    onOpenNote: (String) -> Unit = {},
    onBindNote: (String?) -> Unit = {},
    onExportContentText: (suspend (String, String) -> Unit)? = null,
    embeddedWalletState: com.monicapass.kmp.presentation.VaultAppState? = null,
    detailScope: PasswordDetailScope? = null,
) {
    var showDeleteConfirmation by remember(entry?.id) { mutableStateOf(false) }
    var showArchiveConfirmation by remember(entry?.id) { mutableStateOf(false) }

    if (entry == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(Res.string.kmp_ui_select_a_password_item),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val contentScope = detailScope ?: resolvePasswordDetailScope(entry, projectEntries.ifEmpty { listOf(entry) })
    val contentOwner = contentScope.contentOwner
    val categoryLabel = embeddedWalletState?.categoryRecords?.firstOrNull { it.id == contentOwner.categoryId }?.name
        ?: contentOwner.category.takeUnless { it.isBlank() || it == "未分类" && contentOwner.categoryId == null }
        ?: stringResource(Res.string.password_list_quick_filter_uncategorized)
    val detailGeneration = embeddedWalletState?.passwordDetailGeneration
    val attachmentAccess = remember(contentScope, embeddedWalletState, detailGeneration) { embeddedWalletState?.createPasswordAttachmentDetailAccess(contentOwner, contentScope) }
    DisposableEffect(attachmentAccess) { onDispose { attachmentAccess?.close() } }
    var previewAttachment by remember(contentScope, detailGeneration) { mutableStateOf<VaultAttachment?>(null) }
    previewAttachment?.takeIf { attachmentAccess?.isCurrent == true && it in contentOwner.attachments }?.let { attachment ->
        AttachmentPreviewDialog(attachment, contentOwner.id, unlocked = embeddedWalletState?.isUnlocked == true,
            read = { attachmentAccess?.read(attachment.id) }, isCurrent = { attachmentAccess?.isCurrent == true },
            onSave = { attachmentAccess?.export(attachment.id) }, onDismiss = { previewAttachment = null })
    }
    val hasAliasMeta = contentOwner.customFields.any {
        it.title == VaultCustomField.USERNAME_ALIAS_META_FIELD_TITLE &&
            it.value == VaultCustomField.USERNAME_ALIAS_META_VALUE
    }
    val separatedUsername = contentOwner.customFields.firstOrNull {
        it.title == VaultCustomField.USERNAME_ALIAS_FIELD_TITLE || (hasAliasMeta && it.title == "用户名")
    }?.value.orEmpty()
    val displayCustomFields = editablePasswordCustomFields(contentOwner.customFields)
        .filterNot {
            it.title == VaultCustomField.USERNAME_ALIAS_META_FIELD_TITLE ||
                it.title == VaultCustomField.MANUAL_STACK_GROUP_FIELD_TITLE ||
                it.title == VaultCustomField.NO_STACK_FIELD_TITLE
        }
        .filterNot {
            separateUsernameAccountEnabled &&
                (it.title == VaultCustomField.USERNAME_ALIAS_FIELD_TITLE || (hasAliasMeta && it.title == "用户名"))
        }
        .map { field ->
            if (!separateUsernameAccountEnabled && field.title == VaultCustomField.USERNAME_ALIAS_FIELD_TITLE) {
                field.copy(title = stringResource(Res.string.migration_wallet_username))
            } else {
                field
            }
        }
    val securityIssues = securityReport?.findings?.firstOrNull { it.entryId == entry.id }?.issues.orEmpty()
    val barcodeDetail = contentOwner.loginType.equals(VaultEntry.LOGIN_TYPE_BARCODE, ignoreCase = true)
    val templateDetail = PasswordTemplateCodec.type(PasswordEntryDraft.fromEntry(contentOwner)) in setOf("API_KEY", "GPG_KEY", "SSH_KEY", "WIFI")
    val contentPlan = remember(contentScope, barcodeDetail, templateDetail) {
        passwordDetailContentPlan(contentOwner, contentScope.projectEntries, includeCredentials = !barcodeDetail && !templateDetail)
    }

    androidx.compose.runtime.key(contentScope, detailGeneration) {
    CompositionLocalProvider(LocalPasswordContentFiles provides PasswordContentFiles(exportText = onExportContentText)) {
    val editAction = if (contentScope.ownerResolved) ActionStripItem(
        icon = MonicaIcons.Action.edit,
        contentDescription = stringResource(Res.string.edit),
        onClick = onEdit,
    ) else null
    val detailActions = listOfNotNull(
        ActionStripItem(
            icon = if (entry.isFavorite) {
                MonicaIcons.Action.favorite
            } else {
                MonicaIcons.Action.favoriteBorder
            },
            contentDescription = stringResource(if (entry.isFavorite) Res.string.remove_from_favorites else Res.string.add_to_favorites),
            onClick = onToggleFavorite,
            tint = if (entry.isFavorite) MaterialTheme.colorScheme.primary else null,
        ),
        editAction,
        ActionStripItem(
            icon = if (entry.isArchived) {
                MonicaIcons.Action.unarchive
            } else {
                MonicaIcons.Action.archive
            },
            contentDescription = if (entry.isArchived) stringResource(Res.string.unarchive_action) else stringResource(Res.string.archive_page_title),
            onClick = { if (entry.isArchived) onToggleArchive() else showArchiveConfirmation = true },
        ),
        ActionStripItem(
            icon = MonicaIcons.Action.delete,
            contentDescription = stringResource(Res.string.delete),
            onClick = { showDeleteConfirmation = true },
            tint = MaterialTheme.colorScheme.error,
        ),
    )
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            if (!isDesktopUi || onBack != null) TopAppBar(
                title = {
                    Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(MonicaIcons.Navigation.back, contentDescription = stringResource(Res.string.back))
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        bottomBar = { if (isDesktopUi) PasswordDetailToolbar(detailActions, editAction) },
        floatingActionButton = {
            if (!isDesktopUi) ActionStrip(
                actions = detailActions,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).testTag("password_detail_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = if (isDesktopUi) 16.dp else 104.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item("header") {
                HeaderSection(contentOwner, categoryLabel, showTitle = !isDesktopUi || onBack == null)
            }
            item("credentials") {
                Box(Modifier.fillMaxWidth().testTag("password_detail_primary_credential")) {
                    if (barcodeDetail) PasswordBarcodeDetail(contentOwner)
                    else if (templateDetail) PasswordTemplateDetail(contentOwner)
                    else if (contentPlan.unreadableCredentialRows.isNotEmpty()) {
                        PasswordUnreadableProjectCredentials(contentPlan.unreadableCredentialRows)
                    } else contentPlan.primaryGroup?.let { group ->
                        PasswordProjectCredentialDetail(group, separateUsernameAccountEnabled, separatedUsername)
                    }
                }
            }
            if (showSecurityAnalysis && securityIssues.isNotEmpty()) {
                item("security-analysis") {
                    DetailCard(
                        icon = MonicaIcons.Field.security,
                        title = stringResource(Res.string.security_analysis),
                        value = securityIssues.map { issue ->
                            when (issue) {
                                PasswordSecurityIssue.WEAK -> stringResource(Res.string.kmp_ui_password_is_weak)
                                PasswordSecurityIssue.REUSED -> stringResource(Res.string.kmp_ui_password_reused)
                                PasswordSecurityIssue.STALE -> stringResource(Res.string.kmp_security_stale)
                                PasswordSecurityIssue.INSECURE_WEBSITE -> stringResource(Res.string.kmp_ui_contains_an_unsafe_website)
                            }
                        }.joinToString(" · "),
                    )
                }
            }
            if (!contentScope.ownerResolved) item("unresolved-content-owner") {
                Text(stringResource(Res.string.migration_content_block_preserved), Modifier.testTag("password_content_owner_unresolved"))
            }
            if (contentOwner.allWebsites.isNotEmpty()) {
                item("website") { PasswordWebsiteSection(contentOwner.allWebsites) }
            }
            if (contentOwner.linkedApps.isNotEmpty() || contentOwner.ssoRefEntryId != null) {
                item("relationships") { PasswordRelationshipsSection(contentOwner, relatedEntries, onOpenRelatedEntry) }
            }
            contentPlan.tokens.forEach { token ->
                val group = contentPlan.additionalGroups[token]
                val stored = contentPlan.blocks[token]
                when {
                    group != null -> item(token) {
                        Box(Modifier.fillMaxWidth().testTag("password_detail_section_$token")) {
                            PasswordProjectCredentialDetail(group, separateUsernameAccountEnabled, separatedUsername)
                        }
                    }
                    stored != null -> item(token) {
                        Box(Modifier.fillMaxWidth().testTag("password_detail_section_$token")) {
                            PasswordContentBlockDetail(stored, contentOwner)
                        }
                    }
                    token == contentPlan.firstWalletToken -> item("embedded-wallet") {
                        Box(Modifier.fillMaxWidth().testTag("password_detail_section_$token")) {
                            PasswordEmbeddedWalletDetails(contentOwner, embeddedWalletState, contentScope)
                        }
                    }
                    token == "AUTHENTICATOR" && contentOwner.authenticatorKey.isNotBlank() -> item("authenticator") {
                        Box(Modifier.fillMaxWidth().testTag("password_detail_section_$token")) {
                            PasswordDetailSurface { PasswordDetailField(stringResource(Res.string.authenticator_key_optional), contentOwner.authenticatorKey, protected = true) }
                        }
                    }
                    token == "CUSTOM_FIELDS" && displayCustomFields.isNotEmpty() -> item("custom-fields") {
                        Column(Modifier.fillMaxWidth().testTag("password_detail_section_$token"), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            displayCustomFields.forEach { field ->
                                androidx.compose.runtime.key(field.id) {
                                    PasswordDetailSurface { PasswordDetailField(field.title, field.value, protected = field.isProtected) }
                                }
                            }
                        }
                    }
                    token == "ATTACHMENTS" -> item("attachments") {
                        Box(Modifier.fillMaxWidth().testTag("password_detail_section_$token")) {
                            AttachmentCarousel(contentOwner.attachments.filterNot { it.isDeleted || it.id in passwordEmbeddedPreviewAssetIds(contentOwner) },
                                ownerKey = attachmentAccess ?: contentScope, unlocked = embeddedWalletState?.isUnlocked == true,
                                readThumbnail = { attachmentAccess?.read(it.id) }, isCurrent = { attachmentAccess?.isCurrent == true },
                                onOpen = { previewAttachment = it })
                        }
                    }
                    token == "NOTES" -> item("notes-content") {
                        Column(Modifier.fillMaxWidth().testTag("password_detail_section_$token"), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            if (hasPasswordWalletSection(contentOwner, EmbeddedWalletContent.Kind.NOTE)) {
                                Box(Modifier.fillMaxWidth().testTag("password_detail_embedded_note")) {
                                    PasswordEmbeddedNoteDetails(contentOwner, embeddedWalletState, contentScope)
                                }
                            }
                            Box(Modifier.fillMaxWidth().testTag("password_detail_bound_note")) {
                                PasswordBoundNoteSection(contentOwner.boundNoteId, availableNotes, onOpenNote,
                                    { if (contentScope.ownerResolved) onBindNote(it) }, canBind = contentScope.ownerResolved)
                            }
                            if (contentOwner.notes.isNotBlank()) {
                                Box(Modifier.fillMaxWidth().testTag("password_detail_short_note")) {
                                    PasswordDetailSurface { PasswordDetailField(stringResource(Res.string.notes), contentOwner.notes) }
                                }
                            }
                        }
                    }
                }
            }
            if (contentOwner.loginType != VaultEntry.LOGIN_TYPE_PASSWORD ||
                contentOwner.appPackageName.isNotBlank() || contentOwner.appName.isNotBlank()
            ) {
                item("login-metadata") {
                    DetailCard(
                        icon = MonicaIcons.Field.security,
                        title = stringResource(Res.string.login_type_label),
                        value = listOf(
                            contentOwner.loginType,
                            contentOwner.ssoProvider,
                            contentOwner.appName,
                            contentOwner.appPackageName,
                        ).filter(String::isNotBlank).joinToString(" · "),
                    )
                }
            }
            if (contentOwner.email.isNotBlank() || contentOwner.phone.isNotBlank()) {
                item("personal") {
                    DetailCard(
                        icon = MonicaIcons.Field.account,
                        title = stringResource(Res.string.personal_info),
                        value = listOf(contentOwner.email, contentOwner.phone)
                            .filter(String::isNotBlank)
                            .joinToString("\n"),
                    )
                }
            }
            if (!(embeddedWalletState != null && hasPasswordWalletSection(contentOwner, EmbeddedWalletContent.Kind.ADDRESS)) && listOf(contentOwner.addressLine, contentOwner.city, contentOwner.state, contentOwner.zipCode, contentOwner.country)
                    .any(String::isNotBlank)
            ) {
                item("address") {
                    DetailCard(
                        icon = MonicaIcons.Field.notes,
                        title = stringResource(Res.string.field_address),
                        value = listOf(
                            contentOwner.addressLine,
                            contentOwner.city,
                            contentOwner.state,
                            contentOwner.zipCode,
                            contentOwner.country,
                        ).filter(String::isNotBlank).joinToString(" · "),
                    )
                }
            }
            if (!(embeddedWalletState != null && hasPasswordWalletSection(contentOwner, EmbeddedWalletContent.Kind.BANK_CARD)) && listOf(contentOwner.creditCardNumber, contentOwner.creditCardHolder, contentOwner.creditCardExpiry, contentOwner.creditCardCVV).any(String::isNotBlank)) {
                item("payment") {
                    PasswordDetailSurface(stringResource(Res.string.payment_info)) {
                        if (contentOwner.creditCardHolder.isNotBlank()) PasswordDetailField(stringResource(Res.string.card_holder), contentOwner.creditCardHolder)
                        if (contentOwner.creditCardNumber.isNotBlank()) PasswordDetailField(stringResource(Res.string.card_number), contentOwner.creditCardNumber, protected = true)
                        if (contentOwner.creditCardExpiry.isNotBlank()) PasswordDetailField(stringResource(Res.string.expiry_date), contentOwner.creditCardExpiry)
                        if (contentOwner.creditCardCVV.isNotBlank()) PasswordDetailField(stringResource(Res.string.cvv), contentOwner.creditCardCVV, protected = true)
                    }
                }
            }
            if (entry.passwordHistory.isNotEmpty()) {
                item("history") {
                    PasswordHistorySection(entry.passwordHistory, onDeletePasswordHistory, onClearPasswordHistory)
                }
            }
            item("source") {
                DetailCard(
                    icon = MonicaIcons.Field.source,
                    title = stringResource(Res.string.migration_notes_storage_location),
                    value = "${ownershipLabel(contentOwner.resolveOwnership())} · $categoryLabel" + "\n" +
                        stringResource(Res.string.migration_password_created, passwordTimestampLabel(contentOwner.createdAtEpochMillis)) + "\n" +
                        stringResource(Res.string.migration_password_modified, passwordTimestampLabel(contentOwner.updatedAtEpochMillis)),
                )
            }
        }
    }

    if (showArchiveConfirmation) {
        AlertDialog(
            onDismissRequest = { showArchiveConfirmation = false },
            title = { Text(stringResource(Res.string.archive_password_confirmation_title)) },
            text = { Text(stringResource(Res.string.archive_password_confirmation_message)) },
            confirmButton = { TextButton(onClick = { showArchiveConfirmation = false; onToggleArchive() }) {
                Text(stringResource(Res.string.archive_page_title))
            } },
            dismissButton = { TextButton(onClick = { showArchiveConfirmation = false }) { Text(stringResource(Res.string.cancel)) } },
        )
    }

    if (showDeleteConfirmation) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmation = false },
            title = { Text(stringResource(Res.string.kmp_move_to_trash)) },
            text = { Text(stringResource(Res.string.kmp_ui_move_value_to_the_trash, entry.title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirmation = false
                        onDelete()
                    },
                ) {
                    Text(stringResource(Res.string.kmp_move_to_trash), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmation = false }) {
                    Text(stringResource(Res.string.cancel))
                }
            },
        )
    }
    }
    }
}

@Composable
private fun ownershipLabel(ownership: VaultPasswordOwnership): String = when (ownership) {
    VaultPasswordOwnership.MonicaLocal -> "Monica"
    is VaultPasswordOwnership.KeePass -> "KeePass"
    is VaultPasswordOwnership.Mdbx -> "MDBX"
    is VaultPasswordOwnership.Bitwarden -> "Bitwarden"
    is VaultPasswordOwnership.Conflict -> stringResource(Res.string.kmp_ui_ownership_conflict)
}

@Composable
private fun PasswordDetailToolbar(actions: List<ActionStripItem>, edit: ActionStripItem?) {
    Column(Modifier.fillMaxWidth().testTag("password-detail-toolbar")) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .6f))
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
            val labeledEdit = edit != null && maxWidth >= 320.dp &&
                androidx.compose.ui.platform.LocalDensity.current.fontScale <= 1.3f
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                actions.forEach { action ->
                    if (action != edit || !labeledEdit) IconButton(onClick = action.onClick) {
                        Icon(action.icon, action.contentDescription, Modifier.size(20.dp),
                            tint = action.tint ?: MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (labeledEdit && edit != null) {
                    Spacer(Modifier.weight(1f))
                    FilledTonalButton(onClick = edit.onClick) {
                        Icon(edit.icon, edit.contentDescription, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(edit.contentDescription)
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderSection(entry: VaultEntry, categoryLabel: String, showTitle: Boolean) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (showTitle) Text(
            text = entry.title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = buildString {
                append(categoryLabel)
                if (entry.hasAuthenticator) append(" · 2FA")
                if (entry.isArchived) append(stringResource(Res.string.kmp_ui_archived))
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DetailCard(
    icon: ImageVector,
    title: String,
    value: String,
    copyValue: String? = null,
    trailingIcon: ImageVector? = null,
    trailingDescription: String? = null,
    onTrailingClick: (() -> Unit)? = null,
) {
    val clipboard = LocalSensitiveClipboard.current
    val clipboardScope = rememberCoroutineScope()

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = value,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (copyValue != null) {
                    IconButton(
                        onClick = {
                            clipboardScope.launch {
                                clipboard.copySensitive(copyValue)
                            }
                        },
                    ) {
                        Icon(MonicaIcons.Action.copy, contentDescription = stringResource(Res.string.copy))
                    }
                }
                if (trailingIcon != null && onTrailingClick != null) {
                    IconButton(onClick = onTrailingClick) {
                        Icon(trailingIcon, contentDescription = trailingDescription)
                    }
                }
            }
        }
    }
}
