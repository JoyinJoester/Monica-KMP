package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.components.connectedFieldShape

@Composable
internal fun PasswordCredentialField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    icon: ImageVector? = null,
    shape: Shape = RoundedCornerShape(28.dp),
    minLines: Int = 1,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardType: KeyboardType = KeyboardType.Text,
    trailing: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    supporting: (@Composable () -> Unit)? = null,
    maxLines: Int = if (minLines == 1) 1 else 6,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    singleLine: Boolean = minLines == 1,
) {
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val colors = MaterialTheme.colorScheme
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        textStyle = if (desktop) MaterialTheme.typography.bodyLarge else TextStyle.Default,
        label = { Text(label) },
        leadingIcon = icon?.let { image -> { Icon(image, null) } },
        trailingIcon = trailing,
        isError = isError,
        supportingText = supporting,
        singleLine = singleLine,
        enabled = enabled,
        readOnly = readOnly,
        minLines = minLines,
        maxLines = maxLines,
        shape = connectedFieldShape(shape),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = colors.surfaceContainerHigh,
            unfocusedContainerColor = if (desktop) colors.surfaceContainerLow else colors.surfaceContainer,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
            errorIndicatorColor = Color.Transparent,
        ),
        visualTransformation = visualTransformation,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
    )
}
