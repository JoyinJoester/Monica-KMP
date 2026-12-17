package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PasswordUrlRules.Mode
import com.monicapass.kmp.domain.UrlEditorRow
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun urlModeLabel(mode: Mode) = stringResource(when (mode) {
    Mode.DEFAULT -> Res.string.url_match_default
    Mode.BASE_DOMAIN -> Res.string.autofill_domain_strategy_base_domain
    Mode.HOST -> Res.string.url_match_host
    Mode.STARTS_WITH -> Res.string.autofill_domain_strategy_starts_with
    Mode.EXACT -> Res.string.autofill_domain_strategy_exact_match
    Mode.REGEX -> Res.string.autofill_domain_strategy_regex
    Mode.NEVER -> Res.string.autofill_domain_strategy_never
})

@Composable
internal fun UrlMatchDialog(row: UrlEditorRow, onDismiss: () -> Unit, onConfirm: (Mode) -> Unit) {
    var selected by remember(row) { mutableStateOf(row.mode) }
    val valid = remember(row, selected) { row.copy(mode = selected).valid }
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        title = { Text(stringResource(Res.string.url_match_title)) },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (row.url.isNotBlank()) Text(row.url, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Text(stringResource(Res.string.url_match_explanation))
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Mode.entries.forEachIndexed { index, mode ->
                        Surface(shape = passwordContentGroupShape(index, Mode.entries.size),
                            color = if (selected == mode) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Row(Modifier.fillMaxWidth().selectable(selected == mode, role = Role.RadioButton,
                                onClick = { selected = mode }).testTag("url_match_${mode.name}")
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                RadioButton(selected == mode, onClick = null)
                                Text(urlModeLabel(mode))
                            }
                        }
                    }
                }
                if (!valid) Text(stringResource(Res.string.url_match_regex_error), color = MaterialTheme.colorScheme.error)
                Text(stringResource(if (com.monicapass.kmp.ui.desktop.isDesktopUi) Res.string.url_match_desktop
                    else Res.string.url_match_limited_context), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button({ onConfirm(selected) }, Modifier.testTag("url_match_confirm"), enabled = valid) {
            Text(stringResource(Res.string.confirm))
        } },
        dismissButton = { TextButton(onDismiss, Modifier.testTag("url_match_cancel")) { Text(stringResource(Res.string.cancel)) } },
    )
}
