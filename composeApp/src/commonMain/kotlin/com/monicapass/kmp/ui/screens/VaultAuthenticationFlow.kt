package com.monicapass.kmp.ui.screens

import com.monicapass.kmp.ui.recovery.RecoveryKeyVerificationScreen
import androidx.compose.runtime.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.navigation.rememberCurrentPageMotion
import com.monicapass.kmp.ui.platform.LocalAppResumed
import com.monicapass.kmp.ui.recovery.MasterPasswordResetScreen
import com.monicapass.kmp.ui.recovery.RecoveryVerificationScreen
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Recovery answers remain in composition only; leaving or backgrounding discards the flow. */
@Composable
fun VaultAuthenticationFlow(state: VaultAppState) {
    var recovering by remember { mutableStateOf(false) }
    var answers by remember { mutableStateOf<Pair<String, String?>?>(null) }
    val resumed = LocalAppResumed.current
    LaunchedEffect(resumed) { if (!resumed) { answers = null; recovering = false } }
    fun back() { answers = null; recovering = false; state.clearAccessError() }
    if (!resumed && recovering) return
    val route = if (answers != null) "reset" else if (recovering) "verify" else "login"
    val motion = rememberCurrentPageMotion(route, !state.reduceAnimations)
    when {
        answers != null -> MasterPasswordResetScreen(state, ::back, motion, answers)
        recovering && state.hasRecoveryKey -> RecoveryKeyVerificationScreen(state, ::back,
            onVerified = { answers = it to null }, modifier = motion)
        recovering && state.recoveryQuestions != null -> RecoveryVerificationScreen(state, ::back,
            onVerified = { first, second -> answers = first to second }, modifier = motion)
        else -> VaultAccessScreen(vaultExists = state.vaultExists, isBusy = state.isBusy, errorMessage = state.accessError,
            onInputChanged = state::clearAccessError, onUnlock = state::unlock,
            biometricAvailable = state.biometricAvailable && state.biometricEnabled, onBiometricUnlock = state::unlockWithBiometric,
            biometricLabel = if (state.usesWindowsHello) stringResource(Res.string.use_windows_hello) else null,
            autoBiometricPrompt = !state.usesWindowsHello,
            onCreateVault = state::createVault, onForgotPassword = if (state.hasRecoveryKey || state.recoveryQuestions != null) ({ state.clearAccessError(); recovering = true }) else null)
    }
}
