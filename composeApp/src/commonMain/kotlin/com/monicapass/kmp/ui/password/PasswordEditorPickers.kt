package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.ReferenceModalBottomSheet
import androidx.compose.foundation.clickable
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PasswordCommonAccountPicker(
    templates: List<VaultCommonAccountTemplate>, billing: VaultBillingAddressData?,
    onSelect: (VaultCommonAccountTemplate) -> Unit, onBillingAddress: (VaultBillingAddressData) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = true }) {
        Icon(MonicaIcons.Field.account, null)
        Text(stringResource(Res.string.common_account_templates_title), Modifier.padding(start = 8.dp))
    }
    if (open) ReferenceModalBottomSheet(onDismissRequest = { open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp)) {
            Text(stringResource(Res.string.common_account_templates_title), style = MaterialTheme.typography.titleLarge)
            templates.forEach { template -> ListItem(
                headlineContent = { Text(stringResource(when (template.type) {
                    "EMAIL" -> Res.string.email
                    "PHONE" -> Res.string.phone
                    "PASSWORD" -> Res.string.password
                    else -> Res.string.username
                })) },
                supportingContent = { Text(if (template.type == "PASSWORD") "••••••••" else template.content) },
                modifier = Modifier.clickable { onSelect(template); open = false },
            ) }
            if (billing != null) TextButton(onClick = { onBillingAddress(billing); open = false }) {
                Text(stringResource(Res.string.common_account_billing_use_saved))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PasswordSsoReferencePicker(referenceId: String?, entries: List<VaultEntry>, onSelect: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val selected = entries.firstOrNull { it.id == referenceId && !it.isDeleted }
    TextButton(onClick = { open = true }) {
        Icon(MonicaIcons.Action.link, null)
        Text(selected?.title ?: stringResource(Res.string.sso_provider_label), Modifier.padding(start = 8.dp))
    }
    if (referenceId != null) TextButton(onClick = { onSelect(null) }) { Text(stringResource(Res.string.migration_password_unlink)) }
    if (open) ReferenceModalBottomSheet(onDismissRequest = { open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text(stringResource(Res.string.sso_provider_label), Modifier.padding(24.dp), style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 24.dp), label = { Text(stringResource(Res.string.search)) })
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
            items(entries.filter { !it.isDeleted && !it.isSsoLogin() && (query.isBlank() || it.title.contains(query, true) || it.username.contains(query, true)) }, key = VaultEntry::id) { entry ->
                ListItem(headlineContent = { Text(entry.title) }, supportingContent = { Text(entry.username) },
                    trailingContent = { if (entry.id == referenceId) Icon(MonicaIcons.Action.check, null) },
                    modifier = Modifier.clickable { onSelect(entry.id); open = false })
            }
        }
    }
}
