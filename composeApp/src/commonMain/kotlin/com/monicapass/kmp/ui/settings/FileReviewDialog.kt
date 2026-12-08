package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.FileImportReview
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.password.passwordTimestampLabel
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun FileReviewDialog(state: VaultAppState, review: FileImportReview) {
    var password by remember(review) { mutableStateOf("") }
    val backup = review is FileImportReview.Backup
    AlertDialog(
        onDismissRequest = state::cancelFileReview,
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        title = { Text(stringResource(if (backup) Res.string.ux_restore_title else Res.string.local_settings_password_csv)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(review.name)
                when (review) {
                    is FileImportReview.Backup -> {
                        review.modifiedMillis?.let { Text(stringResource(Res.string.ux_modified, passwordTimestampLabel(it))) }
                        Text(stringResource(Res.string.ux_restore_warning))
                        OutlinedTextField(
                            password,
                            { password = it },
                            singleLine = true,
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                            label = { Text(stringResource(Res.string.zip_backup_password_label)) },
                            visualTransformation = PasswordVisualTransformation(),
                        )
                    }
                    is FileImportReview.Csv -> Text(stringResource(Res.string.ux_csv_counts, review.rows.size,
                        if (review.replace) review.target.activePasswords else 0))
                }
            }
        }, confirmButton = {
            Button({ state.confirmFileReview(review, password) }, enabled = !state.exchangeBusy && (!backup || password.isNotBlank())) {
                Text(stringResource(if (backup) Res.string.ux_replace_vault else Res.string.import_data))
            }
        }, dismissButton = { TextButton(state::cancelFileReview) { Text(stringResource(Res.string.cancel)) } })
}
