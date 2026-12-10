package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.FileImportReview
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.password.passwordTimestampLabel
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun FileReviewDialog(state: VaultAppState, review: FileImportReview) {
    var password by remember(review) { mutableStateOf("") }
    val backup = review is FileImportReview.Backup
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = state::cancelFileReview,
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = { Text(stringResource(if (backup) Res.string.ux_restore_title else Res.string.local_settings_password_csv)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(review.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                when (review) {
                    is FileImportReview.Backup -> {
                        review.modifiedMillis?.let {
                            Text(
                                stringResource(Res.string.ux_modified, passwordTimestampLabel(it)),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = colors.errorContainer.copy(alpha = 0.72f),
                            contentColor = colors.onErrorContainer,
                        ) {
                            Text(
                                stringResource(Res.string.ux_restore_warning),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                        OutlinedTextField(
                            password,
                            { password = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            label = { Text(stringResource(Res.string.zip_backup_password_label)) },
                            visualTransformation = PasswordVisualTransformation(),
                        )
                    }
                    is FileImportReview.Csv -> Text(
                        stringResource(
                            Res.string.ux_csv_counts,
                            review.rows.size,
                            if (review.replace) review.target.activePasswords else 0,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { state.confirmFileReview(review, password) },
                enabled = !state.exchangeBusy && (!backup || password.isNotBlank()),
                shapes = ButtonDefaults.shapes(),
                colors = if (backup) {
                    ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError)
                } else {
                    ButtonDefaults.buttonColors()
                },
            ) {
                Text(stringResource(if (backup) Res.string.ux_replace_vault else Res.string.import_data))
            }
        },
        dismissButton = { TextButton(state::cancelFileReview) { Text(stringResource(Res.string.cancel)) } },
    )
}
