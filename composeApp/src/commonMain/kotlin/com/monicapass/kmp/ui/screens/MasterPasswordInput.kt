package com.monicapass.kmp.ui.screens

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.materialMotionEnabled
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Shared lock/credential pill; a candidate-confirming Enter never submits a secret. */
@Composable
internal fun MasterPasswordInput(
    value: TextFieldValue,
    onValueChange: (TextFieldValue, Boolean) -> Unit,
    label: String,
    enabled: Boolean,
    visible: Boolean,
    onToggleVisibility: () -> Unit,
    onSubmit: () -> Unit,
    enterPolicy: VaultPasswordEnterPolicy,
    modifier: Modifier = Modifier,
    imeAction: ImeAction = ImeAction.Done,
    borderless: Boolean = false,
) {
    val palette = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val shape = if (borderless) {
        val focused by interactions.collectIsFocusedAsState()
        val radius by animateDpAsState(if (focused) 16.dp else 28.dp,
            if (materialMotionEnabled()) MaterialTheme.motionScheme.fastSpatialSpec() else snap(),
            label = "passwordFocusCorner")
        RoundedCornerShape(radius)
    } else RoundedCornerShape(28.dp)
    val fieldColors = if (borderless) OutlinedTextFieldDefaults.colors(
        focusedContainerColor = lerp(palette.surfaceContainerHigh, palette.primary, 0.14f),
        unfocusedContainerColor = palette.surfaceContainerHigh,
        disabledContainerColor = palette.surfaceContainerLow,
        focusedBorderColor = Color.Transparent,
        unfocusedBorderColor = Color.Transparent,
        disabledBorderColor = Color.Transparent,
        errorBorderColor = Color.Transparent,
    ) else OutlinedTextFieldDefaults.colors()
    OutlinedTextField(value = value, onValueChange = { raw ->
        val text = raw.text.filterNot(Char::isISOControl)
        fun position(index: Int) = raw.text.take(index.coerceIn(0, raw.text.length)).count { !it.isISOControl() }
        val cleaned = if (text == raw.text) raw else TextFieldValue(text,
            TextRange(position(raw.selection.start), position(raw.selection.end)),
            raw.composition?.let { TextRange(position(it.start), position(it.end)).takeUnless(TextRange::collapsed) })
        onValueChange(cleaned, text != raw.text)
    }, modifier = modifier.fillMaxWidth().semantics { text = AnnotatedString(label) }.onPreviewKeyEvent {
        if (it.key != Key.Enter) false else when (it.type) {
            KeyEventType.KeyDown -> enterPolicy.keyDown(value)
            KeyEventType.KeyUp -> enterPolicy.keyUp(value, onSubmit)
            else -> false
        }
    }, enabled = enabled, placeholder = { Text(label) }, shape = shape, colors = fieldColors,
        interactionSource = interactions,
        leadingIcon = if (borderless) ({ Icon(MonicaIcons.Field.key, null) }) else null,
        singleLine = true, visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            val toggleLabel = stringResource(if (visible) Res.string.hide_password else Res.string.show_password)
            com.monicapass.kmp.ui.desktop.DesktopTooltip(toggleLabel) {
                IconButton(onClick = onToggleVisibility, enabled = enabled) {
                    Icon(
                        if (visible) MonicaIcons.Action.visibility else MonicaIcons.Action.visibilityOff,
                        toggleLabel,
                    )
                }
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false, imeAction = imeAction),
        keyboardActions = KeyboardActions(onNext = { if (enterPolicy.allowsImeAction(value)) onSubmit() },
            onDone = { if (enterPolicy.allowsImeAction(value)) onSubmit() }))
}
