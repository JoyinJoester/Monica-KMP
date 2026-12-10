package com.monicapass.kmp.ui.generator

import com.monicapass.kmp.ui.components.rowMarker
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.remember
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.monicapass.kmp.ui.components.MonicaExposedDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.secondary.AuthenticatorExpandableContent
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun GeneratorOptions(form: GeneratorForm, busy: Boolean, reduceAnimations: Boolean) = with(form) {
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(if (desktop) 0.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(if (desktop) 14.dp else 12.dp),
    ) {
        if (desktop) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    modifier = Modifier.size(38.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(mode.icon, null, Modifier.size(19.dp))
                    }
                }
                Text(
                    text = stringResource(if (mode == GeneratorMode.GPG_KEY) Res.string.gpg_options else mode.title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            Text(stringResource(if (mode == GeneratorMode.GPG_KEY) Res.string.gpg_options else mode.title), style = MaterialTheme.typography.titleLarge)
        }
        when (mode) {
            GeneratorMode.PASSWORD -> {
                GeneratorSectionContainer(desktop) {
                    GeneratorIntegerSlider(stringResource(Res.string.length_label, length), length, { length = it }, 4..128)
                }
                GeneratorSectionContainer(desktop) {
                    Text(
                        stringResource(Res.string.character_types),
                        style = if (desktop) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                        fontWeight = if (desktop) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (desktop) colors.primary else colors.onSurface,
                    )
                    GeneratorCheckbox(stringResource(Res.string.include_uppercase), uppercase) { uppercase = it }
                    if (desktop) HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.22f))
                    GeneratorCheckbox(stringResource(Res.string.include_lowercase), lowercase) { lowercase = it }
                    if (desktop) HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.22f))
                    GeneratorCheckbox(stringResource(Res.string.include_numbers), digits) { digits = it }
                    if (desktop) HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.22f))
                    GeneratorCheckbox(stringResource(Res.string.include_symbols), symbols) { symbols = it; if (!it) symbolsMin = 0 }
                }
                GeneratorAdvancedOptions {
                var expanded by remember { mutableStateOf(false) }
                val symbolsSurfaceShape = if (desktop) RoundedCornerShape(16.dp) else RoundedCornerShape(12.dp)
                Surface(
                    Modifier.fillMaxWidth().padding(horizontal = if (desktop) 0.dp else 16.dp, vertical = 4.dp),
                    shape = symbolsSurfaceShape,
                    color = if (desktop) colors.surfaceContainer else colors.surfaceContainerLow,
                    border = if (desktop) desktopCardBorder() else null,
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(stringResource(Res.string.generator_symbols_setup), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                                Text(stringResource(Res.string.generator_effective_symbols, filteredSymbols.ifEmpty { "-" }), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                            IconButton(onClick = { expanded = !expanded }, enabled = symbols) { Icon(if (expanded) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore, stringResource(Res.string.generator_symbols_setup)) }
                        }
                        AuthenticatorExpandableContent(expanded, reduceAnimations) {
                            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (desktop) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                                    ) {
                                        ToggleButton(
                                            checked = symbolExclusionMode,
                                            onCheckedChange = { symbolExclusionMode = true },
                                            enabled = symbols,
                                            shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                                            colors = ToggleButtonDefaults.colors(
                                                containerColor = colors.surfaceContainerHigh,
                                                contentColor = colors.onSurfaceVariant,
                                                checkedContainerColor = colors.secondaryContainer,
                                                checkedContentColor = colors.onSecondaryContainer,
                                            ),
                                            modifier = Modifier.weight(1f),
                                        ) { Text(stringResource(Res.string.generator_symbols_mode_exclude)) }
                                        ToggleButton(
                                            checked = !symbolExclusionMode,
                                            onCheckedChange = { symbolExclusionMode = false; if (customSymbols.isEmpty()) customSymbols = GeneratorForm.DEFAULT_SYMBOLS },
                                            enabled = symbols,
                                            shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                                            colors = ToggleButtonDefaults.colors(
                                                containerColor = colors.surfaceContainerHigh,
                                                contentColor = colors.onSurfaceVariant,
                                                checkedContainerColor = colors.secondaryContainer,
                                                checkedContentColor = colors.onSecondaryContainer,
                                            ),
                                            modifier = Modifier.weight(1f),
                                        ) { Text(stringResource(Res.string.generator_symbols_mode_whitelist)) }
                                    }
                                } else {
                                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                                        SegmentedButton(symbolExclusionMode, { symbolExclusionMode = true }, SegmentedButtonDefaults.itemShape(0, 2), enabled = symbols) { Text(stringResource(Res.string.generator_symbols_mode_exclude)) }
                                        SegmentedButton(!symbolExclusionMode, { symbolExclusionMode = false; if (customSymbols.isEmpty()) customSymbols = GeneratorForm.DEFAULT_SYMBOLS }, SegmentedButtonDefaults.itemShape(1, 2), enabled = symbols) { Text(stringResource(Res.string.generator_symbols_mode_whitelist)) }
                                    }
                                }
                                if (symbolExclusionMode) {
                                    Text(stringResource(Res.string.generator_symbols_exclude_hint), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedButton(onClick = { excludedSymbols = "" }, enabled = symbols, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.generator_custom_symbols_reset)) }
                                        OutlinedButton(onClick = { excludedSymbols = "&!" }, enabled = symbols, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.generator_exclude_amp_bang)) }
                                    }
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        GeneratorForm.DEFAULT_SYMBOLS.forEach { symbol ->
                                            FilterChip(
                                                selected = symbol in excludedSymbols,
                                                onClick = { excludedSymbols = if (symbol in excludedSymbols) excludedSymbols.replace(symbol.toString(), "") else excludedSymbols + symbol },
                                                enabled = symbols,
                                                shape = CircleShape,
                                                label = { Text(symbol.toString()) },
                                            )
                                        }
                                    }
                                } else {
                                    OutlinedTextField(customSymbols, { customSymbols = it.take(128) }, enabled = symbols, label = { Text(stringResource(Res.string.generator_custom_symbols_label)) }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                                    TextButton(onClick = { customSymbols = GeneratorForm.DEFAULT_SYMBOLS }, enabled = symbols) { Text(stringResource(Res.string.generator_custom_symbols_reset)) }
                                }
                                if (symbols && filteredSymbols.isEmpty()) Text(stringResource(Res.string.generator_custom_symbols_empty_error), color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
                GeneratorCheckbox(stringResource(Res.string.generator_exclude_similar), excludeSimilar) { excludeSimilar = it }
                GeneratorCheckbox(stringResource(Res.string.generator_exclude_ambiguous), excludeAmbiguous) { excludeAmbiguous = it }
                GeneratorCheckbox(stringResource(Res.string.analyze_common_passwords), analyzeCommon) { analyzeCommon = it }
                if (analyzeCommon) {
                    Text(stringResource(Res.string.analyze_common_passwords_desc), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp))
                    GeneratorIntegerSlider(stringResource(Res.string.analyze_weight_label, analyzeWeight), analyzeWeight, { analyzeWeight = it }, 0..100, Modifier.padding(start = 12.dp))
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = if (desktop) 6.dp else 0.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.generator_require_symbol), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(symbols && symbolsMin > 0, { if (it) { symbols = true; symbolsMin = symbolsMin.coerceAtLeast(1) } else symbolsMin = 0 }, enabled = symbols || symbolsMin > 0)
                }
                Text(
                    stringResource(Res.string.minimum_characters_requirement),
                    style = if (desktop) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                    fontWeight = if (desktop) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (desktop) colors.primary else colors.onSurface,
                )
                GeneratorIntegerSlider(stringResource(Res.string.min_uppercase, uppercaseMin), uppercaseMin, { uppercaseMin = it }, 0..10, enabled = uppercase)
                GeneratorIntegerSlider(stringResource(Res.string.min_lowercase, lowercaseMin), lowercaseMin, { lowercaseMin = it }, 0..10, enabled = lowercase)
                GeneratorIntegerSlider(stringResource(Res.string.min_numbers, digitsMin), digitsMin, { digitsMin = it }, 0..10, enabled = digits)
                GeneratorIntegerSlider(stringResource(Res.string.min_symbols, symbolsMin), symbolsMin, { symbolsMin = it }, 0..10, enabled = symbols)
                }

            }
            GeneratorMode.WORD_PASSWORD -> {
                GeneratorSectionContainer(desktop) {
                    GeneratorIntegerSlider(stringResource(Res.string.length_label, wordLength), wordLength, { wordLength = it }, 4..128)
                    GeneratorIntegerSlider(stringResource(Res.string.generator_segment_length) + ": $segmentLength", segmentLength, { segmentLength = it }, 0..20)
                }
                GeneratorSectionContainer(desktop) {
                    GeneratorCheckbox(stringResource(Res.string.generator_first_letter_uppercase), wordFirstLetterUppercase) { wordFirstLetterUppercase = it }
                    if (desktop) HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.22f))
                    GeneratorCheckbox(stringResource(Res.string.generator_include_numbers_in_password), wordIncludeNumbers) { wordIncludeNumbers = it }
                    if (desktop) HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.22f))
                    GeneratorCheckbox(stringResource(Res.string.generator_separator_counts_towards_length), separatorCounts) { separatorCounts = it }
                    GeneratorTextField(separator, { separator = it.take(1) }, stringResource(Res.string.generator_custom_separator))
                }
            }
            GeneratorMode.PASSPHRASE -> {
                GeneratorSectionContainer(desktop) {
                    GeneratorIntegerSlider(stringResource(Res.string.word_count, wordCount), wordCount, { wordCount = it }, 1..20)
                    GeneratorTextField(passphraseSeparator, { passphraseSeparator = it.take(8) }, stringResource(Res.string.generator_custom_separator))
                }
                GeneratorSectionContainer(desktop) {
                    GeneratorCheckbox(stringResource(Res.string.capitalize_first_letter), capitalize) { capitalize = it }
                    if (desktop) HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.22f))
                    GeneratorCheckbox(stringResource(Res.string.generator_include_numbers), includeNumber) { includeNumber = it }
                }
                GeneratorSectionContainer(desktop) {
                    GeneratorTextField(customWord, { customWord = it.take(128) }, stringResource(Res.string.custom_word_optional))
                    OutlinedTextField(customWords, { customWords = it.take(16_384) }, label = { Text(stringResource(Res.string.kmp_generator_custom_word_list)) }, minLines = 3, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                }
            }
            GeneratorMode.PIN -> {
                GeneratorSectionContainer(desktop) {
                    GeneratorIntegerSlider(stringResource(Res.string.generator_pin_length) + ": $pinLength", pinLength, { pinLength = it }, 3..9)
                }
            }
            GeneratorMode.SSH_KEY -> {
                GeneratorSectionContainer(desktop) {
                    GeneratorDropdown(stringResource(Res.string.ssh_key_algorithm_label), sshAlgorithm, listOf("ED25519" to "Ed25519", "RSA" to "RSA"), !busy) { sshAlgorithm = it }
                    if (sshAlgorithm == "RSA") GeneratorDropdown(stringResource(Res.string.ssh_key_size_label), sshBits.toString(), listOf(2048, 3072, 4096).map { it to it.toString() }, !busy) { sshBits = it }
                }
            }
            GeneratorMode.GPG_KEY -> {
                GeneratorSectionContainer(desktop) {
                    OutlinedTextField(gpgName, { gpgName = it }, enabled = !busy, singleLine = true,
                        shape = RoundedCornerShape(14.dp), leadingIcon = { Icon(Icons.Default.Person, null) },
                        isError = gpgNameInvalid,
                        supportingText = { if (gpgNameInvalid) Text(stringResource(Res.string.migration_gpg_name_invalid)) },
                        label = { Text(stringResource(Res.string.gpg_name)) }, modifier = Modifier.fillMaxWidth().testTag("gpg_name"))
                    OutlinedTextField(gpgEmail, { gpgEmail = it }, enabled = !busy, singleLine = true,
                        shape = RoundedCornerShape(14.dp), leadingIcon = { Icon(Icons.Default.Email, null) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        isError = gpgEmailInvalid,
                        supportingText = { if (gpgEmailInvalid) Text(stringResource(Res.string.migration_gpg_email_invalid)) },
                        label = { Text(stringResource(Res.string.gpg_email)) }, modifier = Modifier.fillMaxWidth().testTag("gpg_email"))
                }
                GeneratorSectionContainer(desktop) {
                    GeneratorDropdown(stringResource(Res.string.ssh_key_algorithm_label), "RSA $gpgBits", listOf(3072, 4096).map { it to "RSA $it" }, !busy) { gpgBits = it }
                    val expiry = listOf(365, 730, 0).map { it to if (it == 0) stringResource(Res.string.gpg_no_expiry) else stringResource(Res.string.gpg_days, it) }
                    GeneratorDropdown(stringResource(Res.string.gpg_expiry), expiry.first { it.first == gpgDays }.second, expiry, !busy) { gpgDays = it }
                    var visible by remember { mutableStateOf(false) }
                    OutlinedTextField(gpgPassphrase, { gpgPassphrase = it }, enabled = !busy, label = { Text(stringResource(Res.string.gpg_passphrase)) }, singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Lock, null) },
                        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().testTag("gpg_passphrase"), shape = RoundedCornerShape(14.dp),
                        trailingIcon = { IconButton(onClick = { visible = !visible }) { Icon(if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility, stringResource(if (visible) Res.string.hide_password else Res.string.show_password)) } })
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.GeneratorSectionContainer(desktop: Boolean, content: @Composable ColumnScope.() -> Unit) {
    if (!desktop) {
        content(this)
        return
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = DesktopExpressive.pane,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = desktopCardBorder(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

@Composable
private fun GeneratorCheckbox(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    val source = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().rowMarker(source).toggleable(value = checked, role = Role.Checkbox,
        interactionSource = source, indication = null, onValueChange = onChecked).heightIn(min = 44.dp).padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onCheckedChange = null); Spacer(Modifier.width(8.dp)); Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun GeneratorTextField(value: String, change: (String) -> Unit, label: String, enabled: Boolean = true) {
    OutlinedTextField(value, change, enabled = enabled, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> GeneratorDropdown(label: String, value: String, options: List<Pair<T, String>>, enabled: Boolean, select: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded, { if (enabled) expanded = it }) {
        OutlinedTextField(value, {}, readOnly = true, enabled = enabled, label = { Text(label) }, shape = RoundedCornerShape(14.dp),
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) }, modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = enabled))
        MonicaExposedDropdownMenu(expanded, { expanded = false }) { options.forEach { (id, title) -> MonicaDropdownMenuItem(text = { Text(title) }, onClick = { expanded = false; select(id) },
            selected = value == title) } }
    }
}

/** Keep the everyday length/character controls visible; detailed rules retain their live form state. */
@Composable
private fun GeneratorAdvancedOptions(content: @Composable () -> Unit) {
    if (!com.monicapass.kmp.ui.desktop.isDesktopUi) {
        content()
        return
    }
    var expanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = DesktopExpressive.pane,
        color = colors.surfaceContainerLow,
        border = desktopCardBorder(),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth().testTag("generator-advanced-options")) {
                Text(stringResource(Res.string.advanced_options), Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Icon(if (expanded) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore, null)
            }
            if (expanded) {
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.22f))
                content()
            }
        }
    }
}
