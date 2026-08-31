package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.QrImportPreview
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultOtpType
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.generateVaultOtp
import com.monicapass.kmp.domain.buildOtpAuthUri
import com.monicapass.kmp.domain.parseQrImport
import com.monicapass.kmp.domain.vaultOtpRemainingSeconds
import com.monicapass.kmp.domain.vaultOtpCodeForCopy
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.ui.components.ActionStrip
import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthenticatorVaultScreen(state: VaultAppState, modifier: Modifier = Modifier) {
    val editorItem = state.secondaryEditorItemId?.let { id ->
        state.secureItems.firstOrNull { it.id == id && it.itemType == VaultSecureItemType.AUTHENTICATOR }
    }
    val detailItem = state.secondaryDetailItemId?.let { id ->
        state.secureItems.firstOrNull { it.id == id && it.itemType == VaultSecureItemType.AUTHENTICATOR }
    }

    BoxWithConstraints(modifier) {
        val useWidePane = maxWidth >= 840.dp
        if (!useWidePane) {
            AuthenticatorListScaffold(
                state = state,
                modifier = Modifier.fillMaxSize(),
                inlineEditor = true,
            )
            return@BoxWithConstraints
        }

        Row(Modifier.fillMaxSize()) {
            AuthenticatorListScaffold(
                state = state,
                modifier = Modifier.widthIn(min = 360.dp, max = 420.dp).fillMaxHeight(),
                inlineEditor = false,
            )
            VerticalDivider()
            when {
                state.isSecondaryEditorOpen -> AuthenticatorEditor(
                    state = state,
                    item = editorItem,
                    onBack = state::closeSecondaryEditor,
                    onSave = { state.saveSecureItem(it, closeEditorAfterSave = false) },
                    createId = state::createItemId,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                detailItem != null -> AuthenticatorDetailPage(
                    item = detailItem,
                    state = state,
                    onBack = state::closeSecondaryDetail,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                else -> Box(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "选择一个验证器进行编辑",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private val BASE32_EDITOR_TYPES = setOf(VaultOtpType.TOTP, VaultOtpType.HOTP, VaultOtpType.YANDEX)

private enum class AuthenticatorListFilter {
    ALL,
    LOCAL,
    FAVORITES,
    UNCATEGORIZED,
    KEEPASS,
    MDBX,
    BITWARDEN,
}

@Composable
private fun AuthenticatorListFilterAction(
    items: List<VaultSecureItem>,
    categories: List<VaultCategory>,
    selectedFilter: AuthenticatorListFilter,
    selectedCategoryId: String?,
    onFilterSelected: (AuthenticatorListFilter) -> Unit,
    onCategorySelected: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val filters = buildList {
        add(AuthenticatorListFilter.ALL to "全部")
        add(AuthenticatorListFilter.LOCAL to "Monica")
        add(AuthenticatorListFilter.FAVORITES to "收藏")
        add(AuthenticatorListFilter.UNCATEGORIZED to "未分类")
        if (items.any { it.keepassDatabaseId != null }) add(AuthenticatorListFilter.KEEPASS to "KeePass")
        if (items.any { it.mdbxDatabaseId != null }) add(AuthenticatorListFilter.MDBX to "MDBX")
        if (items.any { it.bitwardenVaultId != null }) add(AuthenticatorListFilter.BITWARDEN to "Bitwarden")
    }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(MonicaIcons.Action.folder, contentDescription = "验证器来源与分类")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            filters.forEach { (filter, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    trailingIcon = if (selectedCategoryId == null && selectedFilter == filter) {
                        { Icon(MonicaIcons.Action.check, contentDescription = null) }
                    } else null,
                    onClick = { onFilterSelected(filter); expanded = false },
                )
            }
            if (categories.isNotEmpty()) {
                HorizontalDivider()
                categories.forEach { category ->
                    DropdownMenuItem(
                        text = { Text(category.name) },
                        leadingIcon = { Icon(MonicaIcons.Action.folder, contentDescription = null) },
                        trailingIcon = if (selectedCategoryId == category.id) {
                            { Icon(MonicaIcons.Action.check, contentDescription = null) }
                        } else null,
                        onClick = { onCategorySelected(category.id); expanded = false },
                    )
                }
            }
        }
    }
}

private fun matchesAuthenticatorFilter(
    item: VaultSecureItem,
    filter: AuthenticatorListFilter,
    categoryId: String?,
): Boolean {
    if (categoryId != null) return item.categoryId == categoryId
    return when (filter) {
        AuthenticatorListFilter.ALL -> true
        AuthenticatorListFilter.LOCAL -> item.keepassDatabaseId == null && item.mdbxDatabaseId == null && item.bitwardenVaultId == null
        AuthenticatorListFilter.FAVORITES -> item.isFavorite
        AuthenticatorListFilter.UNCATEGORIZED -> item.categoryId == null && item.keepassGroupPath.isNullOrBlank() && item.bitwardenFolderId.isNullOrBlank()
        AuthenticatorListFilter.KEEPASS -> item.keepassDatabaseId != null
        AuthenticatorListFilter.MDBX -> item.mdbxDatabaseId != null
        AuthenticatorListFilter.BITWARDEN -> item.bitwardenVaultId != null
    }
}

private fun authenticatorFilterTitle(
    filter: AuthenticatorListFilter,
    categoryId: String?,
    categories: List<VaultCategory>,
): String = categoryId?.let { selected -> categories.firstOrNull { it.id == selected }?.name }
    ?: when (filter) {
        AuthenticatorListFilter.ALL -> "验证器"
        AuthenticatorListFilter.LOCAL -> "Monica"
        AuthenticatorListFilter.FAVORITES -> "收藏的验证器"
        AuthenticatorListFilter.UNCATEGORIZED -> "未分类验证器"
        AuthenticatorListFilter.KEEPASS -> "KeePass"
        AuthenticatorListFilter.MDBX -> "MDBX"
        AuthenticatorListFilter.BITWARDEN -> "Bitwarden"
    }

@Composable
private fun AuthenticatorStorageCard(
    item: VaultSecureItem?,
    categories: List<VaultCategory>,
    selectedCategoryId: String?,
    onCategorySelected: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val categoryName = categories.firstOrNull { it.id == selectedCategoryId }?.name ?: "未分类"
    SecondaryEditorSection(
        title = "保存位置",
        subtitle = authenticatorStorageDescription(item),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(42.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(MonicaIcons.Field.source, contentDescription = null)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(authenticatorStorageLabel(item), fontWeight = FontWeight.Bold)
                Text(
                    if (item?.replicaGroupId.isNullOrBlank()) "当前加密项目" else "副本组 ${item?.replicaGroupId}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(MonicaIcons.Action.folder, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("分类：$categoryName", modifier = Modifier.weight(1f))
                Icon(MonicaIcons.Action.expandMore, contentDescription = null)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                DropdownMenuItem(
                    text = { Text("未分类") },
                    trailingIcon = if (selectedCategoryId == null) {
                        { Icon(MonicaIcons.Action.check, contentDescription = null) }
                    } else null,
                    onClick = { onCategorySelected(null); expanded = false },
                )
                categories.forEach { category ->
                    DropdownMenuItem(
                        text = { Text(category.name) },
                        trailingIcon = if (selectedCategoryId == category.id) {
                            { Icon(MonicaIcons.Action.check, contentDescription = null) }
                        } else null,
                        onClick = { onCategorySelected(category.id); expanded = false },
                    )
                }
            }
        }
    }
}

@Composable
private fun AuthenticatorInlinePreview(data: VaultAuthenticatorData, nowSeconds: Long) {
    val code = generateVaultOtp(data, nowSeconds)
    val badge = if (data.otpType == VaultOtpType.HOTP) {
        data.counter.toString()
    } else {
        vaultOtpRemainingSeconds(data, nowSeconds).toString()
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            tonalElevation = 1.dp,
        ) {
            Text(
                formatAuthenticatorCode(code),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        Surface(
            modifier = Modifier.size(64.dp),
            shape = CircleShape,
            color = if (data.otpType == VaultOtpType.HOTP) {
                MaterialTheme.colorScheme.tertiaryContainer
            } else {
                MaterialTheme.colorScheme.primaryContainer
            },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    badge,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (data.otpType == VaultOtpType.HOTP) {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                )
            }
        }
    }
}

@Composable
private fun AuthenticatorCollapsibleSection(
    title: String,
    icon: ImageVector,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onExpandedChange(!expanded) }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Icon(
                    if (expanded) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore,
                    contentDescription = if (expanded) "收起" else "展开",
                )
            }
            if (expanded) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    content()
                }
            }
        }
    }
}

@Composable
private fun <T> AuthenticatorDropdownField(
    label: String,
    value: String,
    icon: ImageVector,
    options: List<Pair<T, String>>,
    onSelected: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
        ) {
            Icon(icon, contentDescription = null)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.Start) {
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.bodyLarge)
            }
            Icon(MonicaIcons.Action.expandMore, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (option, optionLabel) ->
                DropdownMenuItem(
                    text = { Text(optionLabel) },
                    trailingIcon = if (optionLabel == value) {
                        { Icon(MonicaIcons.Action.check, contentDescription = null) }
                    } else null,
                    onClick = { onSelected(option); expanded = false },
                )
            }
        }
    }
}

@Composable
private fun AuthenticatorNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    icon: ImageVector,
    supporting: String,
    enabled: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(it.filter(Char::isDigit)) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null) },
        supportingText = { Text(supporting) },
        enabled = enabled,
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
    )
}

@Composable
private fun AuthenticatorSensitiveField(value: String, onValueChange: (String) -> Unit, label: String) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                    contentDescription = if (visible) "隐藏" else "显示",
                )
            }
        },
        shape = RoundedCornerShape(12.dp),
    )
}

