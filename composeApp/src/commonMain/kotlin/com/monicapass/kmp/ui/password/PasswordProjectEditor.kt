package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import com.monicapass.kmp.ui.components.MonicaMenuStyle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notes
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PasswordGeneratorPolicy
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Port of the Android ProjectCredentialEditor; values remain in the unsaved project draft. */
@Composable
internal fun PasswordProjectCredentialEditor(
    group: ProjectCredentialGroup.Group,
    onChange: (ProjectCredentialGroup.Group) -> Unit,
    onRemove: (() -> Unit)?,
    onGeneratePassword: (PasswordGeneratorPolicy) -> String,
    primary: Boolean = false,
) {
    var menu by remember(group.id) { mutableStateOf(false) }
    var options by remember(group.id) { mutableStateOf(group.label.isNotBlank()) }
    var confirmRemoval by remember(group.id) { mutableStateOf(false) }
    var removedPassword by remember(group.id) { mutableStateOf<String?>(null) }
    var generatorTarget by remember(group.id) { mutableStateOf<String?>(null) }
    var generatorPolicy by remember { mutableStateOf(PasswordGeneratorPolicy()) }
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val outerCorner = if (desktop) 16.dp else 24.dp
    Column(Modifier.fillMaxWidth().padding(top = if (desktop) 4.dp else 12.dp, bottom = if (desktop) 4.dp else 12.dp).testTag("credential_group_${group.id}"),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (!primary) Surface(shape = RoundedCornerShape(topStart = outerCorner, topEnd = outerCorner, bottomStart = 4.dp, bottomEnd = 4.dp),
            color = if (desktop) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(MonicaIcons.Field.account, null, tint = MaterialTheme.colorScheme.primary)
                Text(group.label.ifBlank { stringResource(Res.string.migration_project_credential) },
                    Modifier.weight(1f).padding(12.dp), style = MaterialTheme.typography.titleSmall)
                Box {
                    IconButton(onClick = { menu = true }) { Icon(MonicaIcons.Action.more, stringResource(Res.string.more_options)) }
                    MonicaDropdownMenu(menu, onDismissRequest = { menu = false },
                        style = MonicaMenuStyle.EDITOR) {
                        MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.advanced_options)) },
                            onClick = { options = !options; menu = false },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Navigation.settings, null) })
                        if (onRemove != null) MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.delete)) },
                            onClick = { confirmRemoval = true; menu = false },
                            leadingIcon = { Icon(MonicaIcons.Action.delete, null, tint = MaterialTheme.colorScheme.error) },
                            destructive = true)
                    }
                }
            }
        }
        if (options) PasswordCredentialField(group.label, { onChange(group.copy(label = it)) },
            stringResource(Res.string.migration_project_credential_label), shape = RoundedCornerShape(4.dp))
        PasswordCredentialField(group.username, { onChange(group.copy(username = it)) }, stringResource(Res.string.username),
            Modifier.fillMaxWidth().testTag("credential_username_${group.id}"), icon = MonicaIcons.Field.account, shape = if (primary) RoundedCornerShape(topStart = outerCorner, topEnd = outerCorner, bottomStart = 4.dp, bottomEnd = 4.dp) else RoundedCornerShape(4.dp))
        group.passwords.forEachIndexed { index, password -> key(password.id) {
            var visible by remember(password.id) { mutableStateOf(false) }
            PasswordCredentialField(password.value, { value -> onChange(group.copy(passwords = group.passwords.map {
                if (it.id == password.id) it.copy(value = value) else it
            })) }, if (group.passwords.size == 1) stringResource(Res.string.password)
                else stringResource(Res.string.migration_project_credential_password_number, index + 1),
                Modifier.fillMaxWidth().testTag("credential_password_${password.id}"), icon = MonicaIcons.Field.key, shape = RoundedCornerShape(4.dp),
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                trailing = {
                    Row {
                        IconButton(onClick = { visible = !visible }) { Icon(if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                            stringResource(if (visible) Res.string.hide_password else Res.string.show_password)) }
                        Box {
                            var passwordMenu by remember { mutableStateOf(false) }
                            IconButton(onClick = { passwordMenu = true }) { Icon(MonicaIcons.Action.more, stringResource(Res.string.more_options)) }
                            MonicaDropdownMenu(passwordMenu, onDismissRequest = { passwordMenu = false },
                                style = MonicaMenuStyle.EDITOR) {
                                MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.generate_password)) },
                                    onClick = { generatorTarget = password.id; passwordMenu = false },
                                    leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.generate, null) })
                                if (group.passwords.size > 1) MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.delete)) },
                                    onClick = { removedPassword = password.id; passwordMenu = false },
                                    destructive = true,
                                    leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.delete, null) })
                            }
                        }
                    }
                },
            )
        } }
        var otpVisible by remember(group.id) { mutableStateOf(false) }
        PasswordCredentialField(group.otp, { onChange(group.copy(otp = it)) }, stringResource(Res.string.authenticator_key_optional),
            Modifier.fillMaxWidth().testTag("credential_otp_${group.id}"), icon = MonicaIcons.Field.security, shape = RoundedCornerShape(4.dp),
            visualTransformation = if (otpVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailing = { IconButton(onClick = { otpVisible = !otpVisible }) {
                Icon(if (otpVisible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                    stringResource(if (otpVisible) Res.string.hide else Res.string.show))
            } })
        PasswordCredentialField(group.note, { onChange(group.copy(note = it)) }, stringResource(Res.string.migration_credential_note),
            Modifier.fillMaxWidth().testTag("credential_note_${group.id}"), icon = Icons.Default.Notes, minLines = 2,
            shape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = outerCorner, bottomEnd = outerCorner))
        Spacer(Modifier.height(6.dp))
        if (desktop) {
            OutlinedButton(
                onClick = { onChange(group.copy(passwords = group.passwords + ProjectCredentialGroup.Password())) },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp).testTag("credential_add_password_${group.id}"),
            ) {
                Icon(MonicaIcons.Action.add, null, Modifier.size(18.dp))
                Text(stringResource(Res.string.migration_password_add_password), Modifier.padding(start = 8.dp))
            }
        } else {
            TextButton(onClick = { onChange(group.copy(passwords = group.passwords + ProjectCredentialGroup.Password())) },
                modifier = Modifier.fillMaxWidth().testTag("credential_add_password_${group.id}")) {
                Icon(MonicaIcons.Action.add, null)
                Text(stringResource(Res.string.migration_password_add_password), Modifier.padding(start = 8.dp))
            }
        }
    }
    if (confirmRemoval || removedPassword != null) PasswordDestructiveDialog(
        stringResource(Res.string.delete),
        stringResource(if (confirmRemoval) Res.string.migration_project_credential_remove else Res.string.migration_password_remove_password),
        stringResource(Res.string.delete),
        { confirmRemoval = false; removedPassword = null },
        {
            if (confirmRemoval) onRemove?.invoke()
            else onChange(group.copy(passwords = group.passwords.filterNot { it.id == removedPassword }))
            confirmRemoval = false; removedPassword = null
        },
    )
    generatorTarget?.let { target -> PasswordGeneratorDialog(generatorPolicy, { generatorPolicy = it }, { generatorTarget = null }) {
        val generated = onGeneratePassword(generatorPolicy)
        onChange(group.copy(passwords = group.passwords.map { if (it.id == target) it.copy(value = generated) else it }))
        generatorTarget = null
    } }
}
