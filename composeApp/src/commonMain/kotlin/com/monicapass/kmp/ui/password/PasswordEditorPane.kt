package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.domain.PasswordGeneratorPolicy
import com.monicapass.kmp.domain.PresetCustomFieldPreference
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.platform.DiscoveredApp
import com.monicapass.kmp.platform.DiscoveredFavicon
import kotlinx.coroutines.launch

private data class LoginTypeOption(val value: String, val label: String)

private val loginTypeOptions = listOf(
    LoginTypeOption(VaultEntry.LOGIN_TYPE_PASSWORD, "账号密码"),
    LoginTypeOption(VaultEntry.LOGIN_TYPE_SSO, "第三方登录"),
    LoginTypeOption(VaultEntry.LOGIN_TYPE_WIFI, "Wi-Fi"),
    LoginTypeOption(VaultEntry.LOGIN_TYPE_SSH_KEY, "SSH 密钥"),
    LoginTypeOption(VaultEntry.LOGIN_TYPE_BARCODE, "条码"),
)

@OptIn(ExperimentalMaterial3Api::class)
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
) {
    var draft by remember(entry?.id, customization.presetCustomFields) {
        mutableStateOf(initialCustomizedDraft(entry, customization))
    }
    var separatedUsername by remember(entry?.id) {
        mutableStateOf(extractSeparatedUsername(entry))
    }
    val preservedInternalFields = remember(entry?.id) {
        entry?.customFields.orEmpty().filter { field ->
            field.title == VaultCustomField.MANUAL_STACK_GROUP_FIELD_TITLE ||
                field.title == VaultCustomField.NO_STACK_FIELD_TITLE
        }
    }
    var nextCustomFieldId by remember(entry?.id) {
        mutableIntStateOf(draft.customFields.size + 1)
    }
    val missingRequiredFields = missingRequiredCustomFieldNames(draft.customFields)
    val isBarcodeMode = draft.loginType == VaultEntry.LOGIN_TYPE_BARCODE
    val showPersonalInfo = !isBarcodeMode &&
        (customization.passwordFieldPersonalInfo || draft.email.isNotBlank() || draft.phone.isNotBlank())
    val showAddressInfo = !isBarcodeMode && (customization.passwordFieldAddressInfo ||
        listOf(draft.addressLine, draft.city, draft.state, draft.zipCode, draft.country).any(String::isNotBlank))
    val showPaymentInfo = !isBarcodeMode && (customization.passwordFieldPaymentInfo ||
        listOf(draft.creditCardNumber, draft.creditCardHolder, draft.creditCardExpiry, draft.creditCardCVV)
            .any(String::isNotBlank))
    val showSecurityVerification = !isBarcodeMode &&
        (customization.passwordFieldSecurityVerification || draft.authenticatorKey.isNotBlank())
    val showCategoryAndNotes = customization.passwordFieldCategoryAndNotes ||
        draft.category != "未分类" || draft.notes.isNotBlank()
    val showAppBinding = customization.passwordFieldAppBinding ||
        draft.appName.isNotBlank() || draft.appPackageName.isNotBlank()

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(if (entry == null) "新增密码" else "编辑密码") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(MonicaIcons.Navigation.back, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item("login") {
                LoginEditorSection(
                    draft = draft,
                    onChange = { draft = it },
                    onGeneratePassword = onGeneratePassword,
                    appDiscoveryAvailable = appDiscoveryAvailable,
                    faviconDiscoveryAvailable = faviconDiscoveryAvailable,
                    onDiscoverApps = onDiscoverApps,
                    onDiscoverFavicon = onDiscoverFavicon,
                    separateUsernameAccountEnabled = customization.separateUsernameAccountEnabled,
                    separatedUsername = separatedUsername,
                    onSeparatedUsernameChange = { separatedUsername = it },
                    showCategoryAndNotes = showCategoryAndNotes,
                    showAppBinding = showAppBinding,
                )
            }
            if (showPersonalInfo || showAddressInfo) {
                item("personal") {
                    PersonalEditorSection(
                        draft = draft,
                        onChange = { draft = it },
                        showPersonalInfo = showPersonalInfo,
                        showAddressInfo = showAddressInfo,
                    )
                }
            }
            if (showPaymentInfo) {
                item("payment") {
                    PaymentEditorSection(draft = draft, onChange = { draft = it })
                }
            }
            if (showSecurityVerification || showCategoryAndNotes) {
                item("security") {
                    SecurityEditorSection(
                        draft = draft,
                        onChange = { draft = it },
                        showSecurityVerification = showSecurityVerification,
                        showCategoryAndNotes = showCategoryAndNotes,
                    )
                }
            }
            item("custom") {
                CustomFieldsEditorSection(
                    fields = draft.customFields,
                    onChange = { draft = draft.copy(customFields = it) },
                    onAdd = {
                        val field = VaultCustomField(
                            id = "local-field-${nextCustomFieldId++}",
                            title = "",
                            value = "",
                            sortOrder = draft.customFields.size,
                        )
                        draft = draft.copy(customFields = draft.customFields + field)
                    },
                )
            }
            if (missingRequiredFields.isNotEmpty()) {
                item("required-warning") {
                    Text(
                        text = "请填写必填预设字段：${missingRequiredFields.joinToString("、")}",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            item("save") {
                Button(
                    onClick = { onSave(draft.withSeparatedUsername(separatedUsername, preservedInternalFields)) },
                    enabled = draft.canSave && missingRequiredFields.isEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("保存")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LoginEditorSection(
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
    showCategoryAndNotes: Boolean,
    showAppBinding: Boolean,
) {
    var typeExpanded by remember { mutableStateOf(false) }
    var passwordVisible by remember { mutableStateOf(false) }
    var generatorOpen by remember { mutableStateOf(false) }
    var generatorPolicy by remember { mutableStateOf(PasswordGeneratorPolicy()) }
    var appPickerOpen by remember { mutableStateOf(false) }
    var appQuery by remember { mutableStateOf("") }
    var discoveredApps by remember { mutableStateOf<List<DiscoveredApp>>(emptyList()) }
    var discoveryBusy by remember { mutableStateOf(false) }
    val discoveryScope = rememberCoroutineScope()
    fun searchApps() {
        if (discoveryBusy) return
        discoveryBusy = true
        discoveryScope.launch {
            discoveredApps = runCatching { onDiscoverApps(appQuery) }.getOrDefault(emptyList())
            discoveryBusy = false
        }
    }
    EditorSection("登录信息") {
        EditorField(draft.title, { onChange(draft.copy(title = it)) }, "名称")
        ExposedDropdownMenuBox(
            expanded = typeExpanded,
            onExpandedChange = { typeExpanded = it },
        ) {
            OutlinedTextField(
                value = loginTypeOptions.firstOrNull { it.value == draft.loginType }?.label
                    ?: draft.loginType,
                onValueChange = {},
                modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
                readOnly = true,
                label = { Text("登录类型") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(typeExpanded) },
            )
            ExposedDropdownMenu(
                expanded = typeExpanded,
                onDismissRequest = { typeExpanded = false },
            ) {
                loginTypeOptions.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label) },
                        onClick = {
                            onChange(draft.copy(loginType = option.value))
                            typeExpanded = false
                        },
                    )
                }
            }
        }
        if (draft.loginType == VaultEntry.LOGIN_TYPE_PASSWORD ||
            draft.loginType == VaultEntry.LOGIN_TYPE_SSO
        ) {
            EditorField(
                draft.username,
                { onChange(draft.copy(username = it)) },
                if (separateUsernameAccountEnabled) "账号" else "用户名",
            )
            if (separateUsernameAccountEnabled) {
                EditorField(separatedUsername, onSeparatedUsernameChange, "用户名")
            }
        }
        if (draft.loginType == VaultEntry.LOGIN_TYPE_PASSWORD) {
            SecretEditorField(
                draft.password,
                { onChange(draft.copy(password = it)) },
                "密码",
                passwordVisible,
                { passwordVisible = !passwordVisible },
                onGenerate = { generatorOpen = true },
            )
        }
        if (draft.loginType == VaultEntry.LOGIN_TYPE_SSO) {
            EditorField(draft.ssoProvider, { onChange(draft.copy(ssoProvider = it)) }, "SSO 提供商")
        }
        when (draft.loginType) {
            VaultEntry.LOGIN_TYPE_WIFI -> EditorField(
                draft.wifiMetadata,
                { onChange(draft.copy(wifiMetadata = it)) },
                "Wi-Fi 数据",
                minLines = 3,
            )
            VaultEntry.LOGIN_TYPE_SSH_KEY -> EditorField(
                draft.sshKeyData,
                { onChange(draft.copy(sshKeyData = it)) },
                "SSH 密钥数据",
                minLines = 4,
            )
            VaultEntry.LOGIN_TYPE_BARCODE -> EditorField(
                draft.barcodePayload,
                { onChange(draft.copy(barcodePayload = it)) },
                "条码内容",
                minLines = 3,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            EditorField(
                draft.website,
                { onChange(draft.copy(website = it)) },
                "网站",
                Modifier.weight(1f),
            )
            if (faviconDiscoveryAvailable) {
                IconButton(
                    onClick = {
                        discoveryScope.launch {
                            onDiscoverFavicon(draft.website)?.let { favicon ->
                                onChange(
                                    draft.copy(
                                        customIconType = VaultEntry.ICON_TYPE_FAVICON,
                                        customIconValue = favicon.iconUrl,
                                    ),
                                )
                            }
                        }
                    },
                    enabled = draft.website.isNotBlank(),
                ) {
                    Icon(MonicaIcons.Field.website, contentDescription = "获取网站图标")
                }
            }
        }
        EditorField(
            draft.websites.joinToString("\n"),
            { onChange(draft.copy(websites = it.lines())) },
            "其他网站",
            minLines = 2,
        )
        if (showCategoryAndNotes) {
            EditorField(draft.category, { onChange(draft.copy(category = it)) }, "分类")
        }
        if (showAppBinding) {
            EditorField(draft.appPackageName, { onChange(draft.copy(appPackageName = it)) }, "应用包名")
            EditorField(draft.appName, { onChange(draft.copy(appName = it)) }, "应用名称")
        }
        if (showAppBinding && appDiscoveryAvailable) {
            Button(
                onClick = {
                    appPickerOpen = true
                    searchApps()
                },
            ) {
                Icon(MonicaIcons.Action.search, contentDescription = null)
                Text("选择应用", modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
    if (generatorOpen) {
        PasswordGeneratorDialog(
            policy = generatorPolicy,
            onPolicyChange = { generatorPolicy = it },
            onDismiss = { generatorOpen = false },
            onGenerate = {
                onChange(draft.copy(password = onGeneratePassword(generatorPolicy)))
                passwordVisible = true
                generatorOpen = false
            },
        )
    }
    if (showAppBinding && appPickerOpen) {
        AlertDialog(
            onDismissRequest = { appPickerOpen = false },
            title = { Text("选择应用") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = appQuery,
                            onValueChange = { appQuery = it },
                            label = { Text("名称或包名") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = ::searchApps, enabled = !discoveryBusy) {
                            Icon(MonicaIcons.Action.search, contentDescription = "搜索应用")
                        }
                    }
                    LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                        items(discoveredApps, key = DiscoveredApp::packageName) { app ->
                            TextButton(
                                onClick = {
                                    onChange(draft.copy(appPackageName = app.packageName, appName = app.label))
                                    appPickerOpen = false
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Text(app.label, fontWeight = FontWeight.SemiBold)
                                    Text(app.packageName, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { appPickerOpen = false }) { Text("关闭") } },
        )
    }
}

@Composable
private fun PasswordGeneratorDialog(
    policy: PasswordGeneratorPolicy,
    onPolicyChange: (PasswordGeneratorPolicy) -> Unit,
    onDismiss: () -> Unit,
    onGenerate: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("生成密码") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("长度 ${policy.length}")
                Slider(
                    value = policy.length.toFloat(),
                    onValueChange = { onPolicyChange(policy.copy(length = it.toInt().coerceIn(8, 64))) },
                    valueRange = 8f..64f,
                    steps = 55,
                )
                GeneratorOption("大写字母", policy.includeUppercase) { checked ->
                    if (checked || policy.includeLowercase || policy.includeDigits || policy.includeSymbols) {
                        onPolicyChange(policy.copy(includeUppercase = checked))
                    }
                }
                GeneratorOption("小写字母", policy.includeLowercase) { checked ->
                    if (checked || policy.includeUppercase || policy.includeDigits || policy.includeSymbols) {
                        onPolicyChange(policy.copy(includeLowercase = checked))
                    }
                }
                GeneratorOption("数字", policy.includeDigits) { checked ->
                    if (checked || policy.includeUppercase || policy.includeLowercase || policy.includeSymbols) {
                        onPolicyChange(policy.copy(includeDigits = checked))
                    }
                }
                GeneratorOption("符号", policy.includeSymbols) { checked ->
                    if (checked || policy.includeUppercase || policy.includeLowercase || policy.includeDigits) {
                        onPolicyChange(policy.copy(includeSymbols = checked))
                    }
                }
                GeneratorOption("排除易混淆字符", policy.excludeAmbiguous) {
                    onPolicyChange(policy.copy(excludeAmbiguous = it))
                }
            }
        },
        confirmButton = { Button(onClick = onGenerate) { Text("生成") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun GeneratorOption(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(label)
    }
}

@Composable
private fun PersonalEditorSection(
    draft: PasswordEntryDraft,
    onChange: (PasswordEntryDraft) -> Unit,
    showPersonalInfo: Boolean,
    showAddressInfo: Boolean,
) {
    if (showPersonalInfo) {
        EditorSection("个人信息") {
            EditorField(draft.email, { onChange(draft.copy(email = it)) }, "电子邮箱")
            EditorField(draft.phone, { onChange(draft.copy(phone = it)) }, "电话")
        }
    }
    if (showAddressInfo) {
        EditorSection("地址信息") {
            EditorField(draft.addressLine, { onChange(draft.copy(addressLine = it)) }, "地址")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                EditorField(draft.city, { onChange(draft.copy(city = it)) }, "城市", Modifier.weight(1f))
                EditorField(draft.state, { onChange(draft.copy(state = it)) }, "省/州", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                EditorField(draft.zipCode, { onChange(draft.copy(zipCode = it)) }, "邮编", Modifier.weight(1f))
                EditorField(draft.country, { onChange(draft.copy(country = it)) }, "国家", Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PaymentEditorSection(
    draft: PasswordEntryDraft,
    onChange: (PasswordEntryDraft) -> Unit,
) {
    var cardVisible by remember { mutableStateOf(false) }
    EditorSection("支付信息") {
        SecretEditorField(
            draft.creditCardNumber,
            { onChange(draft.copy(creditCardNumber = it)) },
            "卡号",
            cardVisible,
            { cardVisible = !cardVisible },
        )
        EditorField(
            draft.creditCardHolder,
            { onChange(draft.copy(creditCardHolder = it)) },
            "持卡人",
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            EditorField(
                draft.creditCardExpiry,
                { onChange(draft.copy(creditCardExpiry = it)) },
                "有效期",
                Modifier.weight(1f),
            )
            EditorField(
                draft.creditCardCVV,
                { onChange(draft.copy(creditCardCVV = it)) },
                "安全码",
                Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SecurityEditorSection(
    draft: PasswordEntryDraft,
    onChange: (PasswordEntryDraft) -> Unit,
    showSecurityVerification: Boolean,
    showCategoryAndNotes: Boolean,
) {
    var authenticatorVisible by remember { mutableStateOf(false) }
    EditorSection("安全与关联") {
        if (showSecurityVerification) {
            SecretEditorField(
                draft.authenticatorKey,
                { onChange(draft.copy(authenticatorKey = it)) },
                "验证器密钥",
                authenticatorVisible,
                { authenticatorVisible = !authenticatorVisible },
            )
        }
        if (showCategoryAndNotes) {
            EditorField(draft.notes, { onChange(draft.copy(notes = it)) }, "备注", minLines = 4)
        }
    }
}

internal fun initialCustomizedDraft(
    entry: VaultEntry?,
    customization: UiCustomizationPreferences,
): PasswordEntryDraft {
    val base = entry?.let(PasswordEntryDraft::fromEntry) ?: PasswordEntryDraft()
    val hasAliasMeta = base.customFields.any { field ->
        field.title == VaultCustomField.USERNAME_ALIAS_META_FIELD_TITLE &&
            field.value == VaultCustomField.USERNAME_ALIAS_META_VALUE
    }
    val visibleFields = base.customFields.filterNot { field ->
        field.isInternalMonicaField() || (hasAliasMeta && field.title == "用户名")
    }.toMutableList()
    val presets = customization.presetCustomFields
        .map(PresetCustomFieldPreference::normalized)
        .filter { it.id.isNotBlank() && it.fieldName.isNotBlank() }
        .distinctBy(PresetCustomFieldPreference::id)
    val activePresetIds = presets.mapTo(mutableSetOf(), PresetCustomFieldPreference::id)
    visibleFields.indices.forEach { index ->
        val field = visibleFields[index]
        if (field.presetId != null && field.presetId !in activePresetIds) {
            visibleFields[index] = field.copy(presetId = null, isRequired = false)
        }
    }
    val matchedFieldIndexes = mutableSetOf<Int>()
    var nextSortOrder = (visibleFields.maxOfOrNull(VaultCustomField::sortOrder) ?: -1) + 1

    presets.forEach { preset ->
        val matchingIndex = visibleFields.indices.firstOrNull { index ->
            index !in matchedFieldIndexes && visibleFields[index].presetId == preset.id
        } ?: visibleFields.indices.firstOrNull { index ->
            index !in matchedFieldIndexes &&
                visibleFields[index].title.equals(preset.fieldName, ignoreCase = true)
        }
        if (matchingIndex != null) {
            matchedFieldIndexes += matchingIndex
            visibleFields[matchingIndex] = visibleFields[matchingIndex].withPresetMetadata(preset)
        } else {
            val baseId = "preset-${preset.id}"
            var fieldId = baseId
            var suffix = 2
            while (visibleFields.any { field -> field.id == fieldId }) {
                fieldId = "$baseId-${suffix++}"
            }
            visibleFields += preset.toVaultCustomField(fieldId, nextSortOrder++)
            matchedFieldIndexes += visibleFields.lastIndex
        }
    }
    return base.copy(customFields = visibleFields)
}

internal fun missingRequiredCustomFieldNames(fields: List<VaultCustomField>): List<String> = fields
    .asSequence()
    .filter { field -> field.isRequired && field.value.isBlank() }
    .map { field -> field.title.ifBlank { "未命名字段" } }
    .distinctBy(String::lowercase)
    .toList()

internal fun canDeleteCustomField(field: VaultCustomField): Boolean = field.presetId == null

private fun VaultCustomField.withPresetMetadata(
    preset: PresetCustomFieldPreference,
): VaultCustomField = copy(
    title = preset.fieldName,
    isProtected = isProtected || preset.isSensitive || preset.fieldType == VaultCustomField.FIELD_TYPE_PASSWORD,
    presetId = preset.id,
    fieldType = preset.fieldType,
    placeholder = preset.placeholder,
    isRequired = preset.isRequired,
)

private fun PresetCustomFieldPreference.toVaultCustomField(
    fieldId: String,
    sortOrder: Int,
): VaultCustomField = VaultCustomField(
    id = fieldId,
    title = fieldName,
    value = defaultValue,
    isProtected = isSensitive || fieldType == VaultCustomField.FIELD_TYPE_PASSWORD,
    sortOrder = sortOrder,
    presetId = id,
    fieldType = fieldType,
    placeholder = placeholder,
    isRequired = isRequired,
)

private fun PasswordEntryDraft.withSeparatedUsername(
    value: String,
    preservedInternalFields: List<VaultCustomField>,
): PasswordEntryDraft {
    val fields = customFields.filterNot(VaultCustomField::isInternalMonicaField).toMutableList()
    fields += preservedInternalFields
    value.trim().takeIf(String::isNotEmpty)?.let { alias ->
        fields += VaultCustomField(
            id = "monica-username-alias",
            title = VaultCustomField.USERNAME_ALIAS_FIELD_TITLE,
            value = alias,
            sortOrder = fields.size,
        )
        fields += VaultCustomField(
            id = "monica-username-alias-meta",
            title = VaultCustomField.USERNAME_ALIAS_META_FIELD_TITLE,
            value = VaultCustomField.USERNAME_ALIAS_META_VALUE,
            sortOrder = fields.size,
        )
    }
    return copy(customFields = fields)
}

private fun extractSeparatedUsername(entry: VaultEntry?): String {
    val fields = entry?.customFields.orEmpty()
    val hasAliasMeta = fields.any { field ->
        field.title == VaultCustomField.USERNAME_ALIAS_META_FIELD_TITLE &&
            field.value == VaultCustomField.USERNAME_ALIAS_META_VALUE
    }
    return fields.firstOrNull { field ->
        field.title == VaultCustomField.USERNAME_ALIAS_FIELD_TITLE || (hasAliasMeta && field.title == "用户名")
    }?.value.orEmpty()
}

@Composable
private fun CustomFieldsEditorSection(
    fields: List<VaultCustomField>,
    onChange: (List<VaultCustomField>) -> Unit,
    onAdd: () -> Unit,
) {
    EditorSection("自定义字段") {
        fields.forEachIndexed { index, field ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EditorField(
                    field.title,
                    { value -> onChange(fields.replaceAt(index, field.copy(title = value))) },
                    "字段名称",
                    Modifier.weight(1f),
                    readOnly = field.presetId != null,
                )
                val canDelete = canDeleteCustomField(field)
                IconButton(
                    onClick = { onChange(fields.filterIndexed { i, _ -> i != index }) },
                    enabled = canDelete,
                ) {
                    Icon(
                        MonicaIcons.Action.delete,
                        contentDescription = if (canDelete) "删除自定义字段" else "预设字段不可删除",
                    )
                }
            }
            CustomFieldValueEditor(
                field = field,
                onValueChange = { value ->
                    onChange(fields.replaceAt(index, field.copy(value = value)))
                },
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                val passwordType = field.fieldType == VaultCustomField.FIELD_TYPE_PASSWORD
                Checkbox(
                    checked = field.isProtected || passwordType,
                    enabled = !passwordType,
                    onCheckedChange = { checked ->
                        onChange(fields.replaceAt(index, field.copy(isProtected = checked)))
                    },
                )
                Text("敏感字段")
            }
        }
        Button(onClick = onAdd) {
            Icon(MonicaIcons.Action.add, contentDescription = null)
            Text("添加字段", modifier = Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
private fun CustomFieldValueEditor(
    field: VaultCustomField,
    onValueChange: (String) -> Unit,
) {
    val shouldMask = field.isProtected || field.fieldType == VaultCustomField.FIELD_TYPE_PASSWORD
    var valueVisible by remember(field.id, shouldMask) { mutableStateOf(!shouldMask) }
    OutlinedTextField(
        value = field.value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(if (field.isRequired) "字段值 *" else "字段值") },
        placeholder = {
            if (field.placeholder.isNotBlank()) Text(field.placeholder)
        },
        singleLine = true,
        isError = field.isRequired && field.value.isBlank(),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardTypeFor(field.fieldType)),
        visualTransformation = if (shouldMask && !valueVisible) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
        trailingIcon = if (shouldMask) {
            {
                IconButton(onClick = { valueVisible = !valueVisible }) {
                    Icon(
                        imageVector = if (valueVisible) {
                            MonicaIcons.Action.visibilityOff
                        } else {
                            MonicaIcons.Action.visibility
                        },
                        contentDescription = if (valueVisible) "隐藏字段值" else "显示字段值",
                    )
                }
            }
        } else {
            null
        },
    )
}

private fun keyboardTypeFor(fieldType: String): KeyboardType = when (fieldType) {
    VaultCustomField.FIELD_TYPE_PASSWORD -> KeyboardType.Password
    VaultCustomField.FIELD_TYPE_NUMBER -> KeyboardType.Number
    VaultCustomField.FIELD_TYPE_URL -> KeyboardType.Uri
    VaultCustomField.FIELD_TYPE_EMAIL -> KeyboardType.Email
    VaultCustomField.FIELD_TYPE_PHONE -> KeyboardType.Phone
    else -> KeyboardType.Text
}

private fun <T> List<T>.replaceAt(index: Int, value: T): List<T> =
    toMutableList().also { it[index] = value }

@Composable
private fun EditorSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        HorizontalDivider()
        content()
    }
}

@Composable
private fun EditorField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    minLines: Int = 1,
    readOnly: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = { Text(label) },
        singleLine = minLines == 1,
        minLines = minLines,
        maxLines = if (minLines == 1) 1 else 6,
        readOnly = readOnly,
    )
}

@Composable
private fun SecretEditorField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    visible: Boolean,
    onVisibilityChange: () -> Unit,
    onGenerate: (() -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            Row {
                onGenerate?.let { generate ->
                    IconButton(onClick = generate) {
                        Icon(MonicaIcons.Action.generate, contentDescription = "生成密码")
                    }
                }
                IconButton(onClick = onVisibilityChange) {
                    Icon(
                        imageVector = if (visible) {
                            MonicaIcons.Action.visibilityOff
                        } else {
                            MonicaIcons.Action.visibility
                        },
                        contentDescription = if (visible) "隐藏$label" else "显示$label",
                    )
                }
            }
        },
    )
}
