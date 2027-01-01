package com.monicapass.kmp.platform.globalfill

import com.monicapass.kmp.presentation.VaultSearchQuery
import com.monicapass.kmp.presentation.unifiedVaultTitleSortKey
import com.monicapass.kmp.presentation.vaultTitleNeedsTransliteration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import com.monicapass.kmp.ui.components.rowAction
import com.monicapass.kmp.ui.providers.NativeSearchField
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.PointerIcon
import com.monicapass.kmp.platform.DesktopFillPlacement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.GlobalFillShortcut
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

enum class GlobalFillField { LOGIN, USERNAME, PASSWORD, OTP }
enum class GlobalFillMessage { NONE, NO_TARGET, UNSUPPORTED, STALE_TARGET, SESSION_REVOKED, PARTIAL, FAILED, TIMEOUT,
    SHORTCUT_INVALID, SHORTCUT_CONFLICT, SHORTCUT_UNAVAILABLE, SHORTCUT_SAVE_FAILED }

/** Only names and capability flags reach the popup. Credential values are resolved after a selection. */
data class GlobalFillAccount(val id: String, val title: String, val website: String,
    val hasUsername: Boolean, val hasPassword: Boolean, val hasOtp: Boolean, val sourceName: String = "Monica")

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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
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
    matchingIds: ((String, Map<String, String>) -> Set<String>)? = null,
    requestedField: GlobalFillField? = null,
    autoType: (@Composable () -> Unit)? = null,
) {
    val currentDrag by rememberUpdatedState(onDrag)
    var query by remember { mutableStateOf("") }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var allowKeyboard by remember(selectedId, targetName, unlocked, supportsKeyboard) { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var shortcutDraft by remember(currentShortcut) { mutableStateOf(currentShortcut) }
    var shortcutInvalid by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    LaunchedEffect(unlocked) { if (!unlocked) { selectedId = null; query = ""; allowKeyboard = false } }
    val titles = remember(unlocked, accounts) {
        if (unlocked) accounts.asSequence().map { it.title }.filter(::vaultTitleNeedsTransliteration).toSet() else emptySet()
    }
    var keys by remember(titles) { mutableStateOf(emptyMap<String, String>()) }
    LaunchedEffect(titles) {
        if (titles.isNotEmpty()) keys = withContext(Dispatchers.Default) {
            titles.associateWith { ensureActive(); unifiedVaultTitleSortKey(it) }
        }
    }
    val fieldLabel = when (requestedField) {
        GlobalFillField.LOGIN -> Res.string.global_fill_login
        GlobalFillField.USERNAME -> Res.string.global_fill_username
        GlobalFillField.PASSWORD -> Res.string.global_fill_password
        GlobalFillField.OTP -> Res.string.global_fill_otp
        null -> null
    }
    val visible = remember(unlocked, accounts, query, keys, matchingIds, requestedField) {
        val matches = when {
            !unlocked -> emptyList()
            query.isBlank() -> accounts
            matchingIds != null -> {
                val ids = matchingIds(query, keys)
                accounts.filter { it.id in ids }
            }
            else -> {
                val search = VaultSearchQuery(query)
                accounts.filter { search.matches(it.title, it.sourceName, it.website, emptyList(), keys[it.title]) }
            }
        }
        if (requestedField == null) matches else matches.filter { account ->
            when (requestedField) {
                GlobalFillField.LOGIN -> account.hasUsername && account.hasPassword
                GlobalFillField.USERNAME -> account.hasUsername
                GlobalFillField.PASSWORD -> account.hasPassword
                GlobalFillField.OTP -> account.hasOtp
            }
        }
    }
    val selected = visible.firstOrNull { it.id == selectedId }
    LaunchedEffect(selectedId, selected, visible) {
        if (selected == null) selectedId = null
        else {
            val index = visible.indexOf(selected)
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == index && it.offset >= 0 &&
                    it.offset + it.size <= listState.layoutInfo.viewportEndOffset }) listState.scrollToItem(index)
        }
    }
    fun search(value: String) {
        query = value.take(256)
        selectedId = null
        allowKeyboard = false
        listState.requestScrollToItem(0)
    }
    val canFocused = unlocked && targetName != null && (supportsFocusedValue || (supportsKeyboard && allowKeyboard))
    val colors = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale
    Surface(
        modifier.fillMaxSize().testTag("global_fill_picker").onPreviewKeyEvent {
            if (it.key == Key.Escape && it.type == KeyEventType.KeyDown) { onDismiss(); true } else false
        },
        shape = DesktopExpressive.dialog,
        color = colors.surfaceContainerHigh,
        tonalElevation = 0.dp,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
        // Keep the list virtualized with a finite viewport while allowing the surrounding
        // consent/actions to scroll when the monitor or increased text scale limits height.
        val accountListHeight = (maxHeight - if (selected != null) 520.dp else 240.dp).coerceAtLeast(120.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    modifier = Modifier.size(32.dp),
                    shape = MaterialShapes.Cookie9Sided.toShape(),
                    color = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(MonicaIcons.Field.security, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
                Text(
                    stringResource(fieldLabel ?: Res.string.global_fill_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                        .testTag("global_fill_drag_handle").then(if (placement == DesktopFillPlacement.FLOATING) Modifier
                            .pointerHoverIcon(PointerIcon.Hand).pointerInput(placement) {
                                detectDragGestures { change, amount -> change.consume(); currentDrag(amount) }
                            } else Modifier),
                )
                val floating = placement == DesktopFillPlacement.FLOATING
                val placementAction = stringResource(if (floating) Res.string.global_fill_fixed else Res.string.global_fill_floating)
                TooltipBox(positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                    tooltip = { PlainTooltip { Text(placementAction) } }, state = rememberTooltipState()) {
                    IconToggleButton(checked = floating,
                        onCheckedChange = { onPlacementChange(if (it) DesktopFillPlacement.FLOATING else DesktopFillPlacement.FIXED) },
                        colors = IconButtonDefaults.iconToggleButtonColors(
                            checkedContainerColor = colors.secondaryContainer,
                            checkedContentColor = colors.onSecondaryContainer),
                        modifier = Modifier.testTag("global_fill_placement_toggle")) {
                        Icon(Icons.Outlined.PictureInPictureAlt, placementAction)
                    }
                }
                DesktopTooltip(stringResource(Res.string.settings)) {
                    IconButton(onClick = { settings = !settings }, modifier = Modifier.testTag("global_fill_settings")) {
                        Icon(Icons.Outlined.Settings, stringResource(Res.string.settings))
                    }
                }
                DesktopTooltip(stringResource(Res.string.global_fill_close)) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, stringResource(Res.string.global_fill_close)) }
                }
            }
            if (settings) {
                OutlinedTextField(
                    shortcutDraft,
                    { shortcutDraft = it.take(80); shortcutInvalid = false },
                    label = { Text(stringResource(Res.string.global_fill_shortcut)) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().testTag("global_fill_shortcut_input"),
                    enabled = !shortcutBusy,
                )
                Text(stringResource(Res.string.global_fill_shortcut_hint), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                if (shortcutInvalid) Text(stringResource(Res.string.global_fill_shortcut_invalid), color = colors.error, style = MaterialTheme.typography.bodySmall)
                Button(
                    onClick = {
                        val validated = GlobalFillShortcut.parse(shortcutDraft)
                        shortcutInvalid = validated == null
                        if (validated != null) onShortcut(validated.canonicalLabel)
                    },
                    enabled = !shortcutBusy,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("global_fill_shortcut_apply"),
                ) { Text(stringResource(Res.string.global_fill_apply)) }
            }
            if (message != GlobalFillMessage.NONE) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.errorContainer.copy(alpha = 0.72f),
                    contentColor = colors.onErrorContainer,
                ) {
                    Text(
                        globalFillMessageText(message),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp).testTag("global_fill_status"),
                    )
                }
            }
            if (!settings && !unlocked) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = colors.surfaceContainerLow,
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(Res.string.global_fill_locked), style = MaterialTheme.typography.bodyMedium)
                        Button(
                            onClick = onUnlock,
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.testTag("global_fill_unlock"),
                        ) { Text(stringResource(Res.string.global_fill_unlock)) }
                    }
                }
            } else if (!settings) {
                Text(
                    if (targetName == null) stringResource(Res.string.global_fill_no_target)
                    else stringResource(Res.string.global_fill_target, targetName.take(64)),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                if (requestedField == null) autoType?.invoke()
                // BoxWithConstraints composes this field during layout. Request focus only once it exists.
                val searchFocus = remember { FocusRequester() }
                LaunchedEffect(searchFocus) { searchFocus.requestFocus() }
                NativeSearchField(
                    value = query,
                    onValueChange = ::search,
                    placeholder = stringResource(Res.string.global_fill_search),
                    tag = "global_fill_search",
                    focusRequester = searchFocus,
                    modifier = Modifier
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown || visible.isEmpty()) return@onPreviewKeyEvent false
                            val index = visible.indexOfFirst { it.id == selectedId }
                            val next = when (event.key) {
                                Key.DirectionDown -> (index + 1).coerceAtMost(visible.lastIndex)
                                Key.DirectionUp -> if (index < 0) visible.lastIndex else (index - 1).coerceAtLeast(0)
                                else -> return@onPreviewKeyEvent false
                            }
                            selectedId = visible[next].id
                            true
                        },
                )
                Box(Modifier.height(accountListHeight).fillMaxWidth()) {
                    if (visible.isEmpty()) Text(stringResource(Res.string.no_results),
                        modifier = Modifier.align(Alignment.Center).testTag("global_fill_empty"), color = colors.onSurfaceVariant)
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().testTag("global_fill_accounts"),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(visible, key = { it.id }) { account ->
                            val isSelected = selectedId == account.id
                            Surface(
                                Modifier.fillMaxWidth().testTag("global_fill_account_${account.id}").semantics { this.selected = isSelected }.rowAction { selectedId = account.id },
                                shape = RoundedCornerShape(if (isSelected) 18.dp else 14.dp),
                                color = if (isSelected) colors.secondaryContainer else colors.surfaceContainerLow,
                            ) {
                                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(account.title.ifBlank { stringResource(Res.string.global_fill_unnamed) },
                                            modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (isSelected) colors.onSecondaryContainer else colors.onSurface,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(account.sourceName, Modifier.widthIn(max = 120.dp), style = MaterialTheme.typography.labelMedium,
                                            color = colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (account.website.isNotBlank()) {
                                        Text(
                                            account.website,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (isSelected) colors.onSecondaryContainer.copy(alpha = 0.78f) else colors.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
                if (selected != null) {
                    if (requestedField == null) {
                        Text(stringResource(Res.string.global_fill_choose_field), style = MaterialTheme.typography.labelLarge, color = colors.primary)
                    }
                    if (supportsKeyboard) Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(allowKeyboard, { allowKeyboard = it }, Modifier.testTag("global_fill_allow_keyboard"))
                        Text(stringResource(Res.string.global_fill_keyboard_permission), style = MaterialTheme.typography.bodySmall)
                    }
                    if (requestedField != null && fieldLabel != null) {
                        val login = requestedField == GlobalFillField.LOGIN
                        Button(onClick = { onFill(selected.id, requestedField, !login && allowKeyboard) },
                            enabled = if (login) targetName != null && supportsLogin else canFocused,
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.fillMaxWidth().testTag("global_fill_requested")) {
                            Text(stringResource(fieldLabel))
                        }
                    } else {
                        Button(
                            onClick = { onFill(selected.id, GlobalFillField.LOGIN, false) },
                            enabled = targetName != null && supportsLogin && selected.hasUsername && selected.hasPassword,
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.fillMaxWidth().testTag("global_fill_login"),
                        ) { Text(stringResource(Res.string.global_fill_login)) }
                        if (fontScale > 1.25f) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(
                                    onClick = { onFill(selected.id, GlobalFillField.USERNAME, allowKeyboard) },
                                    enabled = canFocused && selected.hasUsername,
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier.fillMaxWidth().testTag("global_fill_username"),
                                ) { Text(stringResource(Res.string.global_fill_username)) }
                                FilledTonalButton(
                                    onClick = { onFill(selected.id, GlobalFillField.PASSWORD, allowKeyboard) },
                                    enabled = canFocused && selected.hasPassword,
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier.fillMaxWidth().testTag("global_fill_password"),
                                ) { Text(stringResource(Res.string.global_fill_password)) }
                            }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(
                                    onClick = { onFill(selected.id, GlobalFillField.USERNAME, allowKeyboard) },
                                    enabled = canFocused && selected.hasUsername,
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier.weight(1f).testTag("global_fill_username"),
                                ) { Text(stringResource(Res.string.global_fill_username), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                FilledTonalButton(
                                    onClick = { onFill(selected.id, GlobalFillField.PASSWORD, allowKeyboard) },
                                    enabled = canFocused && selected.hasPassword,
                                    shapes = ButtonDefaults.shapes(),
                                    modifier = Modifier.weight(1f).testTag("global_fill_password"),
                                ) { Text(stringResource(Res.string.global_fill_password), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                        }
                        FilledTonalButton(
                            onClick = { onFill(selected.id, GlobalFillField.OTP, allowKeyboard) },
                            enabled = canFocused && selected.hasOtp,
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.fillMaxWidth().testTag("global_fill_otp"),
                        ) { Text(stringResource(Res.string.global_fill_otp)) }
                    }
                }
                Text(stringResource(Res.string.global_fill_no_submit), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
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
