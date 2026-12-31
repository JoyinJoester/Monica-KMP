package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.components.selectionBadgeShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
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
import com.monicapass.kmp.presentation.activeAuthenticatorPasswordId
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.components.ActionStrip
import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.components.MonicaActionConfirmationDialog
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
    val canImportKey = { contentScope.ownerResolved && attachmentAccess?.isCurrent == true }
    val hasAliasMeta = contentOwner.customFields.any {
        it.title == VaultCustomField.USERNAME_ALIAS_META_FIELD_TITLE &&
            it.value == VaultCustomField.USERNAME_ALIAS_META_VALUE
    }
    val separatedUsername = contentOwner.customFields.firstOrNull {
        it.title == VaultCustomField.USERNAME_ALIAS_FIELD_TITLE || (hasAliasMeta && it.title == "用户名")
    }?.value.orEmpty()
    val displayCustomFields = editablePasswordCustomFields(contentOwner.customFields)
        .filterNot { it.isLegacyPasswordMetadata() }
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
    val timeOffsetSeconds = embeddedWalletState?.totpTimeOffsetSeconds ?: 0
    val copyNextWhenExpiring = embeddedWalletState?.uiCustomizationPreferences?.copyNextCodeWhenExpiring == true
    val linkedRows = if (contentScope.ownerResolved) contentScope.projectEntries else listOf(entry)
    val secureItems = embeddedWalletState?.secureItems.orEmpty()
    val linkedAuthenticators = remember(linkedRows, secureItems) {
        val ids = linkedRows.mapTo(hashSetOf()) { it.id }
        secureItems.filter { it.activeAuthenticatorPasswordId() in ids }
    }
    val passkeys = embeddedWalletState?.passkeys.orEmpty()
    val bindings = remember(linkedRows, passkeys) { passwordPasskeyRows(linkedRows, passkeys) }
    val showPasskeyStatus = embeddedWalletState?.uiCustomizationPreferences?.passwordDetailSecurityAnalysisEnabled == true &&
        !barcodeDetail && !templateDetail && (contentOwner.allWebsites.isNotEmpty() ||
            contentOwner.customFields.any { it.title == com.monicapass.kmp.domain.PasswordUrlRules.FIELD && !it.isProtected })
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
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
        val inset = if (maxWidth < 520.dp) 12.dp else 24.dp
        LazyColumn(
            state = detailListState,
            modifier = Modifier.fillMaxSize().testTag("password_detail_list"),
            horizontalAlignment = if (desktop) Alignment.CenterHorizontally else Alignment.Start,
            contentPadding = PaddingValues(
                start = if (desktop) inset else 16.dp,
                end = if (desktop) inset + 6.dp else 16.dp,
                top = if (desktop) 12.dp else 8.dp,
                bottom = if (desktop) 32.dp else 104.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(if (desktop) 12.dp else 16.dp),
        ) {
            item("header") {
                Box(railModifier) {
                    HeaderSection(
                        entry = contentOwner,
                        hasAuthenticator = linkedAuthenticators.isNotEmpty() || linkedRows.any { it.hasAuthenticator || it.authenticatorKey.isNotBlank() },
                        categoryLabel = categoryLabel,
                        showTitle = !desktop || onBack == null,
                        customization = embeddedWalletState?.uiCustomizationPreferences ?: com.monicapass.kmp.domain.UiCustomizationPreferences(),
                    )
                }
            }
            item("credentials") {
                Box(railModifier.testTag("password_detail_primary_credential")) {
                    if (barcodeDetail) PasswordBarcodeDetail(contentOwner)
                    else if (templateDetail) PasswordTemplateDetail(contentOwner, canImportKey)
                    else if (contentPlan.unreadableCredentialRows.isNotEmpty()) {
                        PasswordUnreadableProjectCredentials(contentPlan.unreadableCredentialRows)
                    } else contentPlan.primaryGroup?.let { group ->
                        PasswordProjectCredentialDetail(group, separateUsernameAccountEnabled, separatedUsername, timeOffsetSeconds, copyNextWhenExpiring)
                    }
                }
            }
            if (bindings.isNotEmpty() || showPasskeyStatus) {
                item("passkey-bindings") {
                    Box(railModifier) {
                        PasswordPasskeySection(bindings, contentOwner, embeddedWalletState)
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
            if (contentOwner.allWebsites.isNotEmpty() || contentOwner.customFields.any { it.title == com.monicapass.kmp.domain.PasswordUrlRules.FIELD }) {
                item("website") { Box(railModifier) { PasswordWebsiteSection(contentOwner) } }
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
                            PasswordProjectCredentialDetail(group, separateUsernameAccountEnabled, separatedUsername, timeOffsetSeconds, copyNextWhenExpiring)
                        }
                    }
                    stored != null -> item(token) {
                        Box(railModifier.testTag("password_detail_section_$token")) {
                            PasswordContentBlockDetail(stored, contentOwner, canImportKey)
                        }
                    }
                    token == contentPlan.firstWalletToken -> item("embedded-wallet") {
                        Box(railModifier.testTag("password_detail_section_$token")) {
                            PasswordEmbeddedWalletDetails(contentOwner, embeddedWalletState, contentScope)
                        }
                    }
                    token == "AUTHENTICATOR" && (contentOwner.authenticatorKey.isNotBlank() || linkedAuthenticators.isNotEmpty()) -> item("authenticator") {
                        Box(railModifier.testTag("password_detail_section_$token")) {
                            PasswordDetailSurface {
                                linkedAuthenticators.forEach { linked ->
                                    FilledTonalButton(
                                        onClick = { embeddedWalletState?.openLinkedAuthenticator(linked.id) },
                                        modifier = Modifier.testTag("password_authenticator_${linked.id}"),
                                        shapes = ButtonDefaults.shapes(),
                                    ) {
                                        Icon(MonicaIcons.Navigation.authenticator, stringResource(Res.string.authenticator))
                                        Spacer(Modifier.width(8.dp))
                                        Text(listOf(linked.title, linked.authenticator?.accountName.orEmpty())
                                            .filter(String::isNotBlank).distinct().joinToString(" · "))
                                    }
                                }
                                if (contentOwner.authenticatorKey.isNotBlank()) {
                                    PasswordDetailField(stringResource(Res.string.authenticator_key_optional), contentOwner.authenticatorKey, protected = true)
                                }
                            }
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
            val showLoginType = contentOwner.loginType != VaultEntry.LOGIN_TYPE_PASSWORD &&
                !(isDesktopUi && contentOwner.loginType == PasswordTemplateCodec.API_KEY)
            if (showLoginType || contentOwner.ssoProvider.isNotBlank() ||
                contentOwner.appPackageName.isNotBlank() || contentOwner.appName.isNotBlank()
            ) {
                item("login-metadata") {
                    PasswordDetailSurface(modifier = railModifier) {
                        val type = when {
                            contentOwner.isSsoLogin() -> stringResource(Res.string.login_type_sso)
                            contentOwner.isWifiEntry() -> stringResource(Res.string.entry_type_wifi)
                            contentOwner.isSshKeyEntry() -> stringResource(Res.string.entry_type_ssh_key)
                            contentOwner.isBarcodeEntry() -> stringResource(Res.string.entry_type_barcode)
                            contentOwner.loginType == PasswordTemplateCodec.API_KEY -> stringResource(Res.string.migration_content_block_api_key)
                            contentOwner.loginType == VaultEntry.LOGIN_TYPE_PASSWORD -> stringResource(Res.string.login_type_password)
                            else -> contentOwner.loginType
                        }
                        PasswordDetailField(stringResource(Res.string.login_type_label), type, copyable = false)
                        if (contentOwner.ssoProvider.isNotBlank()) PasswordDetailField(stringResource(Res.string.sso_provider_label), contentOwner.ssoProvider)
                        if (contentOwner.appName.isNotBlank()) PasswordDetailField(stringResource(Res.string.associated_app), contentOwner.appName)
                        if (contentOwner.appPackageName.isNotBlank()) PasswordDetailField(stringResource(Res.string.app_package_name), contentOwner.appPackageName)
                    }
                }
            }
            val emails = passwordContactValues(contentOwner.email)
            val phones = passwordContactValues(contentOwner.phone)
            if (emails.isNotEmpty() || phones.isNotEmpty()) {
                item("personal") {
                    PasswordDetailSurface(stringResource(Res.string.personal_info), railModifier) {
                        emails.forEach { PasswordDetailField(stringResource(Res.string.field_email), it) }
                        phones.forEach { PasswordDetailField(stringResource(Res.string.field_phone), formatPasswordPhone(it)) }
                    }
                }
            }
            if (!(embeddedWalletState != null && hasPasswordWalletSection(contentOwner, EmbeddedWalletContent.Kind.ADDRESS)) &&
                listOf(contentOwner.addressLine, contentOwner.city, contentOwner.state, contentOwner.zipCode, contentOwner.country).any(String::isNotBlank)
            ) {
                item("address") {
                    PasswordDetailSurface(modifier = railModifier) {
                        if (contentOwner.addressLine.isNotBlank()) PasswordDetailField(stringResource(Res.string.address_line), contentOwner.addressLine)
                        if (contentOwner.city.isNotBlank()) PasswordDetailField(stringResource(Res.string.field_city), contentOwner.city)
                        if (contentOwner.state.isNotBlank()) PasswordDetailField(stringResource(Res.string.field_state), contentOwner.state)
                        if (contentOwner.zipCode.isNotBlank()) PasswordDetailField(stringResource(Res.string.field_postal_code), contentOwner.zipCode)
                        if (contentOwner.country.isNotBlank()) PasswordDetailField(stringResource(Res.string.field_country), contentOwner.country)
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
            val tags = com.monicapass.kmp.domain.PasswordTags.read(contentOwner.customFields)
            if (tags.isNotEmpty()) item("tags") {
                Box(railModifier) { PasswordDetailSurface(stringResource(Res.string.note_tags)) { Text(tags.joinToString(" · ")) } }
            }
            if (desktop && embeddedWalletState != null && (entry.passwordHistory.isNotEmpty() ||
                !embeddedWalletState.loginNoteHistory[entry.id].isNullOrEmpty())) item("timeline") {
                Box(railModifier) {
                    PasswordDetailSurface(stringResource(Res.string.timeline_title)) { LoginTimeline(embeddedWalletState, listOf(entry)) }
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
                val createdLabel = if (contentOwner.createdAtEpochMillis <= 0) null else stringResource(Res.string.migration_password_created, passwordTimestampLabel(contentOwner.createdAtEpochMillis))
                val modifiedLabel = if (contentOwner.updatedAtEpochMillis <= 0) null else stringResource(Res.string.migration_password_modified, passwordTimestampLabel(contentOwner.updatedAtEpochMillis))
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
                            value = listOfNotNull("$sourceLabel · $categoryLabel", createdLabel, modifiedLabel).joinToString("\n"),
                        )
                    }
                }
            }
        }
        DesktopListScrollbar(detailListState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }

    if (showArchiveConfirmation) {
        MonicaActionConfirmationDialog(
            title = stringResource(Res.string.archive_password_confirmation_title),
            message = stringResource(Res.string.archive_password_confirmation_message),
            confirmLabel = stringResource(Res.string.archive_page_title),
            cancelLabel = stringResource(Res.string.cancel),
            onConfirm = { showArchiveConfirmation = false; onToggleArchive() },
            onDismiss = { showArchiveConfirmation = false },
            targetTitle = entry.title.ifBlank { null },
            targetMeta = entry.username.takeIf { it.isNotBlank() },
            icon = MonicaIcons.Action.archive,
            confirmIcon = MonicaIcons.Action.archive,
            destructive = false,
        )
    }

    if (showDeleteConfirmation) {
        MonicaActionConfirmationDialog(
            title = stringResource(Res.string.kmp_move_to_trash),
            message = stringResource(Res.string.kmp_ui_move_value_to_the_trash, entry.title),
            confirmLabel = stringResource(Res.string.kmp_move_to_trash),
            cancelLabel = stringResource(Res.string.cancel),
            onConfirm = {
                showDeleteConfirmation = false
                onDelete()
            },
            onDismiss = { showDeleteConfirmation = false },
            targetTitle = entry.title.ifBlank { null },
            targetMeta = entry.username.takeIf { it.isNotBlank() },
            icon = MonicaIcons.Action.delete,
            confirmIcon = MonicaIcons.Action.delete,
            destructive = true,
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
    hasAuthenticator: Boolean,
    categoryLabel: String,
    showTitle: Boolean,
    customization: com.monicapass.kmp.domain.UiCustomizationPreferences = com.monicapass.kmp.domain.UiCustomizationPreferences(),
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth()
            .then(if (isDesktopUi && showTitle) Modifier.padding(horizontal = 4.dp, vertical = 10.dp) else Modifier.padding(vertical = 8.dp)),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isDesktopUi && showTitle) {
            Surface(
                modifier = Modifier.size(60.dp),
                shape = selectionBadgeShape(active = true),
                color = colors.primary,
                contentColor = colors.onPrimary,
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
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (isDesktopUi) {
                    Text(categoryLabel, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                } else HeaderBadge(categoryLabel, colors.surfaceContainerHigh, colors.onSurfaceVariant)
                if (hasAuthenticator) HeaderBadge(stringResource(Res.string.password_list_quick_filter_2fa), colors.secondaryContainer, colors.onSecondaryContainer)
                if (entry.isArchived) HeaderBadge(stringResource(Res.string.kmp_ui_archived).trim(' ', '·'), colors.tertiaryContainer, colors.onTertiaryContainer)
            }
        }
    }
}

@Composable
private fun PasswordSecurityIssuesCard(issues: List<String>) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(colors.errorContainer.copy(alpha = .32f), RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(MonicaIcons.Field.warning, null, Modifier.size(20.dp), tint = colors.error)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(Res.string.security_analysis), style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold, color = colors.error)
            Text(issues.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
        }
    }
}

@Composable
private fun PasswordStorageMetadataCard(
    sourceLabel: String,
    createdLabel: String?,
    modifiedLabel: String?,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(MonicaIcons.Settings.storage, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
            Text(stringResource(Res.string.migration_notes_storage_location),
                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            Text(sourceLabel, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
        }
        for (label in listOfNotNull(createdLabel, modifiedLabel)) {
            Text(label, Modifier.padding(start = 24.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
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

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = if (isDesktopUi) DesktopExpressive.pane else RoundedCornerShape(24.dp),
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
