package com.monicapass.kmp.domain

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class GeneratorStrengthTest {
    @Test fun dictionaryPasswordRemainsWeak() = runBlocking {
        assertEquals(GeneratorStrengthLevel.WEAK, measureGeneratorStrength("password").level)
        assertEquals(GeneratorStrengthLevel.VERY_WEAK, measureGeneratorStrength("").level)
    }

    @Test fun originalPassphraseThresholdsOverrideCharacterEntropy() = runBlocking {
        val words = setOf("alpha", "bravo", "charlie", "delta", "echo", "foxtrot")
        assertEquals(GeneratorStrengthLevel.WEAK, measureGeneratorStrength("alpha-bravo", words).level)
        assertEquals(GeneratorStrengthLevel.FAIR, measureGeneratorStrength("alpha-bravo-charlie-delta", words).level)
        assertEquals(GeneratorStrengthLevel.STRONG, measureGeneratorStrength("alpha-bravo-charlie-delta-echo", words).level)
        assertEquals(GeneratorStrengthLevel.VERY_STRONG, measureGeneratorStrength("alpha-bravo-charlie-delta-echo-foxtrot8", words).level)
    }

    @Test fun originalLongValueBoundSkipsExpensiveMatcher() = runBlocking {
        assertEquals(GeneratorStrength(GeneratorStrengthLevel.VERY_STRONG, 100), measureGeneratorStrength("Abcdefghijklmnopqrstuvwxyz0123456789!@"))
    }
}
