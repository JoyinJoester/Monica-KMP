package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.AdaptiveModalPanel

import com.monicapass.kmp.ui.components.rowAction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultCommonAccountTemplate
import com.monicapass.kmp.domain.VaultBillingAddressData
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun PasswordIconPicker(
    iconType: String, value: String?, canFetchFavicon: Boolean, onFetchFavicon: () -> Unit,
    onDismiss: () -> Unit, onSelect: (String, String?) -> Unit,
) = com.monicapass.kmp.ui.icons.EntryIconPicker(iconType, value, allowEmoji = true,
    onDismiss = onDismiss, onSelect = onSelect, onFetchFavicon = onFetchFavicon.takeIf { canFetchFavicon })

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PasswordCommonAccountPicker(
    templates: List<VaultCommonAccountTemplate>, billing: VaultBillingAddressData?,
    onSelect: (VaultCommonAccountTemplate) -> Unit, onBillingAddress: (VaultBillingAddressData) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val colors = MaterialTheme.colorScheme
    if (desktop) {
        OutlinedButton(
            onClick = { open = true },
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
        ) {
            Icon(MonicaIcons.Field.account, null, Modifier.size(18.dp))
            Text(stringResource(Res.string.common_account_templates_title), Modifier.padding(start = 8.dp))
        }
    } else {
        TextButton(onClick = { open = true }) {
            Icon(MonicaIcons.Field.account, null)
            Text(stringResource(Res.string.common_account_templates_title), Modifier.padding(start = 8.dp))
        }
    }
    if (open) AdaptiveModalPanel(onDismissRequest = { open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(Res.string.common_account_templates_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = if (desktop) androidx.compose.ui.text.font.FontWeight.Bold else null,
            )
            templates.forEach { template ->
                val typeLabel = stringResource(when (template.type) {
                    "EMAIL" -> Res.string.email
                    "PHONE" -> Res.string.phone
                    "PASSWORD" -> Res.string.password
                    else -> Res.string.username
                })
                val valueLabel = if (template.type == "PASSWORD") "••••••••" else template.content
                if (desktop) {
                    Surface(
                        onClick = { onSelect(template); open = false },
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                        color = colors.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(typeLabel, style = MaterialTheme.typography.labelMedium, color = colors.primary)
                            Text(valueLabel, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                } else {
                    ListItem(
                        headlineContent = { Text(typeLabel) },
                        supportingContent = { Text(valueLabel) },
                        modifier = Modifier.rowAction { onSelect(template); open = false },
                    )
                }
            }
            if (billing != null) {
                if (desktop) {
                    FilledTonalButton(onClick = { onBillingAddress(billing); open = false }, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(Res.string.common_account_billing_use_saved))
                    }
                } else {
                    TextButton(onClick = { onBillingAddress(billing); open = false }) {
                        Text(stringResource(Res.string.common_account_billing_use_saved))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PasswordSsoReferencePicker(referenceId: String?, entries: List<VaultEntry>, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val selected = entries.firstOrNull { it.id == referenceId && !it.isDeleted }
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val colors = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (desktop) {
            FilledTonalButton(onClick = { open = true }, shapes = ButtonDefaults.shapes()) {
                Icon(MonicaIcons.Action.link, null, Modifier.size(18.dp))
                Text(selected?.title ?: stringResource(Res.string.sso_provider_label), Modifier.padding(start = 8.dp))
            }
        } else {
            TextButton(onClick = { open = true }) {
                Icon(MonicaIcons.Action.link, null)
                Text(selected?.title ?: stringResource(Res.string.sso_provider_label), Modifier.padding(start = 8.dp))
            }
        }
        if (referenceId != null) TextButton(onClick = { onSelect(null) }) { Text(stringResource(Res.string.migration_password_unlink)) }
    }
    if (open) AdaptiveModalPanel(onDismissRequest = { open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text(
            stringResource(Res.string.sso_provider_label),
            Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = if (desktop) androidx.compose.ui.text.font.FontWeight.Bold else null,
        )
        OutlinedTextField(
            query,
            { query = it },
            Modifier.fillMaxWidth().padding(horizontal = 24.dp),
            shape = if (desktop) com.monicapass.kmp.ui.desktop.DesktopExpressive.field else OutlinedTextFieldDefaults.shape,
            singleLine = true,
            label = { Text(stringResource(Res.string.search)) },
        )
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = 420.dp),
            contentPadding = PaddingValues(horizontal = if (desktop) 24.dp else 0.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (desktop) 6.dp else 0.dp),
        ) {
            items(entries.filter { !it.isDeleted && !it.isSsoLogin() && (query.isBlank() || it.title.contains(query, true) || it.username.contains(query, true)) }, key = VaultEntry::id) { entry ->
                if (desktop) {
                    val isSelected = entry.id == referenceId
                    Surface(
                        onClick = { onSelect(entry.id); open = false },
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                        color = if (isSelected) colors.secondaryContainer else colors.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(entry.title, style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                                if (entry.username.isNotBlank()) Text(entry.username, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                            if (isSelected) Icon(MonicaIcons.Action.check, null, tint = colors.onSecondaryContainer)
                        }
                    }
                } else {
                    ListItem(headlineContent = { Text(entry.title) }, supportingContent = { Text(entry.username) },
                        trailingContent = { if (entry.id == referenceId) Icon(MonicaIcons.Action.check, null) },
                        modifier = Modifier.rowAction { onSelect(entry.id); open = false })
                }
            }
        }
    }
}
