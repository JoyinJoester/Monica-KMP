package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PasswordDetailPane(
    entry: VaultEntry?,
    onBack: (() -> Unit)?,
    onToggleFavorite: () -> Unit,
    onEdit: () -> Unit,
    onToggleArchive: () -> Unit,
    onDelete: () -> Unit,
    onAddAttachment: () -> Unit,
    onExportAttachment: (String) -> Unit,
    onDeleteAttachment: (String) -> Unit,
    modifier: Modifier = Modifier,
    securityReport: PasswordSecurityReport? = null,
    showSecurityAnalysis: Boolean = true,
    separateUsernameAccountEnabled: Boolean = false,
) {
    var revealPassword by remember(entry?.id) { mutableStateOf(false) }
    var revealAuthenticator by remember(entry?.id) { mutableStateOf(false) }
    var revealCardNumber by remember(entry?.id) { mutableStateOf(false) }
    var revealSshKey by remember(entry?.id) { mutableStateOf(false) }
    var revealedCustomFields by remember(entry?.id) { mutableStateOf<Set<String>>(emptySet()) }
    var showDeleteConfirmation by remember(entry?.id) { mutableStateOf(false) }

    if (entry == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "选择一个密码项目",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val hasAliasMeta = entry.customFields.any {
        it.title == VaultCustomField.USERNAME_ALIAS_META_FIELD_TITLE &&
            it.value == VaultCustomField.USERNAME_ALIAS_META_VALUE
    }
    val separatedUsername = entry.customFields.firstOrNull {
        it.title == VaultCustomField.USERNAME_ALIAS_FIELD_TITLE || (hasAliasMeta && it.title == "用户名")
    }?.value.orEmpty()
    val displayCustomFields = entry.customFields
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
                field.copy(title = "用户名")
            } else {
                field
            }
        }
    val securityIssues = securityReport?.findings?.firstOrNull { it.entryId == entry.id }?.issues.orEmpty()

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
                        IconButton(onClick = onBack) {
                            Icon(MonicaIcons.Navigation.back, contentDescription = "返回")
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
                actions = listOf(
                    ActionStripItem(
                        icon = if (entry.isFavorite) {
                            MonicaIcons.Action.favorite
                        } else {
                            MonicaIcons.Action.favoriteBorder
                        },
                        contentDescription = if (entry.isFavorite) "取消收藏" else "收藏",
                        onClick = onToggleFavorite,
                        tint = if (entry.isFavorite) MaterialTheme.colorScheme.primary else null,
                    ),
                    ActionStripItem(
                        icon = MonicaIcons.Action.edit,
                        contentDescription = "编辑",
                        onClick = onEdit,
                    ),
                    ActionStripItem(
                        icon = if (entry.isArchived) {
                            MonicaIcons.Action.unarchive
                        } else {
                            MonicaIcons.Action.archive
                        },
                        contentDescription = if (entry.isArchived) "取消归档" else "归档",
                        onClick = onToggleArchive,
                    ),
                    ActionStripItem(
                        icon = MonicaIcons.Action.delete,
                        contentDescription = "删除",
                        onClick = { showDeleteConfirmation = true },
                        tint = MaterialTheme.colorScheme.error,
                    ),
                ),
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item("header") {
                HeaderSection(entry)
            }
            item("account") {
                DetailCard(
                    icon = MonicaIcons.Field.account,
                    title = if (separateUsernameAccountEnabled) "账号" else "账户",
                    value = entry.username.ifBlank { "未填写" },
                    copyValue = entry.username.takeIf(String::isNotBlank),
                )
            }
            if (separateUsernameAccountEnabled && separatedUsername.isNotBlank()) {
                item("username-alias") {
                    DetailCard(
                        icon = MonicaIcons.Field.account,
                        title = "用户名",
                        value = separatedUsername,
                        copyValue = separatedUsername,
                    )
                }
            }
            if (entry.password.isNotBlank()) {
                item("password") {
                    DetailCard(
                        icon = MonicaIcons.Field.key,
                        title = "密码",
                        value = if (revealPassword) {
                            entry.password
                        } else {
                            "•".repeat(entry.password.length.coerceIn(8, 20))
                        },
                        copyValue = entry.password,
                        trailingIcon = if (revealPassword) {
                            MonicaIcons.Action.visibilityOff
                        } else {
                            MonicaIcons.Action.visibility
                        },
                        trailingDescription = if (revealPassword) "隐藏密码" else "显示密码",
                        onTrailingClick = { revealPassword = !revealPassword },
                    )
                }
            }
            if (showSecurityAnalysis && securityIssues.isNotEmpty()) {
                item("security-analysis") {
                    DetailCard(
                        icon = MonicaIcons.Field.security,
                        title = "安全分析",
                        value = securityIssues.joinToString(" · ") { issue ->
                            when (issue) {
                                PasswordSecurityIssue.WEAK -> "密码强度较弱"
                                PasswordSecurityIssue.REUSED -> "密码被重复使用"
                                PasswordSecurityIssue.STALE -> "长期未更新"
                                PasswordSecurityIssue.INSECURE_WEBSITE -> "包含不安全网站"
                            }
                        },
                    )
                }
            }
            if (entry.allWebsites.isNotEmpty()) {
                item("website") {
                    DetailCard(
                        icon = MonicaIcons.Field.website,
                        title = "网站",
                        value = entry.allWebsites.joinToString("\n"),
                        copyValue = entry.allWebsites.first(),
                    )
                }
            }
            if (entry.loginType != VaultEntry.LOGIN_TYPE_PASSWORD ||
                entry.appPackageName.isNotBlank() || entry.appName.isNotBlank()
            ) {
                item("login-metadata") {
                    DetailCard(
                        icon = MonicaIcons.Field.security,
                        title = "登录方式",
                        value = listOf(
                            entry.loginType,
                            entry.ssoProvider,
                            entry.appName,
                            entry.appPackageName,
                        ).filter(String::isNotBlank).joinToString(" · "),
                    )
                }
            }
            if (entry.loginType == VaultEntry.LOGIN_TYPE_SSH_KEY && entry.sshKeyData.isNotBlank()) {
                item("ssh-key") {
                    val publicKey = entry.sshKeyData.lineSequence()
                        .firstOrNull { it.startsWith("publicKey=") }
                        ?.removePrefix("publicKey=")
                        .orEmpty()
                    val fingerprint = entry.sshKeyData.lineSequence()
                        .firstOrNull { it.startsWith("fingerprint=") }
                        ?.removePrefix("fingerprint=")
                        .orEmpty()
                    val privateKey = entry.sshKeyData.substringAfter("-----BEGIN PRIVATE KEY-----", "")
                        .takeIf(String::isNotBlank)
                        ?.let { "-----BEGIN PRIVATE KEY-----$it" }
                    DetailCard(
                        icon = MonicaIcons.Field.key,
                        title = "SSH 密钥",
                        value = buildString {
                            if (fingerprint.isNotBlank()) appendLine(fingerprint)
                            append(publicKey.ifBlank { "已保存 SSH 密钥" })
                            if (revealSshKey && privateKey != null) appendLine("\n$privateKey")
                        },
                        copyValue = entry.sshKeyData,
                        trailingIcon = if (revealSshKey) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                        trailingDescription = if (revealSshKey) "隐藏私钥" else "显示私钥",
                        onTrailingClick = { revealSshKey = !revealSshKey },
                    )
                }
            }
            if (entry.email.isNotBlank() || entry.phone.isNotBlank()) {
                item("personal") {
                    DetailCard(
                        icon = MonicaIcons.Field.account,
                        title = "个人信息",
                        value = listOf(entry.email, entry.phone)
                            .filter(String::isNotBlank)
                            .joinToString("\n"),
                    )
                }
            }
            if (listOf(entry.addressLine, entry.city, entry.state, entry.zipCode, entry.country)
                    .any(String::isNotBlank)
            ) {
                item("address") {
                    DetailCard(
                        icon = MonicaIcons.Field.notes,
                        title = "地址",
                        value = listOf(
                            entry.addressLine,
                            entry.city,
                            entry.state,
                            entry.zipCode,
                            entry.country,
                        ).filter(String::isNotBlank).joinToString(" · "),
                    )
                }
            }
            if (entry.creditCardNumber.isNotBlank() || entry.creditCardHolder.isNotBlank()) {
                item("payment") {
                    DetailCard(
                        icon = MonicaIcons.Navigation.wallet,
                        title = "支付信息",
                        value = buildString {
                            if (entry.creditCardHolder.isNotBlank()) appendLine(entry.creditCardHolder)
                            append(
                                if (revealCardNumber) entry.creditCardNumber else maskCard(entry.creditCardNumber),
                            )
                            if (entry.creditCardExpiry.isNotBlank()) append(" · ${entry.creditCardExpiry}")
                        },
                        copyValue = entry.creditCardNumber.takeIf(String::isNotBlank),
                        trailingIcon = if (revealCardNumber) {
                            MonicaIcons.Action.visibilityOff
                        } else {
                            MonicaIcons.Action.visibility
                        },
                        trailingDescription = if (revealCardNumber) "隐藏卡号" else "显示卡号",
                        onTrailingClick = { revealCardNumber = !revealCardNumber },
                    )
                }
            }
            if (entry.authenticatorKey.isNotBlank()) {
                item("authenticator") {
                    DetailCard(
                        icon = MonicaIcons.Field.security,
                        title = "验证器密钥",
                        value = if (revealAuthenticator) {
                            entry.authenticatorKey
                        } else {
                            "•".repeat(entry.authenticatorKey.length.coerceIn(8, 20))
                        },
                        copyValue = entry.authenticatorKey,
                        trailingIcon = if (revealAuthenticator) {
                            MonicaIcons.Action.visibilityOff
                        } else {
                            MonicaIcons.Action.visibility
                        },
                        trailingDescription = if (revealAuthenticator) "隐藏验证器密钥" else "显示验证器密钥",
                        onTrailingClick = { revealAuthenticator = !revealAuthenticator },
                    )
                }
            }
            displayCustomFields.forEach { field ->
                item("custom-${field.id}") {
                    val revealed = !field.isProtected || field.id in revealedCustomFields
                    DetailCard(
                        icon = MonicaIcons.Field.notes,
                        title = field.title,
                        value = if (revealed) field.value else "•".repeat(field.value.length.coerceIn(8, 20)),
                        copyValue = field.value,
                        trailingIcon = if (field.isProtected) {
                            if (revealed) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility
                        } else {
                            null
                        },
                        trailingDescription = if (revealed) "隐藏${field.title}" else "显示${field.title}",
                        onTrailingClick = if (field.isProtected) {
                            {
                                revealedCustomFields = if (revealed) {
                                    revealedCustomFields - field.id
                                } else {
                                    revealedCustomFields + field.id
                                }
                            }
                        } else {
                            null
                        },
                    )
                }
            }
            if (entry.notes.isNotBlank()) {
                item("notes") {
                    DetailCard(
                        icon = MonicaIcons.Field.notes,
                        title = "备注",
                        value = entry.notes,
                        copyValue = entry.notes,
                    )
                }
            }
            if (entry.passwordHistory.isNotEmpty()) {
                item("history") {
                    DetailCard(
                        icon = MonicaIcons.Action.history,
                        title = "密码历史",
                        value = entry.passwordHistory.joinToString("\n") { history ->
                            "${history.lastUsedAtEpochMillis} · ${"•".repeat(history.password.length.coerceIn(8, 16))}"
                        },
                    )
                }
            }
            item("attachments") {
                AttachmentSection(
                    attachments = entry.attachments,
                    onAdd = onAddAttachment,
                    onExport = onExportAttachment,
                    onDelete = onDeleteAttachment,
                )
            }
            item("source") {
                DetailCard(
                    icon = MonicaIcons.Field.source,
                    title = "存储位置",
                    value = "${ownershipLabel(entry.resolveOwnership())} · ${entry.category}",
                )
            }
        }
    }

    if (showDeleteConfirmation) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmation = false },
            title = { Text("移至回收站") },
            text = { Text("将“${entry.title}”移至回收站。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirmation = false
                        onDelete()
                    },
                ) {
                    Text("移至回收站", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmation = false }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun AttachmentSection(
    attachments: List<VaultAttachment>,
    onAdd: () -> Unit,
    onExport: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("附件", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            OutlinedButton(onClick = onAdd) {
                Icon(MonicaIcons.Action.add, contentDescription = null)
                Text("添加", modifier = Modifier.padding(start = 6.dp))
            }
        }
        attachments.forEach { attachment ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(attachment.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${attachment.sizeBytes} B",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (attachment.source == VaultAttachment.SOURCE_LOCAL) {
                    IconButton(onClick = { onExport(attachment.id) }) {
                        Icon(MonicaIcons.Action.exportFile, contentDescription = "导出附件")
                    }
                }
                IconButton(onClick = { onDelete(attachment.id) }) {
                    Icon(MonicaIcons.Action.delete, contentDescription = "删除附件")
                }
            }
        }
        if (attachments.isEmpty()) {
            Text("暂无附件", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun maskCard(value: String): String {
    if (value.isBlank()) return "未填写"
    val visible = value.takeLast(4)
    return "•".repeat((value.length - visible.length).coerceAtLeast(4)) + visible
}

private fun ownershipLabel(ownership: VaultPasswordOwnership): String = when (ownership) {
    VaultPasswordOwnership.MonicaLocal -> "Monica"
    is VaultPasswordOwnership.KeePass -> "KeePass"
    is VaultPasswordOwnership.Mdbx -> "MDBX"
    is VaultPasswordOwnership.Bitwarden -> "Bitwarden"
    is VaultPasswordOwnership.Conflict -> "所有权冲突"
}

@Composable
private fun HeaderSection(entry: VaultEntry) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = entry.title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = buildString {
                append(entry.category)
                if (entry.hasAuthenticator) append(" · 2FA")
                if (entry.isArchived) append(" · 已归档")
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
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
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
                        Icon(MonicaIcons.Action.copy, contentDescription = "复制$title")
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
