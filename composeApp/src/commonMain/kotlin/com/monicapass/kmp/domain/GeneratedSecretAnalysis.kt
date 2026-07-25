package com.monicapass.kmp.domain

import kotlin.math.ln
import kotlin.math.roundToInt

enum class GeneratedSecretStrength {
    WEAK,
    FAIR,
    STRONG,
    VERY_STRONG,
}

data class GeneratedSecretAnalysis(
    val score: Int,
    val entropyBits: Int,
    val strength: GeneratedSecretStrength,
    val characterClassCount: Int,
    val hasRepeatedRun: Boolean,
)

fun analyzeGeneratedSecret(value: String): GeneratedSecretAnalysis {
    if (value.isEmpty()) {
        return GeneratedSecretAnalysis(0, 0, GeneratedSecretStrength.WEAK, 0, false)
    }
    val hasLower = value.any(Char::isLowerCase)
    val hasUpper = value.any(Char::isUpperCase)
    val hasDigit = value.any(Char::isDigit)
    val symbolCount = value.filterNot(Char::isLetterOrDigit).toSet().size
    val poolSize = (if (hasLower) 26 else 0) +
        (if (hasUpper) 26 else 0) +
        (if (hasDigit) 10 else 0) +
        symbolCount.coerceAtLeast(if (symbolCount > 0) 10 else 0)
    val entropy = if (poolSize > 1) value.length * (ln(poolSize.toDouble()) / ln(2.0)) else 0.0
    val normalized = value.lowercase()
    val repeatedRun = Regex("(.)\\1{2,}").containsMatchIn(value) ||
        listOf("123456", "654321", "abcdef", "qwerty").any(normalized::contains)
    val diversity = listOf(hasLower, hasUpper, hasDigit, symbolCount > 0).count { it }
    val rawScore = (entropy / 1.15).roundToInt() + (diversity - 1).coerceAtLeast(0) * 4 - if (repeatedRun) 18 else 0
    val score = rawScore.coerceIn(0, 100)
    val strength = when {
        score < 35 -> GeneratedSecretStrength.WEAK
        score < 60 -> GeneratedSecretStrength.FAIR
        score < 85 -> GeneratedSecretStrength.STRONG
        else -> GeneratedSecretStrength.VERY_STRONG
    }
    return GeneratedSecretAnalysis(
        score = score,
        entropyBits = entropy.roundToInt().coerceAtLeast(0),
        strength = strength,
        characterClassCount = diversity,
        hasRepeatedRun = repeatedRun,
    )
}
