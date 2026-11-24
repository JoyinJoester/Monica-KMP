package com.monicapass.kmp.ui.generator

import androidx.compose.runtime.*
import com.monicapass.kmp.domain.GeneratorUiPreferences

@Stable
internal class GeneratorForm(saved: GeneratorUiPreferences) {
    var mode by mutableStateOf(runCatching { GeneratorMode.valueOf(saved.mode) }.getOrDefault(GeneratorMode.PASSWORD))
    var length by mutableIntStateOf(saved.length)
    var wordLength by mutableIntStateOf(saved.wordPasswordLength)
    var pinLength by mutableIntStateOf(saved.pinLength)
    var wordCount by mutableIntStateOf(saved.wordCount)
    var separator by mutableStateOf(saved.separator)
    var passphraseSeparator by mutableStateOf(saved.passphraseSeparator)
    var uppercase by mutableStateOf(saved.uppercase)
    var lowercase by mutableStateOf(saved.lowercase)
    var digits by mutableStateOf(saved.digits)
    var wordFirstLetterUppercase by mutableStateOf(saved.wordFirstLetterUppercase)
    var wordIncludeNumbers by mutableStateOf(saved.wordIncludeNumbers)
    var symbols by mutableStateOf(saved.symbols)
    var excludeSimilar by mutableStateOf(saved.excludeSimilar)
    var excludeAmbiguous by mutableStateOf(saved.excludeAmbiguous)
    var customSymbols by mutableStateOf(saved.customSymbols)
    var uppercaseMin by mutableIntStateOf(saved.uppercaseMin)
    var lowercaseMin by mutableIntStateOf(saved.lowercaseMin)
    var digitsMin by mutableIntStateOf(saved.digitsMin)
    var symbolsMin by mutableIntStateOf(saved.symbolsMin)
    var segmentLength by mutableIntStateOf(saved.wordPasswordSegmentLength)
    var separatorCounts by mutableStateOf(saved.separatorCountsTowardsLength)
    var capitalize by mutableStateOf(saved.passphraseCapitalize)
    var includeNumber by mutableStateOf(saved.passphraseIncludeNumber)
    var customWord by mutableStateOf(saved.passphraseCustomWord)
    var customWords by mutableStateOf(saved.passphraseCustomWords)
    var sshAlgorithm by mutableStateOf(saved.sshAlgorithm)
    var sshBits by mutableIntStateOf(saved.sshRsaBits)
    var sshComment by mutableStateOf(saved.sshComment)
    var symbolExclusionMode by mutableStateOf(saved.useSymbolExclusionMode)
    var excludedSymbols by mutableStateOf(saved.excludedSymbols)
    var analyzeCommon by mutableStateOf(saved.analyzeCommonPasswords)
    var analyzeWeight by mutableIntStateOf(saved.analyzeWeight)
    var gpgName by mutableStateOf("")
    var gpgEmail by mutableStateOf("")
    var gpgBits by mutableIntStateOf(3072)
    var gpgDays by mutableIntStateOf(365)
    var gpgPassphrase by mutableStateOf("")
    var gpgValidationAttempted by mutableStateOf(false)
    val gpgNameInvalid: Boolean get() = gpgValidationAttempted && !isValidGeneratorGpgName(gpgName.trim())
    val gpgEmailInvalid: Boolean get() = gpgValidationAttempted && !isValidGeneratorGpgEmail(gpgEmail.trim())

    val allowedSymbols: String get() = if (symbolExclusionMode) DEFAULT_SYMBOLS.filterNot { it in excludedSymbols } else customSymbols
    val filteredSymbols: String get() = allowedSymbols.toList().distinct().joinToString("")
        .let { if (excludeSimilar) it.filterNot { c -> c in "0OlI1" } else it }
        .let { if (excludeAmbiguous) it.filterNot { c -> c in "{}[]()/~`'" } else it }

    fun preferences(current: GeneratorUiPreferences) = current.copy(
        mode = mode.name, length = length, wordPasswordLength = wordLength, pinLength = pinLength,
        wordCount = wordCount, separator = separator, passphraseSeparator = passphraseSeparator,
        uppercase = uppercase, lowercase = lowercase, digits = digits, symbols = symbols,
        wordFirstLetterUppercase = wordFirstLetterUppercase, wordIncludeNumbers = wordIncludeNumbers,
        excludeSimilar = excludeSimilar, excludeAmbiguous = excludeAmbiguous, customSymbols = customSymbols,
        uppercaseMin = uppercaseMin, lowercaseMin = lowercaseMin, digitsMin = digitsMin, symbolsMin = symbolsMin,
        wordPasswordSegmentLength = segmentLength, separatorCountsTowardsLength = separatorCounts,
        passphraseCapitalize = capitalize, passphraseIncludeNumber = includeNumber,
        passphraseCustomWord = customWord, passphraseCustomWords = customWords,
        sshAlgorithm = sshAlgorithm, sshRsaBits = sshBits, sshComment = sshComment,
        useSymbolExclusionMode = symbolExclusionMode, excludedSymbols = excludedSymbols,
        analyzeCommonPasswords = analyzeCommon, analyzeWeight = analyzeWeight,
    )

    companion object { const val DEFAULT_SYMBOLS = "!@#\$%^&*()_+-=[]{}|;:,.<>?" }
}