@Composable
private fun AuthenticatorIconPickerDialog(
    currentType: String,
    currentValue: String?,
    otpType: VaultOtpType,
    onSelect: (String, String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val options = listOf(
        Triple("自动", null, authenticatorIconFor(VaultEntry.ICON_TYPE_NONE, null, otpType)),
        Triple("盾牌", "shield", MonicaIcons.Navigation.authenticator),
        Triple("密钥", "key", MonicaIcons.Navigation.passkey),
        Triple("账户", "account", MonicaIcons.Field.account),
        Triple("网站", "website", MonicaIcons.Field.website),
        Triple("密码锁", "lock", MonicaIcons.Navigation.passwords),
        Triple("Steam", "steam", MonicaIcons.Navigation.steam),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("验证器图标") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                options.forEach { (label, value, icon) ->
                    val selected = if (value == null) {
                        currentType == VaultEntry.ICON_TYPE_NONE
                    } else {
                        currentType == VaultEntry.ICON_TYPE_SIMPLE && currentValue == value
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                            onSelect(if (value == null) VaultEntry.ICON_TYPE_NONE else VaultEntry.ICON_TYPE_SIMPLE, value)
                        }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(icon, contentDescription = null)
                        Spacer(Modifier.width(12.dp))
                        Text(label, modifier = Modifier.weight(1f))
                        if (selected) Icon(MonicaIcons.Action.check, contentDescription = "已选择")
                    }
                }
                if (currentType == VaultEntry.ICON_TYPE_UPLOADED || currentType == VaultEntry.ICON_TYPE_FAVICON) {
                    HorizontalDivider()
                    Text(
                        "当前项目包含 Android 导入的外部图标引用；在选择新图标前会继续保留。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun AuthenticatorPasswordPickerDialog(
    entries: List<VaultEntry>,
    selectedId: String?,
    onSelect: (VaultEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择要绑定的密码") },
        text = {
            if (entries.isEmpty()) {
                Text("当前没有可绑定的密码项目")
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(entries, key = VaultEntry::id) { entry ->
                        Surface(
                            modifier = Modifier.fillMaxWidth().clickable { onSelect(entry) },
                            shape = RoundedCornerShape(12.dp),
                            color = if (entry.id == selectedId) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(MonicaIcons.Navigation.passwords, contentDescription = null)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(entry.title, fontWeight = FontWeight.Bold)
                                    Text(
                                        listOf(entry.username, entry.website).filter(String::isNotBlank).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (entry.id == selectedId) Icon(MonicaIcons.Action.check, contentDescription = "已选择")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private fun otpTypeLabel(type: VaultOtpType): String = when (type) {
    VaultOtpType.TOTP -> "TOTP · 基于时间"
    VaultOtpType.HOTP -> "HOTP · 基于计数器"
    VaultOtpType.STEAM -> "Steam Guard"
    VaultOtpType.YANDEX -> "Yandex OTP"
    VaultOtpType.MOTP -> "mOTP"
}

private fun authenticatorIconFor(type: String, value: String?, otpType: VaultOtpType): ImageVector = when {
    type == VaultEntry.ICON_TYPE_SIMPLE -> when (value?.lowercase()) {
        "key" -> MonicaIcons.Navigation.passkey
        "account" -> MonicaIcons.Field.account
        "website" -> MonicaIcons.Field.website
        "lock" -> MonicaIcons.Navigation.passwords
        "steam" -> MonicaIcons.Navigation.steam
        else -> MonicaIcons.Navigation.authenticator
    }
    type == VaultEntry.ICON_TYPE_UPLOADED -> MonicaIcons.Action.image
    type == VaultEntry.ICON_TYPE_FAVICON -> MonicaIcons.Field.website
    otpType == VaultOtpType.STEAM -> MonicaIcons.Navigation.steam
    else -> MonicaIcons.Navigation.authenticator
}

@Composable
private fun AuthenticatorLeadingIcon(
    item: VaultSecureItem,
    data: VaultAuthenticatorData,
    customization: UiCustomizationPreferences,
) {
    if (!customization.iconCardsEnabled || !customization.authenticatorPageIconEnabled) return
    val hasMatchedIcon = (
        data.customIconType != VaultEntry.ICON_TYPE_NONE && !data.customIconValue.isNullOrBlank()
        ) || data.otpType == VaultOtpType.STEAM
    if (!hasMatchedIcon && customization.unmatchedIconHandlingStrategy == UiCustomizationPreferences.UNMATCHED_HIDE) {
        return
    }
    Surface(
        modifier = Modifier.size(44.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (!hasMatchedIcon &&
                customization.unmatchedIconHandlingStrategy == UiCustomizationPreferences.UNMATCHED_INITIAL
            ) {
                Text(
                    text = resolveIconInitial(data.link, data.issuer.ifBlank { item.title }),
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            } else {
                Icon(
                    authenticatorIconFor(data.customIconType, data.customIconValue, data.otpType),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
    Spacer(Modifier.width(12.dp))
}

@Composable
private fun PasskeyLeadingIcon(
    passkey: VaultPasskey,
    customization: UiCustomizationPreferences,
) {
    if (!customization.iconCardsEnabled || !customization.passkeyPageIconEnabled) return
    val hasMatchedIcon = !passkey.iconUrl.isNullOrBlank()
    if (!hasMatchedIcon && customization.unmatchedIconHandlingStrategy == UiCustomizationPreferences.UNMATCHED_HIDE) {
        return
    }
    Surface(
        modifier = Modifier.size(40.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (!hasMatchedIcon &&
                customization.unmatchedIconHandlingStrategy == UiCustomizationPreferences.UNMATCHED_INITIAL
            ) {
                Text(
                    text = resolveIconInitial(passkey.rpId, passkey.displayTitle()),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            } else {
                Icon(
                    if (hasMatchedIcon) MonicaIcons.Field.website else MonicaIcons.Navigation.passkey,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
    Spacer(Modifier.width(12.dp))
}

private fun resolveIconInitial(primary: String?, secondary: String?): String =
    sequenceOf(primary, secondary)
        .mapNotNull { source -> source?.trim()?.firstOrNull { !it.isWhitespace() } }
        .firstOrNull()
        ?.uppercaseChar()
        ?.toString()
        ?: "#"

private fun authenticatorStorageLabel(item: VaultSecureItem?): String = when {
    item?.bitwardenVaultId != null -> "Bitwarden"
    item?.keepassDatabaseId != null -> "KeePass"
    item?.mdbxDatabaseId != null -> "MDBX"
    else -> "Monica"
}

private fun authenticatorStorageDescription(item: VaultSecureItem?): String = when (authenticatorStorageLabel(item)) {
    "Bitwarden" -> "保留 Bitwarden 来源标识；编辑结果写入当前 Monica 加密保险库。"
    "KeePass" -> "保留 KeePass 数据库与分组标识；编辑结果写入当前 Monica 加密保险库。"
    "MDBX" -> "保留 MDBX 数据库标识；编辑结果写入当前 Monica 加密保险库。"
    else -> "选择 Monica 分类。跨存储副本管理会在同步模块中继续实现。"
}

internal data class AuthenticatorEditorDraft(
    val title: String,
    val notes: String,
    val secret: String,
    val issuer: String,
    val accountName: String,
    val otpType: VaultOtpType,
    val period: String,
    val digits: String,
    val algorithm: String,
    val counter: String,
    val pin: String,
    val isFavorite: Boolean,
    val categoryId: String?,
    val link: String,
    val associatedApp: String,
    val boundPasswordId: String?,
    val customIconType: String,
    val customIconValue: String?,
    val customIconUpdatedAt: Long,
    val steamDeviceId: String,
    val steamSerialNumber: String,
    val steamRevocationCode: String,
    val steamSharedSecretBase64: String,
    val steamIdentitySecret: String,
    val steamFingerprint: String,
    val steamTokenGid: String,
    val steamId: String,
    val steamAccessToken: String,
    val steamRefreshToken: String,
    val steamLoginSecure: String,
    val steamSessionId: String,
) {
    val resolvedSecret: String
        get() = if (otpType == VaultOtpType.STEAM && steamSharedSecretBase64.isNotBlank()) {
            "steam://${steamSharedSecretBase64.trim()}"
        } else {
            secret.trim()
        }

    fun credentialValidationMessage(): String? {
        if (resolvedSecret.isBlank()) return "请输入验证器密钥"
        val normalizedBase32 = resolvedSecret
            .removePrefix("steam://")
            .filterNot { it.isWhitespace() || it == '-' }
            .uppercase()
        if (otpType in BASE32_TYPES && normalizedBase32.any { it !in 'A'..'Z' && it !in '2'..'7' && it != '=' }) {
            return "密钥不是有效的 Base32 内容"
        }
        if (otpType == VaultOtpType.MOTP && (pin.length != 4 || pin.any { !it.isDigit() })) {
            return "mOTP PIN 必须是 4 位数字"
        }
        if (otpType == VaultOtpType.HOTP && (counter.toLongOrNull() ?: -1L) < 0L) {
            return "HOTP 计数器必须是非负整数"
        }
        if (otpType != VaultOtpType.HOTP && otpType != VaultOtpType.STEAM) {
            val parsedPeriod = period.toIntOrNull()
            if (parsedPeriod == null || parsedPeriod !in 5..300) return "周期必须在 5 到 300 秒之间"
        }
        if (otpType != VaultOtpType.STEAM) {
            val parsedDigits = digits.toIntOrNull()
            if (parsedDigits == null || parsedDigits !in 5..8) return "验证码位数必须在 5 到 8 位之间"
        }
        if (algorithm.uppercase() !in SUPPORTED_ALGORITHMS) return "请选择受支持的算法"
        return null
    }

    fun saveValidationMessage(): String? = when {
        title.isBlank() -> "请输入验证器名称"
        else -> credentialValidationMessage()
    }

    val canSave: Boolean
        get() = saveValidationMessage() == null

    fun previewData(base: VaultAuthenticatorData): VaultAuthenticatorData? =
        if (credentialValidationMessage() == null) buildAuthenticatorData(base) else null

    fun buildAuthenticatorData(base: VaultAuthenticatorData): VaultAuthenticatorData = base.copy(
        secret = resolvedSecret,
        issuer = issuer,
        accountName = accountName,
        otpType = otpType,
        period = if (otpType == VaultOtpType.STEAM) 30 else period.toIntOrNull() ?: 30,
        digits = if (otpType == VaultOtpType.STEAM) 5 else digits.toIntOrNull() ?: 6,
        algorithm = algorithm,
        counter = counter.toLongOrNull() ?: 0,
        pin = pin,
        link = link,
        associatedApp = associatedApp,
        customIconType = customIconType,
        customIconValue = customIconValue,
        customIconUpdatedAt = customIconUpdatedAt,
        boundPasswordId = boundPasswordId,
        steamDeviceId = steamDeviceId,
        steamSerialNumber = steamSerialNumber,
        steamRevocationCode = steamRevocationCode,
        steamSharedSecretBase64 = steamSharedSecretBase64,
        steamIdentitySecret = steamIdentitySecret,
        steamFingerprint = steamFingerprint,
        steamTokenGid = steamTokenGid,
        steamId = steamId,
        steamAccessToken = steamAccessToken,
        steamRefreshToken = steamRefreshToken,
        steamLoginSecure = steamLoginSecure,
        steamSessionId = steamSessionId,
    ).normalized()

    fun toItem(existing: VaultSecureItem?, createId: () -> String, newSortOrder: Int = 0): VaultSecureItem {
        require(canSave) { saveValidationMessage().orEmpty() }
        val data = buildAuthenticatorData(existing?.authenticator ?: VaultAuthenticatorData(""))
        return existing?.copy(
            title = title,
            notes = notes,
            isFavorite = isFavorite,
            categoryId = categoryId,
            authenticator = data,
        ) ?: VaultSecureItem(
            id = createId(),
            itemType = VaultSecureItemType.AUTHENTICATOR,
            title = title,
            notes = notes,
            isFavorite = isFavorite,
            sortOrder = newSortOrder,
            categoryId = categoryId,
            authenticator = data,
        )
    }

    fun applyImported(imported: VaultSecureItem): AuthenticatorEditorDraft {
        val data = imported.authenticator ?: return this
        return copy(
            title = title.ifBlank { imported.title },
            secret = data.secret,
            issuer = data.issuer,
            accountName = data.accountName,
            otpType = data.otpType,
            period = data.period.toString(),
            digits = data.digits.toString(),
            algorithm = data.algorithm,
            counter = data.counter.toString(),
            pin = data.pin,
            link = data.link.ifBlank { link },
            associatedApp = data.associatedApp.ifBlank { associatedApp },
            steamDeviceId = data.steamDeviceId,
            steamSerialNumber = data.steamSerialNumber,
            steamRevocationCode = data.steamRevocationCode,
            steamSharedSecretBase64 = data.steamSharedSecretBase64,
            steamIdentitySecret = data.steamIdentitySecret,
            steamFingerprint = data.steamFingerprint,
            steamTokenGid = data.steamTokenGid,
            steamId = data.steamId,
            steamAccessToken = data.steamAccessToken,
            steamRefreshToken = data.steamRefreshToken,
            steamLoginSecure = data.steamLoginSecure,
            steamSessionId = data.steamSessionId,
        )
    }

    companion object {
        private val BASE32_TYPES = setOf(VaultOtpType.TOTP, VaultOtpType.HOTP, VaultOtpType.YANDEX)
        private val SUPPORTED_ALGORITHMS = setOf("SHA1", "SHA256", "SHA512")

        fun from(item: VaultSecureItem?, initialOtpType: VaultOtpType?): AuthenticatorEditorDraft {
            val initial = item?.authenticator ?: VaultAuthenticatorData("")
            val resolvedType = initialOtpType ?: initial.otpType
            return AuthenticatorEditorDraft(
                title = item?.title.orEmpty(),
                notes = item?.notes.orEmpty(),
                secret = initial.secret,
                issuer = initial.issuer,
                accountName = initial.accountName,
                otpType = resolvedType,
                period = if (resolvedType == VaultOtpType.STEAM) "30" else initial.period.toString(),
                digits = if (resolvedType == VaultOtpType.STEAM) "5" else initial.digits.toString(),
                algorithm = initial.algorithm,
                counter = initial.counter.toString(),
                pin = initial.pin,
                isFavorite = item?.isFavorite == true,
                categoryId = item?.categoryId,
                link = initial.link,
                associatedApp = initial.associatedApp,
                boundPasswordId = initial.boundPasswordId,
                customIconType = initial.customIconType,
                customIconValue = initial.customIconValue,
                customIconUpdatedAt = initial.customIconUpdatedAt,
                steamDeviceId = initial.steamDeviceId,
                steamSerialNumber = initial.steamSerialNumber,
                steamRevocationCode = initial.steamRevocationCode,
                steamSharedSecretBase64 = initial.steamSharedSecretBase64,
                steamIdentitySecret = initial.steamIdentitySecret,
                steamFingerprint = initial.steamFingerprint,
                steamTokenGid = initial.steamTokenGid,
                steamId = initial.steamId,
                steamAccessToken = initial.steamAccessToken,
                steamRefreshToken = initial.steamRefreshToken,
                steamLoginSecure = initial.steamLoginSecure,
                steamSessionId = initial.steamSessionId,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatorListScaffold(
    state: VaultAppState,
    modifier: Modifier = Modifier,
    inlineEditor: Boolean,
) {
    var showManualImport by remember { mutableStateOf(false) }
    var manualPayload by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }
    var selectedFilter by remember { mutableStateOf(AuthenticatorListFilter.ALL) }
    var itemToDelete by remember { mutableStateOf<VaultSecureItem?>(null) }
    var showBatchDelete by remember { mutableStateOf(false) }
    var showCategoryPicker by remember { mutableStateOf(false) }
    var showTopActionsMenu by remember { mutableStateOf(false) }
    val nowMillisState = remember { mutableLongStateOf(System.currentTimeMillis()) }
    val progressMillisState = remember { mutableLongStateOf(System.currentTimeMillis()) }
    val customization = state.uiCustomizationPreferences
    val clipboard = LocalSensitiveClipboard.current
    val clipboardScope = rememberCoroutineScope()
    val editorItem = state.secondaryEditorItemId?.let { id ->
        state.secureItems.firstOrNull { it.id == id }
    }

    if (inlineEditor && state.isSecondaryEditorOpen) {
        AuthenticatorEditor(
            state = state,
            item = editorItem,
            onBack = {
                state.closeSecondaryEditor()
            },
            onSave = { item ->
                state.saveSecureItem(item)
            },
            createId = state::createItemId,
            modifier = modifier,
        )
        return
    }

    val detailItem = state.secondaryDetailItemId?.let { id ->
        state.secureItems.firstOrNull { it.id == id && it.itemType == VaultSecureItemType.AUTHENTICATOR }
    }
    if (inlineEditor && detailItem != null) {
        AuthenticatorDetailPage(
            item = detailItem,
            state = state,
            onBack = state::closeSecondaryDetail,
            modifier = modifier,
        )
        return
    }

    val filteredItems = state.visibleSecureItems(VaultSecureItemType.AUTHENTICATOR)
        .filter { item -> matchesAuthenticatorFilter(item, selectedFilter, selectedCategoryId) }
        .sortedWith(compareBy<VaultSecureItem>({ it.sortOrder }, { it.title.lowercase() }))
    val hasUnifiedTimedItems = filteredItems.any { item ->
        val data = item.authenticator
        data != null && data.otpType != VaultOtpType.HOTP && data.period in setOf(30, 60)
    }
    val unifiedProgressEnabled = customization.validatorUnifiedProgressBar ==
        UiCustomizationPreferences.UNIFIED_PROGRESS_ENABLED && hasUnifiedTimedItems
    val individualProgressNeeded = filteredItems.any { item ->
        val data = item.authenticator
        data != null && data.otpType != VaultOtpType.HOTP &&
            !(unifiedProgressEnabled && data.period in setOf(30, 60))
    }
    val progressTickerNeeded = unifiedProgressEnabled || individualProgressNeeded
    LaunchedEffect(filteredItems.isNotEmpty()) {
        if (filteredItems.isEmpty()) return@LaunchedEffect
        while (true) {
            nowMillisState.longValue = System.currentTimeMillis()
            delay(1_000L)
        }
    }
    LaunchedEffect(progressTickerNeeded, customization.validatorSmoothProgress) {
        if (!progressTickerNeeded) return@LaunchedEffect
        val tickMillis = if (customization.validatorSmoothProgress) 100L else 1_000L
        while (true) {
            progressMillisState.longValue = System.currentTimeMillis()
            delay(tickMillis)
        }
    }
    val topBarTitle = authenticatorFilterTitle(selectedFilter, selectedCategoryId, state.categoryRecords)
    Scaffold(
        modifier = modifier,
        topBar = {
            if (selectedIds.isNotEmpty()) {
                TopAppBar(
                    title = { Text("已选择 ${selectedIds.size} 项") },
                    navigationIcon = {
                        IconButton(onClick = { selectedIds = emptySet() }) {
                            Icon(MonicaIcons.Navigation.back, contentDescription = "取消选择")
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            val visibleIds = filteredItems.mapTo(linkedSetOf(), VaultSecureItem::id)
                            selectedIds = if (selectedIds.containsAll(visibleIds)) emptySet() else visibleIds
                        }) { Icon(MonicaIcons.Action.check, contentDescription = "全选") }
                        IconButton(onClick = {
                            state.toggleSecureItemsFavorite(selectedIds)
                            selectedIds = emptySet()
                        }) { Icon(MonicaIcons.Action.favorite, contentDescription = "收藏所选") }
                        IconButton(onClick = { showCategoryPicker = true }) {
                            Icon(MonicaIcons.Action.folder, contentDescription = "移动到分类")
                        }
                        IconButton(onClick = { showBatchDelete = true }) {
                            Icon(MonicaIcons.Action.delete, contentDescription = "删除所选")
                        }
                    },
                )
            } else {
                SecondaryExpressiveTopBar(
                    state = state,
                    title = topBarTitle,
        searchHint = stringResource(Res.string.search_authenticator),
                    actions = {
                        AuthenticatorListFilterAction(
                            items = state.secureItems.filter { it.itemType == VaultSecureItemType.AUTHENTICATOR && !it.isDeleted },
                            categories = state.categoryRecords,
                            selectedFilter = selectedFilter,
                            selectedCategoryId = selectedCategoryId,
                            onFilterSelected = {
                                selectedFilter = it
                                selectedCategoryId = null
                                selectedIds = emptySet()
                            },
                            onCategorySelected = {
                                selectedFilter = AuthenticatorListFilter.ALL
                                selectedCategoryId = it
                                selectedIds = emptySet()
                            },
                        )
                        Box {
                            IconButton(onClick = { showTopActionsMenu = true }) {
                                Icon(MonicaIcons.Action.more, contentDescription = "更多选项")
                            }
                            DropdownMenu(
                                expanded = showTopActionsMenu,
                                onDismissRequest = { showTopActionsMenu = false },
                            ) {
                                if (state.qrScanAvailable) {
                                    DropdownMenuItem(
                                        text = { Text("扫描二维码") },
                                        leadingIcon = { Icon(MonicaIcons.Action.scan, contentDescription = null) },
                                        onClick = { showTopActionsMenu = false; state.scanQrCode() },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("手动导入 otpauth URI") },
                                    leadingIcon = { Icon(MonicaIcons.Action.add, contentDescription = null) },
                                    onClick = { showTopActionsMenu = false; manualPayload = ""; showManualImport = true },
                                )
                                DropdownMenuItem(
                                    text = { Text("验证器设置") },
                                    leadingIcon = { Icon(MonicaIcons.Navigation.settings, contentDescription = null) },
                                    onClick = {
                                        showTopActionsMenu = false
                                        state.selectDestination(com.monicapass.kmp.presentation.VaultDestination.SETTINGS)
                                    },
                                )
                            }
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { state.openSecondaryEditor(null) }) {
                Icon(MonicaIcons.Action.add, contentDescription = "新增验证器")
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (unifiedProgressEnabled) {
                AuthenticatorUnifiedProgress(
                    nowMillisState = progressMillisState,
                    customization = customization,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (filteredItems.isEmpty()) {
                    item("empty") { SecondaryEmptyState("暂无验证器") }
                }
                items(filteredItems, key = VaultSecureItem::id) { item ->
                    val data = checkNotNull(item.authenticator)
                    val nowMillis = nowMillisState.longValue
                    val nowSeconds = nowMillis / 1_000L
                    val code = remember(data, nowSeconds) { generateVaultOtp(data, nowSeconds) }
                    var itemMenuExpanded by remember(item.id) { mutableStateOf(false) }
                    var codeVisible by remember(item.id, customization.authenticatorCardHideCodeByDefault) {
                        mutableStateOf(!customization.authenticatorCardHideCodeByDefault)
                    }
                    Card(
                        modifier = Modifier.fillMaxWidth().combinedClickable(
                            onClick = {
                                if (selectedIds.isNotEmpty()) {
                                    selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                                } else if (customization.authenticatorCardHideCodeByDefault) {
                                    codeVisible = !codeVisible
                                } else {
                                    val copiedCode = vaultOtpCodeForCopy(
                                        data = data,
                                        currentSeconds = nowSeconds,
                                        copyNextCodeWhenExpiring = customization.copyNextCodeWhenExpiring,
                                    )
                                    clipboardScope.launch { clipboard.copySensitive(copiedCode) }
                                }
                            },
                            onLongClick = {
                                if (selectedIds.isNotEmpty()) {
                                    selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                                } else if (customization.authenticatorCardHideCodeByDefault) {
                                    val copiedCode = vaultOtpCodeForCopy(
                                        data = data,
                                        currentSeconds = nowSeconds,
                                        copyNextCodeWhenExpiring = customization.copyNextCodeWhenExpiring,
                                    )
                                    clipboardScope.launch { clipboard.copySensitive(copiedCode) }
                                } else {
                                    selectedIds = selectedIds + item.id
                                }
                            },
                        ),
                        shape = MaterialTheme.shapes.medium,
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                        colors = if (item.id in selectedIds) {
                            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                        } else {
                            CardDefaults.cardColors()
                        },
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (selectedIds.isNotEmpty()) {
                                    Checkbox(
                                        checked = item.id in selectedIds,
                                        onCheckedChange = { checked ->
                                            selectedIds = if (checked) selectedIds + item.id else selectedIds - item.id
                                        },
                                    )
                                }
                                AuthenticatorLeadingIcon(item, data, customization)
                                Column(Modifier.weight(1f)) {
                                    Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    val boundTitle = state.entries.firstOrNull { it.id == data.boundPasswordId }?.title.orEmpty()
                                    val configuredFields = customization.authenticatorCardDisplayFields.mapNotNull { field ->
                                        when (field) {
                                            UiCustomizationPreferences.AUTHENTICATOR_FIELD_ISSUER -> data.issuer
                                            UiCustomizationPreferences.AUTHENTICATOR_FIELD_ACCOUNT_NAME -> data.accountName
                                            else -> null
                                        }.orEmpty().takeIf(String::isNotBlank)
                                    }
                                    Text(
                                        (configuredFields + boundTitle.takeIf(String::isNotBlank)?.let { "绑定：$it" }.orEmpty())
                                            .filter(String::isNotBlank)
                                            .joinToString("\n"),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (authenticatorStorageLabel(item) != "Monica" || item.syncStatus != "NONE") {
                                        Text(
                                            listOf(authenticatorStorageLabel(item), item.syncStatus.takeUnless { it == "NONE" }.orEmpty())
                                                .filter(String::isNotBlank)
                                                .joinToString(" · "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.tertiary,
                                        )
                                    }
                                }
                                if (selectedIds.isEmpty()) {
                                    if (item.isFavorite) {
                                        Icon(
                                            MonicaIcons.Action.favorite,
                                            contentDescription = "已收藏",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp),
                                        )
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    Box {
                                        IconButton(onClick = { itemMenuExpanded = true }) {
                                            Icon(MonicaIcons.Action.more, contentDescription = "更多选项")
                                        }
                                        DropdownMenu(
                                            expanded = itemMenuExpanded,
                                            onDismissRequest = { itemMenuExpanded = false },
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text(if (item.isFavorite) "取消收藏" else "添加到收藏") },
                                                leadingIcon = {
                                                    Icon(
                                                        if (item.isFavorite) MonicaIcons.Action.favoriteBorder else MonicaIcons.Action.favorite,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                    )
                                                },
                                                onClick = {
                                                    itemMenuExpanded = false
                                                    state.toggleSecureItemFavorite(item.id)
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text("编辑") },
                                                leadingIcon = { Icon(MonicaIcons.Action.edit, contentDescription = null) },
                                                onClick = {
                                                    itemMenuExpanded = false
                                                    state.openSecondaryEditor(item.id)
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text("显示二维码") },
                                                leadingIcon = { Icon(MonicaIcons.Action.scan, contentDescription = null) },
                                                onClick = {
                                                    itemMenuExpanded = false
                                                    state.exportAuthenticatorQr(item.id)
                                                },
                                            )
                                            DropdownMenuItem(
                                                text = { Text("删除") },
                                                leadingIcon = {
                                                    Icon(
                                                        MonicaIcons.Action.delete,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.error,
                                                    )
                                                },
                                                onClick = {
                                                    itemMenuExpanded = false
                                                    itemToDelete = item
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    if (codeVisible) formatAuthenticatorCode(code) else maskAuthenticatorCode(code),
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.headlineLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = FontFamily.Monospace,
                                )
                                if (data.otpType != VaultOtpType.HOTP) {
                                    val nextCode = remember(data, nowSeconds) {
                                        generateVaultOtp(data, nowSeconds + data.period)
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text("Next", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                        Text(
                                            if (codeVisible) formatAuthenticatorCode(nextCode) else maskAuthenticatorCode(nextCode),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                if (data.otpType == VaultOtpType.HOTP) {
                                    IconButton(onClick = {
                                        val copiedCode = vaultOtpCodeForCopy(
                                            data = data,
                                            currentSeconds = nowSeconds,
                                            copyNextCodeWhenExpiring = customization.copyNextCodeWhenExpiring,
                                        )
                                        clipboardScope.launch { clipboard.copySensitive(copiedCode) }
                                    }) {
                                        Icon(MonicaIcons.Action.copy, contentDescription = "复制验证码")
                                    }
                                }
                            }
                            if (data.otpType == VaultOtpType.HOTP) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("计数器 ${data.counter}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    OutlinedButton(
                                        onClick = {
                                            state.saveSecureItem(
                                                item.copy(authenticator = data.copy(counter = data.counter + 1)),
                                                closeEditorAfterSave = !state.isSecondaryEditorOpen,
                                            )
                                        },
                                    ) {
                                        Icon(MonicaIcons.Action.sync, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("生成下一个")
                                    }
                                }
                            } else {
                                val unifiedOwnsProgress = unifiedProgressEnabled && data.period in setOf(30, 60)
                                if (!unifiedOwnsProgress) {
                                    AuthenticatorProgressRow(
                                        data = data,
                                        nowMillisState = progressMillisState,
                                        customization = customization,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    itemToDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { itemToDelete = null },
            title = { Text("删除验证器") },
            text = { Text("确定要把“${item.title}”移到回收站吗？") },
            confirmButton = {
                TextButton(onClick = {
                    state.deleteSecureItem(item.id)
                    itemToDelete = null
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { itemToDelete = null }) { Text("取消") } },
        )
    }

    if (showBatchDelete) {
        AlertDialog(
            onDismissRequest = { showBatchDelete = false },
            title = { Text("删除所选验证器") },
            text = { Text("确定要把 ${selectedIds.size} 个验证器移到回收站吗？") },
            confirmButton = {
                TextButton(onClick = {
                    state.deleteSecureItems(selectedIds)
                    selectedIds = emptySet()
                    showBatchDelete = false
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showBatchDelete = false }) { Text("取消") } },
        )
    }

    if (showCategoryPicker) {
        AlertDialog(
            onDismissRequest = { showCategoryPicker = false },
            title = { Text("移动到分类") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        state.moveSecureItemsToCategory(selectedIds, null)
                        selectedIds = emptySet()
                        showCategoryPicker = false
                    }) { Text("未分类") }
                    state.categoryRecords.forEach { category ->
                        TextButton(onClick = {
                            state.moveSecureItemsToCategory(selectedIds, category.id)
                            selectedIds = emptySet()
                            showCategoryPicker = false
                        }) { Text(category.name) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCategoryPicker = false }) { Text("取消") } },
        )
    }

    if (showManualImport) {
        AlertDialog(
            onDismissRequest = { showManualImport = false },
            title = { Text("手动导入验证器") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("粘贴 Android 版常用的 otpauth:// URI，也支持 WIFI: 或普通条码内容。", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = manualPayload,
                        onValueChange = { manualPayload = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("二维码内容") },
                        minLines = 3,
                        maxLines = 8,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        state.previewQrPayload(manualPayload)
                        showManualImport = false
                    },
                    enabled = manualPayload.isNotBlank(),
                ) { Text("解析") }
            },
            dismissButton = { TextButton(onClick = { showManualImport = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun AuthenticatorUnifiedProgress(
    nowMillisState: State<Long>,
    customization: UiCustomizationPreferences,
    modifier: Modifier = Modifier,
) {
    val nowMillis = nowMillisState.value
    val period = 30
    val progress = authenticatorProgress(period, nowMillis, customization.validatorSmoothProgress)
    val effectiveMillis = if (customization.validatorSmoothProgress) nowMillis else (nowMillis / 1_000L) * 1_000L
    val remaining = remainingSecondsForPeriod(effectiveMillis, period)
    val progressColor = if (remaining <= 5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Row(
        modifier = modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.weight(1f).height(12.dp),
        ) {
            AuthenticatorProgressBar(
                progress = progress,
                style = customization.validatorProgressBarStyle,
                activeColor = progressColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            "${remaining}s",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = progressColor,
        )
    }
}

@Composable
private fun AuthenticatorProgressRow(
    data: VaultAuthenticatorData,
    nowMillisState: State<Long>,
    customization: UiCustomizationPreferences,
) {
    val nowMillis = nowMillisState.value
    val remaining = vaultOtpRemainingSeconds(data, nowMillis / 1_000)
    val progress = authenticatorProgress(data.period, nowMillis, customization.validatorSmoothProgress)
    val progressColor = if (remaining <= 5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            AuthenticatorProgressBar(
                progress = progress,
                style = customization.validatorProgressBarStyle,
                activeColor = progressColor,
            )
        }
        Text(
            "${remaining}s",
            modifier = Modifier.padding(start = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = if (remaining <= 5) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AuthenticatorProgressBar(
    progress: Float,
    style: String,
    activeColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary,
    trackColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
) {
    val normalized = progress.coerceIn(0f, 1f)
    if (style == UiCustomizationPreferences.PROGRESS_STYLE_LINEAR) {
        LinearProgressIndicator(
            progress = { normalized },
            modifier = Modifier.fillMaxWidth(),
            color = activeColor,
            trackColor = trackColor,
        )
        return
    }
    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
        val centerY = size.height / 2f
        drawLine(
            color = trackColor,
            start = androidx.compose.ui.geometry.Offset(0f, centerY),
            end = androidx.compose.ui.geometry.Offset(size.width, centerY),
            strokeWidth = 3f,
            cap = StrokeCap.Round,
        )
        val endX = size.width * normalized
        if (endX <= 0f) return@Canvas
        val path = Path().apply {
            moveTo(0f, centerY)
            var x = 0f
            while (x <= endX) {
                val y = centerY + sin((x / 18f) * PI).toFloat() * size.height * 0.28f
                lineTo(x, y)
                x += 2f
            }
        }
        drawPath(path, color = activeColor, style = Stroke(width = 3f, cap = StrokeCap.Round))
    }
}

private fun authenticatorProgress(
    periodSeconds: Int,
    nowMillis: Long,
    smooth: Boolean,
): Float {
    val periodMillis = periodSeconds.coerceAtLeast(1) * 1_000L
    val timestamp = if (smooth) nowMillis else (nowMillis / 1_000L) * 1_000L
    val elapsed = ((timestamp % periodMillis) + periodMillis) % periodMillis
    return elapsed.toFloat() / periodMillis.toFloat()
}

private fun remainingSecondsForPeriod(nowMillis: Long, periodSeconds: Int): Int {
    val periodMillis = periodSeconds.coerceAtLeast(1) * 1_000L
    val elapsed = ((nowMillis % periodMillis) + periodMillis) % periodMillis
    return ((periodMillis - elapsed + 999L) / 1_000L).toInt()
}

private fun formatAuthenticatorCode(code: String): String = when (code.length) {
    5 -> "${code.take(2)} ${code.drop(2)}"
    6 -> "${code.take(3)} ${code.drop(3)}"
    8 -> "${code.take(4)} ${code.drop(4)}"
    else -> code
}

private fun maskAuthenticatorCode(code: String): String = formatAuthenticatorCode("•".repeat(code.length))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatorDetailPage(
    item: VaultSecureItem,
    state: VaultAppState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val data = item.authenticator ?: return
    var nowSeconds by remember(item.id) { mutableLongStateOf(System.currentTimeMillis() / 1_000L) }
    var secretVisible by remember(item.id) { mutableStateOf(false) }
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    val code = remember(data, nowSeconds) { generateVaultOtp(data, nowSeconds) }
    val otpAuthUri = buildOtpAuthUri(data)
    val remaining = remember(data, nowSeconds) { vaultOtpRemainingSeconds(data, nowSeconds) }
    LaunchedEffect(item.id) {
        while (true) {
            nowSeconds = System.currentTimeMillis() / 1_000L
            delay(1_000L)
        }
    }
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(item.title, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(MonicaIcons.Navigation.back, contentDescription = "返回") }
                },
                actions = {
                    IconButton(onClick = { state.toggleSecureItemFavorite(item.id) }) {
                        Icon(
                            if (item.isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                            contentDescription = if (item.isFavorite) "取消收藏" else "收藏",
                        )
                    }
                    IconButton(onClick = { state.openSecondaryEditor(item.id) }) {
                        Icon(MonicaIcons.Action.edit, contentDescription = "编辑")
                    }
                    IconButton(onClick = {
                        state.deleteSecureItem(item.id)
                        onBack()
                    }) { Icon(MonicaIcons.Action.delete, contentDescription = "移至回收站") }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(item.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            ) {
                Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(code, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (remaining > 0) "${remaining}s 后刷新" else "计数器 ${data.counter}", modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onPrimaryContainer)
                        IconButton(onClick = {
                            val copiedCode = vaultOtpCodeForCopy(
                                data = data,
                                currentSeconds = nowSeconds,
                                copyNextCodeWhenExpiring = state.uiCustomizationPreferences.copyNextCodeWhenExpiring,
                            )
                            scope.launch { clipboard.copySensitive(copiedCode) }
                        }) {
                            Icon(MonicaIcons.Action.copy, contentDescription = "复制验证码", tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                }
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    DetailField("签发方", data.issuer)
                    DetailField("账户", data.accountName)
                    DetailField("类型", data.otpType.name)
                    DetailField("算法", data.algorithm)
                    DetailField("位数", data.digits.toString())
                    DetailField("周期", if (data.otpType == VaultOtpType.TOTP) "${data.period} 秒" else "HOTP 计数器 ${data.counter}")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("密钥", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        Text(if (secretVisible) data.secret else "••••••••••••", maxLines = 1)
                        IconButton(onClick = { secretVisible = !secretVisible }) {
                            Icon(if (secretVisible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility, contentDescription = "显示密钥")
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = { scope.launch { clipboard.copySensitive(otpAuthUri) } },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(MonicaIcons.Action.copy, contentDescription = null)
                Text("复制 otpauth 导出链接")
            }
            OutlinedButton(
                onClick = { state.exportAuthenticatorQr(item.id) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(MonicaIcons.Action.exportFile, contentDescription = null)
                Text("导出二维码 PNG")
            }
            if (item.notes.isNotBlank()) {
                HorizontalDivider()
                Text("备注", style = MaterialTheme.typography.titleMedium)
                Text(item.notes, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DetailField(label: String, value: String) {
    if (value.isBlank()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PasskeyVaultScreen(state: VaultAppState, modifier: Modifier = Modifier) {
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }
    val topBarTitle = state.categoryRecords.firstOrNull { it.id == selectedCategoryId }?.name ?: "Passkey"
    val detailItem = state.passkeyDetailItemId?.let { id -> state.passkeys.firstOrNull { it.id == id } }
    if (detailItem != null) {
        PasskeyDetailPage(
            passkey = detailItem,
            state = state,
            onBack = state::closeSecondaryDetail,
            modifier = modifier,
        )
        return
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            SecondaryExpressiveTopBar(
                state = state,
                title = topBarTitle,
        searchHint = stringResource(Res.string.kmp_search_passkeys),
                actions = {
                    SecondaryCategoryAction(
                        categories = state.categoryRecords,
                        selectedCategoryId = selectedCategoryId,
                        onSelect = { selectedCategoryId = it },
                    )
                },
            )
        },
    ) { padding ->
        PasskeyListContent(
            state = state,
            modifier = Modifier.fillMaxSize().padding(padding),
            selectedCategoryId = selectedCategoryId,
        )
    }
}

@Composable
private fun PasskeyListContent(
    state: VaultAppState,
    modifier: Modifier = Modifier,
    selectedCategoryId: String? = null,
) {
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBatchDelete by remember { mutableStateOf(false) }
    var showCategoryPicker by remember { mutableStateOf(false) }
    val passkeys = state.visiblePasskeys.filter { selectedCategoryId == null || it.categoryId == selectedCategoryId }
    val passkeyGroups = passkeys
        .groupBy { it.rpId.ifBlank { it.rpName.ifBlank { "其他" } } }
        .toSortedMap(String.CASE_INSENSITIVE_ORDER)
    Box(modifier = modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = if (selectedIds.isEmpty()) 16.dp else 104.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (passkeys.isEmpty()) {
                item("empty") { SecondaryEmptyState("暂无 Passkey") }
            }
            passkeyGroups.forEach { (rpId, groupItems) ->
                item("group:$rpId") {
                    PasskeyGroupHeader(
                        rpId = rpId,
                        rpName = groupItems.firstOrNull()?.rpName?.ifBlank { rpId } ?: rpId,
                        count = groupItems.size,
                    )
                }
                items(groupItems, key = { it.id }) { passkey ->
                val selected = passkey.id in selectedIds
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().combinedClickable(
                            onClick = {
                                if (selectedIds.isNotEmpty()) {
                                    selectedIds = if (selected) selectedIds - passkey.id else selectedIds + passkey.id
                                } else {
                                    state.openPasskeyDetail(passkey.id)
                                }
                            },
                            onLongClick = { selectedIds = selectedIds + passkey.id },
                        ).padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PasskeyLeadingIcon(passkey, state.uiCustomizationPreferences)
                        Column(Modifier.weight(1f)) {
                            Text(
                                passkey.displayTitle(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                            Text(
                                passkey.rpName.ifBlank { passkey.rpId },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        if (selectedIds.isNotEmpty()) {
                            Checkbox(
                                checked = selected,
                                onCheckedChange = { checked ->
                                    selectedIds = if (checked) selectedIds + passkey.id else selectedIds - passkey.id
                                },
                            )
                        } else {
                            Icon(MonicaIcons.Navigation.forward, contentDescription = "查看详情", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                }
            }
        }
        if (selectedIds.isNotEmpty()) {
            Surface(
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 20.dp),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                tonalElevation = 6.dp,
                shadowElevation = 6.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ) {
                        Text(
                            selectedIds.size.toString(),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    IconButton(
                        onClick = {
                            selectedIds = if (selectedIds.size == passkeys.size) emptySet() else passkeys.map { it.id }.toSet()
                        },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(MonicaIcons.Action.check, contentDescription = "全选")
                    }
                    IconButton(onClick = { showCategoryPicker = true }, modifier = Modifier.size(40.dp)) {
                        Icon(MonicaIcons.Action.folder, contentDescription = "移动到分类")
                    }
                    IconButton(onClick = { showBatchDelete = true }, modifier = Modifier.size(40.dp)) {
                        Icon(MonicaIcons.Action.delete, contentDescription = "删除所选")
                    }
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = { selectedIds = emptySet() }, modifier = Modifier.size(40.dp)) {
                        Icon(MonicaIcons.Action.clear, contentDescription = "取消选择")
                    }
                }
            }
        }
    }

    if (showBatchDelete) {
        AlertDialog(
            onDismissRequest = { showBatchDelete = false },
            title = { Text("删除所选 Passkey") },
            text = { Text("确定要永久删除 ${selectedIds.size} 条 Passkey 元数据吗？平台私钥不会被导出或恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    selectedIds.forEach(state::deletePasskey)
                    selectedIds = emptySet()
                    showBatchDelete = false
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showBatchDelete = false }) { Text("取消") } },
        )
    }
    if (showCategoryPicker) {
        AlertDialog(
            onDismissRequest = { showCategoryPicker = false },
            title = { Text("移动到分类") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        state.movePasskeysToCategory(selectedIds, null)
                        selectedIds = emptySet()
                        showCategoryPicker = false
                    }) { Text("未分类") }
                    state.categoryRecords.forEach { category ->
                        TextButton(onClick = {
                            state.movePasskeysToCategory(selectedIds, category.id)
                            selectedIds = emptySet()
                            showCategoryPicker = false
                        }) { Text(category.name) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCategoryPicker = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun PasskeyGroupHeader(rpId: String, rpName: String, count: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                rpName.firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(rpName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(rpId, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
        }
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer) {
            Text(
                count.toString(),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PasskeyDetailPage(
    passkey: VaultPasskey,
    state: VaultAppState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPasswordPicker by remember(passkey.id) { mutableStateOf(false) }
    var showDeleteConfirm by remember(passkey.id) { mutableStateOf(false) }
    var showRemarkDialog by remember(passkey.id) { mutableStateOf(false) }
    var remarkInput by remember(passkey.id) { mutableStateOf(passkey.notes) }
    val boundPassword = state.entries.firstOrNull { it.id == passkey.boundPasswordId }
    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(passkey.displayTitle(), maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(MonicaIcons.Navigation.back, contentDescription = "返回") }
                },
                actions = {
                    IconButton(onClick = {
                        remarkInput = passkey.notes
                        showRemarkDialog = true
                    }) {
                        Icon(MonicaIcons.Action.edit, contentDescription = "编辑备注")
                    }
                },
            )
        },
        floatingActionButton = {
            ActionStrip(
                actions = buildList {
                    if (boundPassword == null) {
                        add(ActionStripItem(MonicaIcons.Action.link, "绑定密码", onClick = { showPasswordPicker = true }))
                    } else {
                        add(
                            ActionStripItem(
                                MonicaIcons.Navigation.forward,
                                "查看绑定密码",
                                onClick = {
                                    state.select(boundPassword.id)
                                    state.selectDestination(VaultDestination.PASSWORDS)
                                },
                            ),
                        )
                        add(ActionStripItem(MonicaIcons.Action.link, "更改绑定", onClick = { showPasswordPicker = true }))
                        add(
                            ActionStripItem(
                                MonicaIcons.Action.linkOff,
                                "解除绑定",
                                onClick = { state.savePasskey(passkey.copy(boundPasswordId = null)) },
                            ),
                        )
                    }
                    add(
                        ActionStripItem(
                            icon = MonicaIcons.Action.delete,
                            contentDescription = "删除",
                            onClick = { showDeleteConfirm = true },
                            tint = MaterialTheme.colorScheme.error,
                        ),
                    )
                },
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            PasskeyHeroCard(passkey = passkey, onEditRemark = {
                remarkInput = passkey.notes
                showRemarkDialog = true
            })
            PasskeySectionCard("活动", MonicaIcons.Action.history) {
                PasskeyDetailRow("创建时间", formatEpochDate(passkey.createdAtEpochMillis))
                PasskeyDetailRow("上次使用", formatEpochDate(passkey.lastUsedAtEpochMillis))
                PasskeyDetailRow("使用次数", passkey.useCount.toString())
            }
            PasskeyBindingCard(
                boundPasswordTitle = boundPassword?.title ?: "未绑定密码",
                hasBoundPassword = boundPassword != null,
                onBind = { showPasswordPicker = true },
                onOpen = {
                    boundPassword?.let {
                        state.select(it.id)
                        state.selectDestination(VaultDestination.PASSWORDS)
                    }
                },
                onUnbind = { state.savePasskey(passkey.copy(boundPasswordId = null)) },
            )
            PasskeySectionCard("安全", MonicaIcons.Field.security) {
                PasskeyDetailRow("可发现凭据", if (passkey.isDiscoverable) "是" else "否")
                PasskeyDetailRow("需要用户验证", if (passkey.isUserVerificationRequired) "是" else "否")
                PasskeyDetailRow("凭据存储", readablePasskeyMode(passkey.passkeyMode))
                PasskeyDetailRow("备份状态", if (passkey.isBackedUp) "已备份" else "仅本机")
            }
            PasskeySectionCard("技术信息", MonicaIcons.Field.source) {
                PasskeyDetailRow("RP ID", passkey.rpId)
                PasskeyDetailRow("算法", passkeyAlgorithmName(passkey.publicKeyAlgorithm))
                PasskeyDetailRow("传输方式", passkey.transports.joinToString(", ").ifBlank { "-" })
                PasskeyDetailRow("User ID", passkey.userId.ifBlank { "-" })
                PasskeyDetailRow("Credential ID", passkey.credentialId)
                PasskeyDetailRow("AAGUID", passkey.aaguid)
                PasskeyDetailRow("同步状态", readablePasskeySync(passkey.syncStatus))
                PasskeyDetailRow("私钥", "受平台凭据存储保护")
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)),
            ) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(MonicaIcons.Action.delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Text("删除", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                    }
                    Text(
                        "删除 ${passkey.displayTitle()} 的 Passkey 元数据。平台凭据私钥仍由系统凭据存储管理。",
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Button(
                        onClick = { showDeleteConfirm = true },
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                    ) {
                        Text("删除 Passkey")
                    }
                }
            }
        }
    }

    if (showPasswordPicker) {
        AlertDialog(
            onDismissRequest = { showPasswordPicker = false },
            title = { Text("选择要绑定的密码") },
            text = {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item("unbind") {
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable {
                                state.savePasskey(passkey.copy(boundPasswordId = null))
                                showPasswordPicker = false
                            },
                            colors = CardDefaults.cardColors(
                                containerColor = if (boundPassword == null) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                            ),
                        ) { Text("不绑定密码", modifier = Modifier.padding(14.dp)) }
                    }
                    items(state.entries, key = { "binding:${it.id}" }) { entry ->
                        Card(
                            modifier = Modifier.fillMaxWidth().clickable {
                                state.savePasskey(passkey.copy(boundPasswordId = entry.id))
                                showPasswordPicker = false
                            },
                            colors = CardDefaults.cardColors(
                                containerColor = if (entry.id == passkey.boundPasswordId) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                            ),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                Text(entry.title, fontWeight = FontWeight.SemiBold)
                                Text(entry.username.ifBlank { entry.website }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPasswordPicker = false }) { Text("取消") } },
        )
    }
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除 Passkey") },
            text = { Text("将删除 Monica 中保存的 Passkey 元数据。平台凭据私钥仍由系统凭据存储管理。") },
            confirmButton = {
                TextButton(onClick = {
                    state.deletePasskey(passkey.id)
                    showDeleteConfirm = false
                    onBack()
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") } },
        )
    }
    if (showRemarkDialog) {
        AlertDialog(
            onDismissRequest = { showRemarkDialog = false },
            icon = { Icon(MonicaIcons.Action.edit, contentDescription = null) },
            title = { Text("编辑备注") },
            text = {
                OutlinedTextField(
                    value = remarkInput,
                    onValueChange = { remarkInput = it.take(80) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("备注") },
                    supportingText = { Text("备注会优先作为 Passkey 的显示标题") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    state.savePasskey(passkey.copy(notes = remarkInput.trim()))
                    showRemarkDialog = false
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { showRemarkDialog = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun PasskeyHeroCard(passkey: VaultPasskey, onEditRemark: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                    Icon(MonicaIcons.Navigation.passkey, contentDescription = null, modifier = Modifier.size(42.dp), tint = MaterialTheme.colorScheme.primary)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(passkey.displayTitle(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(passkey.userDisplayName.ifBlank { passkey.userName }, style = MaterialTheme.typography.bodyMedium)
                    Text(passkey.rpName.ifBlank { passkey.rpId }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(passkey.rpId, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = onEditRemark) { Text("编辑备注") }
            }
        }
    }
}

@Composable
private fun PasskeyBindingCard(
    boundPasswordTitle: String,
    hasBoundPassword: Boolean,
    onBind: () -> Unit,
    onOpen: () -> Unit,
    onUnbind: () -> Unit,
) {
    PasskeySectionCard("绑定密码", MonicaIcons.Action.link) {
        Text("将 Passkey 与密码条目关联，方便从同一账户进入。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(boundPasswordTitle, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!hasBoundPassword) {
                item { androidx.compose.material3.FilledTonalButton(onClick = onBind) { Text("绑定密码") } }
            } else {
                item { androidx.compose.material3.FilledTonalButton(onClick = onOpen) { Text("查看详情") } }
                item { OutlinedButton(onClick = onBind) { Text("更改绑定") } }
                item { OutlinedButton(onClick = onUnbind) { Text("解除绑定") } }
            }
        }
    }
}

@Composable
private fun PasskeySectionCard(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
            content()
        }
    }
}

@Composable
private fun PasskeyDetailRow(label: String, value: String) {
    if (value.isBlank()) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value)
    }
}

private fun passkeyAlgorithmName(value: Int): String = when (value) {
    -7 -> "ES256"
    -8 -> "EdDSA"
    -257 -> "RS256"
    else -> value.toString()
}

private fun readablePasskeySync(value: String): String = when (value) {
    "SYNCED" -> "已同步"
    "SYNCING" -> "同步中"
    "PENDING" -> "等待同步"
    "FAILED" -> "同步失败"
    "CONFLICT" -> "存在冲突"
    "REFERENCE" -> "引用"
    else -> "仅本地"
}

private fun readablePasskeyMode(value: String): String = when (value) {
    VaultPasskey.MODE_BITWARDEN -> "Bitwarden"
    VaultPasskey.MODE_KEEPASS -> "KeePass"
    VaultPasskey.MODE_ANDROID_KEYSTORE -> "平台凭据存储"
    else -> "Monica"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AuthenticatorEditor(
    state: VaultAppState,
    item: VaultSecureItem?,
    onBack: () -> Unit,
    onSave: (VaultSecureItem) -> Unit,
    createId: () -> String,
    modifier: Modifier = Modifier,
    initialOtpType: VaultOtpType? = null,
) {
    val baseData = item?.authenticator ?: VaultAuthenticatorData("")
    var draft by remember(item?.id, initialOtpType) {
        mutableStateOf(AuthenticatorEditorDraft.from(item, initialOtpType))
    }
    var nowSeconds by remember { mutableLongStateOf(System.currentTimeMillis() / 1_000) }
    var secretVisible by remember(item?.id) { mutableStateOf(false) }
    var showAdvanced by remember(item?.id) { mutableStateOf(false) }
    var showAssociation by remember(item?.id) { mutableStateOf(false) }
    var showSteamDetails by remember(item?.id) { mutableStateOf(false) }
    var showIconPicker by remember { mutableStateOf(false) }
    var showPasswordPicker by remember { mutableStateOf(false) }
    var showImportUri by remember { mutableStateOf(false) }
    var importUri by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        while (true) {
            nowSeconds = System.currentTimeMillis() / 1_000
            delay(1_000)
        }
    }
    LaunchedEffect(draft.otpType) {
        draft = when {
            draft.otpType == VaultOtpType.STEAM && draft.digits != "5" -> draft.copy(digits = "5", period = "30")
            draft.otpType != VaultOtpType.STEAM && draft.digits == "5" -> draft.copy(digits = "6")
            else -> draft
        }
    }

    val previewData = draft.previewData(baseData)
    val saveValidation = draft.saveValidationMessage()
    val boundPassword = state.entries.firstOrNull { it.id == draft.boundPasswordId }
    val availablePasswords = state.entries.filter { !it.isDeleted && !it.isArchived }
    val nextSortOrder = (state.secureItems.maxOfOrNull(VaultSecureItem::sortOrder) ?: -1) + 1

    fun applyImported(imported: VaultSecureItem) {
        draft = draft.applyImported(imported)
        importError = null
    }

    fun importFromUri() {
        runCatching {
            val preview = parseQrImport(importUri, createId, System.currentTimeMillis())
            require(preview is QrImportPreview.Authenticator) { "内容不是受支持的 otpauth 验证器" }
            preview.item
        }.onSuccess { imported ->
            applyImported(imported)
            showImportUri = false
            importUri = ""
        }.onFailure { failure ->
            importError = failure.message ?: "无法解析验证器 URI"
        }
    }

    fun save() {
        if (!draft.canSave) return
        onSave(draft.toItem(item, createId, nextSortOrder))
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(if (item == null) "新增验证器" else "编辑验证器") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(MonicaIcons.Navigation.back, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { draft = draft.copy(isFavorite = !draft.isFavorite) }) {
                        Icon(
                            if (draft.isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                            contentDescription = if (draft.isFavorite) "取消收藏" else "收藏",
                            tint = if (draft.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = ::save,
                containerColor = if (draft.canSave) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                contentColor = if (draft.canSave) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Icon(MonicaIcons.Action.check, contentDescription = "保存")
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                AuthenticatorStorageCard(
                    item = item,
                    categories = state.categoryRecords,
                    selectedCategoryId = draft.categoryId,
                    onCategorySelected = { draft = draft.copy(categoryId = it) },
                )
            }
            item {
                SecondaryEditorSection(title = "验证器信息") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FilledTonalIconButton(
                            onClick = { showIconPicker = true },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                authenticatorIconFor(draft.customIconType, draft.customIconValue, draft.otpType),
                                contentDescription = "选择图标",
                            )
                        }
                        OutlinedTextField(
                            value = draft.title,
                            onValueChange = { draft = draft.copy(title = it) },
                            modifier = Modifier.weight(1f),
                            label = { Text("名称（必填）") },
                            placeholder = { Text("例如 GitHub") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.Label, contentDescription = null) },
                            singleLine = true,
                            isError = draft.title.isBlank(),
                            shape = RoundedCornerShape(12.dp),
                        )
                    }
                    OutlinedTextField(
                        value = draft.secret,
                        onValueChange = { value ->
                            val normalized = if (draft.otpType in BASE32_EDITOR_TYPES) value.uppercase() else value
                            draft = draft.copy(secret = normalized)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("密钥（必填）") },
                        placeholder = { Text("JBSWY3DPEHPK3PXP") },
                        leadingIcon = { Icon(Icons.Default.VpnKey, contentDescription = null) },
                        trailingIcon = {
                            IconButton(onClick = { secretVisible = !secretVisible }) {
                                Icon(
                                    if (secretVisible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                                    contentDescription = if (secretVisible) "隐藏密钥" else "显示密钥",
                                )
                            }
                        },
                        visualTransformation = if (secretVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        isError = draft.credentialValidationMessage() != null,
                        supportingText = {
                            Text(
                                draft.credentialValidationMessage()
                                    ?: "密钥只在已解锁会话中使用，并加密保存",
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                    )
                    previewData?.let { data ->
                        AuthenticatorInlinePreview(data = data, nowSeconds = nowSeconds)
                    }
                    if (item == null) {
                        if (state.qrScanAvailable) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                FilledTonalButton(
                                    onClick = { state.scanAuthenticatorForEditor(::applyImported) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(MonicaIcons.Action.scan, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("扫描二维码")
                                }
                                OutlinedButton(
                                    onClick = { importError = null; showImportUri = true },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(MonicaIcons.Action.link, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("导入 URI")
                                }
                            }
                        } else {
                            OutlinedButton(
                                onClick = { importError = null; showImportUri = true },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(MonicaIcons.Action.link, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("导入 otpauth URI")
                            }
                        }
                    }
                    OutlinedTextField(
                        value = draft.issuer,
                        onValueChange = { draft = draft.copy(issuer = it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("发行者") },
                        placeholder = { Text("GitHub") },
                        leadingIcon = { Icon(Icons.Default.Business, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                    )
                    OutlinedTextField(
                        value = draft.accountName,
                        onValueChange = { draft = draft.copy(accountName = it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("账户名称") },
                        placeholder = { Text("name@example.com") },
                        leadingIcon = { Icon(MonicaIcons.Field.account, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                    )
                }
            }
            item {
                SecondaryEditorSection(title = "备注") {
                    OutlinedTextField(
                        value = draft.notes,
                        onValueChange = { draft = draft.copy(notes = it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("备注") },
                        placeholder = { Text("可选") },
                        leadingIcon = { Icon(MonicaIcons.Field.notes, contentDescription = null) },
                        minLines = 2,
                        maxLines = 5,
                        shape = RoundedCornerShape(12.dp),
                    )
                }
            }
            item {
                AuthenticatorCollapsibleSection(
                    title = "高级选项",
                    icon = MonicaIcons.Navigation.settings,
                    expanded = showAdvanced,
                    onExpandedChange = { showAdvanced = it },
                ) {
                    AuthenticatorDropdownField(
                        label = "验证码类型",
                        value = otpTypeLabel(draft.otpType),
                        icon = Icons.Default.Category,
                        options = VaultOtpType.entries.map { it to otpTypeLabel(it) },
                        onSelected = { selected ->
                            draft = draft.copy(
                                otpType = selected,
                                digits = if (selected == VaultOtpType.STEAM) "5" else draft.digits.let { if (it == "5") "6" else it },
                                period = if (selected == VaultOtpType.STEAM) "30" else draft.period,
                            )
                        },
                    )
                    if (draft.otpType == VaultOtpType.HOTP) {
                        AuthenticatorNumberField(
                            value = draft.counter,
                            onValueChange = { draft = draft.copy(counter = it) },
                            label = "初始计数器",
                            icon = Icons.Default.Numbers,
                            supporting = "每次生成下一个 HOTP 后自动递增",
                        )
                    }
                    if (draft.otpType == VaultOtpType.MOTP) {
                        AuthenticatorNumberField(
                            value = draft.pin,
                            onValueChange = { draft = draft.copy(pin = it.take(4)) },
                            label = "PIN 码",
                            icon = Icons.Default.Pin,
                            supporting = "mOTP 使用 4 位数字 PIN",
                        )
                    }
                    if (draft.otpType != VaultOtpType.HOTP && draft.otpType != VaultOtpType.STEAM) {
                        AuthenticatorNumberField(
                            value = draft.period,
                            onValueChange = { draft = draft.copy(period = it) },
                            label = "周期（秒）",
                            icon = Icons.Default.Timer,
                            supporting = "通常为 30 秒",
                        )
                    }
                    AuthenticatorNumberField(
                        value = draft.digits,
                        onValueChange = { draft = draft.copy(digits = it.take(1)) },
                        label = "验证码位数",
                        icon = Icons.Default.Dialpad,
                        supporting = if (draft.otpType == VaultOtpType.STEAM) "Steam 固定使用 5 位字符" else "支持 5 到 8 位",
                        enabled = draft.otpType != VaultOtpType.STEAM,
                    )
                    AuthenticatorDropdownField(
                        label = "算法",
                        value = draft.algorithm.uppercase(),
                        icon = MonicaIcons.Field.security,
                        options = listOf("SHA1", "SHA256", "SHA512").map { it to it },
                        onSelected = { draft = draft.copy(algorithm = it) },
                    )
                }
            }
            item {
                AuthenticatorCollapsibleSection(
                    title = "关联选项",
                    icon = MonicaIcons.Action.link,
                    expanded = showAssociation,
                    onExpandedChange = { showAssociation = it },
                ) {
                    OutlinedTextField(
                        value = draft.link,
                        onValueChange = { draft = draft.copy(link = it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("关联链接") },
                        placeholder = { Text("https://example.com") },
                        leadingIcon = { Icon(Icons.Default.Language, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                    )
                    OutlinedTextField(
                        value = draft.associatedApp,
                        onValueChange = { draft = draft.copy(associatedApp = it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("关联应用标识") },
                        placeholder = { Text("com.example.app") },
                        leadingIcon = { Icon(Icons.Default.Apps, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                    )
                    boundPassword?.let { password ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(MonicaIcons.Navigation.passwords, contentDescription = null)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(password.title, fontWeight = FontWeight.Bold)
                                    Text(
                                        listOf(password.username, password.website).filter(String::isNotBlank).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = { showPasswordPicker = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(MonicaIcons.Action.link, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (boundPassword == null) "绑定密码" else "更改绑定密码")
                    }
                    if (draft.boundPasswordId != null) {
                        TextButton(
                            onClick = {
                                draft = draft.copy(boundPasswordId = null, link = "", associatedApp = "")
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(MonicaIcons.Action.linkOff, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("解除绑定", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
            if (draft.otpType == VaultOtpType.STEAM) {
                item {
                    AuthenticatorCollapsibleSection(
                        title = "Steam Guard 设备资料",
                        icon = MonicaIcons.Navigation.steam,
                        expanded = showSteamDetails,
                        onExpandedChange = { showSteamDetails = it },
                    ) {
                        Text(
                            "这些字段用于 Steam Guard 迁移与确认流程，全部随保险库加密保存。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        AuthenticatorSensitiveField(draft.steamDeviceId, { draft = draft.copy(steamDeviceId = it) }, "设备 ID")
                        AuthenticatorSensitiveField(draft.steamSerialNumber, { draft = draft.copy(steamSerialNumber = it) }, "序列号")
                        AuthenticatorSensitiveField(draft.steamRevocationCode, { draft = draft.copy(steamRevocationCode = it) }, "撤销码")
                        AuthenticatorSensitiveField(draft.steamSharedSecretBase64, { draft = draft.copy(steamSharedSecretBase64 = it) }, "共享密钥（Base64）")
                        AuthenticatorSensitiveField(draft.steamIdentitySecret, { draft = draft.copy(steamIdentitySecret = it) }, "身份密钥")
                        AuthenticatorSensitiveField(draft.steamFingerprint, { draft = draft.copy(steamFingerprint = it) }, "指纹")
                        AuthenticatorSensitiveField(draft.steamTokenGid, { draft = draft.copy(steamTokenGid = it) }, "Token GID")
                        AuthenticatorSensitiveField(draft.steamId, { draft = draft.copy(steamId = it) }, "Steam ID")
                        AuthenticatorSensitiveField(draft.steamAccessToken, { draft = draft.copy(steamAccessToken = it) }, "Access Token")
                        AuthenticatorSensitiveField(draft.steamRefreshToken, { draft = draft.copy(steamRefreshToken = it) }, "Refresh Token")
                        AuthenticatorSensitiveField(draft.steamLoginSecure, { draft = draft.copy(steamLoginSecure = it) }, "steamLoginSecure Cookie")
                        AuthenticatorSensitiveField(draft.steamSessionId, { draft = draft.copy(steamSessionId = it) }, "Session ID")
                    }
                }
            }
            if (saveValidation != null) {
                item {
                    Text(
                        saveValidation,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
            }
        }
    }

    if (showIconPicker) {
        AuthenticatorIconPickerDialog(
            currentType = draft.customIconType,
            currentValue = draft.customIconValue,
            otpType = draft.otpType,
            onSelect = { type, value ->
                draft = draft.copy(
                    customIconType = type,
                    customIconValue = value,
                    customIconUpdatedAt = System.currentTimeMillis(),
                )
                showIconPicker = false
            },
            onDismiss = { showIconPicker = false },
        )
    }
    if (showPasswordPicker) {
        AuthenticatorPasswordPickerDialog(
            entries = availablePasswords,
            selectedId = draft.boundPasswordId,
            onSelect = { selected ->
                draft = draft.copy(
                    boundPasswordId = selected.id,
                    link = selected.website,
                    associatedApp = selected.appPackageName,
                )
                showPasswordPicker = false
            },
            onDismiss = { showPasswordPicker = false },
        )
    }
    if (showImportUri) {
        AlertDialog(
            onDismissRequest = { showImportUri = false },
            title = { Text("导入验证器 URI") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("粘贴 otpauth:// URI，解析结果会填入当前编辑器，保存前仍可检查和修改。")
                    OutlinedTextField(
                        value = importUri,
                        onValueChange = { importUri = it; importError = null },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("otpauth URI") },
                        minLines = 3,
                        maxLines = 8,
                        isError = importError != null,
                        supportingText = importError?.let { message -> { Text(message) } },
                    )
                }
            },
            confirmButton = {
                Button(onClick = ::importFromUri, enabled = importUri.isNotBlank()) { Text("解析") }
            },
            dismissButton = { TextButton(onClick = { showImportUri = false }) { Text("取消") } },
        )
    }
}
