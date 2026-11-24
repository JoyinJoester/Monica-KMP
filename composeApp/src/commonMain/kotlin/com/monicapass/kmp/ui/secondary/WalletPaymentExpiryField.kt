package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.migration_wallet_field_expiry
import org.jetbrains.compose.resources.stringResource

/** Original Android edit mapping, including reversed selections and active IME composition. */
internal fun formatWalletExpiryEdit(input: TextFieldValue, maxYearDigits: Int = 4): TextFieldValue {
    val digits = input.text.filter { it in '0'..'9' }.take(2 + maxYearDigits)
    val formatted = if (digits.length > 2) digits.take(2) + "/" + digits.drop(2) else digits
    fun offset(position: Int): Int {
        val prefix = input.text.take(position)
        val count = prefix.count { it in '0'..'9' }.coerceAtMost(digits.length)
        val afterSlash = count > 2 || (count == 2 && '/' in prefix)
        return count + if (digits.length > 2 && afterSlash) 1 else 0
    }
    fun range(value: TextRange) = TextRange(offset(value.start), offset(value.end))
    return input.copy(text = formatted, selection = range(input.selection),
        composition = input.composition?.let(::range)?.takeUnless { it.collapsed })
}

@Composable
internal fun WalletPaymentExpiryField(value: String, onValueChange: (String) -> Unit) {
    var editValue by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(value, TextRange(value.length)))
    }
    // Opening a stored value must not normalize it or reuse another value's selection.
    val fieldValue = if (editValue.text == value) editValue else TextFieldValue(value, TextRange(value.length))
    SideEffect { if (editValue != fieldValue) editValue = fieldValue }
    TextField(
        value = fieldValue,
        onValueChange = { incoming ->
            val edited = if (incoming.text == fieldValue.text) incoming else formatWalletExpiryEdit(incoming)
            editValue = edited
            if (edited.text != value) onValueChange(edited.text)
        },
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text(stringResource(Res.string.migration_wallet_field_expiry)) },
        label = if (value.isNotEmpty()) {{ Text(stringResource(Res.string.migration_wallet_field_expiry)) }} else null,
        textStyle = MaterialTheme.typography.bodyMedium,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        shape = RoundedCornerShape(24.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
        ),
    )
}
