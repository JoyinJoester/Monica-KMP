package com.monicapass.kmp.ui.generator

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextOverflow
import com.monicapass.kmp.ui.components.MonicaSlider as Slider

import com.monicapass.kmp.ui.components.MonicaMenuStyle
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.animation.core.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal enum class GeneratorMode(val label: StringResource, val title: StringResource, val icon: ImageVector) {
    PASSWORD(Res.string.generator_symbol, Res.string.random_symbol_generator, Icons.Default.Password),
    WORD_PASSWORD(Res.string.generator_word, Res.string.password_generator, Icons.Default.TextFields),
    PASSPHRASE(Res.string.generator_passphrase, Res.string.passphrase_generator, Icons.Default.ShortText),
    PIN(Res.string.generator_pin, Res.string.pin_generator, Icons.Default.Pin),
    GPG_KEY(Res.string.gpg_title, Res.string.gpg_title, Icons.Default.Key),
    SSH_KEY(Res.string.generator_ssh_key, Res.string.generator_ssh_key, Icons.Default.Key),
}

@Composable
internal fun GeneratorIntegerSlider(
    label: String,
    value: Int,
    onValueChange: (Int) -> Unit,
    valueRange: IntRange,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val minValue = valueRange.first
    val maxValue = valueRange.last
    val coercedValue = value.coerceIn(minValue, maxValue)
    val sliderSteps = (maxValue - minValue - 1).coerceAtLeast(0)
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    var isEditing by remember { mutableStateOf(false) }
    var editingFieldWasFocused by remember { mutableStateOf(false) }
    var inputValue by remember { mutableStateOf(TextFieldValue(coercedValue.toString())) }
    val valueText = coercedValue.toString()
    val valueIndex = label.lastIndexOf(valueText)
    val labelPrefix = if (valueIndex >= 0) label.substring(0, valueIndex) else "$label: "
    val labelSuffix = if (valueIndex >= 0) label.substring(valueIndex + valueText.length) else ""
    val maxDigits = maxValue.toString().length.coerceAtLeast(1)

    fun finishEditing() {
        val committedValue = inputValue.text
            .toIntOrNull()
            ?.coerceIn(minValue, maxValue)
            ?: coercedValue
        if (committedValue != value) {
            onValueChange(committedValue)
        }
        inputValue = TextFieldValue(committedValue.toString())
        isEditing = false
        keyboardController?.hide()
    }

    LaunchedEffect(coercedValue, isEditing) {
        if (!isEditing && inputValue.text.toIntOrNull() != coercedValue) {
            inputValue = TextFieldValue(coercedValue.toString())
        }
    }

    LaunchedEffect(isEditing) {
        if (isEditing) {
            editingFieldWasFocused = false
            inputValue = TextFieldValue(
                text = coercedValue.toString(),
                selection = TextRange(0, coercedValue.toString().length)
            )
            withFrameNanos { }
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    Column(
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .then(
                        if (enabled && !isEditing) {
                            Modifier.clickable { isEditing = true }
                        } else {
                            Modifier
                        }
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = labelPrefix,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                    }
                )
                Box(
                    modifier = Modifier.widthIn(min = 32.dp, max = 80.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (isEditing && enabled) {
                        BasicTextField(
                            value = inputValue,
                            onValueChange = { raw ->
                                val digits = raw.text.filter(Char::isDigit).take(maxDigits)
                                inputValue = TextFieldValue(
                                    text = digits,
                                    selection = TextRange(digits.length)
                                )
                                digits.toIntOrNull()
                                    ?.coerceIn(minValue, maxValue)
                                    ?.let { if (it != value) onValueChange(it) }
                            },
                            modifier = Modifier
                                .widthIn(min = 32.dp, max = 80.dp)
                                .focusRequester(focusRequester)
                                .onFocusChanged { focusState ->
                                    if (focusState.isFocused) {
                                        editingFieldWasFocused = true
                                    } else if (editingFieldWasFocused && isEditing) {
                                        finishEditing()
                                    }
                                },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            ),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = { finishEditing() }
                            )
                        )
                    } else {
                        Text(
                            text = valueText,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (enabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                            }
                        )
                    }
                }
                if (labelSuffix.isNotEmpty()) {
                    Text(
                        text = labelSuffix,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (enabled) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        }
                    )
                }
            }
        }
        Slider(
            value = coercedValue.toFloat(),
            onValueChange = {
                onValueChange(it.roundToInt().coerceIn(minValue, maxValue))
                if (!isEditing) {
                    inputValue = TextFieldValue(it.roundToInt().coerceIn(minValue, maxValue).toString())
                }
            },
            valueRange = minValue.toFloat()..maxValue.toFloat(),
            steps = sliderSteps,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled
        )
    }
}

