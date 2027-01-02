package com.monicapass.kmp.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.monicapass.kmp.ui.components.MonicaPasswordVerificationDialog
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun BiometricPasswordDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    biometricTitle: String? = null,
) {
    var password by remember { mutableStateOf("") }
    MonicaPasswordVerificationDialog(
        title = biometricTitle ?: stringResource(Res.string.local_settings_biometric_enable_title),
        password = password,
        onPasswordChange = { password = it },
        passwordLabel = stringResource(Res.string.master_password),
        confirmLabel = stringResource(Res.string.continue_action),
        cancelLabel = stringResource(Res.string.cancel),
        onConfirm = { onConfirm(password) },
        onDismiss = onDismiss,
        icon = MonicaIcons.Field.biometric,
        destructive = false,
    )
}
