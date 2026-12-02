package com.monicapass.kmp.platform.globalfill

import com.monicapass.kmp.ui.components.rowAction
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.PointerIcon
import com.monicapass.kmp.platform.DesktopFillPlacement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.GlobalFillShortcut
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

enum class GlobalFillField { LOGIN, USERNAME, PASSWORD, OTP }
enum class GlobalFillMessage { NONE, NO_TARGET, UNSUPPORTED, STALE_TARGET, SESSION_REVOKED, PARTIAL, FAILED, TIMEOUT,
    SHORTCUT_INVALID, SHORTCUT_CONFLICT, SHORTCUT_UNAVAILABLE, SHORTCUT_SAVE_FAILED }

/** Only names and capability flags reach the popup. Credential values are resolved after a selection. */
data class GlobalFillAccount(val id: String, val title: String, val website: String,
    val hasUsername: Boolean, val hasPassword: Boolean, val hasOtp: Boolean)

fun globalFillAccounts(entries: List<VaultEntry>, secureItems: List<VaultSecureItem>): List<GlobalFillAccount> {
    val bound = secureItems.asSequence().filter { !it.isDeleted && it.itemType == VaultSecureItemType.AUTHENTICATOR }
        .mapNotNull { it.authenticator?.boundPasswordId }.toSet()
    return entries.asSequence().filter { !it.isDeleted && !it.isArchived && it.loginType == VaultEntry.LOGIN_TYPE_PASSWORD }
        .distinctBy { it.id }.map {
            GlobalFillAccount(it.id, it.title.take(160), it.allWebsites.firstOrNull().orEmpty().take(160),
                it.username.isNotEmpty(), it.password.isNotEmpty(), (it.hasAuthenticator && it.authenticatorKey.isNotBlank()) || it.id in bound)
        }.toList()
}

