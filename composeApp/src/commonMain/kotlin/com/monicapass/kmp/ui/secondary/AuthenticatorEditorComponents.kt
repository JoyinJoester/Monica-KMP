package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.AdaptiveModalPanel

import com.monicapass.kmp.ui.components.rowAction
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaExposedDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import com.monicapass.kmp.ui.components.MonicaMenuStyle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultOtpType
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Original filled entry field: an empty label remains centered, with no outline. */
@Composable
internal fun AuthenticatorEditorTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    singleLine: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    shape: Shape = RoundedCornerShape(24.dp),
) {
    TextField(value, onValueChange, modifier, enabled = enabled, readOnly = readOnly,
        label = label, placeholder = placeholder, leadingIcon = leadingIcon, trailingIcon = trailingIcon,
        supportingText = supportingText, singleLine = singleLine, minLines = minLines, maxLines = maxLines,
        isError = isError, keyboardOptions = keyboardOptions, visualTransformation = visualTransformation,
        shape = shape, colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent, errorIndicatorColor = Color.Transparent,
        ))
}

@Composable
internal fun AuthenticatorAdvancedMenu(onOpen: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.testTag("item_editor_otp_settings")) {
            Icon(Icons.Default.MoreVert, stringResource(Res.string.advanced_options))
        }
        MonicaDropdownMenu(expanded, { expanded = false }, style = MonicaMenuStyle.EDITOR) {
            MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.advanced_options)) },
                leadingIcon = { Icon(Icons.Default.Tune, null) }, modifier = Modifier.testTag("editor_advanced_open"),
                onClick = { expanded = false; onOpen() })
        }
    }
}

