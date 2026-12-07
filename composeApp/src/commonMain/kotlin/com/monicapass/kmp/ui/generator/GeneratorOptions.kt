package com.monicapass.kmp.ui.generator

import com.monicapass.kmp.ui.components.rowMarker
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.remember
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.monicapass.kmp.ui.components.MonicaExposedDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.secondary.AuthenticatorExpandableContent
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun GeneratorOptions(form: GeneratorForm, busy: Boolean, reduceAnimations: Boolean) = with(form) {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(if (mode == GeneratorMode.GPG_KEY) Res.string.gpg_options else mode.title), style = MaterialTheme.typography.titleLarge)
        when (mode) {
            GeneratorMode.PASSWORD -> {
                GeneratorIntegerSlider(stringResource(Res.string.length_label, length), length, { length = it }, 4..128)
                Text(stringResource(Res.string.character_types), style = MaterialTheme.typography.titleMedium)
                GeneratorCheckbox(stringResource(Res.string.include_uppercase), uppercase) { uppercase = it }
                GeneratorCheckbox(stringResource(Res.string.include_lowercase), lowercase) { lowercase = it }
                GeneratorCheckbox(stringResource(Res.string.include_numbers), digits) { digits = it }
                GeneratorCheckbox(stringResource(Res.string.include_symbols), symbols) { symbols = it; if (!it) symbolsMin = 0 }
                GeneratorAdvancedOptions {
                var expanded by remember { mutableStateOf(false) }
                ElevatedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(Res.string.generator_symbols_setup), style = MaterialTheme.typography.titleSmall)
                                Text(stringResource(Res.string.generator_effective_symbols, filteredSymbols.ifEmpty { "-" }), style = MaterialTheme.typography.bodySmall)
                            }
                            IconButton(onClick = { expanded = !expanded }, enabled = symbols) { Icon(if (expanded) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore, stringResource(Res.string.generator_symbols_setup)) }
                        }
                        AuthenticatorExpandableContent(expanded, reduceAnimations) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                                    SegmentedButton(symbolExclusionMode, { symbolExclusionMode = true }, SegmentedButtonDefaults.itemShape(0, 2), enabled = symbols) { Text(stringResource(Res.string.generator_symbols_mode_exclude)) }
                                    SegmentedButton(!symbolExclusionMode, { symbolExclusionMode = false; if (customSymbols.isEmpty()) customSymbols = GeneratorForm.DEFAULT_SYMBOLS }, SegmentedButtonDefaults.itemShape(1, 2), enabled = symbols) { Text(stringResource(Res.string.generator_symbols_mode_whitelist)) }
                                }
                                if (symbolExclusionMode) {
                                    Text(stringResource(Res.string.generator_symbols_exclude_hint), style = MaterialTheme.typography.bodySmall)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = { excludedSymbols = "" }, enabled = symbols) { Text(stringResource(Res.string.generator_custom_symbols_reset)) }
                                        OutlinedButton(onClick = { excludedSymbols = "&!" }, enabled = symbols) { Text(stringResource(Res.string.generator_exclude_amp_bang)) }
                                    }
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        GeneratorForm.DEFAULT_SYMBOLS.forEach { symbol -> FilterChip(symbol in excludedSymbols, { excludedSymbols = if (symbol in excludedSymbols) excludedSymbols.replace(symbol.toString(), "") else excludedSymbols + symbol }, enabled = symbols, label = { Text(symbol.toString()) }) }
                                    }
                                } else {
                                    OutlinedTextField(customSymbols, { customSymbols = it.take(128) }, enabled = symbols, label = { Text(stringResource(Res.string.generator_custom_symbols_label)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
                    Text(stringResource(Res.string.analyze_common_passwords_desc), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 16.dp))
                    GeneratorIntegerSlider(stringResource(Res.string.analyze_weight_label, analyzeWeight), analyzeWeight, { analyzeWeight = it }, 0..100, Modifier.padding(start = 16.dp))
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.generator_require_symbol), Modifier.weight(1f))
                    Switch(symbols && symbolsMin > 0, { if (it) { symbols = true; symbolsMin = symbolsMin.coerceAtLeast(1) } else symbolsMin = 0 }, enabled = symbols || symbolsMin > 0)
                }
                Text(stringResource(Res.string.minimum_characters_requirement), style = MaterialTheme.typography.titleMedium)
                GeneratorIntegerSlider(stringResource(Res.string.min_uppercase, uppercaseMin), uppercaseMin, { uppercaseMin = it }, 0..10, enabled = uppercase)
                GeneratorIntegerSlider(stringResource(Res.string.min_lowercase, lowercaseMin), lowercaseMin, { lowercaseMin = it }, 0..10, enabled = lowercase)
                GeneratorIntegerSlider(stringResource(Res.string.min_numbers, digitsMin), digitsMin, { digitsMin = it }, 0..10, enabled = digits)
                GeneratorIntegerSlider(stringResource(Res.string.min_symbols, symbolsMin), symbolsMin, { symbolsMin = it }, 0..10, enabled = symbols)
                }

            }
            GeneratorMode.WORD_PASSWORD -> {
                GeneratorIntegerSlider(stringResource(Res.string.length_label, wordLength), wordLength, { wordLength = it }, 4..128)
                GeneratorCheckbox(stringResource(Res.string.generator_first_letter_uppercase), wordFirstLetterUppercase) { wordFirstLetterUppercase = it }
                GeneratorCheckbox(stringResource(Res.string.generator_include_numbers_in_password), wordIncludeNumbers) { wordIncludeNumbers = it }
                GeneratorTextField(separator, { separator = it.take(1) }, stringResource(Res.string.generator_custom_separator))
                GeneratorIntegerSlider(stringResource(Res.string.generator_segment_length) + ": $segmentLength", segmentLength, { segmentLength = it }, 0..20)
                GeneratorCheckbox(stringResource(Res.string.generator_separator_counts_towards_length), separatorCounts) { separatorCounts = it }
            }
            GeneratorMode.PASSPHRASE -> {
                GeneratorIntegerSlider(stringResource(Res.string.word_count, wordCount), wordCount, { wordCount = it }, 1..20)
                GeneratorTextField(passphraseSeparator, { passphraseSeparator = it.take(8) }, stringResource(Res.string.generator_custom_separator))
                GeneratorCheckbox(stringResource(Res.string.capitalize_first_letter), capitalize) { capitalize = it }
                GeneratorCheckbox(stringResource(Res.string.generator_include_numbers), includeNumber) { includeNumber = it }
                GeneratorTextField(customWord, { customWord = it.take(128) }, stringResource(Res.string.custom_word_optional))
                OutlinedTextField(customWords, { customWords = it.take(16_384) }, label = { Text(stringResource(Res.string.kmp_generator_custom_word_list)) }, minLines = 3, modifier = Modifier.fillMaxWidth())
            }
            GeneratorMode.PIN -> GeneratorIntegerSlider(stringResource(Res.string.generator_pin_length) + ": $pinLength", pinLength, { pinLength = it }, 3..9)
            GeneratorMode.SSH_KEY -> {
                GeneratorDropdown(stringResource(Res.string.ssh_key_algorithm_label), sshAlgorithm, listOf("ED25519" to "Ed25519", "RSA" to "RSA"), !busy) { sshAlgorithm = it }
                if (sshAlgorithm == "RSA") GeneratorDropdown(stringResource(Res.string.ssh_key_size_label), sshBits.toString(), listOf(2048, 3072, 4096).map { it to it.toString() }, !busy) { sshBits = it }
            }
            GeneratorMode.GPG_KEY -> {
                OutlinedTextField(gpgName, { gpgName = it }, enabled = !busy, singleLine = true,
                    shape = RoundedCornerShape(12.dp), leadingIcon = { Icon(Icons.Default.Person, null) },
                    isError = gpgNameInvalid,
                    supportingText = { if (gpgNameInvalid) Text(stringResource(Res.string.migration_gpg_name_invalid)) },
                    label = { Text(stringResource(Res.string.gpg_name)) }, modifier = Modifier.fillMaxWidth().testTag("gpg_name"))
                OutlinedTextField(gpgEmail, { gpgEmail = it }, enabled = !busy, singleLine = true,
                    shape = RoundedCornerShape(12.dp), leadingIcon = { Icon(Icons.Default.Email, null) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    isError = gpgEmailInvalid,
                    supportingText = { if (gpgEmailInvalid) Text(stringResource(Res.string.migration_gpg_email_invalid)) },
                    label = { Text(stringResource(Res.string.gpg_email)) }, modifier = Modifier.fillMaxWidth().testTag("gpg_email"))
                GeneratorDropdown(stringResource(Res.string.ssh_key_algorithm_label), "RSA $gpgBits", listOf(3072, 4096).map { it to "RSA $it" }, !busy) { gpgBits = it }
                val expiry = listOf(365, 730, 0).map { it to if (it == 0) stringResource(Res.string.gpg_no_expiry) else stringResource(Res.string.gpg_days, it) }
                GeneratorDropdown(stringResource(Res.string.gpg_expiry), expiry.first { it.first == gpgDays }.second, expiry, !busy) { gpgDays = it }
                var visible by remember { mutableStateOf(false) }
                OutlinedTextField(gpgPassphrase, { gpgPassphrase = it }, enabled = !busy, label = { Text(stringResource(Res.string.gpg_passphrase)) }, singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Lock, null) },
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().testTag("gpg_passphrase"), shape = RoundedCornerShape(12.dp),
                    trailingIcon = { IconButton(onClick = { visible = !visible }) { Icon(if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility, stringResource(if (visible) Res.string.hide_password else Res.string.show_password)) } })
            }
        }
    }
}

@Composable
private fun GeneratorCheckbox(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    val source = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().rowMarker(source).toggleable(value = checked, role = Role.Checkbox,
        interactionSource = source, indication = null, onValueChange = onChecked).heightIn(min = 48.dp).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onCheckedChange = null); Spacer(Modifier.width(8.dp)); Text(label, Modifier.weight(1f))
    }
}

@Composable
private fun GeneratorTextField(value: String, change: (String) -> Unit, label: String, enabled: Boolean = true) {
    OutlinedTextField(value, change, enabled = enabled, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> GeneratorDropdown(label: String, value: String, options: List<Pair<T, String>>, enabled: Boolean, select: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded, { if (enabled) expanded = it }) {
        OutlinedTextField(value, {}, readOnly = true, enabled = enabled, label = { Text(label) }, shape = RoundedCornerShape(12.dp),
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
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HorizontalDivider()
        TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth().testTag("generator-advanced-options")) {
            Text(stringResource(Res.string.advanced_options), Modifier.weight(1f))
            Icon(if (expanded) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore, null)
        }
        if (expanded) content()
    }
}
