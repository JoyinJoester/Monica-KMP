package com.monicapass.kmp.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WordPasswordTest {
    @Test
    fun appliesCapitalizationNumbersAndSegmentation() {
        val result = buildWordPassword(
            words = listOf("apple", "banana", "cherry", "orange"),
            numberSuffix = "42",
            policy = WordPasswordPolicy(length = 16, segmentLength = 4, separator = "-"),
        )

        assertTrue(result.first().isUpperCase())
        assertTrue(result.replace("-", "").endsWith("42"))
        assertEquals(listOf(4, 4, 4, 4), result.split("-").map(String::length))
    }

    @Test
    fun countedSeparatorKeepsRequestedLength() {
        val result = buildWordPassword(
            words = listOf("apple", "banana", "cherry"),
            numberSuffix = "",
            policy = WordPasswordPolicy(
                length = 12,
                includeNumbers = false,
                separator = ".",
                separatorCountsTowardsLength = true,
                segmentLength = 4,
            ),
        )

        assertEquals(12, result.length)
    }
}
