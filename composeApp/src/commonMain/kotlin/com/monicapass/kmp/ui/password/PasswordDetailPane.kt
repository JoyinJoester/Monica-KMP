package com.monicapass.kmp.ui.password

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.ui.draw.clip
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.DesktopMetaPill
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.desktopHairlineColor
import com.monicapass.kmp.ui.desktop.desktopHeroContainer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import com.monicapass.kmp.ui.components.DesktopDetailActionBar
import com.monicapass.kmp.ui.components.DesktopEmptyDetailPane
import com.monicapass.kmp.ui.components.categoryDisplayName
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
import androidx.compose.runtime.LaunchedEffect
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
import com.monicapass.kmp.domain.analyzePasswordSecurity
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.components.ActionStrip
import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import com.monicapass.kmp.ui.attachments.AttachmentPreviewDialog
import com.monicapass.kmp.ui.attachments.AttachmentCarousel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun rememberPasswordDetailSecurityIssues(state: VaultAppState, entryId: String): Set<PasswordSecurityIssue> {
    val entries = state.entries
    val session = state.desktopSessionVersion
    // Reset before reading the next vault snapshot. The selected row is never a job input.
    var byEntryId by remember(state, entries, session) { mutableStateOf(emptyMap<String, Set<PasswordSecurityIssue>>()) }
    LaunchedEffect(state, entries, session) {
        while (true) {
            val now = state.currentEpochMillis()
            byEntryId = withContext(Dispatchers.Default) {
                analyzePasswordSecurity(entries, now).findings.associate { it.entryId to it.issues }
            }
            delay(60_000)
        }
    }
    return byEntryId[entryId].orEmpty()
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun PasswordDetailPane(
    entry: VaultEntry?,
    onBack: (() -> Unit)?,
    onToggleFavorite: () -> Unit,
    onEdit: () -> Unit,
    onToggleArchive: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    securityIssues: Set<PasswordSecurityIssue> = emptySet(),
    separateUsernameAccountEnabled: Boolean = false,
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
        DesktopEmptyDetailPane(
            icon = MonicaIcons.Navigation.passwords,
            title = stringResource(Res.string.kmp_ui_select_a_password_item),
            modifier = modifier.fillMaxSize(),
        )
        return
    }
    val contentScope = detailScope ?: resolvePasswordDetailScope(entry, listOf(entry))
    val contentOwner = contentScope.contentOwner
    val categoryLabel = contentOwner.categoryDisplayName(embeddedWalletState?.categoryRecords.orEmpty())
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
        containerColor = if (isDesktopUi) MaterialTheme.colorScheme.surfaceContainerLowest else MaterialTheme.colorScheme.surface,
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
                    containerColor = if (isDesktopUi) MaterialTheme.colorScheme.surfaceContainerLowest else MaterialTheme.colorScheme.surface,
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
        val detailListState = rememberLazyListState()
        val desktop = isDesktopUi
        val railModifier = if (desktop) Modifier.widthIn(max = DesktopExpressive.maxDetailWidth).fillMaxWidth() else Modifier.fillMaxWidth()
        Box(Modifier.fillMaxSize().padding(padding)) {
        LazyColumn(
            state = detailListState,
            modifier = Modifier.fillMaxSize().testTag("password_detail_list"),
            horizontalAlignment = if (desktop) Alignment.CenterHorizontally else Alignment.Start,
            contentPadding = PaddingValues(
                start = if (desktop) 28.dp else 16.dp,
                end = if (desktop) 34.dp else 16.dp,
                top = if (desktop) 22.dp else 8.dp,
                bottom = if (desktop) 32.dp else 104.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(if (desktop) 14.dp else 16.dp),
        ) {
            item("header") {
                Box(railModifier) {
                    HeaderSection(
                        entry = contentOwner,
                        categoryLabel = categoryLabel,
                        sourceLabel = ownershipLabel(contentOwner.resolveOwnership()),
                        showTitle = !desktop || onBack == null,
                        customization = embeddedWalletState?.uiCustomizationPreferences ?: com.monicapass.kmp.domain.UiCustomizationPreferences(),
                    )
                }
            }
            item("credentials") {
                Box(railModifier.testTag("password_detail_primary_credential")) {
                    if (barcodeDetail) PasswordBarcodeDetail(contentOwner)
                    else if (templateDetail) PasswordTemplateDetail(contentOwner)
                    else if (contentPlan.unreadableCredentialRows.isNotEmpty()) {
                        PasswordUnreadableProjectCredentials(contentPlan.unreadableCredentialRows)
                    } else contentPlan.primaryGroup?.let { group ->
                        PasswordProjectCredentialDetail(group, separateUsernameAccountEnabled, separatedUsername)
                    }
                }
            }
            if (securityIssues.isNotEmpty()) {
                item("security-analysis") {
                    val issueLabels = securityIssues.map { issue ->
                        when (issue) {
                            PasswordSecurityIssue.WEAK -> stringResource(Res.string.kmp_ui_password_is_weak)
                            PasswordSecurityIssue.REUSED -> stringResource(Res.string.kmp_ui_password_reused)
                            PasswordSecurityIssue.STALE -> stringResource(Res.string.kmp_security_stale)
                            PasswordSecurityIssue.INSECURE_WEBSITE -> stringResource(Res.string.kmp_ui_contains_an_unsafe_website)
                        }
                    }
                    Box(railModifier) {
                        if (desktop) {
                            PasswordSecurityIssuesCard(issueLabels)
                        } else {
                            DetailCard(
                                icon = MonicaIcons.Field.security,
                                title = stringResource(Res.string.security_analysis),
                                value = issueLabels.joinToString(" · "),
                                warning = true,
                            )
                        }
                    }
                }
            }
            if (!contentScope.ownerResolved) item("unresolved-content-owner") {
                Box(railModifier) {
                    Text(stringResource(Res.string.migration_content_block_preserved), Modifier.testTag("password_content_owner_unresolved"))
                }
            }
            if (contentOwner.allWebsites.isNotEmpty()) {
                item("website") { Box(railModifier) { PasswordWebsiteSection(contentOwner.allWebsites) } }
            }
            if (contentOwner.linkedApps.isNotEmpty() || contentOwner.ssoRefEntryId != null) {
                item("relationships") { Box(railModifier) { PasswordRelationshipsSection(contentOwner, relatedEntries, onOpenRelatedEntry) } }
            }
            contentPlan.tokens.forEach { token ->
                val group = contentPlan.additionalGroups[token]
                val stored = contentPlan.blocks[token]
                when {
                    group != null -> item(token) {
                        Box(railModifier.testTag("password_detail_section_$token")) {
                            PasswordProjectCredentialDetail(group, separateUsernameAccountEnabled, separatedUsername)
                        }
                    }
                    stored != null -> item(token) {
                        Box(railModifier.testTag("password_detail_section_$token")) {
                            PasswordContentBlockDetail(stored, contentOwner)
                        }
                    }
                    token == contentPlan.firstWalletToken -> item("embedded-wallet") {
                        Box(railModifier.testTag("password_detail_section_$token")) {
                            PasswordEmbeddedWalletDetails(contentOwner, embeddedWalletState, contentScope)
                        }
                    }
                    token == "AUTHENTICATOR" && contentOwner.authenticatorKey.isNotBlank() -> item("authenticator") {
                        Box(railModifier.testTag("password_detail_section_$token")) {
                            PasswordDetailSurface { PasswordDetailField(stringResource(Res.string.authenticator_key_optional), contentOwner.authenticatorKey, protected = true) }
                        }
                    }
                    token == "CUSTOM_FIELDS" && displayCustomFields.isNotEmpty() -> item("custom-fields") {
                        Column(railModifier.testTag("password_detail_section_$token"), verticalArrangement = Arrangement.spacedBy(if (desktop) 12.dp else 16.dp)) {
                            displayCustomFields.forEach { field ->
                                androidx.compose.runtime.key(field.id) {
                                    PasswordDetailSurface { PasswordDetailField(field.title, field.value, protected = field.isProtected) }
                                }
                            }
                        }
                    }
                    token == "ATTACHMENTS" -> item("attachments") {
                        Box(railModifier.testTag("password_detail_section_$token")) {
                            AttachmentCarousel(contentOwner.attachments.filterNot { it.isDeleted || it.id in passwordEmbeddedPreviewAssetIds(contentOwner) },
                                ownerKey = attachmentAccess ?: contentScope, unlocked = embeddedWalletState?.isUnlocked == true,
                                readThumbnail = { attachmentAccess?.read(it.id) }, isCurrent = { attachmentAccess?.isCurrent == true },
                                onOpen = { previewAttachment = it })
                        }
                    }
                    token == "NOTES" -> item("notes-content") {
                        Column(railModifier.testTag("password_detail_section_$token"), verticalArrangement = Arrangement.spacedBy(if (desktop) 12.dp else 16.dp)) {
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
                    Box(railModifier) {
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
            }
            if (contentOwner.email.isNotBlank() || contentOwner.phone.isNotBlank()) {
                item("personal") {
                    Box(railModifier) {
                        DetailCard(
                            icon = MonicaIcons.Field.account,
                            title = stringResource(Res.string.personal_info),
                            value = listOf(contentOwner.email, contentOwner.phone)
                                .filter(String::isNotBlank)
                                .joinToString("\n"),
                        )
                    }
                }
            }
            if (!(embeddedWalletState != null && hasPasswordWalletSection(contentOwner, EmbeddedWalletContent.Kind.ADDRESS)) && listOf(contentOwner.addressLine, contentOwner.city, contentOwner.state, contentOwner.zipCode, contentOwner.country)
                    .any(String::isNotBlank)
            ) {
                item("address") {
                    Box(railModifier) {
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
            }
            if (!(embeddedWalletState != null && hasPasswordWalletSection(contentOwner, EmbeddedWalletContent.Kind.BANK_CARD)) && listOf(contentOwner.creditCardNumber, contentOwner.creditCardHolder, contentOwner.creditCardExpiry, contentOwner.creditCardCVV).any(String::isNotBlank)) {
                item("payment") {
                    Box(railModifier) {
                        PasswordDetailSurface(stringResource(Res.string.payment_info)) {
                            if (contentOwner.creditCardHolder.isNotBlank()) PasswordDetailField(stringResource(Res.string.card_holder), contentOwner.creditCardHolder)
                            if (contentOwner.creditCardNumber.isNotBlank()) PasswordDetailField(stringResource(Res.string.card_number), contentOwner.creditCardNumber, protected = true)
                            if (contentOwner.creditCardExpiry.isNotBlank()) PasswordDetailField(stringResource(Res.string.expiry_date), contentOwner.creditCardExpiry)
                            if (contentOwner.creditCardCVV.isNotBlank()) PasswordDetailField(stringResource(Res.string.cvv), contentOwner.creditCardCVV, protected = true)
                        }
                    }
                }
            }
            if (entry.passwordHistory.isNotEmpty()) {
                item("history") {
                    Box(railModifier) {
                        PasswordHistorySection(entry.passwordHistory, onDeletePasswordHistory, onClearPasswordHistory)
                    }
                }
            }
            item("source") {
                val sourceLabel = ownershipLabel(contentOwner.resolveOwnership())
                val createdLabel = stringResource(Res.string.migration_password_created, passwordTimestampLabel(contentOwner.createdAtEpochMillis))
                val modifiedLabel = stringResource(Res.string.migration_password_modified, passwordTimestampLabel(contentOwner.updatedAtEpochMillis))
                Box(railModifier) {
                    if (desktop) {
                        PasswordStorageMetadataCard(
                            sourceLabel = sourceLabel,
                            createdLabel = createdLabel,
                            modifiedLabel = modifiedLabel,
                        )
                    } else {
                        DetailCard(
                            icon = MonicaIcons.Field.source,
                            title = stringResource(Res.string.migration_notes_storage_location),
                            value = "$sourceLabel · $categoryLabel\n$createdLabel\n$modifiedLabel",
                        )
                    }
                }
            }
        }
        DesktopListScrollbar(detailListState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }

    if (showArchiveConfirmation) {
        AlertDialog(
            onDismissRequest = { showArchiveConfirmation = false },
            shape = DesktopExpressive.dialog,
            icon = if (isDesktopUi) ({ Icon(MonicaIcons.Action.archive, null, tint = MaterialTheme.colorScheme.primary) }) else null,
            title = { Text(stringResource(Res.string.archive_password_confirmation_title)) },
            text = { Text(stringResource(Res.string.archive_password_confirmation_message)) },
            confirmButton = {
                if (isDesktopUi) {
                    Button(
                        onClick = { showArchiveConfirmation = false; onToggleArchive() },
                        shapes = ButtonDefaults.shapes(),
                    ) { Text(stringResource(Res.string.archive_page_title)) }
                } else {
                    TextButton(onClick = { showArchiveConfirmation = false; onToggleArchive() }) {
                        Text(stringResource(Res.string.archive_page_title))
                    }
                }
            },
            dismissButton = { TextButton(onClick = { showArchiveConfirmation = false }) { Text(stringResource(Res.string.cancel)) } },
        )
    }

    if (showDeleteConfirmation) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmation = false },
            shape = DesktopExpressive.dialog,
            icon = if (isDesktopUi) ({ Icon(MonicaIcons.Action.delete, null, tint = MaterialTheme.colorScheme.error) }) else null,
            title = { Text(stringResource(Res.string.kmp_move_to_trash)) },
            text = { Text(stringResource(Res.string.kmp_ui_move_value_to_the_trash, entry.title)) },
            confirmButton = {
                if (isDesktopUi) {
                    Button(
                        onClick = {
                            showDeleteConfirmation = false
                            onDelete()
                        },
                        shapes = ButtonDefaults.shapes(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                    ) { Text(stringResource(Res.string.kmp_move_to_trash)) }
                } else {
                    TextButton(
                        onClick = {
                            showDeleteConfirmation = false
                            onDelete()
                        },
                    ) {
                        Text(stringResource(Res.string.kmp_move_to_trash), color = MaterialTheme.colorScheme.error)
                    }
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
    DesktopDetailActionBar(
        actions = actions,
        primaryAction = edit,
        modifier = Modifier.testTag("password-detail-toolbar"),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeaderSection(
    entry: VaultEntry,
    categoryLabel: String,
    sourceLabel: String = "",
    showTitle: Boolean,
    customization: com.monicapass.kmp.domain.UiCustomizationPreferences = com.monicapass.kmp.domain.UiCustomizationPreferences(),
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth()
            .then(if (isDesktopUi && showTitle) Modifier.desktopHeroContainer().padding(20.dp) else Modifier.padding(vertical = 8.dp)),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isDesktopUi && showTitle) {
            Surface(
                modifier = Modifier.size(56.dp),
                shape = DesktopExpressive.badge,
                color = colors.primaryContainer,
                contentColor = colors.onPrimaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    com.monicapass.kmp.ui.icons.EntryIconContent(
                        entry.customIconType,
                        entry.customIconValue,
                        entry.allWebsites.firstOrNull().orEmpty(),
                        entry.title,
                        entry.appPackageName,
                        defaultIcon = when (entry.customIconType) {
                            VaultEntry.ICON_TYPE_FAVICON -> MonicaIcons.Field.website
                            VaultEntry.ICON_TYPE_UPLOADED -> MonicaIcons.Action.image
                            VaultEntry.ICON_TYPE_SIMPLE -> MonicaIcons.Navigation.passwords
                            else -> MonicaIcons.Field.key
                        },
                        size = 28.dp,
                        initialWhenUnmatched = customization.unmatchedIconHandlingStrategy == com.monicapass.kmp.domain.UiCustomizationPreferences.UNMATCHED_INITIAL,
                    )
                }
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (showTitle) Text(
                text = entry.title,
                color = colors.onSurface,
                style = if (isDesktopUi) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (isDesktopUi && sourceLabel.isNotBlank()) {
                    HeaderBadge(sourceLabel, colors.primaryContainer.copy(alpha = 0.72f), colors.onPrimaryContainer)
                }
                HeaderBadge(categoryLabel, colors.surfaceContainerHigh, colors.onSurfaceVariant)
                if (entry.hasAuthenticator) HeaderBadge("2FA", colors.secondaryContainer, colors.onSecondaryContainer)
                if (entry.isArchived) HeaderBadge(stringResource(Res.string.kmp_ui_archived).trim(' ', '·'), colors.tertiaryContainer, colors.onTertiaryContainer)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PasswordSecurityIssuesCard(issues: List<String>) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = DesktopExpressive.pane,
        border = BorderStroke(1.dp, colors.error.copy(alpha = 0.28f)),
        colors = CardDefaults.cardColors(containerColor = colors.errorContainer.copy(alpha = 0.30f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(MonicaIcons.Field.warning, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.error)
                Text(
                    text = stringResource(Res.string.security_analysis),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.error,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                issues.forEach { label ->
                    DesktopMetaPill(
                        label = label,
                        containerColor = colors.errorContainer,
                        contentColor = colors.onErrorContainer,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PasswordStorageMetadataCard(
    sourceLabel: String,
    createdLabel: String,
    modifiedLabel: String,
) {
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = DesktopExpressive.pane,
        border = desktopCardBorder(),
        colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(MonicaIcons.Field.source, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.primary)
                Text(
                    text = stringResource(Res.string.migration_notes_storage_location),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DesktopMetaPill(sourceLabel, containerColor = colors.primaryContainer.copy(alpha = 0.65f), contentColor = colors.onPrimaryContainer)
                }
            }
            HorizontalDivider(color = desktopHairlineColor())
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = createdLabel,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                Text(
                    text = modifiedLabel,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun HeaderBadge(label: String, containerColor: androidx.compose.ui.graphics.Color, contentColor: androidx.compose.ui.graphics.Color) {
    Surface(shape = CircleShape, color = containerColor, contentColor = contentColor) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium,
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
    warning: Boolean = false,
) {
    val clipboard = LocalSensitiveClipboard.current
    val clipboardScope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val container = if (warning) colors.errorContainer.copy(alpha = 0.34f) else colors.surfaceContainerLow
    val accent = if (warning) colors.error else colors.primary
    val border = if (warning) BorderStroke(1.dp, colors.error.copy(alpha = 0.28f))
        else if (isDesktopUi) desktopCardBorder()
        else null

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = if (isDesktopUi) DesktopExpressive.pane else RoundedCornerShape(24.dp),
        border = border,
        colors = CardDefaults.cardColors(containerColor = container),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = accent)
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    color = accent,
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