@Composable
internal fun GeneratorTypeSplitButton(
    selectedGenerator: GeneratorMode,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onGenerateCurrent: () -> Unit,
    onSelectType: (GeneratorMode) -> Unit,
    reduceAnimations: Boolean = false,
    generationEnabled: Boolean = true,
) {

    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = if (reduceAnimations) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "generator_split_rotation"
    )

    Box(modifier = Modifier.wrapContentSize(Alignment.TopStart)) {
        MaterialTheme(motionScheme = if (reduceAnimations) com.monicapass.kmp.ui.ReducedMaterialMotion else MaterialTheme.motionScheme) {
            SplitButtonLayout(
                leadingButton = {
                    SplitButtonDefaults.TonalLeadingButton(onClick = onGenerateCurrent, enabled = generationEnabled,
                        modifier = Modifier.testTag("generator-type-action")) {
                        Icon(Icons.Default.Refresh, null, Modifier.size(SplitButtonDefaults.LeadingIconSize))
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text(stringResource(selectedGenerator.label))
                    }
                },
                trailingButton = {
                    SplitButtonDefaults.TonalTrailingButton(checked = expanded, onCheckedChange = onExpandedChange,
                        modifier = Modifier.testTag("generator-type-menu")) {
                        Icon(Icons.Default.ExpandMore, stringResource(Res.string.generator_switch_type),
                            Modifier.size(SplitButtonDefaults.TrailingIconSize).graphicsLayer { rotationZ = rotation })
                    }
                },
            )
        }

        GeneratorTypeMenu(selectedGenerator, expanded, onExpandedChange, onSelectType)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopGeneratorActions(
    mode: GeneratorMode,
    busy: Boolean,
    onSelect: (GeneratorMode) -> Unit,
    onGenerate: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 260.dp * LocalDensity.current.fontScale
        val actionWidth = maxWidth * 0.58f
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                FilledTonalButton(
                    onClick = { expanded = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("generator-type-menu"),
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    if (!compact) {
                        Icon(mode.icon, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(stringResource(mode.label), Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Default.ExpandMore, stringResource(Res.string.generator_switch_type), Modifier.size(20.dp))
                }
                GeneratorTypeMenu(mode, expanded, { expanded = it }) {
                    expanded = false
                    onSelect(it)
                }
            }
            Button(
                onClick = onGenerate,
                enabled = !busy,
                modifier = Modifier.widthIn(min = minOf(120.dp, actionWidth), max = actionWidth).heightIn(min = 48.dp).testTag("generator-type-action"),
                shapes = ButtonDefaults.shapes(),
                contentPadding = PaddingValues(horizontal = if (compact) 12.dp else 22.dp, vertical = 10.dp),
            ) {
                if (!compact) {
                    Icon(Icons.Default.Refresh, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(stringResource(Res.string.generator_action), style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun GeneratorTypeMenu(
    selectedGenerator: GeneratorMode,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onSelectType: (GeneratorMode) -> Unit,
) {
    MonicaDropdownMenu(
        expanded = expanded,
        onDismissRequest = { onExpandedChange(false) },
        modifier = Modifier.width(240.dp),
        offset = DpOffset(x = 0.dp, y = 10.dp),
        style = MonicaMenuStyle.CHOICE) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            GeneratorMode.entries.forEach { type ->
                GeneratorModeMenuItem(
                    title = stringResource(type.label),
                    selected = type == selectedGenerator,
                    icon = type.icon,
                    onClick = { onSelectType(type) }
                )
            }
        }
    }
}

@Composable
private fun GeneratorModeMenuItem(
    title: String,
    selected: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    com.monicapass.kmp.ui.components.MonicaDropdownMenuItem(
        text = { Text(title) },
        leadingIcon = { Icon(icon, null) },
        selected = selected,
        onClick = onClick,
    )
}
