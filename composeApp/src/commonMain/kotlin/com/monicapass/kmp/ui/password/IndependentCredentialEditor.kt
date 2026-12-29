package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.platform.rememberDesktopEditorValue
import com.monicapass.kmp.ui.platform.LocalDesktopWorkspace
import com.monicapass.kmp.ui.platform.TrackDesktopEditorChanges
import com.monicapass.kmp.ui.platform.rememberDesktopLeave
import com.monicapass.kmp.ui.desktop.DesktopCommand
import com.monicapass.kmp.ui.desktop.RegisterDesktopCommand
import com.monicapass.kmp.ui.components.connectedRowShape
import com.monicapass.kmp.ui.desktop.DesktopSectionHeader
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.desktop.isDesktopUi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.DiscoveredApp
import com.monicapass.kmp.platform.DiscoveredFavicon
import com.monicapass.kmp.ui.platform.PlatformBackHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** The small + edits independent records. Add Content's project credential wire format is unchanged. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun IndependentCredentialEditor(
    initial: IndependentCredentialSession,
    onBack: () -> Unit,
    onSave: (List<Pair<String?, PasswordEntryDraft>>, List<VaultEntry>) -> Unit,
    onGeneratePassword: (PasswordGeneratorPolicy) -> String,
    appDiscoveryAvailable: Boolean,
    faviconDiscoveryAvailable: Boolean,
    onDiscoverApps: suspend (String) -> List<DiscoveredApp>,
    onDiscoverFavicon: suspend (String) -> DiscoveredFavicon?,
    customization: UiCustomizationPreferences,
    availableNotes: List<VaultSecureItem>,
    categories: List<VaultCategory>,
    createId: () -> String,
    onPrepareAttachment: suspend (String) -> VaultAttachment?,
    onLoadAttachmentPreview: suspend (String, String) -> ByteArray?,
    onDiscardAttachmentDrafts: (String) -> Unit,
    reduceAnimations: Boolean,
    commonAccountTemplates: List<VaultCommonAccountTemplate>,
    commonBillingAddress: VaultBillingAddressData?,
    onImportContentText: (suspend (environmentFile: Boolean) -> String?)?,
    onExportContentText: (suspend (String, String) -> Unit)?,
    onScanOtp: (((String) -> Unit) -> Unit)?,
    saveBusy: Boolean,
    modifier: Modifier = Modifier,
    availableWalletItems: List<VaultSecureItem> = emptyList(),
    onPrepareWalletCopy: suspend (VaultSecureItem, String) -> PreparedLocalWalletCopy? = { _, _ -> null },
    onDiscardWalletCopy: suspend (PreparedLocalWalletCopy) -> Unit = {},
) {
    val workspace = LocalDesktopWorkspace.current
    var session by rememberDesktopEditorValue("independent.session", initial) { mutableStateOf(initial) }
    var selected by rememberDesktopEditorValue("independent.selected", initial) { mutableStateOf<String?>(initial.accounts.last().id) }
    var pendingFocus by remember(initial) { mutableStateOf<String?>(initial.accounts.last().id) }
    var picker by remember { mutableStateOf(false) }
    var contentMenu by remember { mutableStateOf(false) }
    var commonFieldsRequested by rememberDesktopEditorValue("independent.commonFieldsRequested") { mutableStateOf(initial.common.customFields.isNotEmpty()) }
    var openSection by rememberDesktopEditorValue("independent.openSection", selected) { mutableStateOf<PasswordContentSection?>(null) }
    var newBlock by rememberDesktopEditorValue("independent.newBlock") { mutableStateOf<Pair<String, PasswordContentBlocks.Block>?>(null) }
    var pendingOwners by remember { mutableStateOf(emptySet<String>()) }
    var saveError by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf(true) }
    var retainedAfterDispose by remember { mutableStateOf(false) }
    val latestSession by rememberUpdatedState(session)
    val latestDiscard by rememberUpdatedState(onDiscardAttachmentDrafts)
    val latestBusy by rememberUpdatedState(saveBusy)
    val scope = rememberCoroutineScope()
    DisposableEffect(initial) {
        onDispose {
            active = false
            retainedAfterDispose = workspace?.retainsOnDispose == true
            if (!retainedAfterDispose) latestSession.accounts.forEach { latestDiscard(it.attachmentOwner) }
        }
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val back = { if (imeVisible) { keyboard?.hide(); focus.clearFocus() } else onBack() }
    PlatformBackHandler { back() }
    val account = session.accounts.firstOrNull { it.id == selected }
    val contentOwnerId = account?.id
    val draft = account?.draft ?: session.common
    val prepared = runCatching { session.saveDrafts() }
    TrackDesktopEditorChanges("independent", session != initial)
    RegisterDesktopCommand(DesktopCommand.SAVE, !saveBusy && pendingOwners.isEmpty() && prepared.isSuccess) {
        prepared.onSuccess { onSave(it, session.baseline) }.onFailure { saveError = true }
    }
    fun addAccount() {
        session = session.add()
        selected = session.accounts.last().id
        pendingFocus = selected
    }
    fun updateDraft(id: String?, change: (PasswordEntryDraft) -> PasswordEntryDraft) {
        if (!active || latestBusy) return
        session = if (id == null) session.copy(common = change(session.common))
            else session.update(id) { it.copy(draft = change(it.draft)) }
        saveError = false
    }
    fun addAttachment(accountId: String, owner: String) {
        if (owner in pendingOwners || saveBusy) return
        pendingOwners = pendingOwners + owner
        scope.launch {
            try {
                val attachment = onPrepareAttachment(owner)
                if (active && session.accounts.any { it.id == accountId && it.attachmentOwner == owner }) {
                    attachment?.let { item -> updateDraft(accountId) { it.copy(attachments = it.attachments + item, attachmentDraftOwnerId = owner) } }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (active) saveError = true }
            finally {
                pendingOwners = pendingOwners - owner
                if ((!active && !retainedAfterDispose) || session.accounts.none { it.id == accountId && it.attachmentOwner == owner }) latestDiscard(owner)
            }
        }
    }
    val walletActions = PasswordWalletCopyActions(availableWalletItems, account == null || account.attachmentOwner in pendingOwners || saveBusy) { source ->
        account?.let { target ->
            if (active && !saveBusy && target.attachmentOwner !in pendingOwners) {
                val slot = target.draft.customFields.filter { it.title == walletCopyFieldName(source) }
                pendingOwners = pendingOwners + target.attachmentOwner
                scope.launch {
                    var prepared: PreparedLocalWalletCopy? = null
                    var applied = false
                    try {
                        prepared = onPrepareWalletCopy(source, target.attachmentOwner)
                        val ready = prepared
                        val current = session.accounts.firstOrNull { it.id == target.id && it.attachmentOwner == target.attachmentOwner }
                        if (ready != null && active && !latestBusy && current != null && current.requestedSections == target.requestedSections) {
                            val updated = applyPreparedWalletCopy(current.draft, ready, slot)
                            updateDraft(target.id) { updated }
                            applied = true
                        }
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { if (active) saveError = true }
                    finally {
                        if (!applied) prepared?.let { kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { onDiscardWalletCopy(it) } }
                        pendingOwners = pendingOwners - target.attachmentOwner
                    }
                }
            }
        }
    }
    val walletEditorContext = LocalPasswordEmbeddedEditorState.current?.let { state -> account?.let { target ->
        PasswordEmbeddedEditorContext(state, target.attachmentOwner, target.attachmentOwner in pendingOwners || saveBusy,
            read = { id -> onLoadAttachmentPreview(target.attachmentOwner, id) },
            editing = { open -> pendingOwners = if (open) pendingOwners + target.attachmentOwner else pendingOwners - target.attachmentOwner },
            accept = { result, expected ->
                val current = session.accounts.firstOrNull { it.id == target.id && it.attachmentOwner == target.attachmentOwner }
                if (!active || latestBusy || current == null || current.requestedSections != target.requestedSections) false
                else runCatching {
                    val updated = applyEmbeddedWalletDraft(current.draft, result, expected, target.attachmentOwner)
                    updateDraft(target.id) { updated }
                    true
                }.getOrDefault(false)
            })
    } }
    CompositionLocalProvider(LocalPasswordEmbeddedEditorContext provides walletEditorContext,
        LocalPasswordWalletCopyActions provides walletActions, LocalPasswordReduceAnimations provides reduceAnimations,
        LocalPasswordContentFiles provides PasswordContentFiles(onImportContentText, onExportContentText)) {
        val accountActions: @Composable () -> Unit = {
            IndependentCredentialBar(selected = selected?.let { id -> session.accounts.indexOfFirst { it.id == id } },
                credentialCount = session.accounts.size, username = account?.draft?.username.orEmpty(),
                busy = saveBusy, canSave = prepared.isSuccess && pendingOwners.isEmpty(), onPicker = { picker = true },
                onAdd = ::addAccount, onSave = {
                    if (!saveBusy && pendingOwners.isEmpty()) prepared.onSuccess { onSave(it, session.baseline) }.onFailure { saveError = true }
                })
        }
        Scaffold(
            modifier = modifier.imePadding(),
            containerColor = if (isDesktopUi) MaterialTheme.colorScheme.surfaceContainerLowest else MaterialTheme.colorScheme.surface,
            floatingActionButtonPosition = FabPosition.Center,
            topBar = {
                PasswordEditorTopBar(initial.baseline.isNotEmpty(), VaultEntry.LOGIN_TYPE_PASSWORD, {}, session.common.isFavorite,
                    { updateDraft(null) { it.copy(isFavorite = !it.isFavorite) } }, back, allowLoginTypeChange = false)
            },
            floatingActionButton = { if (!isDesktopUi) accountActions() },
            bottomBar = { if (isDesktopUi) accountActions() },
        ) { padding ->
            key(selected) {
                val listState = rememberLazyListState()
                val usernameFocus = remember { FocusRequester() }
                val usernameBringIntoView = remember { BringIntoViewRequester() }
                LaunchedEffect(pendingFocus, selected) {
                    if (selected != null && selected == pendingFocus) {
                        delay(80)
                        usernameFocus.requestFocus()
                        usernameBringIntoView.bringIntoView()
                        pendingFocus = null
                    }
                }
                val tokens = if (account == null) if (commonFieldsRequested || draft.customFields.isNotEmpty()) listOf(PasswordContentSection.CUSTOM_FIELDS.name) else emptyList()
                    else independentContentTokens(account)
                fun move(from: String, to: String) {
                    val order = tokens.toMutableList()
                    val first = order.indexOf(from); val last = order.indexOf(to)
                    if (first >= 0 && last >= 0 && first != last) {
                        order.add(last, order.removeAt(first))
                        updateDraft(contentOwnerId) { it.copy(customFields = EntryContentFields.withOrder(it.customFields, order)) }
                    }
                }
                val reorder = rememberReorderableLazyListState(listState) { from, to -> move(from.key.toString(), to.key.toString()) }
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    Modifier.fillMaxHeight()
                        .then(if (isDesktopUi) Modifier.widthIn(max = 760.dp) else Modifier)
                        .fillMaxWidth()
                        .testTag("independent_editor"),
                    state = listState,
                    contentPadding = PaddingValues(start = if (isDesktopUi) 20.dp else 12.dp, top = if (isDesktopUi) 12.dp else 0.dp, end = if (isDesktopUi) 20.dp else 12.dp, bottom = if (isDesktopUi) 16.dp else 120.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (account == null) item("storage") {
                        PasswordEditorStorageCard(draft.category, { value -> updateDraft(null) { it.copy(category = value, categoryId = categories.firstOrNull { it.name == value }?.id) } }, categories)
                    }
                    item("credentials") {
                        PasswordCredentialsSection(draft, { updated -> updateDraft(contentOwnerId) { updated } }, onGeneratePassword,
                            appDiscoveryAvailable, faviconDiscoveryAvailable, onDiscoverApps, onDiscoverFavicon,
                            customization.separateUsernameAccountEnabled, account?.separatedUsername.orEmpty(),
                            { value -> account?.let { owner -> session = session.update(owner.id) { it.copy(separatedUsername = value) } } },
                            showSecurityVerification = account != null, showNotes = false, showCredentialFields = account != null,
                            contentMode = true, credentialNote = account?.shortNote.orEmpty(),
                            onCredentialNoteChange = { value -> account?.let { owner -> session = session.update(owner.id) { it.copy(shortNote = value) } } },
                            commonAccountTemplates = commonAccountTemplates,
                            onScanOtp = if (account != null && onScanOtp != null) ({ _ ->
                                val id = account.id
                                onScanOtp { value -> updateDraft(id) { it.copy(authenticatorKey = value) } }
                            }) else null,
                            showCommonFields = account == null, showTags = account != null,
                            usernameModifier = Modifier.fillMaxWidth().focusRequester(usernameFocus).bringIntoViewRequester(usernameBringIntoView))
                    }
                    if (saveError) item("error") {
                        if (isDesktopUi) com.monicapass.kmp.ui.desktop.DesktopInlineBanner(
                            com.monicapass.kmp.ui.icons.MonicaIcons.Field.warning,
                            stringResource(Res.string.migration_password_save_conflict),
                            tone = com.monicapass.kmp.ui.desktop.DesktopBannerTone.ERROR,
                        ) else Text(stringResource(Res.string.migration_password_save_conflict), color = MaterialTheme.colorScheme.error)
                    }
                    val required = missingRequiredCustomFieldNames(session.common.customFields + session.accounts.flatMap { it.draft.customFields })
                    if (required.isNotEmpty()) item("required") {
                        if (isDesktopUi) com.monicapass.kmp.ui.desktop.DesktopInlineBanner(
                            com.monicapass.kmp.ui.icons.MonicaIcons.Field.warning,
                            stringResource(Res.string.kmp_editor_required_fields, required.joinToString(", ")),
                            tone = com.monicapass.kmp.ui.desktop.DesktopBannerTone.ERROR,
                        ) else Text(stringResource(Res.string.kmp_editor_required_fields, required.joinToString(", ")), color = MaterialTheme.colorScheme.error)
                    }
                    if (isDesktopUi) item("add") {
                        DesktopSectionHeader(
                            stringResource(Res.string.content),
                            modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp),
                            trailing = {
                                TextButton(onClick = { contentMenu = true }, modifier = Modifier.testTag("password_content_add")) {
                                    Icon(MonicaIcons.Action.add, null, Modifier.size(18.dp))
                                    Text(stringResource(Res.string.add), Modifier.padding(start = 6.dp))
                                }
                            },
                        )
                    }
                    tokens.forEachIndexed { index, token -> item(token) {
                        ReorderableItem(reorder, token, animateItemModifier = if (reduceAnimations) Modifier else Modifier.animateItem()) { _ ->
                            val reorderEnabled = !saveBusy && pendingOwners.isEmpty()
                            val dragHandle = if (isDesktopUi) Modifier.testTag("independent_editor_drag_$token")
                                .draggableHandle(enabled = reorderEnabled) else null
                            val shape = connectedRowShape(index == 0, index == tokens.lastIndex, outer = 16.dp)
                            Column(Modifier.fillMaxWidth()
                                .then(if (!isDesktopUi) Modifier.longPressDraggableHandle(enabled = reorderEnabled) else Modifier)
                                .passwordContentSizeMotion().testTag("independent_editor_content_$token")) {
                                val stored = PasswordContentBlocks.read(draft.customFields).firstOrNull { it.token == token }
                                if (stored != null) PasswordContentBlockEditor(stored, dragHandle = dragHandle, desktopShape = shape,
                                    onChange = { block ->
                                        updateDraft(contentOwnerId) { it.copy(customFields = PasswordContentBlocks.put(it.customFields, block)) }
                                    },
                                    onDelete = { updateDraft(contentOwnerId) { it.copy(customFields = PasswordContentBlocks.remove(it.customFields, token)) } })
                                else PasswordContentSection.entries.firstOrNull { it.name == token }?.let { section ->
                                    PasswordContentPanel(section, passwordSectionSummary(section, draft),
                                        dragHandle = dragHandle, desktopShape = shape,
                                        onMoveUp = if (index > 0) ({ move(token, tokens[index - 1]) }) else null,
                                        onMoveDown = if (index < tokens.lastIndex) ({ move(token, tokens[index + 1]) }) else null,
                                        requestedOpen = openSection == section, onOpenHandled = { openSection = null },
                                        editorContent = if (walletEditorContext != null && embeddedPasswordKind(section)?.let { it != EmbeddedWalletContent.Kind.NOTE } == true)
                                            ({ dismiss -> PasswordEmbeddedWalletDirectEditor(draft, requireNotNull(embeddedPasswordKind(section)), walletEditorContext, dismiss) }) else null,
                                        onRemove = {
                                            updateDraft(contentOwnerId) { removePasswordContentSection(it, section) }
                                            if (account == null) commonFieldsRequested = false
                                            else session = session.update(account.id) { it.copy(requestedSections = it.requestedSections - section) }
                                        }) {
                                        PasswordOptionalEditorSection(section, draft, { updated -> updateDraft(contentOwnerId) { updated } }, availableNotes, createId,
                                            addingAttachment = account?.attachmentOwner in pendingOwners,
                                            onAddAttachment = { account?.let { addAttachment(it.id, it.attachmentOwner) } },
                                            onLoadAttachmentPreview = { id -> account?.let { onLoadAttachmentPreview(it.attachmentOwner, id) } })
                                    }
                                }
                            }
                        }
                    } }
                    if (!isDesktopUi) item("add") {
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.End) {
                            PasswordAddContentButton(modifier = Modifier) { contentMenu = true }
                        }
                    }
                }
                com.monicapass.kmp.ui.desktop.DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
            }
        }
        if (contentMenu) PasswordContentMenu(onDismiss = { contentMenu = false }, onAddSection = { section ->
            if (selected == null) commonFieldsRequested = true
            else selected?.let { id -> session = session.update(id) { it.copy(requestedSections = it.requestedSections + section) } }
            openSection = section
        }, onAddCredential = null, onAddBlock = { kind -> selected?.let { newBlock = it to PasswordContentBlocks.create(kind) } },
            sections = if (selected == null) listOf(PasswordContentSection.CUSTOM_FIELDS) else listOf(PasswordContentSection.NOTES,
                PasswordContentSection.CONTACT, PasswordContentSection.DOCUMENT, PasswordContentSection.PAYMENT, PasswordContentSection.ADDRESS,
                PasswordContentSection.CUSTOM_FIELDS, PasswordContentSection.ATTACHMENTS, PasswordContentSection.BOUND_NOTE), includeBlocks = selected != null)
        newBlock?.let { (id, block) -> PasswordContentBlockEditor(PasswordContentBlocks.Stored(PasswordContentBlocks.token(block.id), block),
            onChange = { saved ->
                updateDraft(id) {
                    val fields = PasswordContentBlocks.put(it.customFields, saved)
                    val order = EntryContentFields.order(it.customFields) + PasswordContentBlocks.token(saved.id)
                    it.copy(customFields = EntryContentFields.withOrder(fields, order))
                }
                newBlock = null
            },
            onDelete = { newBlock = null }, initiallyOpen = true, showCard = false, onEditorDismiss = { newBlock = null }) }
    }
    if (picker) IndependentCredentialPicker(session.accounts, selected, onSelect = { selected = it }, onRemove = { id ->
        val owner = session.accounts.single { it.id == id }.attachmentOwner
        session = session.remove(id)
        if (selected == id) selected = session.accounts.first().id
        latestDiscard(owner)
    }, onAdd = ::addAccount, onDismiss = { picker = false })
}