/** Time-based OTP only: HOTP would require its own confirmed counter transaction. */
fun globalFillOtpData(entry: VaultEntry, secureItems: List<VaultSecureItem>): VaultAuthenticatorData? {
    val candidates = mutableListOf<VaultAuthenticatorData>()
    if (entry.hasAuthenticator && entry.authenticatorKey.isNotBlank()) {
        val value = entry.authenticatorKey.trim()
        val data = if (value.startsWith("otpauth://", ignoreCase = true)) runCatching {
            (parseQrImport(value, { "global-fill" }, 0) as? QrImportPreview.Authenticator)?.item?.authenticator
        }.getOrNull() else VaultAuthenticatorData(value)
        if (data == null) return null
        candidates += data
    }
    secureItems.filter { !it.isDeleted && it.itemType == VaultSecureItemType.AUTHENTICATOR }
        .mapNotNull { it.authenticator }.filter { it.boundPasswordId == entry.id }.forEach(candidates::add)
    return candidates.distinct().singleOrNull()?.takeIf { it.otpType != VaultOtpType.HOTP }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalFillPicker(
    unlocked: Boolean,
    accounts: List<GlobalFillAccount>,
    targetName: String?,
    supportsFocusedValue: Boolean,
    supportsKeyboard: Boolean,
    supportsLogin: Boolean,
    currentShortcut: String,
    message: GlobalFillMessage = GlobalFillMessage.NONE,
    shortcutBusy: Boolean = false,
    onFill: (accountId: String, field: GlobalFillField, allowKeyboard: Boolean) -> Unit,
    onUnlock: () -> Unit,
    onShortcut: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    placement: DesktopFillPlacement = DesktopFillPlacement.FIXED,
    onPlacementChange: (DesktopFillPlacement) -> Unit = {},
    onDrag: (Offset) -> Unit = {},
) {
    val currentDrag by rememberUpdatedState(onDrag)
    var query by remember { mutableStateOf("") }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var allowKeyboard by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var shortcutDraft by remember(currentShortcut) { mutableStateOf(currentShortcut) }
    var shortcutInvalid by remember { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    LaunchedEffect(unlocked, settings) { if (unlocked && !settings) runCatching { searchFocus.requestFocus() } }
    LaunchedEffect(unlocked) { if (!unlocked) { selectedId = null; query = ""; allowKeyboard = false } }
    LaunchedEffect(accounts.map { it.id }) { if (accounts.none { it.id == selectedId }) selectedId = null }
    val visible = if (!unlocked) emptyList() else accounts.filter {
        query.isBlank() || it.title.contains(query, true) || it.website.contains(query, true)
    }
    val selected = if (unlocked) accounts.firstOrNull { it.id == selectedId } else null
    val canFocused = unlocked && targetName != null && (supportsFocusedValue || (supportsKeyboard && allowKeyboard))
    Surface(modifier.fillMaxSize().testTag("global_fill_picker").onPreviewKeyEvent {
        if (it.key == Key.Escape && it.type == KeyEventType.KeyDown) { onDismiss(); true } else false
    }, shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 6.dp) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
        // Keep the list virtualized with a finite viewport while allowing the surrounding
        // consent/actions to scroll when the monitor or increased text scale limits height.
        val accountListHeight = (maxHeight - if (selected != null) 520.dp else 240.dp).coerceAtLeast(120.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.global_fill_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f)
                    .testTag("global_fill_drag_handle").then(if (placement == DesktopFillPlacement.FLOATING) Modifier
                        .pointerHoverIcon(PointerIcon.Hand).pointerInput(placement) {
                            detectDragGestures { change, amount -> change.consume(); currentDrag(amount) }
                        } else Modifier))
                val floating = placement == DesktopFillPlacement.FLOATING
                val placementAction = stringResource(if (floating) Res.string.global_fill_fixed else Res.string.global_fill_floating)
                TooltipBox(positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                    tooltip = { PlainTooltip { Text(placementAction) } }, state = rememberTooltipState()) {
                    IconToggleButton(checked = floating,
                        onCheckedChange = { onPlacementChange(if (it) DesktopFillPlacement.FLOATING else DesktopFillPlacement.FIXED) },
                        colors = IconButtonDefaults.iconToggleButtonColors(
                            checkedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            checkedContentColor = MaterialTheme.colorScheme.onSecondaryContainer),
                        modifier = Modifier.testTag("global_fill_placement_toggle")) {
                        Icon(Icons.Outlined.PictureInPictureAlt, placementAction)
                    }
                }
                IconButton(onClick = { settings = !settings }, modifier = Modifier.testTag("global_fill_settings")) {
                    Icon(Icons.Outlined.Settings, stringResource(Res.string.settings))
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, stringResource(Res.string.global_fill_close)) }
            }
            if (settings) {
                OutlinedTextField(shortcutDraft, { shortcutDraft = it.take(80); shortcutInvalid = false },
                    label = { Text(stringResource(Res.string.global_fill_shortcut)) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("global_fill_shortcut_input"), enabled = !shortcutBusy)
                Text(stringResource(Res.string.global_fill_shortcut_hint), style = MaterialTheme.typography.bodySmall)
                if (shortcutInvalid) Text(stringResource(Res.string.global_fill_shortcut_invalid), color = MaterialTheme.colorScheme.error)
                Button(onClick = {
                    val validated = GlobalFillShortcut.parse(shortcutDraft)
                    shortcutInvalid = validated == null
                    if (validated != null) onShortcut(validated.canonicalLabel)
                }, enabled = !shortcutBusy, modifier = Modifier.testTag("global_fill_shortcut_apply")) { Text(stringResource(Res.string.global_fill_apply)) }
            }
            if (message != GlobalFillMessage.NONE) Text(globalFillMessageText(message), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("global_fill_status"))
            if (!settings && !unlocked) {
                Text(stringResource(Res.string.global_fill_locked))
                Button(onClick = onUnlock, modifier = Modifier.testTag("global_fill_unlock")) { Text(stringResource(Res.string.global_fill_unlock)) }
            } else if (!settings) {
                Text(if (targetName == null) stringResource(Res.string.global_fill_no_target) else
                    stringResource(Res.string.global_fill_target, targetName.take(64)), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(query, { query = it.take(256) }, label = { Text(stringResource(Res.string.global_fill_search)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth().focusRequester(searchFocus).testTag("global_fill_search"))
                LazyColumn(Modifier.height(accountListHeight).fillMaxWidth().testTag("global_fill_accounts"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(visible, key = { it.id }) { account ->
                        Surface(Modifier.fillMaxWidth().testTag("global_fill_account_${account.id}").rowAction { selectedId = account.id },
                            shape = MaterialTheme.shapes.medium,
                            color = if (selectedId == account.id) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Column(Modifier.padding(12.dp)) {
                                Text(account.title.ifBlank { stringResource(Res.string.global_fill_unnamed) }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (account.website.isNotBlank()) Text(account.website, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                if (selected != null) {
                    Text(stringResource(Res.string.global_fill_choose_field), style = MaterialTheme.typography.labelLarge)
                    if (supportsKeyboard) Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(allowKeyboard, { allowKeyboard = it }, Modifier.testTag("global_fill_allow_keyboard"))
                        Text(stringResource(Res.string.global_fill_keyboard_permission), style = MaterialTheme.typography.bodySmall)
                    }
                    Button(onClick = { onFill(selected.id, GlobalFillField.LOGIN, false) },
                        enabled = targetName != null && supportsLogin && selected.hasUsername && selected.hasPassword,
                        modifier = Modifier.fillMaxWidth().testTag("global_fill_login")) { Text(stringResource(Res.string.global_fill_login)) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { onFill(selected.id, GlobalFillField.USERNAME, allowKeyboard) },
                            enabled = canFocused && selected.hasUsername, modifier = Modifier.weight(1f).testTag("global_fill_username")) { Text(stringResource(Res.string.global_fill_username)) }
                        OutlinedButton(onClick = { onFill(selected.id, GlobalFillField.PASSWORD, allowKeyboard) },
                            enabled = canFocused && selected.hasPassword, modifier = Modifier.weight(1f).testTag("global_fill_password")) { Text(stringResource(Res.string.global_fill_password)) }
                    }
                    OutlinedButton(onClick = { onFill(selected.id, GlobalFillField.OTP, allowKeyboard) }, enabled = canFocused && selected.hasOtp,
                        modifier = Modifier.fillMaxWidth().testTag("global_fill_otp")) { Text(stringResource(Res.string.global_fill_otp)) }
                }
                Text(stringResource(Res.string.global_fill_no_submit), style = MaterialTheme.typography.bodySmall)
            }
        }
        }
    }
}

@Composable
fun globalFillMessageText(message: GlobalFillMessage): String = stringResource(when (message) {
    GlobalFillMessage.NONE -> Res.string.global_fill_title
    GlobalFillMessage.NO_TARGET -> Res.string.global_fill_no_target
    GlobalFillMessage.UNSUPPORTED -> Res.string.global_fill_unsupported
    GlobalFillMessage.STALE_TARGET -> Res.string.global_fill_stale
    GlobalFillMessage.SESSION_REVOKED -> Res.string.global_fill_locked
    GlobalFillMessage.PARTIAL -> Res.string.global_fill_partial
    GlobalFillMessage.FAILED -> Res.string.global_fill_failed
    GlobalFillMessage.TIMEOUT -> Res.string.global_fill_timeout
    GlobalFillMessage.SHORTCUT_INVALID -> Res.string.global_fill_shortcut_invalid
    GlobalFillMessage.SHORTCUT_CONFLICT -> Res.string.global_fill_shortcut_conflict
    GlobalFillMessage.SHORTCUT_UNAVAILABLE -> Res.string.global_fill_shortcut_unavailable
    GlobalFillMessage.SHORTCUT_SAVE_FAILED -> Res.string.global_fill_shortcut_save_failed
})
