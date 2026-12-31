package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.components.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ApiKeyImportActions(provider: String, url: String, secret: String, isCurrent: () -> Boolean) {
    val launch = LocalApiKeyLauncher.current ?: return
    if (secret.isBlank() || !isCurrent()) return
    var selected by remember(provider, url, secret) { mutableStateOf<ApiKeyTarget?>(null) }
    val labels = ApiKeyTarget.entries.map { stringResource(Res.string.api_import_into, it.label) }
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val labelWidth = labels.maxOf { measurer.measure(it, style, maxLines = 1).size.width }
        val stacked = maxWidth < (with(LocalDensity.current) { labelWidth.toDp() } + 66.dp) * 2 + 4.dp
        MonicaEqualActionButtons(stacked, spacing = 4.dp, minButtonHeight = 60.dp) {
            ApiKeyTarget.entries.forEachIndexed { index, target ->
                ImportDestination(target, labels[index], stacked) {
                    if (isCurrent()) selected = target
                }
            }
        }
    }
    val target = selected ?: return
    key(target, provider, url, secret) {
        ApiImportDialog(target, provider, url, onDismiss = { selected = null }) { protocol, name, address, model ->
            if (!isCurrent() || selected != target) return@ApiImportDialog false
            val opened = try {
                launch(apiImportUri(target, protocol, name, address, model, secret))
            } catch (_: Exception) {
                // Desktop exceptions can include the entire URL, including the key.
                false
            }
            if (opened) selected = null
            opened
        }
    }
}

private val ApiKeyTarget.icon
    get() = if (this == ApiKeyTarget.CC_SWITCH) MonicaIcons.Settings.terminal else MonicaIcons.Navigation.generator

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ImportDestination(target: ApiKeyTarget, label: String, stacked: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val pressed by interactions.collectIsPressedAsState()
    val focused by interactions.collectIsFocusedAsState()
    val active = hovered || pressed || focused
    val first = target == ApiKeyTarget.CC_SWITCH
    val shape = when {
        stacked -> connectedRowShape(first, !first)
        first -> RoundedCornerShape(24.dp, 6.dp, 6.dp, 24.dp)
        else -> RoundedCornerShape(6.dp, 24.dp, 24.dp, 6.dp)
    }
    Surface(
        onClick = onClick,
        interactionSource = interactions,
        modifier = Modifier.testTag("api_import_${target.name}"),
        shape = shape,
        color = if (first) colors.primaryContainer else colors.tertiaryContainer,
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            MonicaMorphingMedallion(
                icon = target.icon, active = active, size = 36.dp, iconSize = 18.dp,
                idlePolygon = if (first) MaterialShapes.Cookie7Sided else MaterialShapes.Clover4Leaf,
                activePolygon = MaterialShapes.Circle,
                containerColor = if (first) colors.primary else colors.tertiary,
                contentColor = if (first) colors.onPrimary else colors.onTertiary,
                rotationDegrees = if (first) -8f else 12f,
            )
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ApiImportDialog(
    target: ApiKeyTarget, provider: String, url: String, onDismiss: () -> Unit,
    onImport: (ModelProtocol, String, String, String) -> Boolean,
) {
    var protocol by remember { mutableStateOf(suggestedProtocol(target, url, provider)) }
    var name by remember { mutableStateOf(provider) }
    var address by remember { mutableStateOf(suggestedApiBase(url, target, protocol)) }
    var model by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    val validAddress = remember(address) { validApiBase(address.trim()) }
    val ccSwitch = target == ApiKeyTarget.CC_SWITCH
    val options = remember(target) { ModelProtocol.entries.filter { !ccSwitch || it.ccApp != null } }
    val colors = MaterialTheme.colorScheme
    MonicaVerificationDialogShell(
        title = stringResource(Res.string.api_import_into, target.label),
        icon = target.icon,
        confirmLabel = stringResource(Res.string.import_data_button),
        cancelLabel = stringResource(Res.string.cancel),
        confirmIcon = MonicaIcons.Navigation.forward,
        destructive = false,
        hasError = failed,
        busy = false,
        canConfirm = validAddress && name.isNotBlank(),
        dialogTestTag = "api_import_dialog",
        actionTagPrefix = "api_import",
        maxDialogWidth = 568.dp,
        reduceAnimations = false,
        onConfirm = { failed = !onImport(protocol, name.trim(), address.trim(), model.trim()) },
        onDismiss = onDismiss,
    ) { _, _, _ ->
        Spacer(Modifier.height(18.dp))
        Text(stringResource(Res.string.px_protocol), style = MaterialTheme.typography.titleSmall, color = colors.primary)
        Spacer(Modifier.height(8.dp))
        ConnectedChoiceGroup(
            labels = options.map { if (ccSwitch) it.ccApp.orEmpty().replaceFirstChar(Char::uppercase) else it.label },
            selectedIndex = options.indexOf(protocol),
            itemModifier = { Modifier.testTag("api_protocol_${options[it].name}") },
            compact = !ccSwitch,
        ) { index ->
            val next = options[index]
            if (address == suggestedApiBase(url, target, protocol)) address = suggestedApiBase(url, target, next)
            protocol = next
        }
        Spacer(Modifier.height(16.dp))
        ConnectedFieldGroup(
            {
                ExpressiveFormField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(Res.string.migration_content_block_provider)) },
                    leadingIcon = { Icon(MonicaIcons.Settings.storage, null) })
            },
            {
                ExpressiveFormField(address, { address = it }, Modifier.fillMaxWidth().testTag("api_import_base"),
                    label = { Text(stringResource(Res.string.mdbx_pc_token_endpoint)) },
                    leadingIcon = { Icon(MonicaIcons.Action.link, null) },
                    isError = !validAddress && address.isNotBlank(), singleLine = true)
            },
            {
                ExpressiveFormField(model, { model = it }, Modifier.fillMaxWidth().testTag("api_import_model"),
                    singleLine = true, label = { Text(stringResource(Res.string.api_import_model)) },
                    leadingIcon = { Icon(MonicaIcons.Action.code, null) })
            },
        )
        if (!validAddress) {
            Text(stringResource(Res.string.api_import_url_error), Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = if (address.isBlank()) colors.onSurfaceVariant else colors.error)
        }
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(MonicaIcons.Settings.shield, null, Modifier.size(18.dp), tint = colors.primary)
            Text(stringResource(Res.string.api_import_disclosure, target.label),
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        if (failed) {
            Text(stringResource(Res.string.api_import_unavailable, target.label),
                Modifier.padding(top = 10.dp).testTag("api_import_error"), color = colors.error)
        }
    }
}
