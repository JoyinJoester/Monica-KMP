package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import com.monicapass.kmp.ui.components.MonicaExposedDropdownMenu
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.components.ConnectedFieldGroup
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.platform.keys.parsePasswordGpgKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Standalone and embedded content use the same Android field order, choices and key tools. */
@Composable
internal fun TemplateCredentialFields(kind: PasswordContentBlocks.Kind, values: Map<String, String>,
    onChange: (Map<String, String>) -> Unit, tagPrefix: String = "template_field_", enabled: Boolean = true,
    showValidationErrors: Boolean = false) {
    val latest by rememberUpdatedState(values)
    val change by rememberUpdatedState(onChange)
    val files = LocalPasswordContentFiles.current
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val keys = PasswordContentBlocks.editableKeys(kind).filterNot { it == "notes" }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ConnectedFieldGroup(*keys.map { key ->
            val field: @Composable () -> Unit = {
                val missing = showValidationErrors && (key == "key" || key == "envText") && values[key].isNullOrBlank()
                TemplateCredentialField(key, values[key].orEmpty(), values["algorithm"].orEmpty(),
                    { change(latest + (key to it)) }, modifier = Modifier.fillMaxWidth().testTag("$tagPrefix$key"),
                    onChoice = { value ->
                        val patch = if (key == "algorithm") mapOf(key to value, "keySize" to if (value == "RSA") "3072" else "256") else mapOf(key to value)
                        change(latest + patch)
                    }, enabled = enabled && !importing, isError = missing,
                    supporting = if (missing) {{ Text(stringResource(Res.string.migration_api_key_required)) }} else null,
                    onImport = if ((key.contains("Key") || key == "envText") && files.importText != null) ({
                        scope.launch {
                            importing = true
                            try {
                                files.importText.invoke(key == "envText")?.let { text ->
                                    val patch = if (kind == PasswordContentBlocks.Kind.GPG_KEY) parsePasswordGpgKey(text) else mapOf(key to text)
                                    change(latest + patch)
                                }
                                failed = false
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { failed = true }
                            finally { importing = false }
                        }
                    }) else null)
            }
            field
        }.toTypedArray())
        PasswordKeyTools(kind, values, onChange)
        if (importing) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (failed) Text(stringResource(Res.string.migration_content_block_save_error), color = MaterialTheme.colorScheme.error)
    }
}

/** The native API-token editor also uses this row while preserving its own payload adapter. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TemplateCredentialField(key: String, value: String, algorithm: String = "",
    onChange: (String) -> Unit, modifier: Modifier = Modifier, label: String = passwordContentFieldLabel(key),
    onChoice: (String) -> Unit = onChange, enabled: Boolean = true, isError: Boolean = false,
    supporting: (@Composable () -> Unit)? = null, onImport: (() -> Unit)? = null) {
    var choosing by remember(key) { mutableStateOf(false) }
    var revealed by remember(key) { mutableStateOf(false) }
    val resumed = com.monicapass.kmp.ui.platform.LocalAppResumed.current
    LaunchedEffect(resumed, enabled) {
        if (!resumed || !enabled) { choosing = false; revealed = false }
    }
    val secret = (key in secretContentKeys && key != "content") || key == "password"
    val choices = when (key) {
        "provider" -> listOf("github", "gitlab")
        "algorithm" -> listOf("ED25519", "RSA")
        "keySize" -> if (algorithm.equals("RSA", true)) listOf("2048", "3072", "4096") else emptyList()
        else -> emptyList()
    }
    ExposedDropdownMenuBox(choosing, { if (enabled && choices.isNotEmpty()) choosing = it }) {
        PasswordCredentialField(value, onChange, label,
            modifier = modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable), shape = RoundedCornerShape(24.dp),
            enabled = enabled, singleLine = false, minLines = if (key == "envText") 5 else 1,
            maxLines = when {
                key == "envText" -> 10
                key.contains("Key") -> 5
                else -> 2
            },
            keyboardType = if (key == "keySize") KeyboardType.Number else KeyboardType.Text,
            visualTransformation = if (secret && (!revealed || !resumed || !enabled)) PasswordVisualTransformation() else VisualTransformation.None,
            isError = isError, supporting = supporting,
            trailing = if (onImport != null || secret || choices.isNotEmpty()) {{
                Row {
                    onImport?.let { action -> IconButton(onClick = action, enabled = enabled) {
                        Icon(MonicaIcons.Action.importFile, stringResource(if (key == "envText") Res.string.migration_content_block_import else Res.string.migration_gpg_import))
                    } }
                    if (secret) IconButton(onClick = { revealed = !revealed }, enabled = enabled) {
                        Icon(if (revealed) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                            stringResource(if (revealed) Res.string.hide else Res.string.show))
                    }
                    if (choices.isNotEmpty()) ExposedDropdownMenuDefaults.TrailingIcon(choosing)
                }
            }} else null)
        MonicaExposedDropdownMenu(choosing, { choosing = false }) {
            choices.forEach { option -> MonicaDropdownMenuItem(text = { Text(option) }, selected = value == option, onClick = { onChoice(option); choosing = false }) }
        }
    }
}
