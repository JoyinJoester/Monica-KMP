package com.monicapass.kmp.passkey

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.focusable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.screens.MasterPasswordInput
import com.monicapass.kmp.ui.screens.VaultPasswordEnterPolicy
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Reusable real Compose content; the browser/platform host supplies the window and theme. */
@Composable
internal fun CredentialConfirmation(controller: CredentialConfirmationController, onDismiss: () -> Unit, onOpenMain: (() -> Unit)? = null) {
    val view by controller.view.collectAsState()
    DisposableEffect(controller) { onDispose { controller.close() } }
    LaunchedEffect(controller) {
        controller.start()
        while (isActive) { controller.refreshValidity(); delay(250) }
    }
    key(controller) {
        CredentialConfirmationContent(view, controller::confirmAccount, controller::confirmCreation, controller::verifyPassword,
            onCancel = { controller.cancel(); onDismiss() }, onDismiss = onDismiss, onOpenMain = onOpenMain)
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun CredentialConfirmationContent(
    view: CredentialConfirmationViewState,
    onChoose: (String) -> Unit,
    onCreate: () -> Unit,
    onVerify: (String) -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    onOpenMain: (() -> Unit)? = null,
    forPasswordFill: Boolean = false,
    passwordAction: String? = null,
) {
    var query by remember { mutableStateOf(TextFieldValue()) }
    var selected by remember(view.candidates) { mutableStateOf<String?>(null) }
    var password by remember(view.phase) { mutableStateOf(TextFieldValue()) }
    var visible by remember(view.phase) { mutableStateOf(false) }
    val passwordPolicy = remember(view.phase) { VaultPasswordEnterPolicy() }
    val queryPolicy = remember { VaultPasswordEnterPolicy() }
    val searchFocus = remember { FocusRequester() }
    val passwordFocus = remember { FocusRequester() }
    val actionFocus = remember { FocusRequester() }
    val rootFocus = remember { FocusRequester() }
    var initialFocusReady by remember(view.phase) { mutableStateOf(false) }
    val initialFocusTarget = Modifier.onGloballyPositioned { initialFocusReady = true }
    val listState = rememberLazyListState()
    val searchLabel = stringResource(Res.string.search)
    fun visibleCandidates() = view.candidates.filter { query.text.isBlank() || it.account.contains(query.text, true) || it.displayName.contains(query.text, true) || it.sourceName?.contains(query.text, true) == true }
    val filtered = visibleCandidates()
    val selectedVisible = filtered.any { it.id == selected }
    val canVerify = view.phase == CredentialConfirmationPhase.VERIFY && password.text.isNotEmpty() && password.composition == null
    fun clearPassword() { password = TextFieldValue(); visible = false }
    fun verify() {
        if (view.phase == CredentialConfirmationPhase.VERIFY && password.text.isNotEmpty() && password.composition == null) {
            val submitted = password.text; clearPassword(); onVerify(submitted)
        }
    }
    fun chooseSelected() {
        view.candidates.singleOrNull { it.id == selected }?.takeIf {
            query.text.isBlank() || it.account.contains(query.text, true) || it.displayName.contains(query.text, true) || it.sourceName?.contains(query.text, true) == true
        }?.let { onChoose(it.id) }
    }
    fun cancel() { clearPassword(); onCancel() }
    DisposableEffect(view.phase) { onDispose { clearPassword() } }
    LaunchedEffect(view.phase, initialFocusReady) {
        // BoxWithConstraints subcomposes the fields during layout. Request focus only once
        // the phase's actual target has been placed, rather than after an assumed frame.
        if (!initialFocusReady) return@LaunchedEffect
        when (view.phase) {
            CredentialConfirmationPhase.CHOOSE -> searchFocus.requestFocus()
            CredentialConfirmationPhase.VERIFY -> passwordFocus.requestFocus()
            CredentialConfirmationPhase.CREATE -> actionFocus.requestFocus()
            else -> rootFocus.requestFocus()
        }
    }
    LaunchedEffect(filtered.map { it.id }) {
        if (visibleCandidates().none { it.id == selected }) selected = null
    }
    LaunchedEffect(selected, filtered.map { it.id }) {
        if (filtered.isNotEmpty()) listState.scrollToItem(filtered.indexOfFirst { it.id == selected }.coerceAtLeast(0))
    }
    val active = view.phase in setOf(CredentialConfirmationPhase.LOADING, CredentialConfirmationPhase.CREATE,
        CredentialConfirmationPhase.CHOOSE, CredentialConfirmationPhase.VERIFY, CredentialConfirmationPhase.PROCESSING)
    val title = stringResource(when (view.phase) {
        CredentialConfirmationPhase.VERIFY, CredentialConfirmationPhase.PROCESSING -> Res.string.credential_request_verify_title
        CredentialConfirmationPhase.SUCCESS -> if (view.kind == PasskeyOperationKind.CREATE) Res.string.credential_request_saved else Res.string.credential_request_sent
        CredentialConfirmationPhase.CANCELLED -> Res.string.credential_request_cancelled
        CredentialConfirmationPhase.LOCKED -> Res.string.credential_request_locked
        CredentialConfirmationPhase.EXPIRED -> Res.string.credential_request_expired
        CredentialConfirmationPhase.BLOCKED -> Res.string.credential_request_blocked
        CredentialConfirmationPhase.FAILED -> Res.string.credential_request_failed
        else -> if (forPasswordFill) Res.string.autofill_auth_title else if (view.kind == PasskeyOperationKind.CREATE) Res.string.credential_request_create_title else Res.string.credential_request_use_title
    })
    Surface(Modifier.fillMaxSize().testTag("credential_confirmation").focusRequester(rootFocus)
        .onGloballyPositioned {
            if (view.phase !in setOf(CredentialConfirmationPhase.CHOOSE, CredentialConfirmationPhase.CREATE, CredentialConfirmationPhase.VERIFY)) initialFocusReady = true
        }.onPreviewKeyEvent { event ->
        when {
            event.key == Key.Escape && event.type == KeyEventType.KeyDown -> { if (active) cancel() else onDismiss(); true }
            view.phase == CredentialConfirmationPhase.CHOOSE && event.isCtrlPressed && event.key == Key.F && event.type == KeyEventType.KeyDown -> { searchFocus.requestFocus(); true }
            view.phase == CredentialConfirmationPhase.CHOOSE && event.type == KeyEventType.KeyDown && event.key in setOf(Key.DirectionDown, Key.DirectionUp) &&
                !event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed && !event.isShiftPressed && query.composition == null && visibleCandidates().isNotEmpty() -> {
                val currentCandidates = visibleCandidates()
                val current = currentCandidates.indexOfFirst { it.id == selected }
                val next = if (event.key == Key.DirectionDown) (current + 1).coerceAtMost(currentCandidates.lastIndex) else (if (current < 0) currentCandidates.lastIndex else current - 1).coerceAtLeast(0)
                selected = currentCandidates[next].id; true
            }
            view.phase == CredentialConfirmationPhase.CHOOSE && event.key == Key.Enter && visibleCandidates().any { it.id == selected } -> when (event.type) {
                KeyEventType.KeyDown -> queryPolicy.keyDown(query)
                KeyEventType.KeyUp -> queryPolicy.keyUp(query, ::chooseSelected)
                else -> false
            }
            else -> false
        }
    }.focusable(), shape = RoundedCornerShape(32.dp), color = MaterialTheme.colorScheme.surface) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val compact = maxHeight < 520.dp * maxOf(1f, LocalDensity.current.fontScale)
            Column(Modifier.widthIn(max = 680.dp).fillMaxSize().align(Alignment.TopCenter)
                .then(if (compact) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                        Icon(if (view.phase == CredentialConfirmationPhase.SUCCESS) MonicaIcons.Action.check else if (forPasswordFill) MonicaIcons.Navigation.passwords else MonicaIcons.Navigation.passkey,
                            null, Modifier.padding(16.dp).size(28.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    Text(if (active && view.site != null && passwordAction != null) passwordAction else title, Modifier.weight(1f).testTag("credential_title").semantics { heading() },
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                }
                view.site?.let { site ->
                    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(Res.string.credential_request_site), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            SelectionContainer { Text(site.origin, Modifier.testTag("credential_site"), fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold) }
                            if (site.origin.substringAfter("://").substringBefore(':') != site.rpId)
                                Text(stringResource(Res.string.credential_request_domain, site.rpId), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().then(if (compact) Modifier else Modifier.weight(1f)), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    when (view.phase) {
                        CredentialConfirmationPhase.CHOOSE -> {
                            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().focusRequester(searchFocus).then(initialFocusTarget).testTag("credential_search").semantics { contentDescription = searchLabel },
                                singleLine = true, placeholder = { Text(stringResource(Res.string.search)) }, shape = RoundedCornerShape(28.dp),
                                leadingIcon = { Icon(MonicaIcons.Action.search, null) })
                            if (filtered.isEmpty()) Text(stringResource(if (view.candidates.isEmpty()) Res.string.credential_request_no_accounts else Res.string.credential_request_no_search_results),
                                Modifier.testTag("credential_empty"), style = MaterialTheme.typography.titleMedium)
                            else LazyColumn(Modifier.fillMaxWidth().then(if (compact) Modifier.heightIn(min = 160.dp, max = 400.dp) else Modifier.weight(1f)), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(filtered, key = { it.id }) { candidate ->
                                    Surface(color = if (selected == candidate.id) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                                        shape = RoundedCornerShape(20.dp)) {
                                        Row(Modifier.fillMaxWidth().testTag("credential_account_${candidate.id}")
                                            .selectable(selected == candidate.id, role = Role.RadioButton, onClick = { selected = candidate.id }).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                            RadioButton(selected == candidate.id, onClick = null)
                                            Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Text(candidate.displayName.ifBlank { candidate.account }, style = MaterialTheme.typography.titleMedium)
                                                Text(candidate.account, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                if (forPasswordFill) Text(candidate.sourceName ?: stringResource(Res.string.providers_search_local), style = MaterialTheme.typography.labelMedium)
                                            }
                                        }
                                    }
                                }
                            }
                            if (isDesktopUi) Text(stringResource(Res.string.credential_request_shortcuts), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        CredentialConfirmationPhase.CREATE, CredentialConfirmationPhase.VERIFY -> {
                            Column(Modifier.fillMaxWidth().then(if (compact) Modifier else Modifier.verticalScroll(rememberScrollState())), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                view.account?.let { account ->
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(stringResource(Res.string.credential_request_account), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(account.displayName.ifBlank { account.account }, style = MaterialTheme.typography.titleLarge)
                                        Text(account.account, style = MaterialTheme.typography.bodyLarge)
                                        if (forPasswordFill) Text(account.sourceName ?: stringResource(Res.string.providers_search_local), style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                                Text(stringResource(if (passwordAction != null) Res.string.verify_master_password_desc else if (forPasswordFill) Res.string.autofill_fill_verify_identity_desc else if (view.phase == CredentialConfirmationPhase.CREATE) Res.string.credential_request_create_body else Res.string.credential_request_verify_body), style = MaterialTheme.typography.bodyMedium)
                                if (view.phase == CredentialConfirmationPhase.VERIFY) {
                                    MasterPasswordInput(password, { value, _ -> password = value }, stringResource(Res.string.enter_master_password), true,
                                        visible, { visible = !visible }, ::verify, passwordPolicy, Modifier.focusRequester(passwordFocus).then(initialFocusTarget).testTag("credential_password"))
                                    if (view.passwordRejected) Text(stringResource(Res.string.password_incorrect), Modifier.testTag("credential_password_error"), color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                        else -> {
                            if (view.phase in setOf(CredentialConfirmationPhase.LOADING, CredentialConfirmationPhase.PROCESSING)) CircularProgressIndicator(Modifier.size(32.dp))
                            Text(stringResource(when (view.phase) {
                                CredentialConfirmationPhase.LOADING -> Res.string.credential_request_loading
                                CredentialConfirmationPhase.PROCESSING -> Res.string.credential_request_verifying
                                CredentialConfirmationPhase.SUCCESS -> Res.string.credential_request_success_body
                                CredentialConfirmationPhase.LOCKED -> Res.string.credential_request_locked_body
                                CredentialConfirmationPhase.EXPIRED -> Res.string.credential_request_expired_body
                                CredentialConfirmationPhase.BLOCKED -> Res.string.credential_request_blocked_body
                                CredentialConfirmationPhase.FAILED -> Res.string.credential_request_failed_body
                                else -> Res.string.credential_request_cancelled_body
                            }), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (active) OutlinedButton(::cancel, Modifier.testTag("credential_cancel")) { Text(stringResource(Res.string.cancel)) }
                    when (view.phase) {
                        CredentialConfirmationPhase.CREATE -> Button(onCreate, Modifier.focusRequester(actionFocus).then(initialFocusTarget).testTag("credential_continue")) { Text(stringResource(Res.string.credential_request_continue)) }
                        CredentialConfirmationPhase.CHOOSE -> Button(::chooseSelected, Modifier.testTag("credential_continue"), enabled = selectedVisible) { Text(stringResource(Res.string.credential_request_continue)) }
                        CredentialConfirmationPhase.VERIFY -> Button(::verify, Modifier.testTag("credential_verify"), enabled = canVerify) { Text(passwordAction ?: stringResource(Res.string.verify_identity)) }
                        CredentialConfirmationPhase.LOCKED -> {
                            if (onOpenMain != null) OutlinedButton(onOpenMain, Modifier.testTag("credential_open_main")) { Text(stringResource(Res.string.credential_request_open_main)) }
                            Button(onDismiss, Modifier.testTag("credential_close")) { Text(stringResource(Res.string.close)) }
                        }
                        CredentialConfirmationPhase.LOADING, CredentialConfirmationPhase.PROCESSING -> Unit
                        else -> Button(onDismiss, Modifier.testTag("credential_close")) { Text(stringResource(Res.string.close)) }
                    }
                }
            }
        }
    }
}
