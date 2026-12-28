package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.platform.rememberDesktopEditorValue
import com.monicapass.kmp.ui.platform.LocalDesktopWorkspace
import com.monicapass.kmp.ui.platform.TrackDesktopEditorChanges
import com.monicapass.kmp.ui.platform.rememberDesktopLeave
import com.monicapass.kmp.ui.desktop.DesktopBannerTone
import com.monicapass.kmp.ui.desktop.DesktopCommand
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopInlineBanner
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.RegisterDesktopCommand
import com.monicapass.kmp.ui.desktop.DesktopEditorReorderableContent
import com.monicapass.kmp.ui.desktop.desktopHairlineColor
import com.monicapass.kmp.ui.desktop.isDesktopUi
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.domain.PreparedLocalWalletCopy
import com.monicapass.kmp.domain.PasswordGeneratorPolicy
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.WifiMetadataCodec
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultCommonAccountTemplate
import com.monicapass.kmp.domain.VaultBillingAddressData
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import com.monicapass.kmp.platform.keys.PasswordTemplateCodec
import kotlinx.serialization.json.JsonPrimitive
import com.monicapass.kmp.platform.keys.parsePasswordGpgKey
import kotlin.uuid.Uuid
import kotlin.uuid.ExperimentalUuidApi
import com.monicapass.kmp.platform.DiscoveredApp
import com.monicapass.kmp.platform.DiscoveredFavicon
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalUuidApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PasswordEditorPane(
    entry: VaultEntry?,
    onBack: () -> Unit,
    onSave: (PasswordEntryDraft) -> Unit,
    onGeneratePassword: (PasswordGeneratorPolicy) -> String,
    appDiscoveryAvailable: Boolean,
    faviconDiscoveryAvailable: Boolean,
    onDiscoverApps: suspend (String) -> List<DiscoveredApp>,
    onDiscoverFavicon: suspend (String) -> DiscoveredFavicon?,
    modifier: Modifier = Modifier,
    customization: UiCustomizationPreferences = UiCustomizationPreferences(),
    projectEntries: List<VaultEntry> = emptyList(),
    relatedEntries: List<VaultEntry> = emptyList(),
    availableNotes: List<VaultSecureItem> = emptyList(),
    categories: List<VaultCategory> = emptyList(),
    createId: () -> String = { Uuid.random().toString() },
    onSaveProject: ((List<Pair<String?, PasswordEntryDraft>>, Set<String>, List<VaultEntry>) -> Unit)? = null,
    onPrepareAttachment: suspend (String) -> VaultAttachment? = { null },
    onLoadAttachmentPreview: suspend (String, String) -> ByteArray? = { _, _ -> null },
    onDiscardAttachmentDrafts: (String) -> Unit = {},
    reduceAnimations: Boolean = false,
    commonAccountTemplates: List<VaultCommonAccountTemplate> = emptyList(),
    commonBillingAddress: VaultBillingAddressData? = null,
    onImportContentText: (suspend () -> String?)? = null,
    onExportContentText: (suspend (String, String) -> Unit)? = null,
    initialDraft: PasswordEntryDraft? = null,
    saveBusy: Boolean = false,
    availableWalletItems: List<VaultSecureItem> = emptyList(),
    onScanOtp: (((String) -> Unit) -> Unit)? = null,
    onSaveIndependent: ((List<Pair<String?, PasswordEntryDraft>>, List<VaultEntry>) -> Unit)? = null,
    onPrepareWalletCopy: suspend (VaultSecureItem, String) -> PreparedLocalWalletCopy? = { _, _ -> null },
    onDiscardWalletCopy: suspend (PreparedLocalWalletCopy) -> Unit = {},
    preservePrivateRows: Boolean = false,
) {
    val workspace = LocalDesktopWorkspace.current
    val guardedBack = rememberDesktopLeave(onBack)
    val originalDraft = rememberDesktopEditorValue("password.originalDraft", entry?.id, customization.presetCustomFields) { initialDraft ?: initialCustomizedDraft(entry, customization) }
    var draft by rememberDesktopEditorValue("password.draft", entry?.id, customization.presetCustomFields) { mutableStateOf(originalDraft) }
    com.monicapass.kmp.ui.desktop.PasswordEditorLocation(draft.category, editing = entry != null)
    val attachmentOwner = rememberDesktopEditorValue("password.attachmentOwner", entry?.id) { createId() }
    var independentSession by rememberDesktopEditorValue("password.independentSession", entry?.id) { mutableStateOf<IndependentCredentialSession?>(null) }
    val editorScope = rememberCoroutineScope()
    var addingAttachment by remember(entry?.id) { mutableStateOf(false) }
    var copyingWallet by remember(attachmentOwner) { mutableStateOf(false) }
    var editingWallet by remember(attachmentOwner) { mutableStateOf(false) }
    var active by remember(attachmentOwner) { mutableStateOf(true) }
    val currentDraft by rememberUpdatedState(draft)
    val latestDiscard by rememberUpdatedState(onDiscardAttachmentDrafts)
    val latestSaveBusy by rememberUpdatedState(saveBusy)
    DisposableEffect(attachmentOwner) { onDispose { active = false; if (workspace?.retainsOnDispose != true) latestDiscard(attachmentOwner) } }
    val loadedRows = rememberDesktopEditorValue("password.loadedRows", entry?.id) {
        entry?.let { passwordProjectEntries(it, projectEntries.ifEmpty { listOf(it) }) }.orEmpty()
    }
    val loadedGroups = rememberDesktopEditorValue("password.loadedGroups", entry?.id, loadedRows) {
        runCatching {
            if (loadedRows.isEmpty()) listOf(ProjectCredentialGroup.Group())
            else ProjectCredentialGroup.restoreForEditing(loadedRows, loadedRows.associate { it.id to it.customFields })
        }
    }
    var groups by rememberDesktopEditorValue("password.groups", entry?.id, loadedGroups) { mutableStateOf(loadedGroups.getOrDefault(emptyList())) }
    val initiallyProject = loadedRows.size > 1 || loadedRows.any { row -> row.customFields.any { it.title == ProjectCredentialGroup.FIELD } }
    var projectMode by rememberDesktopEditorValue("password.projectMode", entry?.id) { mutableStateOf(initiallyProject) }
    val projectId = rememberDesktopEditorValue("password.projectId", entry?.id) { passwordEditorProjectId(entry) }
    var addedSections by rememberDesktopEditorValue("password.addedSections", entry?.id) { mutableStateOf<Set<PasswordContentSection>>(emptySet()) }
    var openSection by rememberDesktopEditorValue("password.openSection", entry?.id) { mutableStateOf<PasswordContentSection?>(null) }
    var contentMenu by remember(entry?.id) { mutableStateOf(false) }
    var newBlock by rememberDesktopEditorValue("password.newBlock", entry?.id) { mutableStateOf<PasswordContentBlocks.Block?>(null) }
    var saveError by remember(entry?.id) { mutableStateOf(false) }
    val walletEditorContext = LocalPasswordEmbeddedEditorState.current?.let { state ->
        PasswordEmbeddedEditorContext(state, attachmentOwner, copyingWallet || editingWallet || addingAttachment || saveBusy,
            read = { id -> onLoadAttachmentPreview(attachmentOwner, id) }, editing = { editingWallet = it },
            accept = { result, expected ->
                if (!active || latestSaveBusy || independentSession != null) false else runCatching {
                    draft = applyEmbeddedWalletDraft(draft, result, expected, attachmentOwner)
                    saveError = false
                    true
                }.getOrDefault(false)
            })
    }
    val walletActions = PasswordWalletCopyActions(availableWalletItems, copyingWallet || editingWallet || addingAttachment || saveBusy) { source ->
        if (active && !copyingWallet && !editingWallet && !addingAttachment && !saveBusy) {
            val field = walletCopyFieldName(source)
            val slot = draft.customFields.filter { it.title == field }
            val requestedSections = addedSections
            copyingWallet = true
            editorScope.launch {
                var prepared: PreparedLocalWalletCopy? = null
                var applied = false
                try {
                    prepared = onPrepareWalletCopy(source, attachmentOwner)
                    val ready = prepared
                    if (ready != null && active && independentSession == null && addedSections == requestedSections) {
                        draft = applyPreparedWalletCopy(draft, ready, slot)
                        applied = true
                        saveError = false
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { if (active) saveError = true }
                finally {
                    if (!applied) prepared?.let { kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { onDiscardWalletCopy(it) } }
                    copyingWallet = false
                }
            }
        }
    }
    var validatingTemplate by remember(entry?.id) { mutableStateOf(false) }
    var separatedUsername by rememberDesktopEditorValue("password.separatedUsername", entry?.id) { mutableStateOf(extractSeparatedUsername(entry)) }
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val requestBack = {
        if (imeVisible) { keyboard?.hide(); focus.clearFocus() }
        else guardedBack()
    }
    com.monicapass.kmp.ui.platform.PlatformBackHandler(enabled = independentSession == null) { requestBack() }
    val preservedInternalFields = remember(entry?.id) {
        entry?.customFields.orEmpty().filter { field ->
            field.title == VaultCustomField.MANUAL_STACK_GROUP_FIELD_TITLE ||
                field.title == VaultCustomField.NO_STACK_FIELD_TITLE
        }
    }
    independentSession?.let { initial ->
        IndependentCredentialEditor(initial, guardedBack, { drafts, baseline -> onSaveIndependent?.invoke(drafts, baseline) },
            onGeneratePassword, appDiscoveryAvailable, faviconDiscoveryAvailable, onDiscoverApps, onDiscoverFavicon,
            customization, availableNotes, categories, createId, onPrepareAttachment, onLoadAttachmentPreview,
            onDiscardAttachmentDrafts, reduceAnimations, commonAccountTemplates, commonBillingAddress,
            onImportContentText, onExportContentText, onScanOtp, saveBusy, modifier,
            availableWalletItems, onPrepareWalletCopy, onDiscardWalletCopy)
        return
    }
    val missingRequiredFields = missingRequiredCustomFieldNames(draft.customFields)
    var advancedExpanded by rememberDesktopEditorValue("password.advancedExpanded", entry?.id) { mutableStateOf(missingRequiredFields.isNotEmpty()) }
    val saveLabel = stringResource(Res.string.save)
    val saveAsProject = projectMode || groups.firstOrNull()?.note?.isNotBlank() == true
    val canSave = draft.canSave && missingRequiredFields.isEmpty() && loadedGroups.isSuccess &&
        (!saveAsProject || onSaveProject != null) && !saveBusy && !copyingWallet && !editingWallet && !addingAttachment && !validatingTemplate && passwordTemplateCanSave(draft, entry)
    val isBarcodeMode = draft.loginType.equals(VaultEntry.LOGIN_TYPE_BARCODE, ignoreCase = true)
    // The active Android editor uses content mode for every non-barcode entry; the old
    // preference remains decodable but no longer selects the password page presentation.
    val contentMode = !isBarcodeMode
    val showPersonalInfo = !isBarcodeMode &&
        (PasswordContentSection.CONTACT in addedSections || (!contentMode && customization.passwordFieldPersonalInfo) || draft.email.isNotBlank() || draft.phone.isNotBlank())
    val showAddressInfo = !isBarcodeMode && (PasswordContentSection.ADDRESS in addedSections || (!contentMode && customization.passwordFieldAddressInfo) ||
        listOf(draft.addressLine, draft.city, draft.state, draft.zipCode, draft.country).any(String::isNotBlank))
    val showPaymentInfo = !isBarcodeMode && (PasswordContentSection.PAYMENT in addedSections || (!contentMode && customization.passwordFieldPaymentInfo) ||
        listOf(draft.creditCardNumber, draft.creditCardHolder, draft.creditCardExpiry, draft.creditCardCVV).any(String::isNotBlank))
    val showSecurityVerification = !isBarcodeMode &&
        (contentMode || PasswordContentSection.AUTHENTICATOR in addedSections || (!contentMode && customization.passwordFieldSecurityVerification) || draft.authenticatorKey.isNotBlank())
    val showCategoryAndNotes = PasswordContentSection.NOTES in addedSections || (!contentMode && customization.passwordFieldCategoryAndNotes) ||
        draft.category != "未分类" || draft.notes.isNotBlank()

    val listState = rememberLazyListState()
    val blocks = PasswordContentBlocks.read(draft.customFields)
    val sectionTokens = buildList {
        if (projectMode) groups.forEach { add(ProjectCredentialGroup.token(it.id)) }
        blocks.forEach { add(it.token) }
        PasswordContentSection.entries.filter { section -> embeddedPasswordKind(section)?.let { kind ->
            readPasswordWallet(draft.customFields, kind) !is EmbeddedWalletContent.ReadResult.Missing
        } == true }.forEach { add(it.name) }
        if (PasswordContentSection.DOCUMENT in addedSections) add(PasswordContentSection.DOCUMENT.name)
        if (contentMode) {
            if (showCategoryAndNotes || PasswordContentSection.NOTES in addedSections) add(PasswordContentSection.NOTES.name)
            if (showPersonalInfo) add(PasswordContentSection.CONTACT.name)
            if (showAddressInfo) add(PasswordContentSection.ADDRESS.name)
            if (showPaymentInfo) add(PasswordContentSection.PAYMENT.name)
            if (editablePasswordCustomFields(draft.customFields).isNotEmpty() || PasswordContentSection.CUSTOM_FIELDS in addedSections) add(PasswordContentSection.CUSTOM_FIELDS.name)
            if (draft.boundNoteId != null || PasswordContentSection.BOUND_NOTE in addedSections) add(PasswordContentSection.BOUND_NOTE.name)
            if (draft.attachments.isNotEmpty() || PasswordContentSection.ATTACHMENTS in addedSections) add(PasswordContentSection.ATTACHMENTS.name)
        }
    }
    val primaryCredentialToken = groups.firstOrNull()?.takeIf { projectMode }?.let { ProjectCredentialGroup.token(it.id) }
    val orderedTokens = (listOfNotNull(primaryCredentialToken) + EntryContentFields.order(draft.customFields) + sectionTokens).distinct().filter { it in sectionTokens }
    androidx.compose.runtime.LaunchedEffect(openSection, orderedTokens) {
        val target = openSection?.name ?: return@LaunchedEffect
        val offset = orderedTokens.indexOf(target)
        if (offset < 0 || listState.layoutInfo.visibleItemsInfo.any { it.key == target }) return@LaunchedEffect
        val beforeSections = 2 + (if (commonAccountTemplates.isNotEmpty() || commonBillingAddress != null) 1 else 0) +
            (if (loadedGroups.isFailure) 1 else 0) + (if (contentMode) 1 else 0) + (if (saveError) 1 else 0)
        // Compose the new section in the next layout pass, outside this effect's coroutine.
        listState.requestScrollToItem(beforeSections + offset)
    }
    fun moveToken(from: String, to: String) {
        if (!active || latestSaveBusy || copyingWallet || editingWallet || addingAttachment) return
        if (from == primaryCredentialToken || to == primaryCredentialToken) return
        val current = orderedTokens.toMutableList()
        val fromIndex = current.indexOf(from); val toIndex = current.indexOf(to)
        if (fromIndex >= 0 && toIndex >= 0 && fromIndex != toIndex) {
            current.add(toIndex, current.removeAt(fromIndex))
            if (from.startsWith("CREDENTIAL:") || to.startsWith("CREDENTIAL:")) {
                val byToken = groups.associateBy { ProjectCredentialGroup.token(it.id) }
                groups = current.mapNotNull(byToken::get)
            }
            draft = draft.copy(customFields = EntryContentFields.withOrder(draft.customFields, current))
        }
    }
    fun addCredential() {
        if (!projectMode) {
            val primary = groups.firstOrNull() ?: ProjectCredentialGroup.Group()
            groups = listOf(primary.copy(username = draft.username, otp = draft.authenticatorKey,
                passwords = listOf(primary.passwords.first().copy(value = draft.password))))
            projectMode = true
        }
        groups = groups + ProjectCredentialGroup.Group()
    }
    val canAddCredential = onSaveProject != null && draft.loginType == VaultEntry.LOGIN_TYPE_PASSWORD && loadedGroups.isSuccess
    val canAddIndependent = !copyingWallet && !editingWallet && onSaveIndependent != null && draft.loginType == VaultEntry.LOGIN_TYPE_PASSWORD &&
        !projectMode && loadedGroups.isSuccess && loadedRows.size <= 1 && !addingAttachment && !saveBusy &&
        loadedRows.all { it.resolveOwnership() == com.monicapass.kmp.domain.VaultPasswordOwnership.MonicaLocal } &&
        draft.customFields.none { it.title == ProjectCredentialGroup.FIELD }
    val reorder = rememberReorderableLazyListState(listState) { from, to -> moveToken(from.key.toString(), to.key.toString()) }
    CompositionLocalProvider(LocalPasswordEmbeddedEditorContext provides walletEditorContext,
        LocalPasswordWalletCopyActions provides walletActions, LocalPasswordReduceAnimations provides reduceAnimations,
        LocalPasswordContentFiles provides PasswordContentFiles(onImportContentText, onExportContentText)) {
    val titleFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    var titleError by remember { mutableStateOf(false) }
    var titleFocusRequest by remember { mutableIntStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(titleFocusRequest) {
        if (titleFocusRequest > 0 && draft.title.isBlank()) {
            listState.requestScrollToItem(1) // Credentials follow the storage selector.
            androidx.compose.runtime.snapshotFlow { listState.layoutInfo.visibleItemsInfo.any { it.key == "credentials" } }
                .first { it }
            androidx.compose.runtime.withFrameNanos { }
            if (draft.title.isBlank()) titleFocus.requestFocus()
        }
    }
    val submitPassword: () -> Unit = {
                    if (canSave) {
                        val updated = draft.withSeparatedUsername(separatedUsername, preservedInternalFields)
                        if (saveAsProject) {
                            val savingGroups = if (projectMode) groups else groups.mapIndexed { index, group ->
                                if (index == 0) group.copy(username = updated.username, otp = updated.authenticatorKey,
                                    passwords = listOf(group.passwords.first().copy(value = updated.password))) else group
                            }
                            val result = runCatching { buildPasswordProjectSave(updated, savingGroups, loadedRows, projectId, entry?.id, preservePrivateRows) }
                            result.onSuccess { onSaveProject?.invoke(it.drafts, it.removedEntryIds, loadedRows) }.onFailure { saveError = true }
                        } else if (PasswordTemplateCodec.type(updated) == PasswordTemplateCodec.GPG_KEY) editorScope.launch {
                            validatingTemplate = true
                            try {
                                val values = PasswordTemplateCodec.gpgFields(updated)
                                val public = parsePasswordGpgKey(values.getValue("publicKey"))
                                if (updated.password.isNotBlank()) require(parsePasswordGpgKey(updated.password)["fingerprint"] == public["fingerprint"])
                                onSave(updated)
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { saveError = true }
                            finally { validatingTemplate = false }
                        } else onSave(updated)
                    } else if (draft.title.isBlank() && !saveBusy) {
                        titleError = true
                        titleFocusRequest++
                    }
    }
    RegisterDesktopCommand(DesktopCommand.SAVE, canSave || (draft.title.isBlank() && !saveBusy)) { submitPassword() }
    TrackDesktopEditorChanges("password", draft != originalDraft || groups != loadedGroups.getOrDefault(emptyList()) || projectMode != initiallyProject || independentSession != null || separatedUsername != extractSeparatedUsername(entry))
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val editorBg = if (desktop) MaterialTheme.colorScheme.surfaceContainerLowest else MaterialTheme.colorScheme.surface
    val railModifier = if (desktop) Modifier.widthIn(max = DesktopExpressive.maxEditorWidth).fillMaxWidth() else Modifier.fillMaxWidth()
    Scaffold(
        modifier = modifier.imePadding(),
        containerColor = editorBg,
        topBar = {
            PasswordEditorTopBar(
                editing = entry != null,
                loginType = draft.loginType,
                onLoginTypeChange = { draft = draft.copy(loginType = it) },
                isFavorite = draft.isFavorite,
                onFavoriteChange = { draft = draft.copy(isFavorite = !draft.isFavorite) },
                onBack = guardedBack,
            )
        },
        bottomBar = {
            if (desktop) {
                val colors = MaterialTheme.colorScheme
                Surface(color = colors.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = desktopHairlineColor())
                        Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                            Row(
                                modifier = Modifier.widthIn(max = DesktopExpressive.maxEditorWidth).fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (canAddIndependent) {
                                    FilledTonalButton(
                                        onClick = {
                                            independentSession = IndependentCredentialSession.start(
                                                draft.withSeparatedUsername(separatedUsername, preservedInternalFields),
                                                loadedRows, groups.firstOrNull()?.note.orEmpty(), attachmentOwner,
                                            )
                                        },
                                        modifier = Modifier.heightIn(min = 44.dp).testTag("password_independent_add"),
                                        shapes = ButtonDefaults.shapes(),
                                    ) {
                                        Icon(MonicaIcons.Action.add, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(stringResource(Res.string.migration_password_add_account))
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                Button(
                                    onClick = submitPassword,
                                    modifier = Modifier.heightIn(min = 44.dp).testTag("password_editor_save").semantics { contentDescription = saveLabel },
                                    shapes = ButtonDefaults.shapes(),
                                    colors = if (canSave) ButtonDefaults.buttonColors() else ButtonDefaults.buttonColors(
                                        containerColor = colors.surfaceContainerHigh,
                                        contentColor = colors.onSurfaceVariant,
                                    ),
                                ) {
                                    Icon(MonicaIcons.Action.save, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(Res.string.save))
                                }
                            }
                        }
                    }
                }
            }
        },
        floatingActionButton = {
            if (!desktop) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (canAddIndependent) SmallFloatingActionButton(onClick = {
                        independentSession = IndependentCredentialSession.start(draft.withSeparatedUsername(separatedUsername, preservedInternalFields),
                            loadedRows, groups.firstOrNull()?.note.orEmpty(), attachmentOwner)
                    },
                        modifier = Modifier.size(48.dp).testTag("password_independent_add"),
                        shape = FloatingActionButtonDefaults.smallShape,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer) {
                        Icon(MonicaIcons.Action.add, stringResource(Res.string.migration_password_add_account))
                    }
                    ExtendedFloatingActionButton(
                        onClick = submitPassword,
                        modifier = Modifier.testTag("password_editor_save").semantics { contentDescription = saveLabel },
                        shape = FloatingActionButtonDefaults.extendedFabShape,
                        containerColor = if (canSave) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = if (canSave) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        icon = { Icon(MonicaIcons.Action.save, contentDescription = null) },
                        text = { Text(stringResource(Res.string.save)) },
                    )
                }
            }
        },
    ) { padding ->
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
        val inset = if (maxWidth < 520.dp) 12.dp else 24.dp
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag(if (contentMode) "password_content_editor" else "password_classic_editor"),
            state = listState,
            horizontalAlignment = if (desktop) Alignment.CenterHorizontally else Alignment.Start,
            contentPadding = PaddingValues(
                start = if (desktop) inset else 12.dp,
                end = if (desktop) inset + 6.dp else 12.dp,
                top = if (desktop) 12.dp else 0.dp,
                bottom = if (desktop) 32.dp else 120.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(if (desktop) 12.dp else if (contentMode) 2.dp else 16.dp),
        ) {
            item("storage") {
                Box(railModifier) {
                    PasswordEditorStorageCard(draft.category, { draft = draft.copy(category = it,
                        categoryId = categories.firstOrNull { category -> category.name == it }?.id) }, categories)
                }
            }
            item("credentials") {
                Box(railModifier) {
                    PasswordCredentialsSection(
                        draft = draft,
                        titleFocus = titleFocus, titleError = titleError && draft.title.isBlank(),
                        onChange = { draft = it; if (it.title.isNotBlank()) titleError = false },
                        onGeneratePassword = onGeneratePassword,
                        appDiscoveryAvailable = appDiscoveryAvailable,
                        faviconDiscoveryAvailable = faviconDiscoveryAvailable,
                        onDiscoverApps = onDiscoverApps,
                        onDiscoverFavicon = onDiscoverFavicon,
                        separateUsernameAccountEnabled = customization.separateUsernameAccountEnabled,
                        separatedUsername = separatedUsername,
                        onSeparatedUsernameChange = { separatedUsername = it },
                        showSecurityVerification = showSecurityVerification,
                        showNotes = showCategoryAndNotes && !contentMode,
                        showCredentialFields = !projectMode,
                        relatedEntries = relatedEntries,
                        contentMode = contentMode,
                        credentialNote = groups.firstOrNull()?.note.orEmpty(),
                        onCredentialNoteChange = { note ->
                            val primary = groups.firstOrNull() ?: ProjectCredentialGroup.Group()
                            groups = listOf(primary.copy(username = draft.username, otp = draft.authenticatorKey, note = note,
                                passwords = listOf(primary.passwords.first().copy(value = draft.password)))) + groups.drop(1)
                        },
                        commonAccountTemplates = commonAccountTemplates,
                        onScanOtp = onScanOtp,

                        onAddPassword = if (onSaveProject != null && loadedGroups.isSuccess) ({
                            val primary = groups.firstOrNull() ?: ProjectCredentialGroup.Group()
                            groups = listOf(primary.copy(username = draft.username, otp = draft.authenticatorKey,
                                passwords = listOf(primary.passwords.first().copy(value = draft.password)) + ProjectCredentialGroup.Password()))
                            projectMode = true
                        }) else null,
                    )
                }
            }
            if (commonAccountTemplates.isNotEmpty() || commonBillingAddress != null) item("common-accounts") {
                Box(railModifier) {
                    PasswordCommonAccountPicker(commonAccountTemplates, commonBillingAddress,
                        onSelect = { template ->
                            draft = when (template.type) {
                                "EMAIL" -> draft.copy(email = template.content)
                                "PHONE" -> draft.copy(phone = template.content)
                                "ACCOUNT", "NAME" -> draft.copy(username = template.content)
                                "PASSWORD" -> draft.copy(password = template.content)
                                else -> draft
                            }
                            if (projectMode && groups.isNotEmpty() && template.type in setOf("ACCOUNT", "NAME", "PASSWORD")) {
                                val primary = groups.first()
                                groups = listOf(if (template.type == "PASSWORD") primary.copy(passwords = primary.passwords.mapIndexed { index, password ->
                                    if (index == 0) password.copy(value = template.content) else password
                                }) else primary.copy(username = template.content)) + groups.drop(1)
                            }
                        }, onBillingAddress = { address -> draft = draft.copy(addressLine = address.streetAddress,
                            city = address.city, state = address.stateProvince, zipCode = address.postalCode, country = address.country,
                            email = address.email.ifBlank { draft.email }, phone = address.phone.ifBlank { draft.phone }) })
                }
            }
            if (loadedGroups.isFailure) item("project-unreadable") {
                Box(railModifier) {
                    if (desktop) {
                        DesktopInlineBanner(MonicaIcons.Field.warning, stringResource(Res.string.migration_project_credential_unreadable), tone = DesktopBannerTone.ERROR)
                    } else {
                        Text(stringResource(Res.string.migration_project_credential_unreadable), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (contentMode) item("add-content") { Box(railModifier) { PasswordAddContentButton { contentMenu = true } } }
            if (saveError) item("project-save-error") {
                Box(railModifier) {
                    if (desktop) {
                        DesktopInlineBanner(MonicaIcons.Field.warning, stringResource(Res.string.migration_password_save_conflict), tone = DesktopBannerTone.ERROR)
                    } else {
                        Text(stringResource(Res.string.migration_password_save_conflict), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            orderedTokens.forEach { token -> item(token) {
                ReorderableItem(reorder, token, animateItemModifier = if (reduceAnimations) Modifier else Modifier.animateItem()) { dragging ->
                    val reorderEnabled = contentMode && token != primaryCredentialToken && !saveBusy && !copyingWallet && !editingWallet && !addingAttachment
                    val dragModifier = if (contentMode && !isDesktopUi) Modifier.longPressDraggableHandle(enabled = reorderEnabled) else Modifier
                    val group = groups.firstOrNull { ProjectCredentialGroup.token(it.id) == token }
                    val dragHandle = if (isDesktopUi && contentMode && token != primaryCredentialToken)
                        Modifier.testTag("password_editor_drag_$token").draggableHandle(enabled = reorderEnabled) else null
                    DesktopEditorReorderableContent(railModifier.then(dragModifier).passwordContentSizeMotion()
                        .testTag("password_editor_content_$token"),
                        handleModifier = if (group != null) dragHandle else null) {
                        val stored = blocks.firstOrNull { it.token == token }
                        when {
                            group != null && loadedGroups.isSuccess -> PasswordProjectCredentialEditor(group,
                                onChange = { updated -> groups = groups.map { if (it.id == updated.id) updated else it } },
                                onRemove = if (groups.size > 1) ({ groups = groups.filterNot { it.id == group.id } }) else null,
                                onGeneratePassword = onGeneratePassword, primary = group.id == groups.firstOrNull()?.id)
                            stored != null -> PasswordContentBlockEditor(stored, dragHandle = dragHandle,
                                onChange = { block -> runCatching { PasswordContentBlocks.put(draft.customFields, block) }
                                    .onSuccess { draft = draft.copy(customFields = it); saveError = false }.onFailure { saveError = true } },
                                onDelete = { draft = draft.copy(customFields = PasswordContentBlocks.remove(draft.customFields, stored.token)) })
                            else -> PasswordContentSection.entries.firstOrNull { it.name == token }?.let { section ->
                                val index = orderedTokens.indexOf(token)
                                PasswordContentPanel(section, passwordSectionSummary(section, draft), dragHandle = dragHandle,
                                    requestedOpen = openSection == section, onOpenHandled = { openSection = null },
                                    editorContent = if (walletEditorContext != null && embeddedPasswordKind(section)?.let { it != EmbeddedWalletContent.Kind.NOTE } == true)
                                        ({ dismiss -> PasswordEmbeddedWalletDirectEditor(draft, requireNotNull(embeddedPasswordKind(section)), walletEditorContext, dismiss) }) else null,
                                    onMoveUp = if (index > 0) ({ moveToken(token, orderedTokens[index - 1]) }) else null,
                                    onMoveDown = if (index < orderedTokens.lastIndex) ({ moveToken(token, orderedTokens[index + 1]) }) else null,
                                    onRemove = {
                                        draft = removePasswordContentSection(draft, section)
                                        addedSections = addedSections - section
                                    }) {
                                    PasswordOptionalEditorSection(section, draft, { draft = it }, availableNotes, createId,
                                        addingAttachment, onAddAttachment = {
                                            if (!addingAttachment) editorScope.launch {
                                                addingAttachment = true
                                                try { onPrepareAttachment(attachmentOwner)?.let { attachment ->
                                                    draft = currentDraft.copy(attachments = currentDraft.attachments + attachment, attachmentDraftOwnerId = attachmentOwner)
                                                } } finally { addingAttachment = false }
                                            }
                                        }, onLoadAttachmentPreview = { id -> onLoadAttachmentPreview(attachmentOwner, id) })
                                }
                            }
                        }
                    }
                }
            } }
            if (!contentMode && (draft.boundNoteId != null || PasswordContentSection.BOUND_NOTE in addedSections)) item("bound-note") {
                Box(railModifier) {
                    PasswordBoundNoteSection(draft.boundNoteId, availableNotes, onOpen = null, onBind = { draft = draft.copy(boundNoteId = it) })
                }
            }
            if (!contentMode && (draft.attachments.isNotEmpty() || PasswordContentSection.ATTACHMENTS in addedSections)) item("attachments") {
                Box(railModifier) {
                    PasswordOptionalEditorSection(PasswordContentSection.ATTACHMENTS, draft, { draft = it }, availableNotes, createId,
                        addingAttachment, onAddAttachment = {
                            if (!addingAttachment) editorScope.launch {
                                addingAttachment = true
                                try { onPrepareAttachment(attachmentOwner)?.let { attachment ->
                                    draft = currentDraft.copy(attachments = currentDraft.attachments + attachment, attachmentDraftOwnerId = attachmentOwner)
                                } } finally { addingAttachment = false }
                            }
                        }, onLoadAttachmentPreview = { id -> onLoadAttachmentPreview(attachmentOwner, id) })
                }
            }
            if (missingRequiredFields.isNotEmpty()) {
                item("required-warning") {
                    Box(railModifier) {
                        if (desktop) {
                            DesktopInlineBanner(
                                MonicaIcons.Field.warning,
                                stringResource(Res.string.kmp_editor_required_fields, missingRequiredFields.joinToString(", ")),
                                tone = DesktopBannerTone.ERROR,
                            )
                        } else {
                            Text(
                                stringResource(Res.string.kmp_editor_required_fields, missingRequiredFields.joinToString(", ")),
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 12.dp),
                            )
                        }
                    }
                }
            }
            if (!contentMode) item("advanced-toggle") {
                Box(railModifier) {
                    TextButton(onClick = { advancedExpanded = !advancedExpanded }, modifier = Modifier.fillMaxWidth()) {
                        Icon(if (advancedExpanded) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore, null)
                        Text(stringResource(Res.string.advanced_options), modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
            if (!contentMode && (advancedExpanded || addedSections.any { it in setOf(PasswordContentSection.CONTACT, PasswordContentSection.ADDRESS, PasswordContentSection.PAYMENT, PasswordContentSection.CUSTOM_FIELDS) })) {
                if (showPersonalInfo || showAddressInfo) {
                    item("personal") {
                        Box(railModifier) { PersonalEditorSection(draft, { draft = it }, showPersonalInfo, showAddressInfo) }
                    }
                }
                if (showPaymentInfo) {
                    item("payment") { Box(railModifier) { PaymentEditorSection(draft, { draft = it }) } }
                }
                item("custom") {
                    Box(railModifier) {
                        CustomFieldsEditorSection(
                            fields = editablePasswordCustomFields(draft.customFields),
                            onChange = { draft = draft.copy(customFields = replaceEditablePasswordCustomFields(draft.customFields, it)) },
                            onAdd = {
                                val field = VaultCustomField(
                                    id = createId(), title = "", value = "", sortOrder = draft.customFields.size,
                                )
                                draft = draft.copy(customFields = draft.customFields + field)
                            },
                        )
                    }
                }
            }
        }
        DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
    if (contentMenu) PasswordContentMenu(
        onDismiss = { contentMenu = false },
        onAddSection = { section -> addedSections = addedSections + section; openSection = section },
        onAddCredential = if (canAddCredential) ::addCredential else null,
        onAddBlock = { kind -> newBlock = PasswordContentBlocks.create(kind) },
    )
    newBlock?.let { block -> PasswordContentBlockEditor(PasswordContentBlocks.Stored(PasswordContentBlocks.token(block.id), block),
        onChange = { saved ->
            runCatching { EntryContentFields.withOrder(PasswordContentBlocks.put(draft.customFields, saved),
                EntryContentFields.order(draft.customFields) + PasswordContentBlocks.token(saved.id)) }
                .onSuccess { draft = draft.copy(customFields = it); newBlock = null }
                .onFailure { saveError = true }
        }, onDelete = { newBlock = null }, initiallyOpen = true, showCard = false, onEditorDismiss = { newBlock = null }) }
    }
}

private fun passwordTemplateCanSave(draft: PasswordEntryDraft, existing: VaultEntry?): Boolean = runCatching {
    when (PasswordTemplateCodec.type(draft)) {
        PasswordTemplateCodec.API_KEY -> draft.password.isNotBlank()
        PasswordTemplateCodec.GPG_KEY -> PasswordTemplateCodec.gpgFields(draft)["publicKey"].orEmpty().isNotBlank()
        VaultEntry.LOGIN_TYPE_SSH_KEY -> passwordSshTemplateObject(draft.sshKeyData)?.let { raw ->
            listOf("publicKeyOpenSsh", "privateKeyOpenSsh").any { (raw[it] as? JsonPrimitive)?.content?.isNotBlank() == true }
        } ?: (existing?.loginType == VaultEntry.LOGIN_TYPE_SSH_KEY && draft.sshKeyData == existing.sshKeyData && draft.password == existing.password)
        VaultEntry.LOGIN_TYPE_WIFI -> (WifiMetadataCodec.read(draft.wifiMetadata) != null ||
            (existing?.loginType == VaultEntry.LOGIN_TYPE_WIFI && draft.wifiMetadata == existing.wifiMetadata)) && draft.title.isNotBlank()
        else -> true
    }
}.getOrDefault(false)
