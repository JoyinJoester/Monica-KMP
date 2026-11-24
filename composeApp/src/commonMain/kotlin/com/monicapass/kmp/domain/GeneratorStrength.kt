package com.monicapass.kmp.domain

enum class GeneratorStrengthLevel { VERY_WEAK, WEAK, FAIR, STRONG, VERY_STRONG }

data class GeneratorStrength(val level: GeneratorStrengthLevel, val score: Int)

/** Original strength thresholds. Dictionary/pattern measurement runs away from the UI thread. */
expect suspend fun measureGeneratorStrength(value: String, wordList: Set<String> = emptySet()): GeneratorStrength
