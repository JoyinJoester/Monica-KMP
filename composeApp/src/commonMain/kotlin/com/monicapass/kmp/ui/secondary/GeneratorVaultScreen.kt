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

private enum class GeneratorMode(val label: String) {
    PASSWORD("随机密码"),
    WORD_PASSWORD("单词密码"),
    PASSPHRASE("口令短语"),
    PIN("PIN / 数字码"),
    SSH_KEY("SSH 密钥"),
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
                    .onFailure { sshError = it.message ?: "SSH 密钥生成失败" }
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
                    generatorError = "至少启用一种字符类型"
                    return
                }
                requiredCharacters > length.toInt() -> {
                    generated = ""
                    generatorError = "最少字符数量总和不能超过密码长度"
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
                    Text("SSH 密钥生成器", style = MaterialTheme.typography.titleLarge)
                    Text("算法", style = MaterialTheme.typography.titleMedium)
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
                        Text("RSA 长度", style = MaterialTheme.typography.titleMedium)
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
                    SecondaryTextField(sshComment, { sshComment = it.take(80) }, "公钥注释")
                    Text(
                        "私钥以 PKCS#8 PEM 保存。请只存入加密保险库，不要通过普通聊天或邮件发送。",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                GeneratorMode.PASSPHRASE -> {
                    Text("密码短语生成器", style = MaterialTheme.typography.titleLarge)
                    Text("词数：${wordCount.toInt()}", style = MaterialTheme.typography.titleMedium)
                    Slider(value = wordCount, onValueChange = { wordCount = it }, valueRange = 2f..12f, steps = 9)
                    SecondaryTextField(separator, { separator = it.take(8) }, "分隔符")
                    GeneratorToggle("每个单词首字母大写", passphraseCapitalize) { passphraseCapitalize = it }
                    GeneratorToggle("包含数字", passphraseIncludeNumber) { passphraseIncludeNumber = it }
                    SecondaryTextField(passphraseCustomWord, { passphraseCustomWord = it.take(48) }, "固定自定义单词（可选）")
                    SecondaryTextField(
                        passphraseCustomWords,
                        { passphraseCustomWords = it.take(2_000) },
                        "自定义助记词库（换行或逗号分隔）",
                        minLines = 3,
                    )
                }
                GeneratorMode.WORD_PASSWORD -> {
                    Text("单词密码生成器", style = MaterialTheme.typography.titleLarge)
                    Text("长度：${length.toInt().coerceIn(8, 64)}", style = MaterialTheme.typography.titleMedium)
                    Slider(value = length.coerceIn(8f, 64f), onValueChange = { length = it }, valueRange = 8f..64f, steps = 55)
                    GeneratorToggle("首字母大写", uppercase) { uppercase = it }
                    GeneratorToggle("包含数字", digits) { digits = it }
                    SecondaryTextField(separator, { separator = it.take(1) }, "分隔符（可留空）")
                    Text(
                        "分段长度：${wordPasswordSegmentLength.toInt().let { if (it == 0) "关闭" else it.toString() }}",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Slider(
                        value = wordPasswordSegmentLength.coerceIn(0f, 16f),
                        onValueChange = { wordPasswordSegmentLength = it },
                        valueRange = 0f..16f,
                        steps = 15,
                    )
                    GeneratorToggle("分隔符计入总长度", separatorCountsTowardsLength) {
                        separatorCountsTowardsLength = it
                    }
                }
                GeneratorMode.PASSWORD, GeneratorMode.PIN -> {
                    Text(
                        if (mode == GeneratorMode.PIN) "PIN 生成器" else "随机密码生成器",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    val minLength = if (mode == GeneratorMode.PIN) 6f else 8f
                    val maxLength = if (mode == GeneratorMode.PIN) 32f else 64f
                    Text("长度：${length.toInt().coerceIn(minLength.toInt(), maxLength.toInt())}", style = MaterialTheme.typography.titleMedium)
                    Slider(
                        value = length.coerceIn(minLength, maxLength),
                        onValueChange = { length = it },
                        valueRange = minLength..maxLength,
                        steps = (maxLength - minLength).toInt() - 1,
                    )
                    if (mode == GeneratorMode.PASSWORD) {
                        Text("字符类型", style = MaterialTheme.typography.titleMedium)
                        GeneratorToggle("大写字母", uppercase) { uppercase = it }
                        GeneratorToggle("小写字母", lowercase) { lowercase = it }
                        GeneratorToggle("数字", digits) { digits = it }
                        GeneratorToggle("符号", symbols) { symbols = it }
                        GeneratorToggle("排除相似字符（0 O l I 1）", excludeSimilar) { excludeSimilar = it }
                        GeneratorToggle("排除歧义符号（括号、斜线等）", excludeAmbiguous) { excludeAmbiguous = it }
                        SecondaryTextField(
                            value = customSymbols,
                            onValueChange = { customSymbols = it.take(64) },
                            label = "自定义符号（留空使用默认）",
                        )
                        Text("最少字符要求", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "各项总和不能超过密码长度；关闭的字符类型不会参与要求。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        GeneratorMinimumControl("大写", uppercase, uppercaseMin) { uppercaseMin = it }
                        GeneratorMinimumControl("小写", lowercase, lowercaseMin) { lowercaseMin = it }
                        GeneratorMinimumControl("数字", digits, digitsMin) { digitsMin = it }
                        GeneratorMinimumControl("符号", symbols, symbolsMin) { symbolsMin = it }
                        val report = state.passwordSecurityReport
                        Text(
                            "保险库密码分析：${report.totalPasswords} 项 · 弱密码 ${report.weakCount} · 重复 ${report.reusedCount} · 得分 ${report.score}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (report.score >= 80) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        )
                    } else {
                        Text("数字 PIN 使用保险库的安全随机源生成。", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        "密码生成器",
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    IconButton(onClick = { showHistory = true }, enabled = history.isNotEmpty()) {
                        Icon(
                            MonicaIcons.Action.history,
                            contentDescription = "生成历史",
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
                        Text(mode.label)
                    }
                    Box {
                        IconButton(onClick = { generatorMenuExpanded = true }) {
                            Icon(MonicaIcons.Action.expandMore, contentDescription = "切换生成器类型")
                        }
                        DropdownMenu(
                            expanded = generatorMenuExpanded,
                            onDismissRequest = { generatorMenuExpanded = false },
                        ) {
                            GeneratorMode.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option.label) },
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
                                    title = "SSH ${result.algorithm.name} ${sshComment.ifBlank { "密钥" }}",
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
                        Text("生成历史", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text("${history.size} 条", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = state::clearGeneratedHistory, enabled = history.isNotEmpty()) { Text("清空") }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { FilterChip(selected = historyFilter == null, onClick = { historyFilter = null }, label = { Text("全部") }) }
                    GeneratorMode.entries.forEach { generatorMode ->
                        item {
                            FilterChip(
                                selected = historyFilter == generatorMode.name,
                                onClick = { historyFilter = generatorMode.name },
                                label = { Text(generatorMode.label) },
                            )
                        }
                    }
                }
                val filteredHistory = history.filter { historyFilter == null || it.mode == historyFilter }
                if (filteredHistory.isEmpty()) {
                    SecondaryEmptyState("暂无生成历史")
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
                                        Icon(MonicaIcons.Action.copy, contentDescription = "复制第 ${index + 1} 条")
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
                        "生成的密码",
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
                    Text(if (copied) "已复制" else "复制")
                }
            }
            if (value.isBlank()) {
                Text(
                    error ?: "调整生成选项后会自动生成",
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
        GeneratedSecretStrength.WEAK -> "较弱"
        GeneratedSecretStrength.FAIR -> "一般"
        GeneratedSecretStrength.STRONG -> "强"
        GeneratedSecretStrength.VERY_STRONG -> "很强"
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
            Text("密码强度", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text("$strengthLabel · ${analysis.score}/100", color = strengthColor, fontWeight = FontWeight.SemiBold)
        }
        LinearProgressIndicator(
            progress = { analysis.score / 100f },
            modifier = Modifier.fillMaxWidth(),
            color = strengthColor,
        )
        Text(
            "约 ${analysis.entropyBits} bit 熵 · ${analysis.characterClassCount} 类字符" +
                if (analysis.hasRepeatedRun) " · 检测到重复/连续片段" else "",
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
        Text("当前平台不支持 SSH 密钥生成。", color = MaterialTheme.colorScheme.error)
        return
    }
    if (generating) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator()
            Text("正在生成密钥，请稍候…")
        }
        return
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (result == null) {
        Button(onClick = onGenerate) { Text("生成 SSH 密钥") }
        return
    }
    Text(result.fingerprintSha256, color = MaterialTheme.colorScheme.primary)
    Text("${result.algorithm.name} · ${result.keySize} bits", style = MaterialTheme.typography.bodySmall)
    Text(result.publicKeyOpenSsh, style = MaterialTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { onCopyPublic(result.publicKeyOpenSsh) }) {
            Icon(MonicaIcons.Action.copy, contentDescription = null)
            Text("复制公钥")
        }
        OutlinedButton(onClick = onTogglePrivate) {
            Icon(
                if (privateVisible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                contentDescription = null,
            )
            Text(if (privateVisible) "隐藏私钥" else "显示私钥")
        }
    }
    if (privateVisible) {
        Text(result.privateKeyPem, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        OutlinedButton(onClick = { onCopyPrivate(result.privateKeyPem) }) {
            Icon(MonicaIcons.Action.copy, contentDescription = null)
            Text("复制私钥")
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { onSave(result) }) {
            Icon(MonicaIcons.Action.save, contentDescription = null)
            Text(if (saved) "已保存" else "保存到保险库")
        }
        TextButton(onClick = onGenerate) { Text("重新生成") }
    }
}

private fun SshKeyResult.toVaultPayload(): String = buildString {
    appendLine("algorithm=${algorithm.name}")
    appendLine("keySize=$keySize")
    appendLine("fingerprint=$fingerprintSha256")
    appendLine("publicKey=$publicKeyOpenSsh")
    append(privateKeyPem)
}
