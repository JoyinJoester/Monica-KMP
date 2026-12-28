package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import com.monicapass.kmp.ui.components.connectedRowShape
import androidx.compose.material.icons.filled.Notes
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PasswordTags
import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.domain.PasswordGeneratorPolicy
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultLinkedApp
import com.monicapass.kmp.domain.VaultCommonAccountTemplate
import com.monicapass.kmp.platform.DiscoveredApp
import com.monicapass.kmp.platform.DiscoveredFavicon
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.icons.EntryIconContent
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
private fun PasswordTagField(draft: PasswordEntryDraft, onChange: (PasswordEntryDraft) -> Unit, grouped: Boolean = false) {
    val tags = PasswordTags.read(draft.customFields)
    var text by remember { mutableStateOf(tags.joinToString(", ")) }
    LaunchedEffect(tags) { if (PasswordTags.parse(text) != tags) text = tags.joinToString(", ") }
    PasswordCredentialField(text, {
        text = it
        onChange(draft.copy(customFields = PasswordTags.update(draft.customFields, it)))
    }, stringResource(Res.string.note_tags), Modifier.fillMaxWidth().testTag("password_tags"),
        icon = Icons.AutoMirrored.Filled.Label,
        shape = connectedRowShape(first = !grouped, last = true, outer = 16.dp))
}

