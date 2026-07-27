package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PasswordGeneratorPolicy
import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.domain.GeneratorUiPreferences
import com.monicapass.kmp.domain.GeneratedSecretAnalysis
import com.monicapass.kmp.domain.GeneratedSecretStrength
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.WordPasswordPolicy
import com.monicapass.kmp.domain.analyzeGeneratedSecret
import com.monicapass.kmp.domain.buildWordPassword
import com.monicapass.kmp.platform.SshKeyAlgorithm
import com.monicapass.kmp.platform.SshKeyRequest
import com.monicapass.kmp.platform.SshKeyResult
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private enum class GeneratorMode(val label: StringResource) {
    PASSWORD(Res.string.history_type_symbol),
    WORD_PASSWORD(Res.string.history_type_password),
    PASSPHRASE(Res.string.history_type_passphrase),
    PIN(Res.string.history_type_pin),
    SSH_KEY(Res.string.generator_ssh_key),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GeneratorVaultScreen(state: VaultAppState, modifier: Modifier = Modifier) {
    val savedPreferences = state.generatorPreferences
    var mode by remember(savedPreferences.mode) {
        mutableStateOf(runCatching { GeneratorMode.valueOf(savedPreferences.mode) }.getOrDefault(GeneratorMode.PASSWORD))
    }
    var length by remember(savedPreferences.length) { mutableFloatStateOf(savedPreferences.length.toFloat()) }
    var wordCount by remember(savedPreferences.wordCount) { mutableFloatStateOf(savedPreferences.wordCount.toFloat()) }
    var separator by remember(savedPreferences.separator) { mutableStateOf(savedPreferences.separator) }
    var sshAlgorithm by remember(savedPreferences.sshAlgorithm) {
        mutableStateOf(runCatching { SshKeyAlgorithm.valueOf(savedPreferences.sshAlgorithm) }.getOrDefault(SshKeyAlgorithm.ED25519))
    }
    var sshRsaBits by remember(savedPreferences.sshRsaBits) { mutableStateOf(savedPreferences.sshRsaBits) }
    var sshComment by remember(savedPreferences.sshComment) { mutableStateOf(savedPreferences.sshComment) }
    var sshResult by remember { mutableStateOf<SshKeyResult?>(null) }
    var sshGenerating by remember { mutableStateOf(false) }
    var sshError by remember { mutableStateOf<String?>(null) }
    var sshPrivateVisible by remember { mutableStateOf(false) }
    var sshSaved by remember { mutableStateOf(false) }
    var uppercase by remember(savedPreferences.uppercase) { mutableStateOf(savedPreferences.uppercase) }
    var lowercase by remember(savedPreferences.lowercase) { mutableStateOf(savedPreferences.lowercase) }
    var digits by remember(savedPreferences.digits) { mutableStateOf(savedPreferences.digits) }
    var symbols by remember(savedPreferences.symbols) { mutableStateOf(savedPreferences.symbols) }
    var excludeSimilar by remember(savedPreferences.excludeSimilar) { mutableStateOf(savedPreferences.excludeSimilar) }
    var excludeAmbiguous by remember(savedPreferences.excludeAmbiguous) { mutableStateOf(savedPreferences.excludeAmbiguous) }
    var customSymbols by remember(savedPreferences.customSymbols) { mutableStateOf(savedPreferences.customSymbols) }
    var uppercaseMin by remember(savedPreferences.uppercaseMin) { mutableFloatStateOf(savedPreferences.uppercaseMin.toFloat()) }
    var lowercaseMin by remember(savedPreferences.lowercaseMin) { mutableFloatStateOf(savedPreferences.lowercaseMin.toFloat()) }
    var digitsMin by remember(savedPreferences.digitsMin) { mutableFloatStateOf(savedPreferences.digitsMin.toFloat()) }
    var symbolsMin by remember(savedPreferences.symbolsMin) { mutableFloatStateOf(savedPreferences.symbolsMin.toFloat()) }
    var wordPasswordSegmentLength by remember(savedPreferences.wordPasswordSegmentLength) {
        mutableFloatStateOf(savedPreferences.wordPasswordSegmentLength.toFloat())
    }
    var separatorCountsTowardsLength by remember(savedPreferences.separatorCountsTowardsLength) {
        mutableStateOf(savedPreferences.separatorCountsTowardsLength)
    }
    var passphraseCapitalize by remember(savedPreferences.passphraseCapitalize) { mutableStateOf(savedPreferences.passphraseCapitalize) }
    var passphraseIncludeNumber by remember(savedPreferences.passphraseIncludeNumber) { mutableStateOf(savedPreferences.passphraseIncludeNumber) }
    var passphraseCustomWord by remember(savedPreferences.passphraseCustomWord) { mutableStateOf(savedPreferences.passphraseCustomWord) }
    var passphraseCustomWords by remember(savedPreferences.passphraseCustomWords) { mutableStateOf(savedPreferences.passphraseCustomWords) }
    var generated by remember { mutableStateOf("") }
    var generatorError by remember { mutableStateOf<String?>(null) }
    var showHistory by remember { mutableStateOf(false) }
    var historyFilter by remember { mutableStateOf<String?>(null) }
    var generatorMenuExpanded by remember { mutableStateOf(false) }
    val history = state.generatorHistory
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    val sshKeyFallbackTitle = stringResource(Res.string.entry_type_ssh_key)
    val sshGenerationFailedMessage = stringResource(Res.string.ssh_key_generate_failed)
    val chooseCharacterTypeMessage = stringResource(Res.string.kmp_generator_choose_character_type)
    val minimumTooLargeMessage = stringResource(Res.string.kmp_generator_minimum_too_large)

    fun persistGeneratorPreferences() {
        state.updateGeneratorPreferences(
            GeneratorUiPreferences(
                mode = mode.name,
                length = length.toInt().coerceIn(8, 128),
                wordCount = wordCount.toInt().coerceIn(2, 24),
                separator = separator,
                sshAlgorithm = sshAlgorithm.name,
                sshRsaBits = sshRsaBits,
                sshComment = sshComment,
                uppercase = uppercase,
                lowercase = lowercase,
                digits = digits,
                symbols = symbols,
                excludeSimilar = excludeSimilar,
                excludeAmbiguous = excludeAmbiguous,
                customSymbols = customSymbols,
                uppercaseMin = uppercaseMin.toInt().coerceAtLeast(0),
                lowercaseMin = lowercaseMin.toInt().coerceAtLeast(0),
                digitsMin = digitsMin.toInt().coerceAtLeast(0),
                symbolsMin = symbolsMin.toInt().coerceAtLeast(0),
                wordPasswordSegmentLength = wordPasswordSegmentLength.toInt().coerceIn(0, 16),
                separatorCountsTowardsLength = separatorCountsTowardsLength,
                passphraseCapitalize = passphraseCapitalize,
                passphraseIncludeNumber = passphraseIncludeNumber,
                passphraseCustomWord = passphraseCustomWord,
                passphraseCustomWords = passphraseCustomWords,
            ),
        )
    }

    fun regenerate() {
        persistGeneratorPreferences()
        if (mode == GeneratorMode.SSH_KEY) {
            if (sshGenerating || !state.sshKeyGenerationAvailable) return
            scope.launch {
                sshGenerating = true
                sshError = null
                sshSaved = false
                sshPrivateVisible = false
                runCatching {
                    state.generateSshKey(
                        SshKeyRequest(
                            algorithm = sshAlgorithm,
                            rsaBits = sshRsaBits,
                            comment = sshComment,
                        ),
                    )
                }.onSuccess { sshResult = it }
                    .onFailure { sshError = it.message ?: sshGenerationFailedMessage }
                sshGenerating = false
            }
            return
        }
        if (mode == GeneratorMode.PASSWORD) {
            val enabledGroups = listOf(uppercase, lowercase, digits, symbols).count { it }
            val requiredCharacters = (if (uppercase) uppercaseMin.toInt() else 0) +
                (if (lowercase) lowercaseMin.toInt() else 0) +
                (if (digits) digitsMin.toInt() else 0) +
                (if (symbols) symbolsMin.toInt() else 0)
            when {
                enabledGroups == 0 -> {
                    generated = ""
                    generatorError = chooseCharacterTypeMessage
                    return
                }
                requiredCharacters > length.toInt() -> {
                    generated = ""
                    generatorError = minimumTooLargeMessage
                    return
                }
            }
        }
        generatorError = null
        generated = when (mode) {
            GeneratorMode.PASSWORD -> state.generatePassword(
                PasswordGeneratorPolicy(
                    length = length.toInt().coerceIn(8, 128),
                    includeUppercase = uppercase,
                    includeLowercase = lowercase,
                    includeDigits = digits,
                    includeSymbols = symbols,
                    excludeSimilar = excludeSimilar,
                    excludeAmbiguous = excludeAmbiguous,
                    customSymbols = customSymbols,
                    uppercaseMin = if (uppercase) uppercaseMin.toInt() else 0,
                    lowercaseMin = if (lowercase) lowercaseMin.toInt() else 0,
                    digitsMin = if (digits) digitsMin.toInt() else 0,
                    symbolsMin = if (symbols) symbolsMin.toInt() else 0,
                ),
            )
            GeneratorMode.WORD_PASSWORD -> {
                val targetLength = length.toInt().coerceIn(8, 64)
                val words = state.generatePassphrase(
                    wordCount = (targetLength / 5 + 2).coerceIn(2, 12),
                    separator = "\n",
                ).lines().filter(String::isNotBlank)
                buildWordPassword(
                    words = words,
                    numberSuffix = if (digits) state.generateToken(2) else "",
                    policy = WordPasswordPolicy(
                        length = targetLength,
                        firstLetterUppercase = uppercase,
                        includeNumbers = digits,
                        separator = separator,
                        separatorCountsTowardsLength = separatorCountsTowardsLength,
                        segmentLength = wordPasswordSegmentLength.toInt(),
                    ),
                )
            }
            GeneratorMode.PIN -> state.generateToken(length.toInt().coerceIn(6, 32))
            GeneratorMode.PASSPHRASE -> state.generatePassphrase(
                wordCount = wordCount.toInt().coerceIn(2, 24),
                separator = separator,
                capitalize = passphraseCapitalize,
                includeNumber = passphraseIncludeNumber,
                customWord = passphraseCustomWord.takeIf(String::isNotBlank),
                customWords = passphraseCustomWords.split('\n', ',', ';').map(String::trim).filter(String::isNotBlank),
            )
            GeneratorMode.SSH_KEY -> error("handled above")
        }
        state.recordGeneratedValue(mode.name, generated)
    }

    LaunchedEffect(
        mode,
        length,
        wordCount,
        separator,
        uppercase,
        lowercase,
        digits,
        symbols,
        excludeSimilar,
        excludeAmbiguous,
        customSymbols,
        uppercaseMin,
        lowercaseMin,
        digitsMin,
        symbolsMin,
        wordPasswordSegmentLength,
        separatorCountsTowardsLength,
        passphraseCapitalize,
        passphraseIncludeNumber,
        passphraseCustomWord,
        passphraseCustomWords,
        sshAlgorithm,
        sshRsaBits,
        sshComment,
    ) {
        kotlinx.coroutines.delay(100)
        regenerate()
    }

    @Composable
    fun GeneratorOptionsPanel() {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (mode) {
                GeneratorMode.SSH_KEY -> {
                    Text(stringResource(Res.string.generator_ssh_key), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(Res.string.ssh_key_algorithm_label), style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SshKeyAlgorithm.entries.forEach { algorithm ->
                            FilterChip(
                                selected = sshAlgorithm == algorithm,
                                onClick = { sshAlgorithm = algorithm },
                                label = { Text(if (algorithm == SshKeyAlgorithm.ED25519) "Ed25519" else "RSA") },
                            )
                        }
                    }
                    if (sshAlgorithm == SshKeyAlgorithm.RSA) {
                        Text(stringResource(Res.string.ssh_key_size_label), style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(2048, 3072, 4096).forEach { bits ->
                                FilterChip(
                                    selected = sshRsaBits == bits,
                                    onClick = { sshRsaBits = bits },
                                    label = { Text("$bits") },
                                )
                            }
                        }
                    }
                    SecondaryTextField(sshComment, { sshComment = it.take(80) }, stringResource(Res.string.ssh_key_comment))
                    Text(
                        stringResource(Res.string.kmp_ssh_private_key_warning),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                GeneratorMode.PASSPHRASE -> {
                    Text(stringResource(Res.string.passphrase_generator), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(Res.string.word_count, wordCount.toInt()), style = MaterialTheme.typography.titleMedium)
                    Slider(value = wordCount, onValueChange = { wordCount = it }, valueRange = 2f..12f, steps = 9)
                    SecondaryTextField(separator, { separator = it.take(8) }, stringResource(Res.string.generator_custom_separator))
                    GeneratorToggle(stringResource(Res.string.capitalize_first_letter), passphraseCapitalize) { passphraseCapitalize = it }
                    GeneratorToggle(stringResource(Res.string.generator_include_numbers), passphraseIncludeNumber) { passphraseIncludeNumber = it }
                    SecondaryTextField(passphraseCustomWord, { passphraseCustomWord = it.take(48) }, stringResource(Res.string.custom_word_optional))
                    SecondaryTextField(
                        passphraseCustomWords,
                        { passphraseCustomWords = it.take(2_000) },
                        stringResource(Res.string.kmp_generator_custom_word_list),
                        minLines = 3,
                    )
                }
                GeneratorMode.WORD_PASSWORD -> {
                    Text(stringResource(Res.string.history_type_password), style = MaterialTheme.typography.titleLarge)
                    Text("${stringResource(Res.string.generator_length)}: ${length.toInt().coerceIn(8, 64)}", style = MaterialTheme.typography.titleMedium)
                    Slider(value = length.coerceIn(8f, 64f), onValueChange = { length = it }, valueRange = 8f..64f, steps = 55)
                    GeneratorToggle(stringResource(Res.string.generator_first_letter_uppercase), uppercase) { uppercase = it }
                    GeneratorToggle(stringResource(Res.string.generator_include_numbers_in_password), digits) { digits = it }
                    SecondaryTextField(separator, { separator = it.take(1) }, stringResource(Res.string.generator_custom_separator))
                    Text(
                        "${stringResource(Res.string.generator_segment_length)}: " +
                            wordPasswordSegmentLength.toInt().let {
                                if (it == 0) stringResource(Res.string.notification_validator_disabled) else it.toString()
                            },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Slider(
                        value = wordPasswordSegmentLength.coerceIn(0f, 16f),
                        onValueChange = { wordPasswordSegmentLength = it },
                        valueRange = 0f..16f,
                        steps = 15,
                    )
                    GeneratorToggle(stringResource(Res.string.generator_separator_counts_towards_length), separatorCountsTowardsLength) {
                        separatorCountsTowardsLength = it
                    }
                }
                GeneratorMode.PASSWORD, GeneratorMode.PIN -> {
                    Text(
                        stringResource(if (mode == GeneratorMode.PIN) Res.string.pin_generator else Res.string.password_generator),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    val minLength = if (mode == GeneratorMode.PIN) 6f else 8f
                    val maxLength = if (mode == GeneratorMode.PIN) 32f else 64f
                    Text(
                        "${stringResource(if (mode == GeneratorMode.PIN) Res.string.generator_pin_length else Res.string.generator_length)}: " +
                            length.toInt().coerceIn(minLength.toInt(), maxLength.toInt()),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Slider(
                        value = length.coerceIn(minLength, maxLength),
                        onValueChange = { length = it },
                        valueRange = minLength..maxLength,
                        steps = (maxLength - minLength).toInt() - 1,
                    )
                    if (mode == GeneratorMode.PASSWORD) {
                        Text(stringResource(Res.string.generator_symbols_setup), style = MaterialTheme.typography.titleMedium)
                        GeneratorToggle(stringResource(Res.string.generator_include_uppercase), uppercase) { uppercase = it }
                        GeneratorToggle(stringResource(Res.string.generator_include_lowercase), lowercase) { lowercase = it }
                        GeneratorToggle(stringResource(Res.string.generator_include_numbers), digits) { digits = it }
                        GeneratorToggle(stringResource(Res.string.generator_include_symbols), symbols) { symbols = it }
                        GeneratorToggle(stringResource(Res.string.generator_exclude_similar), excludeSimilar) { excludeSimilar = it }
                        GeneratorToggle(stringResource(Res.string.generator_exclude_ambiguous), excludeAmbiguous) { excludeAmbiguous = it }
                        SecondaryTextField(
                            value = customSymbols,
                            onValueChange = { customSymbols = it.take(64) },
                            label = stringResource(Res.string.generator_custom_symbols_label),
                        )
                        Text(stringResource(Res.string.minimum_characters_requirement), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(Res.string.kmp_generator_minimum_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        GeneratorMinimumControl(stringResource(Res.string.uppercase_letters), uppercase, uppercaseMin) { uppercaseMin = it }
                        GeneratorMinimumControl(stringResource(Res.string.lowercase_letters), lowercase, lowercaseMin) { lowercaseMin = it }
                        GeneratorMinimumControl(stringResource(Res.string.numbers), digits, digitsMin) { digitsMin = it }
                        GeneratorMinimumControl(stringResource(Res.string.symbols), symbols, symbolsMin) { symbolsMin = it }
                        val report = state.passwordSecurityReport
                        Text(
                            stringResource(
                                Res.string.kmp_generator_vault_analysis,
                                report.totalPasswords,
                                report.weakCount,
                                report.reusedCount,
                                report.score,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (report.score >= 80) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        )
                    } else {
                        Text(stringResource(Res.string.kmp_generator_pin_secure_random), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    Scaffold(
        modifier = modifier,
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item("title") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(Res.string.generator_title),
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    IconButton(onClick = { showHistory = true }, enabled = history.isNotEmpty()) {
                        Icon(
                            MonicaIcons.Action.history,
                            contentDescription = stringResource(Res.string.history),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            item("mode") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = ::regenerate) {
                        Icon(MonicaIcons.Action.generate, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(mode.label))
                    }
                    Box {
                        IconButton(onClick = { generatorMenuExpanded = true }) {
                            Icon(MonicaIcons.Action.expandMore, contentDescription = stringResource(Res.string.generator_switch_type))
                        }
                        DropdownMenu(
                            expanded = generatorMenuExpanded,
                            onDismissRequest = { generatorMenuExpanded = false },
                        ) {
                            GeneratorMode.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(option.label)) },
                                    leadingIcon = {
                                        Icon(
                                            if (mode == option) MonicaIcons.Action.check else MonicaIcons.Action.generate,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        mode = option
                                        generatorMenuExpanded = false
                                    },
                                )
                            }
                        }
                    }
                }
            }
            if (mode == GeneratorMode.SSH_KEY) {
                item("ssh-result") {
                    SshKeyResultCard(
                        result = sshResult,
                        generating = sshGenerating,
                        error = sshError,
                        privateVisible = sshPrivateVisible,
                        saved = sshSaved,
                        available = state.sshKeyGenerationAvailable,
                        onTogglePrivate = { sshPrivateVisible = !sshPrivateVisible },
                        onCopyPublic = { value -> scope.launch { clipboard.copySensitive(value) } },
                        onCopyPrivate = { value -> scope.launch { clipboard.copySensitive(value) } },
                        onSave = { result ->
                            state.saveEntry(
                                null,
                                PasswordEntryDraft(
                                    title = "SSH ${result.algorithm.name} ${sshComment.ifBlank { sshKeyFallbackTitle }}",
                                    loginType = VaultEntry.LOGIN_TYPE_SSH_KEY,
                                    sshKeyData = result.toVaultPayload(),
                                ),
                            )
                            sshSaved = true
                        },
                        onGenerate = ::regenerate,
                    )
                }
            } else {
                item("generated-result") {
                    GeneratorResultCard(
                        value = generated,
                        error = generatorError,
                        onCopy = { scope.launch { clipboard.copySensitive(generated) } },
                    )
                }
            }
            item("configuration") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                ) {
                    GeneratorOptionsPanel()
                }
            }
        }
    }

    if (showHistory) {
        ModalBottomSheet(onDismissRequest = { showHistory = false }) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text(stringResource(Res.string.history), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text(stringResource(Res.string.kmp_items_count, history.size), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = state::clearGeneratedHistory, enabled = history.isNotEmpty()) {
                        Text(stringResource(Res.string.clear_history))
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = historyFilter == null,
                            onClick = { historyFilter = null },
                            label = { Text(stringResource(Res.string.filter_all)) },
                        )
                    }
                    GeneratorMode.entries.forEach { generatorMode ->
                        item {
                            FilterChip(
                                selected = historyFilter == generatorMode.name,
                                onClick = { historyFilter = generatorMode.name },
                                label = { Text(stringResource(generatorMode.label)) },
                            )
                        }
                    }
                }
                val filteredHistory = history.filter { historyFilter == null || it.mode == historyFilter }
                if (filteredHistory.isEmpty()) {
                    SecondaryEmptyState(stringResource(Res.string.no_history))
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(filteredHistory.size) { index ->
                            val value = filteredHistory[index]
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                            ) {
                                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(value.value, maxLines = 2)
                                        Text(value.mode, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    IconButton(onClick = { scope.launch { clipboard.copySensitive(value.value) } }) {
                                        Icon(MonicaIcons.Action.copy, contentDescription = stringResource(Res.string.copy))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GeneratorResultCard(
    value: String,
    error: String?,
    onCopy: () -> Unit,
) {
    var copied by remember(value) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1_500)
            copied = false
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        MonicaIcons.Action.generate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(Res.string.generated_password),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Button(
                    onClick = {
                        onCopy()
                        copied = true
                    },
                    enabled = value.isNotBlank(),
                ) {
                    Icon(
                        if (copied) MonicaIcons.Action.check else MonicaIcons.Action.copy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(if (copied) Res.string.generator_copied else Res.string.generator_copy))
                }
            }
            if (value.isBlank()) {
                Text(
                    error ?: stringResource(Res.string.generator_hint),
                    color = if (error == null) {
                        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f)
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                )
            } else {
                SelectionContainer { ColorCodedSecretText(value) }
                GeneratedSecretAnalysisCard(analyzeGeneratedSecret(value))
            }
        }
    }
}

@Composable
private fun ColorCodedSecretText(value: String) {
    val annotated = buildAnnotatedString {
        value.forEach { character ->
            val color = when {
                character.isUpperCase() -> MaterialTheme.colorScheme.primary
                character.isLowerCase() -> MaterialTheme.colorScheme.onSurface
                character.isDigit() -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.error
            }
            withStyle(SpanStyle(color = color)) { append(character) }
        }
    }
    Text(
        annotated,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun GeneratedSecretAnalysisCard(analysis: GeneratedSecretAnalysis) {
    val strengthLabel = when (analysis.strength) {
        GeneratedSecretStrength.WEAK -> stringResource(Res.string.strength_weak)
        GeneratedSecretStrength.FAIR -> stringResource(Res.string.strength_fair)
        GeneratedSecretStrength.STRONG -> stringResource(Res.string.strength_strong)
        GeneratedSecretStrength.VERY_STRONG -> stringResource(Res.string.strength_very_strong)
    }
    val strengthColor = when (analysis.strength) {
        GeneratedSecretStrength.WEAK -> MaterialTheme.colorScheme.error
        GeneratedSecretStrength.FAIR -> MaterialTheme.colorScheme.tertiary
        GeneratedSecretStrength.STRONG, GeneratedSecretStrength.VERY_STRONG -> MaterialTheme.colorScheme.primary
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.password_strength_label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text("$strengthLabel · ${analysis.score}/100", color = strengthColor, fontWeight = FontWeight.SemiBold)
        }
        LinearProgressIndicator(
            progress = { analysis.score / 100f },
            modifier = Modifier.fillMaxWidth(),
            color = strengthColor,
        )
        Text(
            stringResource(
                Res.string.kmp_generator_entropy_summary,
                analysis.entropyBits,
                analysis.characterClassCount,
                if (analysis.hasRepeatedRun) stringResource(Res.string.kmp_generator_repeated_run) else "",
            ),
            style = MaterialTheme.typography.bodySmall,
            color = if (analysis.hasRepeatedRun) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f),
        )
    }
}

@Composable
private fun GeneratorMinimumControl(
    label: String,
    enabled: Boolean,
    value: Float,
    onValueChange: (Float) -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value.toInt().toString(), style = MaterialTheme.typography.labelLarge)
        }
        Slider(
            value = value.coerceIn(0f, 16f),
            onValueChange = onValueChange,
            valueRange = 0f..16f,
            steps = 15,
            enabled = enabled,
        )
    }
}

@Composable
private fun GeneratorToggle(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label)
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SshKeyResultCard(
    result: SshKeyResult?,
    generating: Boolean,
    error: String?,
    privateVisible: Boolean,
    saved: Boolean,
    available: Boolean,
    onTogglePrivate: () -> Unit,
    onCopyPublic: (String) -> Unit,
    onCopyPrivate: (String) -> Unit,
    onSave: (SshKeyResult) -> Unit,
    onGenerate: () -> Unit,
) {
    if (!available) {
        Text(stringResource(Res.string.kmp_ssh_generation_unavailable), color = MaterialTheme.colorScheme.error)
        return
    }
    if (generating) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator()
            Text(stringResource(Res.string.ssh_key_generating))
        }
        return
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (result == null) {
        Button(onClick = onGenerate) { Text(stringResource(Res.string.ssh_key_generate)) }
        return
    }
    Text(result.fingerprintSha256, color = MaterialTheme.colorScheme.primary)
    Text("${result.algorithm.name} · ${result.keySize} bits", style = MaterialTheme.typography.bodySmall)
    Text(result.publicKeyOpenSsh, style = MaterialTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { onCopyPublic(result.publicKeyOpenSsh) }) {
            Icon(MonicaIcons.Action.copy, contentDescription = null)
            Text(stringResource(Res.string.ssh_key_copy_public))
        }
        OutlinedButton(onClick = onTogglePrivate) {
            Icon(
                if (privateVisible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                contentDescription = null,
            )
            Text(stringResource(if (privateVisible) Res.string.ssh_key_hide_private else Res.string.ssh_key_reveal_private))
        }
    }
    if (privateVisible) {
        Text(result.privateKeyPem, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        OutlinedButton(onClick = { onCopyPrivate(result.privateKeyPem) }) {
            Icon(MonicaIcons.Action.copy, contentDescription = null)
            Text(stringResource(Res.string.ssh_key_copy_private))
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { onSave(result) }) {
            Icon(MonicaIcons.Action.save, contentDescription = null)
            Text(stringResource(if (saved) Res.string.saved_to_vault else Res.string.save_to_vault))
        }
        TextButton(onClick = onGenerate) { Text(stringResource(Res.string.regenerate)) }
    }
}

private fun SshKeyResult.toVaultPayload(): String = buildString {
    appendLine("algorithm=${algorithm.name}")
    appendLine("keySize=$keySize")
    appendLine("fingerprint=$fingerprintSha256")
    appendLine("publicKey=$publicKeyOpenSsh")
    append(privateKeyPem)
}
