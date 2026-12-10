package com.monicapass.kmp.ui.settings

import com.monicapass.kmp.ui.AdaptiveModalPanel

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultBillingAddressData
import com.monicapass.kmp.domain.VaultCommonAccountTemplate
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private val templateTypes = listOf("EMAIL", "ACCOUNT", "PHONE", "PASSWORD", "NAME")

@Composable
private fun templateTypeLabel(type: String) = stringResource(when(type) {
    "EMAIL" -> Res.string.common_account_type_email
    "PHONE" -> Res.string.common_account_type_phone
    "PASSWORD" -> Res.string.common_account_type_password
    "NAME" -> Res.string.common_account_type_name
    else -> Res.string.common_account_type_account
})

/** Original type/content templates; all values live in the encrypted snapshot. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CommonAccountTemplatesScreen(state: VaultAppState, onBack: () -> Unit, modifier: Modifier = Modifier) {
    var filter by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<VaultCommonAccountTemplate?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var showAddress by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<VaultCommonAccountTemplate?>(null) }
    val templates = state.commonAccountTemplates.filter { filter == null || it.type == filter }
    val listState = rememberLazyListState()
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    Scaffold(
        modifier = modifier,
        containerColor = if (desktop) colors.surface else colors.surfaceContainerLowest,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            if (desktop) {
                DesktopSettingsDetailTopBar(
                    title = stringResource(Res.string.common_account_templates_title),
                    busy = false,
                    onBack = onBack,
                    showBack = true,
                )
            } else {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surfaceContainerLowest),
                    title = {
                        Text(
                            stringResource(Res.string.common_account_templates_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Medium,
                        )
                    },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back)) } },
                )
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { editing = null; showEditor = true },
                shape = if (desktop) RoundedCornerShape(18.dp) else FloatingActionButtonDefaults.extendedFabShape,
                icon = { Icon(MonicaIcons.Action.add, null) },
                text = { Text(stringResource(Res.string.common_account_template_add)) },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            state = listState,
            modifier = Modifier.then(if (desktop) Modifier.widthIn(max = 760.dp) else Modifier).fillMaxSize(),
            contentPadding = PaddingValues(if (desktop) 24.dp else 16.dp, 12.dp, if (desktop) 24.dp else 16.dp, 104.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item("address") {
                SettingsSectionCard(stringResource(Res.string.common_account_billing_address_title), stringResource(Res.string.common_account_billing_address_desc)) {
                    Text(state.commonBillingAddress?.let { listOf(it.fullName,it.streetAddress,it.apartment,it.city,it.stateProvince,it.postalCode,it.country,it.phone,it.email).filter(String::isNotBlank).joinToString("\n") } ?: stringResource(Res.string.billing_address_empty))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { showAddress = true }, shapes = ButtonDefaults.shapes()) {
                            Text(stringResource(Res.string.edit))
                        }
                        if (state.commonBillingAddress != null) {
                            TextButton(
                                onClick = { state.saveCommonBillingAddress(null) },
                                colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                            ) { Text(stringResource(Res.string.delete)) }
                        }
                    }
                }
            }
            item("filters") {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(filter == null, { filter = null }, shape = androidx.compose.foundation.shape.CircleShape, label = { Text(stringResource(Res.string.filter_all)) })
                    templateTypes.forEach { type -> FilterChip(filter == type, { filter = type }, shape = androidx.compose.foundation.shape.CircleShape, label = { Text(templateTypeLabel(type)) }) }
                }
            }
            item("count") { Text(stringResource(Res.string.common_account_templates_count,templates.size), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
            if (state.commonAccountTemplates.isEmpty()) item("empty") {
                SecondarySettingsEmpty(
                    text = stringResource(Res.string.common_account_templates_empty_title),
                    subtitle = stringResource(Res.string.common_account_templates_empty_desc),
                    icon = MonicaIcons.Field.account,
                    action = {
                        Button(onClick = { editing = null; showEditor = true }, shapes = ButtonDefaults.shapes()) {
                            Text(stringResource(Res.string.common_account_template_add))
                        }
                    },
                )
            } else if (templates.isEmpty()) item("no-results") {
                SecondarySettingsEmpty(text = stringResource(Res.string.no_results), icon = MonicaIcons.Action.search)
            }
            items(templates,key = { it.id }) { template ->
                var reveal by remember(template.id) { mutableStateOf(false) }
                Card(
                    onClick = { editing = template; showEditor = true },
                    shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(20.dp),
                    border = if (desktop) desktopCardBorder() else null,
                    colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerLow),
                ) {
                    Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(templateTypeLabel(template.type),Modifier.weight(1f),style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = colors.primary)
                            DesktopTooltip(stringResource(Res.string.edit)) {
                                IconButton(onClick = { editing = template; showEditor = true }) { Icon(MonicaIcons.Action.edit,stringResource(Res.string.edit)) }
                            }
                            DesktopTooltip(stringResource(Res.string.delete)) {
                                IconButton(onClick = { deleting = template }) { Icon(MonicaIcons.Action.delete,stringResource(Res.string.delete), tint = colors.error) }
                            }
                        }
                        Text(if (template.type == "PASSWORD" && !reveal) "••••••••••••" else template.content)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (template.type == "PASSWORD") TextButton(onClick = { reveal = !reveal }) { Text(stringResource(if (reveal) Res.string.hide_password else Res.string.show_password)) }
                            TextButton(onClick = { scope.launch { clipboard.copySensitive(template.content) } }) { Text(stringResource(Res.string.copy)) }
                        }
                    }
                }
            }
        }
        if (desktop) {
            DesktopListScrollbar(
                state = listState,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            )
        }
        }
    }
    if (showEditor) {
        var type by remember(editing?.id) { mutableStateOf(editing?.type ?: "ACCOUNT") }
        var content by remember(editing?.id) { mutableStateOf(editing?.content.orEmpty()) }
        AdaptiveModalPanel(onDismissRequest = { showEditor = false },containerColor = MaterialTheme.colorScheme.surfaceContainerLow,shape = RoundedCornerShape(topStart = 28.dp,topEnd = 28.dp)) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp,vertical = 8.dp),verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(stringResource(if (editing == null) Res.string.common_account_template_add else Res.string.common_account_template_edit),style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(Res.string.common_account_templates_create_hint),style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Text(stringResource(Res.string.common_account_template_type),style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    templateTypes.forEach { option -> FilterChip(type == option,{type=option},label={Text(templateTypeLabel(option))}) }
                }
                OutlinedTextField(content,{content=it},Modifier.fillMaxWidth(),shape = RoundedCornerShape(16.dp),label={Text(stringResource(Res.string.common_account_template_content))},minLines=3,maxLines=6)
                SettingsSectionCard(stringResource(Res.string.common_account_template_preview)) { Text(templateTypeLabel(type), style = MaterialTheme.typography.labelMedium, color = colors.primary); Text(content.ifBlank { "—" }) }
                Button(onClick={state.saveCommonAccountTemplate(VaultCommonAccountTemplate(editing?.id ?: state.createItemId(),type,content));showEditor=false},enabled=content.isNotBlank(),shapes = ButtonDefaults.shapes(),modifier=Modifier.fillMaxWidth()) {Text(stringResource(Res.string.save))}
                TextButton(onClick={showEditor=false},modifier=Modifier.fillMaxWidth()){Text(stringResource(Res.string.cancel))}
            }
        }
    }
    deleting?.let { target ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            shape = DesktopExpressive.dialog,
            containerColor = if (desktop) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.common_account_template_delete_title)) },
            text = { Text(stringResource(Res.string.common_account_template_delete_message)) },
            confirmButton = {
                Button(
                    onClick = { state.deleteCommonAccountTemplate(target.id); deleting = null },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                ) { Text(stringResource(Res.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
    if(showAddress) CommonBillingAddressEditor(state.commonBillingAddress ?: VaultBillingAddressData(),{showAddress=false}) { state.saveCommonBillingAddress(it);showAddress=false }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CommonBillingAddressEditor(initial:VaultBillingAddressData,onDismiss:()->Unit,onSave:(VaultBillingAddressData)->Unit) {
    var draft by remember(initial){mutableStateOf(initial)}
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = { Text(stringResource(Res.string.billing_address)) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                @Composable fun field(label:String,value:String,change:(String)->Unit){
                    OutlinedTextField(value,change,Modifier.fillMaxWidth(),shape = RoundedCornerShape(16.dp),label={Text(label)},singleLine=true)
                }
                field(stringResource(Res.string.common_account_type_name),draft.fullName){draft=draft.copy(fullName=it)}
                field(stringResource(Res.string.migration_settings_company),draft.company){draft=draft.copy(company=it)}
                field(stringResource(Res.string.migration_settings_street),draft.streetAddress){draft=draft.copy(streetAddress=it)}
                field(stringResource(Res.string.migration_settings_apartment),draft.apartment){draft=draft.copy(apartment=it)}
                field(stringResource(Res.string.migration_settings_city),draft.city){draft=draft.copy(city=it)}
                field(stringResource(Res.string.migration_settings_region),draft.stateProvince){draft=draft.copy(stateProvince=it)}
                field(stringResource(Res.string.migration_settings_postcode),draft.postalCode){draft=draft.copy(postalCode=it)}
                field(stringResource(Res.string.migration_settings_country),draft.country){draft=draft.copy(country=it)}
                field(stringResource(Res.string.common_account_type_phone),draft.phone){draft=draft.copy(phone=it)}
                field(stringResource(Res.string.common_account_type_email),draft.email){draft=draft.copy(email=it)}
            }
        },
        confirmButton = {
            Button(onClick = { onSave(draft) }, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(Res.string.save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}
