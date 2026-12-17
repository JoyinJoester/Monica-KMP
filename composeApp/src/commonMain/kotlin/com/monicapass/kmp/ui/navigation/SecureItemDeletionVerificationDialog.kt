package com.monicapass.kmp.ui.navigation

import androidx.compose.runtime.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.components.MonicaPasswordVerificationDialog
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SecureItemDeletionVerificationDialog(state: VaultAppState, ids: Set<String>) {
    var password by remember(ids) { mutableStateOf("") }
    var errorTrigger by remember(ids) { mutableIntStateOf(0) }
    val biometricReason = stringResource(Res.string.biometric_login_subtitle)
    val unnamed = stringResource(Res.string.global_fill_unnamed)
    val isPasswordDeletion = state.pendingPasswordEntryDeletion != null
    val singleEntry = remember(ids, isPasswordDeletion, state.entries, state.secureItems) {
        if (ids.size != 1) null
        else if (isPasswordDeletion) state.entries.firstOrNull { it.id in ids }?.let { it.title to it.username }
        else state.secureItems.firstOrNull { it.id in ids }?.let { it.title to it.notes }
    }
    val targetTitle = when {
        singleEntry != null -> singleEntry.first.ifBlank { unnamed }
        ids.size > 1 -> stringResource(Res.string.selected_items, ids.size)
        else -> null
    }
    val targetMeta = singleEntry?.second?.takeIf { it.isNotBlank() && it.length <= 64 }
    val errorMessage = state.operationError
    LaunchedEffect(errorMessage) {
        if (!errorMessage.isNullOrBlank()) errorTrigger++
    }
    val biometricEnabled = state.biometricEnabled && state.biometricAvailable
    val biometricLabel = if (biometricEnabled) {
        stringResource(if (state.usesWindowsHello) Res.string.windows_hello_title else Res.string.biometric_title)
    } else null

    MonicaPasswordVerificationDialog(
        title = stringResource(Res.string.biometric_login_subtitle),
        password = password,
        onPasswordChange = {
            password = it
            if (state.operationError != null) state.clearOperationError()
        },
        passwordLabel = stringResource(Res.string.master_password),
        confirmLabel = stringResource(Res.string.delete),
        cancelLabel = stringResource(Res.string.cancel),
        onConfirm = { state.confirmSecureItemsDeletion(password) },
        onDismiss = {
            if (state.operationError != null) state.clearOperationError()
            state.dismissSecureItemsDeletion()
        },
        targetTitle = targetTitle,
        targetMeta = targetMeta,
        icon = MonicaIcons.Field.security,
        confirmIcon = MonicaIcons.Action.delete,
        destructive = true,
        busy = state.deletionVerificationBusy,
        errorMessage = errorMessage,
        errorTrigger = errorTrigger,
        biometricLabel = biometricLabel,
        onBiometricClick = if (biometricEnabled) {
            {
                if (state.operationError != null) state.clearOperationError()
                state.confirmSecureItemsDeletion("", true, biometricReason)
            }
        } else null,
        reduceAnimations = state.reduceAnimations,
    )
}
