package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.desktopHairlineColor
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons

import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun EditorSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    val desktop = isDesktopUi
    if (desktop) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = DesktopExpressive.pane,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = desktopCardBorder(),
        ) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                HorizontalDivider(color = desktopHairlineColor())
                content()
            }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            HorizontalDivider()
            content()
        }
    }
}

@Composable
internal fun EditorField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    minLines: Int = 1,
    readOnly: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = { Text(label) },
        singleLine = minLines == 1,
        minLines = minLines,
        maxLines = if (minLines == 1) 1 else 6,
        readOnly = readOnly,
        shape = if (isDesktopUi) DesktopExpressive.field else OutlinedTextFieldDefaults.shape,
    )
}

@Composable
internal fun SecretEditorField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    visible: Boolean,
    onVisibilityChange: () -> Unit,
    onGenerate: (() -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        singleLine = true,
        shape = if (isDesktopUi) DesktopExpressive.field else OutlinedTextFieldDefaults.shape,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            Row {
                onGenerate?.let { generate ->
                    val genLabel = stringResource(Res.string.generate_password)
                    DesktopTooltip(genLabel) {
                        IconButton(onClick = generate) {
                            Icon(MonicaIcons.Action.generate, contentDescription = genLabel)
                        }
                    }
                }
                val toggleLabel = stringResource(if (visible) Res.string.custom_field_hide_content else Res.string.custom_field_show_content)
                DesktopTooltip(toggleLabel) {
                    IconButton(onClick = onVisibilityChange) {
                        Icon(
                            imageVector = if (visible) {
                                MonicaIcons.Action.visibilityOff
                            } else {
                                MonicaIcons.Action.visibility
                            },
                            contentDescription = toggleLabel,
                        )
                    }
                }
            }
        },
    )
}
