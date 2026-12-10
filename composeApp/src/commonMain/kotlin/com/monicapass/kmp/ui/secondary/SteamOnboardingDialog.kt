package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.steam.SteamEnrollmentStage
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Android login/verification dialog geometry; only bounded desktop width differs. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SteamOnboardingDialog(state: VaultAppState, mode: SteamAuthenticationMode, resume: Boolean = false, onDismiss: () -> Unit) {
    DisposableEffect(state) { onDispose { state.cancelSteamAuthentication() } }
    val active = state.isUnlocked && state.steamForeground
    LaunchedEffect(active) { if (!active) onDismiss() }
    if (!active) return
    var selectedId by remember { mutableStateOf(if (resume) state.steamEnrollments.firstOrNull()?.id else null) }
    var previousIds by remember { mutableStateOf(state.steamEnrollments.map { it.id }.toSet()) }
    LaunchedEffect(state.steamEnrollments.map { it.id }) {
        state.steamEnrollments.firstOrNull { it.id !in previousIds }?.let { selectedId = it.id }
        previousIds = state.steamEnrollments.map { it.id }.toSet()
    }
    val unsaved = state.steamEnrollmentUnsaved
    val pending = unsaved?.value ?: state.steamEnrollments.firstOrNull { it.id == selectedId }
    val session = state.steamNewAccountSession.takeIf { pending == null }
    if (pending == null && session == null && state.steamAuthMessage == null) {
        SteamAuthenticationDialog(null, mode, 0L, state, onDismiss)
        return
    }
    var password by remember(pending?.id, session) { mutableStateOf("") }
    var code by remember(pending?.id, pending?.stage) { mutableStateOf("") }
    var exportReview by remember { mutableStateOf(false) }
    val stage = pending?.stage
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val fieldShape = RoundedCornerShape(14.dp)
    AlertDialog(onDismissRequest = onDismiss, modifier = Modifier.widthIn(max = 560.dp).testTag("steam_enrollment_dialog"),
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = { Text(stringResource(Res.string.pc_steam_enroll_title), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold) },
        text = {
            SteamDialogBody(Modifier.fillMaxWidth(), maxHeight = 520.dp, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (resume && state.steamEnrollments.size > 1) state.steamEnrollments.forEach { record ->
                    FilterChip(selected = pending?.id == record.id, enabled = !state.steamAuthBusy && unsaved == null,
                        onClick = { selectedId = record.id; exportReview = false }, label = { Text(record.session.accountName) })
                }
                val account = pending?.session ?: session
                account?.let {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = if (desktop) com.monicapass.kmp.ui.desktop.desktopCardBorder() else null,
                    ) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(it.accountName, style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                            Text(it.steamId, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Text(stringResource(when {
                    unsaved != null -> Res.string.pc_steam_enroll_unsaved
                    exportReview -> Res.string.pc_steam_enroll_export_warning
                    stage == SteamEnrollmentStage.AWAITING_CODE -> Res.string.pc_steam_enroll_saved
                    stage == SteamEnrollmentStage.CONFIRMED -> Res.string.pc_steam_enroll_local_save
                    stage == SteamEnrollmentStage.REJECTED -> Res.string.pc_steam_enroll_rejected
                    stage != null -> Res.string.pc_steam_enroll_unknown
                    session != null -> Res.string.pc_steam_enroll_review
                    else -> Res.string.pc_steam_enroll_complete
                }))
                if (pending?.resultCode != null) Text(stringResource(Res.string.pc_steam_enroll_status, pending.resultCode))
                if (state.steamAuthError != null) Text(stringResource(Res.string.pc_steam_failed), color = MaterialTheme.colorScheme.error)
                if (stage == SteamEnrollmentStage.AWAITING_CODE && !exportReview && unsaved == null) {
                    Text(stringResource(if (pending.confirmationType == 3) Res.string.pc_steam_enroll_email else Res.string.pc_steam_enroll_sms))
                    if (pending.hint.isNotBlank()) Text(pending.hint, style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(code, { code = it }, enabled = !state.steamAuthBusy, singleLine = true, shape = fieldShape,
                        label = { Text(stringResource(Res.string.steam_code_label)) }, modifier = Modifier.fillMaxWidth().testTag("steam_enrollment_code"))
                }
                if (unsaved != null || exportReview || session != null || stage in setOf(SteamEnrollmentStage.AWAITING_CODE, SteamEnrollmentStage.CONFIRMED)) {
                    OutlinedTextField(password, { password = it }, enabled = !state.steamAuthBusy, singleLine = true, shape = fieldShape,
                        visualTransformation = PasswordVisualTransformation(), label = { Text(stringResource(Res.string.master_password)) },
                        modifier = Modifier.fillMaxWidth().testTag("steam_enrollment_password"))
                }
                if (pending?.payload?.isNotBlank() == true && !exportReview && unsaved == null) OutlinedButton(enabled = !state.steamAuthBusy,
                    shapes = ButtonDefaults.shapes(),
                    onClick = { exportReview = true; password = "" }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(Res.string.pc_steam_enroll_export))
                }
                if (stage == SteamEnrollmentStage.REJECTED) TextButton(enabled = !state.steamAuthBusy,
                    onClick = { state.dismissRejectedSteamEnrollment(requireNotNull(pending)) }) { Text(stringResource(Res.string.pc_steam_enroll_dismiss)) }
                if (state.steamAuthBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            val allowed = unsaved != null || exportReview || session != null || stage in setOf(SteamEnrollmentStage.AWAITING_CODE, SteamEnrollmentStage.CONFIRMED)
            if (allowed) Button(
                modifier = Modifier.testTag("steam_enrollment_submit"),
                shapes = ButtonDefaults.shapes(),
                enabled = !state.steamAuthBusy && password.isNotBlank() && (unsaved != null || exportReview || stage != SteamEnrollmentStage.AWAITING_CODE || code.isNotBlank()),
                onClick = {
                    val secret = password; password = ""
                    when {
                        unsaved != null -> state.retrySteamEnrollmentSave(unsaved, secret)
                        exportReview && pending != null -> { state.exportSteamEnrollmentRecovery(pending, secret); exportReview = false }
                        pending != null -> { state.finalizeSteamAuthenticator(pending, code, secret); code = "" }
                        session != null -> state.requestSteamAuthenticator(session, secret)
                    }
                },
            ) { Text(stringResource(when {
                unsaved != null -> Res.string.save
                exportReview -> Res.string.pc_steam_enroll_export
                stage == SteamEnrollmentStage.AWAITING_CODE -> Res.string.pc_steam_enroll_activate
                stage == SteamEnrollmentStage.CONFIRMED -> Res.string.save
                else -> Res.string.pc_steam_enroll_request
            })) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } })
}
