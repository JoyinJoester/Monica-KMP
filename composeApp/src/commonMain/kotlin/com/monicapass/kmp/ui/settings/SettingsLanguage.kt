package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultLanguage
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun LanguageSelectionDialog(
    currentLanguage: VaultLanguage,
    onLanguageSelected: (VaultLanguage) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.language)) },
        text = {
            Column {
                VaultLanguage.entries.forEach { language ->
                    LanguageOptionRow(
                        language = language,
                        selected = language == currentLanguage,
                        onClick = { onLanguageSelected(language) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.ok))
            }
        },
    )
}

@Composable
internal fun LanguageSettingsContent(
    currentLanguage: VaultLanguage,
    onLanguageSelected: (VaultLanguage) -> Unit,
) {
    Text(stringResource(Res.string.language), style = MaterialTheme.typography.titleMedium)
    VaultLanguage.entries.forEach { language ->
        LanguageOptionRow(
            language = language,
            selected = language == currentLanguage,
            onClick = { onLanguageSelected(language) },
        )
    }
}

@Composable
internal fun LanguageOptionRow(
    language: VaultLanguage,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
        )
        Spacer(Modifier.width(8.dp))
        TextButton(
            onClick = onClick,
            modifier = Modifier.weight(1f).height(48.dp),
        ) {
            Row(Modifier.fillMaxWidth()) {
                Text(languageDisplayName(language))
            }
        }
    }
}

@Composable
internal fun languageDisplayName(language: VaultLanguage): String = stringResource(
    when (language) {
        VaultLanguage.SYSTEM -> Res.string.language_system
        VaultLanguage.ENGLISH -> Res.string.language_english
        VaultLanguage.CHINESE -> Res.string.language_chinese
        VaultLanguage.VIETNAMESE -> Res.string.language_vietnamese
        VaultLanguage.JAPANESE -> Res.string.language_japanese
        VaultLanguage.RUSSIAN -> Res.string.language_russian
    },
)
