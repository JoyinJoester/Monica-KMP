package com.monicapass.kmp.ui.password

import kotlinx.coroutines.delay
import com.monicapass.kmp.ui.monicaFastEffectsSpec
import com.monicapass.kmp.ui.icons.EntryIconContent
import com.monicapass.kmp.ui.components.ExpressiveEmblem
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import com.monicapass.kmp.ui.components.ExpressiveEmptyState
import com.monicapass.kmp.ui.components.ExpressiveShapeTokens
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopPointerHand
import com.monicapass.kmp.ui.desktop.isDesktopUi
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.rememberLazyListState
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
        ExpressiveEmptyState(
            icon = MonicaIcons.Navigation.passwords,
            title = stringResource(Res.string.kmp_ui_select_a_password_item),
            polygon = ExpressiveShapeTokens.Clover4,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = modifier.fillMaxSize(),
        )
        return
    }
    val contentScope = detailScope ?: resolvePasswordDetailScope(entry, projectEntries.ifEmpty { listOf(entry) })
    val contentOwner = contentScope.contentOwner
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
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = {
                    Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = {
                    if (onBack != null) {
                        val backLabel = stringResource(Res.string.back)
                        DesktopTooltip(backLabel) {
                            IconButton(onClick = onBack, modifier = Modifier.desktopPointerHand()) {
                                Icon(MonicaIcons.Navigation.back, contentDescription = backLabel)
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        floatingActionButton = {
            ActionStrip(
                actions = listOfNotNull(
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
                    if (contentScope.ownerResolved) ActionStripItem(
                        icon = MonicaIcons.Action.edit,
                        contentDescription = stringResource(Res.string.edit),
                        onClick = onEdit,
                    ) else null,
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
                ),
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        },
    ) { padding ->
        val detailListState = rememberLazyListState()
        Box(Modifier.fillMaxSize().padding(padding)) {
        LazyColumn(
            state = detailListState,
            modifier = Modifier.fillMaxSize().testTag("password_detail_list"),
            contentPadding = PaddingValues(start = 16.dp, end = if (isDesktopUi) 28.dp else 16.dp, top = 8.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item("header") {
                HeaderSection(contentOwner)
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
                    value = "${ownershipLabel(contentOwner.resolveOwnership())} · ${contentOwner.category}" + "\n" +
                        stringResource(Res.string.migration_password_created, passwordTimestampLabel(contentOwner.createdAtEpochMillis)) + "\n" +
                        stringResource(Res.string.migration_password_modified, passwordTimestampLabel(contentOwner.updatedAtEpochMillis)),
                )
            }
        }
        DesktopListScrollbar(detailListState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeaderSection(entry: VaultEntry) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ExpressiveEmblem(
            polygon = ExpressiveShapeTokens.Squircle,
            activePolygon = ExpressiveShapeTokens.Cookie9,
            active = entry.isFavorite,
            size = 54.dp,
            containerColor = if (entry.isFavorite) colors.primaryContainer else colors.secondaryContainer,
            contentColor = if (entry.isFavorite) colors.onPrimaryContainer else colors.onSecondaryContainer,
        ) {
            EntryIconContent(
                entry.customIconType, entry.customIconValue, entry.allWebsites.firstOrNull().orEmpty(), entry.title, entry.appPackageName,
                defaultIcon = MonicaIcons.Field.key,
                size = 26.dp,
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = entry.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (entry.category.isNotBlank()) DetailPill(entry.category, colors.surfaceContainerHigh, colors.onSurfaceVariant)
                if (entry.hasAuthenticator) DetailPill("2FA", colors.tertiaryContainer, colors.onTertiaryContainer)
                if (entry.isArchived) DetailPill(stringResource(Res.string.kmp_ui_archived).trim(' ', '·'), colors.secondaryContainer, colors.onSecondaryContainer)
            }
        }
    }
}

@Composable
private fun DetailPill(text: String, containerColor: androidx.compose.ui.graphics.Color, contentColor: androidx.compose.ui.graphics.Color) {
    Surface(shape = RoundedCornerShape(999.dp), color = containerColor, contentColor = contentColor) {
        Text(text, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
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
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    var copied by remember(copyValue) { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(1_400); copied = false } }
    val colors = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (isDesktopUi && hovered) colors.surfaceContainer else colors.surfaceContainerLow, monicaFastEffectsSpec(), label = "detail_card_bg")
    val border by animateColorAsState(colors.outlineVariant.copy(alpha = if (isDesktopUi && hovered) 0.55f else 0.25f), monicaFastEffectsSpec(), label = "detail_card_border")
    val effectsSpec = monicaFastEffectsSpec<Float>()

    Card(
        modifier = Modifier.fillMaxWidth().hoverable(interactions),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, border),
        colors = CardDefaults.cardColors(containerColor = bg),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = colors.primary)
                Text(text = title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = colors.primary, fontWeight = FontWeight.SemiBold)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = value, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                if (copyValue != null) {
                    val copyLabel = stringResource(if (copied) Res.string.generator_copied else Res.string.copy)
                    DesktopTooltip(copyLabel) {
                        IconButton(onClick = { clipboardScope.launch { if (clipboard.copySensitiveIfCurrent(copyValue) { true }) copied = true } }, modifier = Modifier.desktopPointerHand()) {
                            AnimatedContent(copied, transitionSpec = { fadeIn(effectsSpec) togetherWith fadeOut(effectsSpec) }, label = "detail_copy") { done ->
                                Icon(if (done) MonicaIcons.Action.check else MonicaIcons.Action.copy, contentDescription = copyLabel, tint = if (done) colors.primary else colors.onSurfaceVariant)
                            }
                        }
                    }
                }
                if (trailingIcon != null && onTrailingClick != null) {
                    val action = @Composable { IconButton(onClick = onTrailingClick, modifier = Modifier.desktopPointerHand()) { Icon(trailingIcon, contentDescription = trailingDescription) } }
                    if (trailingDescription != null) DesktopTooltip(trailingDescription) { action() } else action()
                }
            }
        }
    }
}