private fun independentContentTokens(account: IndependentCredentialDraft): List<String> {
    val draft = account.draft
    val sections = account.requestedSections.toMutableSet()
    if (draft.notes.isNotEmpty()) sections += PasswordContentSection.NOTES
    if (draft.email.isNotEmpty() || draft.phone.isNotEmpty()) sections += PasswordContentSection.CONTACT
    if (listOf(draft.addressLine, draft.city, draft.state, draft.zipCode, draft.country).any(String::isNotEmpty)) sections += PasswordContentSection.ADDRESS
    if (listOf(draft.creditCardNumber, draft.creditCardHolder, draft.creditCardExpiry, draft.creditCardCVV).any(String::isNotEmpty)) sections += PasswordContentSection.PAYMENT
    if (editablePasswordCustomFields(draft.customFields).isNotEmpty()) sections += PasswordContentSection.CUSTOM_FIELDS
    if (draft.attachments.isNotEmpty()) sections += PasswordContentSection.ATTACHMENTS
    if (draft.boundNoteId != null) sections += PasswordContentSection.BOUND_NOTE
    PasswordContentSection.entries.filter { section -> embeddedPasswordKind(section)?.let {
        readPasswordWallet(draft.customFields, it) !is EmbeddedWalletContent.ReadResult.Missing
    } == true }.forEach { sections += it }
    val tokens = sections.map { it.name } + PasswordContentBlocks.read(draft.customFields).map { it.token }
    return (EntryContentFields.order(draft.customFields) + tokens).distinct().filter { it in tokens }
}