@Composable
internal fun AuthenticatorOptionalEditorSection(
    key: String, focusRequest: Pair<String, Int>?, title: String, content: @Composable () -> Unit,
) {
    val bringIntoView = remember { BringIntoViewRequester() }
    LaunchedEffect(focusRequest) {
        if (focusRequest?.first == key) {
            withFrameNanos { }
            bringIntoView.bringIntoView()
        }
    }
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(bringIntoView).testTag("item_editor_section_$key")) {
        AuthenticatorEditorSection(title, content)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AuthenticatorAddContentSheet(
    notes: Boolean, association: Boolean, advanced: Boolean,
    onSelect: (String) -> Unit, onDismiss: () -> Unit,
) {
    val options = listOf(
        Triple("notes", Res.string.notes, Icons.Default.Notes) to notes,
        Triple("association", Res.string.association_options, Icons.Default.Link) to association,
        Triple("advanced", Res.string.advanced_options, Icons.Default.Tune) to advanced,
    )
    AdaptiveModalPanel(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
            .padding(horizontal = 12.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(Res.string.migration_auth_add_content), style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 16.dp))
            options.forEachIndexed { index, (option, selected) ->
                val shape = RoundedCornerShape(topStart = if (index == 0) 24.dp else 4.dp,
                    topEnd = if (index == 0) 24.dp else 4.dp,
                    bottomStart = if (index == options.lastIndex) 24.dp else 4.dp,
                    bottomEnd = if (index == options.lastIndex) 24.dp else 4.dp)
                ListItem(headlineContent = { Text(stringResource(option.second)) },
                    leadingContent = { Icon(option.third, null, tint = MaterialTheme.colorScheme.primary) },
                    trailingContent = if (selected) {{ Icon(Icons.Default.Check, stringResource(Res.string.local_settings_selected)) }} else null,
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    modifier = Modifier.fillMaxWidth().clip(shape).testTag("item_editor_choose_${option.first}")
                        .rowAction(role = Role.Button) { onSelect(option.first) })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AuthenticatorAdvancedFields(draft: AuthenticatorEditorDraft, onChange: (AuthenticatorEditorDraft) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        var typesOpen by remember { mutableStateOf(false) }
        ExposedDropdownMenuBox(typesOpen, { typesOpen = it }) {
            AuthenticatorEditorTextField(otpTypeLabel(draft.otpType), {}, readOnly = true,
                label = { Text(stringResource(Res.string.otp_type)) }, leadingIcon = { Icon(Icons.Default.Shield, null) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(typesOpen) },
                modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth().testTag("otp_type_selector"))
            MonicaExposedDropdownMenu(typesOpen, { typesOpen = false }) {
                VaultOtpType.entries.forEach { type ->
                    MonicaDropdownMenuItem(text = { Column {
                        Text(otpTypeLabel(type))
                        Text(stringResource(when (type) {
                            VaultOtpType.TOTP -> Res.string.otp_type_description_totp
                            VaultOtpType.HOTP -> Res.string.otp_type_description_hotp
                            VaultOtpType.STEAM -> Res.string.otp_type_description_steam
                            VaultOtpType.YANDEX -> Res.string.otp_type_description_yandex
                            VaultOtpType.MOTP -> Res.string.otp_type_description_motp
                        }) + (if (type == VaultOtpType.YANDEX) " (Monica Android · TOTP)" else ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } }, modifier = Modifier.testTag("otp_type_${type.name}"), onClick = {
                        // Match OtpParametersDraft.selectType only after an explicit user selection.
                        // Opening an existing or imported five-digit OTP must not change its parameters.
                        onChange(when (type) {
                            VaultOtpType.STEAM -> draft.copy(otpType = type, period = "30", digits = "5", algorithm = "SHA1")
                            VaultOtpType.MOTP -> draft.copy(otpType = type, period = "10", digits = "6", algorithm = "SHA1",
                                mobileOtpAndroidDigits = draft.mobileOtpAndroidDigits || draft.otpType != type)
                            VaultOtpType.YANDEX -> draft.copy(otpType = type, yandexAndroidTotp = true,
                                pin = if (draft.otpType == type) draft.pin else "",
                                digits = if (draft.digits == "5") "6" else draft.digits)
                            else -> draft.copy(otpType = type, digits = if (draft.digits == "5") "6" else draft.digits)
                        })
                        typesOpen = false
                    },
                        selected = draft.otpType == type)
                }
            }
        }
        if (draft.otpType == VaultOtpType.HOTP) {
            val invalid = draft.counter.toLongOrNull()?.let { it >= 0 } != true
            AuthenticatorEditorTextField(draft.counter, { onChange(draft.copy(counter = it.filter { char -> char in '0'..'9' })) },
                label = { Text(stringResource(Res.string.initial_counter)) }, isError = invalid,
                supportingText = if (invalid) {{ Text(stringResource(Res.string.hotp_counter_hint)) }} else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("otp_counter"))
        }
        if (draft.otpType == VaultOtpType.MOTP) {
            var visible by remember { mutableStateOf(false) }
            val invalid = draft.pin.length != 4 || draft.pin.any { it !in '0'..'9' }
            AuthenticatorEditorTextField(draft.pin, { if (it.length <= 4 && it.all { char -> char in '0'..'9' }) onChange(draft.copy(pin = it)) },
                label = { Text(stringResource(Res.string.pin_code)) }, isError = invalid,
                supportingText = if (invalid) {{ Text(stringResource(Res.string.motp_pin_hint)) }} else null,
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = { IconButton(onClick = { visible = !visible }) {
                    Icon(if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        stringResource(if (visible) Res.string.hide_password else Res.string.show_password))
                } }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("otp_pin"))
            ListItem(headlineContent = { Text(stringResource(Res.string.otp_android_numeric_mode)) },
                trailingContent = { Switch(draft.mobileOtpAndroidDigits, { onChange(draft.copy(mobileOtpAndroidDigits = it)) },
                    modifier = Modifier.testTag("otp_android_numeric")) })
        }
        val fixed = draft.otpType in setOf(VaultOtpType.STEAM, VaultOtpType.MOTP)
        if (draft.otpType != VaultOtpType.HOTP) AuthenticatorEditorTextField(draft.period,
            { onChange(draft.copy(period = it.filter { char -> char in '0'..'9' })) }, enabled = !fixed,
            label = { Text(stringResource(Res.string.time_period_seconds)) }, isError = !fixed && draft.period.toIntOrNull()?.let { it > 0 } != true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("otp_period"))
        val invalidDigits = !fixed && draft.digits.toIntOrNull() !in com.monicapass.kmp.domain.numericOtpDigits
        AuthenticatorEditorTextField(draft.digits, { onChange(draft.copy(digits = it.filter { char -> char in '0'..'9' })) },
            label = { Text(stringResource(Res.string.code_digits)) }, enabled = !fixed, isError = invalidDigits,
            supportingText = if (invalidDigits) {{ Text(stringResource(Res.string.usually_6_digits)) }} else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("otp_digits"))
        if (!fixed) {
            var algorithmOpen by remember { mutableStateOf(false) }
            ExposedDropdownMenuBox(algorithmOpen, { algorithmOpen = it }) {
                AuthenticatorEditorTextField(draft.algorithm, {}, readOnly = true,
                    label = { Text(stringResource(Res.string.migration_content_block_algorithm)) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(algorithmOpen) },
                    modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth().testTag("otp_algorithm"))
                MonicaExposedDropdownMenu(algorithmOpen, { algorithmOpen = false }) {
                    listOf("SHA1", "SHA256", "SHA512").forEach { algorithm ->
                        MonicaDropdownMenuItem(text = { Text(algorithm) }, onClick = { onChange(draft.copy(algorithm = algorithm)); algorithmOpen = false },
                            selected = draft.algorithm == algorithm)
                    }
                }
            }
        }
    }
}
