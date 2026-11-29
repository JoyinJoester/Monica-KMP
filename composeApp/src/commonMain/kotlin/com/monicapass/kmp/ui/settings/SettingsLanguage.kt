package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.platform.testTag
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
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp).testTag("language_options")) {
                items(VaultLanguage.entries, key = { it.name }) { language ->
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
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("language_option_${language.name}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
        )
        Spacer(Modifier.width(8.dp))
        TextButton(
            onClick = onClick,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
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
        VaultLanguage.CHINESE -> Res.string.language_chinese_simplified
        VaultLanguage.VIETNAMESE -> Res.string.language_vietnamese
        VaultLanguage.JAPANESE -> Res.string.language_japanese
        VaultLanguage.RUSSIAN -> Res.string.language_russian
        VaultLanguage.CLASSICAL_CHINESE -> Res.string.language_classical_chinese_native
        VaultLanguage.KOREAN -> Res.string.language_korean
        VaultLanguage.GERMAN -> Res.string.language_german
        VaultLanguage.SPANISH -> Res.string.language_spanish
        VaultLanguage.FRENCH -> Res.string.language_french
        VaultLanguage.POLISH -> Res.string.language_polish
        VaultLanguage.TRADITIONAL_CHINESE -> Res.string.language_chinese_traditional
        VaultLanguage.TRADITIONAL_CHINESE_TAIWAN -> Res.string.language_chinese_traditional_taiwan
        VaultLanguage.ITALIAN -> Res.string.language_italian
        VaultLanguage.PORTUGUESE_PORTUGAL -> Res.string.language_portuguese_portugal
        VaultLanguage.PORTUGUESE_BRAZIL -> Res.string.language_portuguese_brazil
        VaultLanguage.INDONESIAN -> Res.string.language_indonesian
        VaultLanguage.TURKISH -> Res.string.language_turkish
        VaultLanguage.ARABIC -> Res.string.language_arabic
    },
)
