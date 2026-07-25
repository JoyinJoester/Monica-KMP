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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.domain.PasswordGeneratorPolicy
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
) {
    var draft by remember(entry?.id) {
        mutableStateOf(entry?.let(PasswordEntryDraft::fromEntry) ?: PasswordEntryDraft())
    }
    var nextCustomFieldId by remember(entry?.id) {
        mutableIntStateOf(draft.customFields.size + 1)
    }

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
                )
            }
            item("personal") {
                PersonalEditorSection(draft = draft, onChange = { draft = it })
            }
            item("payment") {
                PaymentEditorSection(draft = draft, onChange = { draft = it })
            }
            item("security") {
                SecurityEditorSection(draft = draft, onChange = { draft = it })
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
            item("save") {
                Button(
                    onClick = { onSave(draft) },
                    enabled = draft.canSave,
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
            EditorField(draft.username, { onChange(draft.copy(username = it)) }, "用户名")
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
        EditorField(draft.category, { onChange(draft.copy(category = it)) }, "分类")
        EditorField(draft.appPackageName, { onChange(draft.copy(appPackageName = it)) }, "应用包名")
        EditorField(draft.appName, { onChange(draft.copy(appName = it)) }, "应用名称")
        if (appDiscoveryAvailable) {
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
    if (appPickerOpen) {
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
) {
    EditorSection("个人信息") {
        EditorField(draft.email, { onChange(draft.copy(email = it)) }, "电子邮箱")
        EditorField(draft.phone, { onChange(draft.copy(phone = it)) }, "电话")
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
) {
    var authenticatorVisible by remember { mutableStateOf(false) }
    EditorSection("安全与关联") {
        SecretEditorField(
            draft.authenticatorKey,
            { onChange(draft.copy(authenticatorKey = it)) },
            "验证器密钥",
            authenticatorVisible,
            { authenticatorVisible = !authenticatorVisible },
        )
        EditorField(draft.notes, { onChange(draft.copy(notes = it)) }, "备注", minLines = 4)
    }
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
                )
                IconButton(onClick = { onChange(fields.filterIndexed { i, _ -> i != index }) }) {
                    Icon(MonicaIcons.Action.delete, contentDescription = "删除自定义字段")
                }
            }
            EditorField(
                field.value,
                { value -> onChange(fields.replaceAt(index, field.copy(value = value))) },
                "字段值",
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = field.isProtected,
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
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = { Text(label) },
        singleLine = minLines == 1,
        minLines = minLines,
        maxLines = if (minLines == 1) 1 else 6,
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
