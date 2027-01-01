package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.components.ConnectedChoiceGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.platform.keys.*
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.isDesktopUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal data class PasswordContentFiles(
    val importText: (suspend (environmentFile: Boolean) -> String?)? = null,
    val exportText: (suspend (String, String) -> Unit)? = null,
)
internal val LocalPasswordContentFiles = staticCompositionLocalOf { PasswordContentFiles() }

@Composable
internal fun PasswordApiGpgTemplateFields(draft: PasswordEntryDraft, onChange: (PasswordEntryDraft) -> Unit) {
    val kind = PasswordTemplateCodec.type(draft)
    if (kind == PasswordTemplateCodec.API_KEY) {
        val api = remember(draft.customFields, draft.password) { runCatching { PasswordTemplateCodec.apiFields(draft) } }
        if (api.isFailure) { Text(stringResource(Res.string.migration_content_block_preserved), color = MaterialTheme.colorScheme.error); return }
        TemplateCredentialFields(PasswordContentBlocks.Kind.API_KEY,
            api.getOrThrow(), { values -> onChange(PasswordTemplateCodec.withApiFields(draft, values)) })
        return
    }
    val loaded = remember(draft.customFields, draft.password) { runCatching { PasswordTemplateCodec.gpgFields(draft) } }
    if (loaded.isFailure) { Text(stringResource(Res.string.migration_content_block_preserved), color = MaterialTheme.colorScheme.error); return }
    val values = loaded.getOrThrow()
    TemplateCredentialFields(PasswordContentBlocks.Kind.GPG_KEY, values, onChange = {
        onChange(PasswordTemplateCodec.withGpgFields(draft, it))
    })
}

/** Original TemplateCredentialFields generation/import actions, scoped to the editor lifetime. */
@Composable
internal fun PasswordKeyTools(kind: PasswordContentBlocks.Kind, values: Map<String, String>, onChange: (Map<String, String>) -> Unit) {
    if (kind !in setOf(PasswordContentBlocks.Kind.SSH_KEY, PasswordContentBlocks.Kind.GPG_KEY)) return
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(values)
    val change by rememberUpdatedState(onChange)
    val files = LocalPasswordContentFiles.current
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var bits by remember { mutableIntStateOf(3072) }
    var days by remember { mutableIntStateOf(365) }
    var passphrase by remember { mutableStateOf("") }
    fun perform(action: suspend () -> Map<String, String>?) {
        scope.launch {
            busy = true
            try { action()?.let(change); failure = false }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failure = true }
            finally { busy = false }
        }
    }
    val desktop = isDesktopUi
    if (kind == PasswordContentBlocks.Kind.GPG_KEY) {
        FilledTonalButton(onClick = { options = !options }, shape = CircleShape) { Text(stringResource(Res.string.migration_gpg_options)) }
        if (options) Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = DesktopExpressive.pane,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PasswordCredentialField(name, { name = it }, stringResource(Res.string.migration_gpg_name))
                PasswordCredentialField(email, { email = it }, stringResource(Res.string.migration_gpg_email))
                val sizes = listOf(3072, 4096)
                ConnectedChoiceGroup(sizes.map { "RSA $it" }, sizes.indexOf(bits)) { bits = sizes[it] }
                val durations = listOf(0, 365, 730)
                ConnectedChoiceGroup(
                    labels = durations.map { value ->
                        if (value == 0) stringResource(Res.string.migration_gpg_no_expiry)
                        else stringResource(Res.string.migration_gpg_days, value)
                    },
                    selectedIndex = durations.indexOf(days),
                ) { days = durations[it] }
                PasswordTemplateSecret(passphrase, { passphrase = it }, stringResource(Res.string.migration_gpg_passphrase))
                FilledTonalButton(enabled = !busy && name.isNotBlank(), shape = CircleShape, onClick = {
                    val request = PasswordGpgRequest(name, email, bits, days, passphrase)
                    perform { generatePasswordGpgKey(request).also { passphrase = ""; options = false } }
                }) { Text(stringResource(Res.string.migration_gpg_generate)) }
            }
        }
        files.importText?.let { import -> TextButton(enabled = !busy, onClick = { perform { import(false)?.let { parsePasswordGpgKey(it) } } }) {
            Text(stringResource(Res.string.migration_gpg_import))
        } }
    } else {
        FilledTonalButton(enabled = !busy, shape = CircleShape, onClick = {
            perform { generatePasswordSshKey(latest["algorithm"].orEmpty().ifBlank { "ED25519" }, latest["keySize"]?.toIntOrNull() ?: 3072, latest["comment"].orEmpty()) }
        }) { Text(stringResource(Res.string.ssh_key_generate)) }
        files.importText?.let { import -> Row {
            listOf("publicKeyOpenSsh", "privateKeyOpenSsh").forEach { field -> TextButton(enabled = !busy, onClick = {
                perform { import(false)?.let { latest + (field to it) } }
            }) { Text(passwordContentFieldLabel(field)) } }
        } }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (failure) Text(stringResource(Res.string.migration_content_block_save_error), color = MaterialTheme.colorScheme.error)
}
