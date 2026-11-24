package com.monicapass.kmp.domain

import com.nulabinc.zxcvbn.Zxcvbn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.log2
import kotlin.math.pow

private val generatorZxcvbn by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { Zxcvbn() }
private val generatorDigits = Regex("[0-9]")
private val generatorSeparators = Regex("[^a-zA-Z0-9]")
private const val generatorSymbols = "!@#\$%^&*()_+-=[]{}|;:,.<>?"

actual suspend fun measureGeneratorStrength(value: String, wordList: Set<String>): GeneratorStrength = withContext(Dispatchers.Default) {
    if (value.isEmpty()) return@withContext GeneratorStrength(GeneratorStrengthLevel.VERY_WEAK, 0)
    val seconds = passphraseSeconds(value, wordList) ?: if (value.length > 32) entropySeconds(value) else
        runCatching { generatorZxcvbn.measure(value).crackTimeSeconds.offlineSlowHashing1e4perSecond.toLong().coerceAtLeast(0) }
            .getOrElse { entropySeconds(value) }
    when {
        seconds <= 1_000L -> GeneratorStrength(GeneratorStrengthLevel.WEAK, 10)
        seconds <= 100_000L -> GeneratorStrength(GeneratorStrengthLevel.FAIR, 35)
        seconds <= 100_000_000_000L -> GeneratorStrength(GeneratorStrengthLevel.STRONG, 75)
        else -> GeneratorStrength(GeneratorStrengthLevel.VERY_STRONG, 100)
    }
}

private fun entropySeconds(value: String): Long {
    val size = (if (value.any(Char::isLowerCase)) 26 else 0) + (if (value.any(Char::isUpperCase)) 26 else 0) +
        (if (value.any(Char::isDigit)) 10 else 0) + (if (value.any { it in generatorSymbols }) generatorSymbols.length else 0) +
        (if (value.any { !it.isLetterOrDigit() && it !in generatorSymbols }) 10 else 0)
    val entropy = if (size > 0) value.length * log2(size.toDouble()) else 0.0
    return when { entropy <= 0 -> 0L; entropy > 60 -> 100_000_000_001L; else -> (2.0.pow(entropy) / 1e4).toLong().coerceAtLeast(1) }
}

private fun passphraseSeconds(value: String, wordList: Set<String>): Long? {
    val parts = value.splitToSequence(generatorSeparators).filter(String::isNotEmpty).toList()
    if (wordList.isEmpty() || parts.size < 2 || parts.any { it.length < 3 }) return null
    if (parts.first().replace(generatorDigits, "").lowercase() !in wordList || parts.last().replace(generatorDigits, "").lowercase() !in wordList) return null
    val hasDigit = generatorDigits.containsMatchIn(value)
    return when {
        parts.size <= 3 -> 1_000L
        parts.size <= 4 -> if (hasDigit) 1_000_000L else 100_000L
        parts.size <= 5 -> if (hasDigit) 100_000_000_000L else 1_000_000L
        parts.size <= 6 -> if (hasDigit) 100_000_000_001L else 100_000_000_000L
        else -> 100_000_000_001L
    }
}
