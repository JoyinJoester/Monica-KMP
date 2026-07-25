package com.monicapass.kmp.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GeneratedSecretAnalysisTest {
    @Test
    fun mixedLongSecretIsRatedAboveShortPin() {
        val strong = analyzeGeneratedSecret("A7!mQ2@vR9#xL4\$p")
        val pin = analyzeGeneratedSecret("123456")

        assertTrue(strong.score > pin.score)
        assertTrue(strong.entropyBits > pin.entropyBits)
        assertEquals(4, strong.characterClassCount)
    }

    @Test
    fun repeatedRunsReduceScore() {
        val repeated = analyzeGeneratedSecret("aaaaaaaaaaaaaaaa")
        val varied = analyzeGeneratedSecret("azbycxdwevfugths")

        assertTrue(repeated.hasRepeatedRun)
        assertTrue(repeated.score < varied.score)
    }
}
