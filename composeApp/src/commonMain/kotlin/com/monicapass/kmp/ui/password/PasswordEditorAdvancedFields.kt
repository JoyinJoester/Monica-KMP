package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.ui.icons.MonicaIcons

import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun PersonalEditorSection(
    draft: PasswordEntryDraft,
    onChange: (PasswordEntryDraft) -> Unit,
    showPersonalInfo: Boolean,
    showAddressInfo: Boolean,
) {
    if (showPersonalInfo) {
        EditorSection(stringResource(Res.string.personal_info)) {
            EditorField(draft.email, { onChange(draft.copy(email = it)) }, stringResource(Res.string.email))
            EditorField(draft.phone, { onChange(draft.copy(phone = it)) }, stringResource(Res.string.phone))
        }
    }
    if (showAddressInfo) {
        EditorSection(stringResource(Res.string.address_info)) {
            EditorField(draft.addressLine, { onChange(draft.copy(addressLine = it)) }, stringResource(Res.string.address_line))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                EditorField(draft.city, { onChange(draft.copy(city = it)) }, stringResource(Res.string.city), Modifier.weight(1f))
                EditorField(draft.state, { onChange(draft.copy(state = it)) }, stringResource(Res.string.state), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                EditorField(draft.zipCode, { onChange(draft.copy(zipCode = it)) }, stringResource(Res.string.zip_code), Modifier.weight(1f))
                EditorField(draft.country, { onChange(draft.copy(country = it)) }, stringResource(Res.string.country), Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun PaymentEditorSection(
    draft: PasswordEntryDraft,
    onChange: (PasswordEntryDraft) -> Unit,
) {
    var cardVisible by remember { mutableStateOf(false) }
    EditorSection(stringResource(Res.string.payment_info)) {
        SecretEditorField(
            draft.creditCardNumber,
            { onChange(draft.copy(creditCardNumber = it)) },
            stringResource(Res.string.card_number),
            cardVisible,
            { cardVisible = !cardVisible },
        )
        EditorField(
            draft.creditCardHolder,
            { onChange(draft.copy(creditCardHolder = it)) },
            stringResource(Res.string.card_holder),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            EditorField(
                draft.creditCardExpiry,
                { onChange(draft.copy(creditCardExpiry = it)) },
                stringResource(Res.string.expiry_date),
                Modifier.weight(1f),
            )
            EditorField(
                draft.creditCardCVV,
                { onChange(draft.copy(creditCardCVV = it)) },
                stringResource(Res.string.cvv),
                Modifier.weight(1f),
            )
        }
    }
}

@Composable
internal fun CustomFieldsEditorSection(
    fields: List<VaultCustomField>,
    onChange: (List<VaultCustomField>) -> Unit,
    onAdd: () -> Unit,
) {
    EditorSection(stringResource(Res.string.custom_field_title)) {
        fields.forEachIndexed { index, field ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EditorField(
                    field.title,
                    { value -> onChange(fields.replaceAt(index, field.copy(title = value))) },
                    stringResource(Res.string.custom_field_name),
                    Modifier.weight(1f),
                    readOnly = field.presetId != null,
                )
                val canDelete = canDeleteCustomField(field)
                IconButton(
                    onClick = { onChange(fields.filterIndexed { i, _ -> i != index }) },
                    enabled = canDelete,
                ) {
                    Icon(
                        MonicaIcons.Action.delete,
                        contentDescription = if (canDelete) stringResource(Res.string.custom_field_delete_title) else stringResource(Res.string.custom_field_preset_not_deletable),
                    )
                }
            }
            CustomFieldValueEditor(
                field = field,
                onValueChange = { value ->
                    onChange(fields.replaceAt(index, field.copy(value = value)))
                },
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                val passwordType = field.fieldType == VaultCustomField.FIELD_TYPE_PASSWORD
                Checkbox(
                    checked = field.isProtected || passwordType,
                    enabled = !passwordType,
                    onCheckedChange = { checked ->
                        onChange(fields.replaceAt(index, field.copy(isProtected = checked)))
                    },
                )
                Text(stringResource(Res.string.custom_field_sensitive))
            }
        }
        Button(onClick = onAdd) {
            Icon(MonicaIcons.Action.add, contentDescription = null)
            Text(stringResource(Res.string.custom_field_add), modifier = Modifier.padding(start = 8.dp))
        }
    }
}

@Composable
private fun CustomFieldValueEditor(
    field: VaultCustomField,
    onValueChange: (String) -> Unit,
) {
    val shouldMask = field.isProtected || field.fieldType == VaultCustomField.FIELD_TYPE_PASSWORD
    var valueVisible by remember(field.id, shouldMask) { mutableStateOf(!shouldMask) }
    OutlinedTextField(
        value = field.value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(if (field.isRequired) stringResource(Res.string.custom_field_value) + " *" else stringResource(Res.string.custom_field_value)) },
        placeholder = {
            if (field.placeholder.isNotBlank()) Text(field.placeholder)
        },
        singleLine = true,
        isError = field.isRequired && field.value.isBlank(),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardTypeFor(field.fieldType)),
        visualTransformation = if (shouldMask && !valueVisible) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
        trailingIcon = if (shouldMask) {
            {
                IconButton(onClick = { valueVisible = !valueVisible }) {
                    Icon(
                        imageVector = if (valueVisible) {
                            MonicaIcons.Action.visibilityOff
                        } else {
                            MonicaIcons.Action.visibility
                        },
                        contentDescription = if (valueVisible) stringResource(Res.string.custom_field_hide_content) else stringResource(Res.string.custom_field_show_content),
                    )
                }
            }
        } else {
            null
        },
    )
}

private fun keyboardTypeFor(fieldType: String): KeyboardType = when (fieldType) {
    VaultCustomField.FIELD_TYPE_PASSWORD -> KeyboardType.Password
    VaultCustomField.FIELD_TYPE_NUMBER -> KeyboardType.Number
    VaultCustomField.FIELD_TYPE_URL -> KeyboardType.Uri
    VaultCustomField.FIELD_TYPE_EMAIL -> KeyboardType.Email
    VaultCustomField.FIELD_TYPE_PHONE -> KeyboardType.Phone
    else -> KeyboardType.Text
}

private fun <T> List<T>.replaceAt(index: Int, value: T): List<T> =
    toMutableList().also { it[index] = value }