@Composable
internal fun PasswordCredentialsSection(
    draft: PasswordEntryDraft,
    onChange: (PasswordEntryDraft) -> Unit,
    onGeneratePassword: (PasswordGeneratorPolicy) -> String,
    appDiscoveryAvailable: Boolean,
    faviconDiscoveryAvailable: Boolean,
    onDiscoverApps: suspend (String) -> List<DiscoveredApp>,
    onDiscoverFavicon: suspend (String) -> DiscoveredFavicon?,
    separateUsernameAccountEnabled: Boolean,
    separatedUsername: String,
    onSeparatedUsernameChange: (String) -> Unit,
    showSecurityVerification: Boolean,
    showNotes: Boolean,
    showCredentialFields: Boolean = true,
    relatedEntries: List<VaultEntry> = emptyList(),
    onAddPassword: (() -> Unit)? = null,
    contentMode: Boolean = false,
    credentialNote: String = "",
    onCredentialNoteChange: (String) -> Unit = {},
    commonAccountTemplates: List<VaultCommonAccountTemplate> = emptyList(),
    onScanOtp: (((String) -> Unit) -> Unit)? = null,
    showCommonFields: Boolean = true,
    showTags: Boolean = true,
    titleFocus: androidx.compose.ui.focus.FocusRequester? = null,
    titleError: Boolean = false,
    usernameModifier: Modifier = Modifier.fillMaxWidth(),
) {
    var passwordVisible by remember { mutableStateOf(false) }
    var otpVisible by remember { mutableStateOf(false) }
    var generatorOpen by remember { mutableStateOf(false) }
    var generatorPolicy by remember { mutableStateOf(PasswordGeneratorPolicy()) }
    var appPickerOpen by remember { mutableStateOf(false) }
    var appFieldsVisible by remember { mutableStateOf(draft.appName.isNotBlank() || draft.appPackageName.isNotBlank()) }
    var faviconBusy by remember { mutableStateOf(false) }
    var iconPickerOpen by remember { mutableStateOf(false) }
    var iconRequestId by remember { mutableStateOf(0) }
    val latestDraft by rememberUpdatedState(draft)
    val scope = rememberCoroutineScope()
    fun fetchIcon() {
        if (!faviconDiscoveryAvailable || faviconBusy || draft.website.isBlank()) return
        val requestedWebsite = draft.website
        val requestId = ++iconRequestId
        faviconBusy = true
        scope.launch {
            try {
                onDiscoverFavicon(requestedWebsite)?.let { favicon ->
                    if (latestDraft.website == requestedWebsite && iconRequestId == requestId) {
                        onChange(latestDraft.copy(customIconType = VaultEntry.ICON_TYPE_FAVICON, customIconValue = favicon.iconUrl))
                    }
                }
            } finally {
                faviconBusy = false
            }
        }
    }
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val outerCorner = if (desktop) 16.dp else 24.dp
    Column(Modifier.fillMaxWidth().padding(vertical = if (contentMode && !desktop) 12.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (desktop) {
            com.monicapass.kmp.ui.desktop.DesktopSectionHeader(
                stringResource(Res.string.section_credentials),
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        } else {
            Text(
                stringResource(Res.string.section_credentials),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(if (desktop) 8.dp else if (contentMode) 2.dp else 12.dp)) {
        if (showCommonFields) {
        Row(Modifier.fillMaxWidth().padding(bottom = if (contentMode && !desktop) 8.dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            com.monicapass.kmp.ui.desktop.DesktopTooltip(stringResource(Res.string.custom_icon_button)) {
                FilledTonalIconButton(
                    onClick = { iconPickerOpen = true },
                    enabled = !faviconBusy,
                    shape = if (desktop) RoundedCornerShape(14.dp) else IconButtonDefaults.filledShape,
                    modifier = Modifier.size(56.dp).testTag("password_editor_icon"),
                ) {
                    EntryIconContent(draft.customIconType, draft.customIconValue, draft.website, draft.title, draft.appPackageName,
                        defaultIcon = MonicaIcons.Action.image, contentDescription = stringResource(Res.string.custom_icon_button))
                }
            }
            PasswordCredentialField(
                draft.title,
                { onChange(draft.copy(title = it)) },
                stringResource(Res.string.title_required),
                Modifier.weight(1f).then(titleFocus?.let { Modifier.focusRequester(it) } ?: Modifier),
                shape = RoundedCornerShape(if (desktop) 14.dp else if (contentMode) 24.dp else 12.dp),
                isError = titleError,
            )
        }
        if (titleError) Text(stringResource(Res.string.error_title_required), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 4.dp))
        PasswordUrlRows(draft, onChange, contentMode, onBindApp = {
            appFieldsVisible = true
            if (appDiscoveryAvailable) appPickerOpen = true
        })
        }
        val groupedTags = desktop && showTags && !showCommonFields
        if (desktop && showTags && showCommonFields) PasswordTagField(draft, onChange)
        if (showCredentialFields) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (draft.loginType == VaultEntry.LOGIN_TYPE_PASSWORD || draft.loginType == VaultEntry.LOGIN_TYPE_SSO) {
                PasswordCredentialField(
                    draft.username, { onChange(draft.copy(username = it)) },
                    stringResource(if (separateUsernameAccountEnabled) Res.string.account_name else Res.string.username),
                    modifier = usernameModifier,
                    icon = MonicaIcons.Field.account,
                    shape = RoundedCornerShape(topStart = outerCorner, topEnd = outerCorner, bottomStart = 4.dp, bottomEnd = 4.dp),
                    trailing = { PasswordUsernameActions(draft.username, commonAccountTemplates,
                        onGenerate = { onGeneratePassword(PasswordGeneratorPolicy(length = 12, includeUppercase = false, includeLowercase = true, includeDigits = true, includeSymbols = false)) },
                        onChange = { onChange(draft.copy(username = it)) }) },
                )
                if (separateUsernameAccountEnabled) {
                    PasswordCredentialField(separatedUsername, onSeparatedUsernameChange, stringResource(Res.string.username), icon = MonicaIcons.Field.account, shape = RoundedCornerShape(4.dp))
                }
            }
            if (draft.loginType == VaultEntry.LOGIN_TYPE_PASSWORD) {
                PasswordCredentialField(
                    draft.password, { onChange(draft.copy(password = it)) }, stringResource(Res.string.password),
                    icon = MonicaIcons.Navigation.passwords, shape = RoundedCornerShape(4.dp), keyboardType = KeyboardType.Password,
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailing = { PasswordEditorSecretActions(passwordVisible, { passwordVisible = !passwordVisible }, { generatorOpen = true }) },
                )
            }
            PasswordSpecialTypeFields(draft, onChange)
            if (draft.loginType == VaultEntry.LOGIN_TYPE_SSO) {
                PasswordSsoReferencePicker(draft.ssoRefEntryId, relatedEntries) { onChange(draft.copy(ssoRefEntryId = it)) }
            }
            if (showSecurityVerification) PasswordEditorOtpField(draft.authenticatorKey,
                onChange = { onChange(latestDraft.copy(authenticatorKey = it)) }, onScan = onScanOtp)
            if (contentMode && draft.loginType == VaultEntry.LOGIN_TYPE_PASSWORD) PasswordCredentialField(
                credentialNote, onCredentialNoteChange, stringResource(Res.string.migration_credential_note),
                icon = Icons.Default.Notes, minLines = if (desktop) 1 else 2, singleLine = false, maxLines = 6,
                shape = connectedRowShape(first = false, last = !groupedTags, outer = outerCorner))
            if (groupedTags) PasswordTagField(draft, onChange, grouped = true)
            if (showNotes) {
                PasswordCredentialField(
                    draft.notes, { onChange(draft.copy(notes = it)) }, stringResource(Res.string.notes),
                    icon = MonicaIcons.Field.notes, minLines = 2,
                    shape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = outerCorner, bottomEnd = outerCorner),
                )
            }
        }
        if (showCredentialFields && draft.loginType == VaultEntry.LOGIN_TYPE_PASSWORD && onAddPassword != null) {
            if (desktop) {
                OutlinedButton(
                    onClick = onAddPassword,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
                ) {
                    Icon(MonicaIcons.Action.add, null, Modifier.size(18.dp))
                    Text(stringResource(Res.string.migration_password_add_password), Modifier.padding(start = 8.dp))
                }
            } else {
                TextButton(onClick = onAddPassword, modifier = Modifier.fillMaxWidth()) {
                    Icon(MonicaIcons.Action.add, null)
                    Text(stringResource(Res.string.migration_password_add_password), Modifier.padding(start = 8.dp))
                }
            }
        }
        if (showCommonFields && (appFieldsVisible || draft.linkedApps.isNotEmpty())) {
            EditorSection(stringResource(Res.string.section_app_association)) {
                EditorField(draft.appPackageName, { onChange(draft.copy(appPackageName = it)) }, stringResource(Res.string.app_package_name))
                EditorField(draft.appName, { onChange(draft.copy(appName = it)) }, stringResource(Res.string.app_selector_app_name_optional))
                draft.linkedApps.forEach { app ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(app.appName.ifBlank { app.packageName }, Modifier.weight(1f))
                        IconButton(onClick = {
                            onChange(draft.copy(linkedApps = draft.linkedApps.filterNot { it.packageName == app.packageName }))
                        }) { Icon(MonicaIcons.Action.clear, stringResource(Res.string.migration_password_unlink)) }
                    }
                }
                TextButton(onClick = {
                    if (draft.appPackageName.isNotBlank() && draft.linkedApps.none { it.packageName == draft.appPackageName }) {
                        onChange(draft.copy(linkedApps = draft.linkedApps + VaultLinkedApp(draft.appPackageName.trim(), draft.appName.trim(), draft.linkedApps.isEmpty())))
                    }
                }, enabled = draft.appPackageName.isNotBlank()) { Text(stringResource(Res.string.bind_app)) }
            }
        }
    }
    }
    if (iconPickerOpen) PasswordIconPicker(draft.customIconType, draft.customIconValue,
        canFetchFavicon = faviconDiscoveryAvailable && draft.website.isNotBlank(),
        onFetchFavicon = { iconPickerOpen = false; fetchIcon() },
        onDismiss = { iconPickerOpen = false },
        onSelect = { type, value -> iconRequestId++; onChange(latestDraft.copy(customIconType = type, customIconValue = value)); iconPickerOpen = false })
    if (generatorOpen) {
        PasswordGeneratorDialog(generatorPolicy, { generatorPolicy = it }, { generatorOpen = false }) {
            onChange(draft.copy(password = onGeneratePassword(generatorPolicy)))
            passwordVisible = true
            generatorOpen = false
        }
    }
    if (appPickerOpen) {
        PasswordEditorAppPicker(onDiscoverApps, onDismiss = { appPickerOpen = false }) { app ->
            val existing = draft.linkedApps.filterNot { it.packageName == app.packageName }
            onChange(draft.copy(appPackageName = app.packageName, appName = app.label,
                linkedApps = existing + VaultLinkedApp(app.packageName, app.label, existing.isEmpty())))
            appPickerOpen = false
        }
    }
}

@Composable
private fun PasswordSpecialTypeFields(draft: PasswordEntryDraft, onChange: (PasswordEntryDraft) -> Unit) {
    when (draft.loginType.uppercase()) {
        VaultEntry.LOGIN_TYPE_SSO -> PasswordCredentialField(draft.ssoProvider, { onChange(draft.copy(ssoProvider = it)) }, stringResource(Res.string.sso_provider_label))
        VaultEntry.LOGIN_TYPE_WIFI, VaultEntry.LOGIN_TYPE_SSH_KEY -> PasswordStructuredTemplateFields(draft, onChange)
        "API_KEY", "GPG_KEY" -> PasswordApiGpgTemplateFields(draft, onChange)
        VaultEntry.LOGIN_TYPE_BARCODE -> PasswordCredentialField(draft.barcodePayload, { onChange(draft.copy(barcodePayload = it)) }, stringResource(Res.string.barcode_payload_label), minLines = 3)
    }
}
