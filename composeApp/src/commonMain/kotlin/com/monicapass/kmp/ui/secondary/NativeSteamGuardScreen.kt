package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.rowMarker
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import com.monicapass.kmp.ui.desktop.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.steam.NativeSteamGuardView
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun NativeSteamGuardCard(state: VaultAppState, view: NativeSteamGuardView,
    onOpen: (() -> Unit)? = null, modifier: Modifier = Modifier, showProgress: Boolean = true) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalSensitiveClipboard.current
    val guard = state.nativeSteamGuard
    var copied by remember(view.id, view.code) { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(2000); copied = false } }
    val visible = !state.uiCustomizationPreferences.authenticatorCardHideCodeByDefault || guard.isRevealed(view.id)
    val interactions = remember { MutableInteractionSource() }
    val revealLabel = stringResource(Res.string.kmp_steam_guard_reveal)
    val copyLabel = stringResource(if (copied) Res.string.copied_to_clipboard else Res.string.copy)
    val copyCode = { scope.launch { copied = guard.copy(view.id, clipboard) }; Unit }
    val revealCode = { scope.launch { guard.reveal(view.id) }; Unit }
    val current = state.steamNativeSourceCurrent && view.code.isNotEmpty()
    val actions = buildList {
        if (onOpen != null) add(DesktopMenuAction(stringResource(Res.string.details), MonicaIcons.Navigation.steam,
            shortcut = DesktopMenuShortcut.OPEN, enabled = current, action = onOpen))
        add(DesktopMenuAction(stringResource(Res.string.copy), MonicaIcons.Action.copy,
            shortcut = DesktopMenuShortcut.COPY, enabled = current, action = copyCode))
        if (!visible) add(DesktopMenuAction(revealLabel, MonicaIcons.Action.visibility, enabled = current, action = revealCode))
    }
    DesktopItemContextMenu(actions) {
    val desktop = isDesktopUi
    val cardShape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(16.dp)
    Surface(modifier.fillMaxWidth().testTag("steam_native_guard_card_${view.id}")
        .clip(cardShape)
        .then(if (desktop) Modifier.rowMarker(interactions, onOpen != null) else Modifier)
        .then(if (onOpen == null) Modifier else Modifier.desktopItemClickable(desktopInteractionSource = interactions, onClick = onOpen)),
        shape = cardShape,
        border = if (desktop) desktopCardBorder() else null,
        color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(Modifier.size(36.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(view.title.take(1).uppercase(), style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimary)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(view.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(view.accountName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!visible) DesktopTooltip(revealLabel) { IconButton(onClick = revealCode, enabled = current,
                    modifier = Modifier.testTag("steam_native_guard_reveal")) {
                    Icon(MonicaIcons.Action.visibility, revealLabel)
                } }
                DesktopTooltip(copyLabel) { IconButton(onClick = copyCode, enabled = current,
                    modifier = Modifier.testTag("steam_native_guard_copy")) {
                    Icon(if (copied) MonicaIcons.Action.check else MonicaIcons.Action.copy, copyLabel)
                } }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // A pointer-resized pane can be much narrower than the window. Keep both
                // codes complete at the user's font scale instead of clipping the current code.
                val stacked = maxWidth < 340.dp * LocalDensity.current.fontScale
                val codeContent: @Composable (Modifier) -> Unit = { codeModifier ->
                    Text(if (view.code.isEmpty()) stringResource(Res.string.kmp_steam_guard_unavailable) else if (visible) formatSteamCode(view.code) else "•• •••",
                        modifier = codeModifier.testTag("steam_native_guard_code"), style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.tertiary, maxLines = 1)
                }
                val nextContent: @Composable () -> Unit = {
                    Column(horizontalAlignment = if (stacked) Alignment.Start else Alignment.End) {
                        Text(stringResource(Res.string.kmp_steam_guard_next), Modifier.testTag("steam_native_guard_next_label"), style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text(if (visible) formatSteamCode(view.nextCode) else "•• •••", Modifier.testTag("steam_native_guard_next"),
                            style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (stacked) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    codeContent(Modifier.fillMaxWidth()); nextContent()
                } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    codeContent(Modifier.weight(1f)); nextContent()
                }
            }
            if (showProgress) NativeSteamGuardProgress(state)
        }
    }
    }
}

@Composable
internal fun NativeSteamGuardProgress(state: VaultAppState, modifier: Modifier = Modifier) {
    val preferences = state.uiCustomizationPreferences
    val clock = rememberAuthenticatorClock(preferences.validatorSmoothProgress)
    AuthenticatorUnifiedProgress(clock, preferences, modifier.fillMaxWidth().testTag("steam_native_guard_progress"),
        timeOffsetSeconds = state.totpTimeOffsetSeconds)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun NativeSteamGuardDetail(state: VaultAppState, id: String, nowSeconds: Long, onBack: () -> Unit,
    modifier: Modifier = Modifier, showProgress: Boolean = true) {
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    val detailScroll = rememberScrollState()
    val view = state.nativeSteamGuard.visible(nowSeconds).singleOrNull { it.id == id }
    var completingIdentity by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id, state.steamNativeSourceCurrent, state.steamNativeSource?.key) {
        if (!state.steamNativeSourceCurrent) completingIdentity = false
    }
    val completedIdentity = state.steamCompletedNativeIdentityId == id && state.steamNativeSourceCurrent
    if (completingIdentity || completedIdentity) SteamAuthenticationDialog(item = null, mode = SteamAuthenticationMode.CREDENTIALS,
        nowSeconds = nowSeconds, state = state, nativeItemId = id, completeNativeIdentity = true,
        onDismiss = { state.cancelSteamAuthentication(); completingIdentity = false })
    Scaffold(
        modifier.testTag("steam_native_guard_detail"),
        containerColor = if (desktop) colors.surfaceContainerLowest else colors.surface,
        topBar = {
            Column(Modifier.fillMaxWidth()) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = if (desktop) colors.surfaceContainerLowest else colors.surface),
                    title = {
                        Text(
                            stringResource(Res.string.nav_steam),
                            style = if (desktop) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                            fontWeight = if (desktop) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("steam_native_guard_back")) {
                            Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                        }
                    },
                )
                if (desktop) HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.24f))
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
        Column(Modifier.fillMaxSize().verticalScroll(detailScroll).padding(horizontal = if (desktop) 24.dp else 16.dp, vertical = if (desktop) 20.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(Res.string.kmp_steam_guard_read_only), Modifier.widthIn(max = 840.dp).fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            if (view == null) {
                Text(stringResource(if (state.steamNativeSourceCurrent) Res.string.kmp_steam_guard_checking else Res.string.pc_steam_native_stale))
            } else {
                NativeSteamGuardCard(state, view, modifier = Modifier.widthIn(max = 840.dp), showProgress = showProgress)
                if (state.canCompleteNativeSteamIdentity(id)) Surface(
                    Modifier.widthIn(max = 840.dp).fillMaxWidth(),
                    shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(16.dp),
                    border = if (desktop) desktopCardBorder() else null,
                    color = colors.surfaceContainerLow,
                ) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(Res.string.steam_steamid_completion_title), style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold)
                        Text(stringResource(if (state.steamSession(id)?.identitySecret.isNullOrBlank())
                            Res.string.steam_steamid_completion_code_only_desc else Res.string.steam_steamid_completion_desc),
                            color = colors.onSurfaceVariant)
                        Button(
                            onClick = { completingIdentity = true },
                            enabled = !state.steamAuthBusy && !state.steamNetworkBusy,
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.fillMaxWidth().testTag("steam_native_complete_identity"),
                        ) {
                            Icon(MonicaIcons.Action.login, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(Res.string.steam_steamid_completion_login_button))
                        }
                    }
                }
                Surface(
                    Modifier.widthIn(max = 840.dp).fillMaxWidth(),
                    shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(16.dp),
                    border = if (desktop) desktopCardBorder() else null,
                    color = colors.surfaceContainerLow,
                ) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(Res.string.account_name), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        Text(view.accountName, style = MaterialTheme.typography.bodyLarge)
                        HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.28f))
                        Text(stringResource(Res.string.steam_id_label), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        Text(view.steamId.ifBlank { stringResource(Res.string.steam_no_confirmation_missing_steamid) }, fontFamily = FontFamily.Monospace)
                        HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.28f))
                        Text(stringResource(Res.string.import_type_steam_device_id_label), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        Text(view.deviceId, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
        if (desktop) DesktopContentScrollbar(detailScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}
