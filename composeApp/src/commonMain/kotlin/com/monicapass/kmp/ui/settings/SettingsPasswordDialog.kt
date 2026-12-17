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
internal fun PasswordActionDialog(
    action: PasswordAction,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    biometricTitle: String? = null,
) {
    var password by remember(action) { mutableStateOf("") }
    val title = when (action) {
        PasswordAction.IMPORT_MONICA_MIGRATION -> stringResource(Res.string.local_settings_monica_import)
        PasswordAction.ENABLE_BIOMETRIC -> biometricTitle ?: stringResource(Res.string.local_settings_biometric_enable_title)
        PasswordAction.EXPORT_ANDROID_V2, PasswordAction.EXPORT_ANDROID_V1 -> stringResource(Res.string.android_backup_export)
    }
    val icon = when (action) {
        PasswordAction.ENABLE_BIOMETRIC -> MonicaIcons.Field.biometric
        PasswordAction.IMPORT_MONICA_MIGRATION -> MonicaIcons.Action.importFile
        PasswordAction.EXPORT_ANDROID_V2, PasswordAction.EXPORT_ANDROID_V1 -> MonicaIcons.Action.exportFile
    }
    MonicaPasswordVerificationDialog(
        title = title,
        password = password,
        onPasswordChange = { password = it },
        passwordLabel = stringResource(
            if (action == PasswordAction.ENABLE_BIOMETRIC) Res.string.master_password
            else Res.string.local_settings_migration_password,
        ),
        confirmLabel = stringResource(Res.string.continue_action),
        cancelLabel = stringResource(Res.string.cancel),
        onConfirm = { onConfirm(password) },
        onDismiss = onDismiss,
        icon = icon,
        destructive = false,
        allowBlankPassword = action == PasswordAction.IMPORT_MONICA_MIGRATION,
    )
}
