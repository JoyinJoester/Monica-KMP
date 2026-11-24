package com.monicapass.kmp.domain

import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.MemoryVaultStorage
import com.monicapass.kmp.vault.SecureVaultService
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PasswordGeneratorTest {
    @Test
    fun generatedPasswordIncludesEverySelectedGroupAndExcludesAmbiguousCharacters() {
        var next = 0
        val value = generateSecurePassword(PasswordGeneratorPolicy(length = 32)) {
            ByteArray(it) { (next++ % 200).toByte() }
        }

        assertEquals(32, value.length)
        assertTrue(value.any(Char::isUpperCase))
        assertTrue(value.any(Char::isLowerCase))
        assertTrue(value.any(Char::isDigit))
        assertTrue(value.any { !it.isLetterOrDigit() })
        assertFalse(value.any("0OlI1{}[]()/~`'"::contains))
    }

    @Test
    fun selectedSingleGroupIsRespected() {
        val value = generateSecurePassword(
            PasswordGeneratorPolicy(
                length = 16,
                includeUppercase = false,
                includeLowercase = false,
                includeDigits = true,
                includeSymbols = false,
            ),
        ) { byteArrayOf(7) }

        assertEquals(16, value.length)
        assertTrue(value.all(Char::isDigit))
    }

    @Test
    fun customSymbolSetIsUsedExclusivelyWhenSelected() {
        val value = generateSecurePassword(
            PasswordGeneratorPolicy(
                length = 16,
                includeUppercase = false,
                includeLowercase = false,
                includeDigits = false,
                includeSymbols = true,
                excludeAmbiguous = false,
                customSymbols = "@~",
            ),
        ) { byteArrayOf(1) }

        assertEquals(16, value.length)
        assertTrue(value.all { it == '@' || it == '~' })
    }

    @Test
    fun minimumCharacterCountsAreGuaranteed() {
        var next = 0
        val value = generateSecurePassword(
            PasswordGeneratorPolicy(
                length = 24,
                uppercaseMin = 4,
                lowercaseMin = 5,
                digitsMin = 6,
                symbolsMin = 7,
                excludeAmbiguous = false,
            ),
        ) { ByteArray(it) { (next++ % 200).toByte() } }

        assertTrue(value.count(Char::isUpperCase) >= 4)
        assertTrue(value.count(Char::isLowerCase) >= 5)
        assertTrue(value.count(Char::isDigit) >= 6)
        assertTrue(value.count { !it.isLetterOrDigit() } >= 7)
    }

    @Test
    fun invalidMinimumCountsAreRejected() {
        assertFailsWith<IllegalArgumentException> {
            PasswordGeneratorPolicy(
                length = 8,
                uppercaseMin = 3,
                lowercaseMin = 3,
                digitsMin = 3,
                symbolsMin = 3,
            )
        }
    }

    @Test
    fun serviceOnlyGeneratesWhileVaultIsUnlocked() {
        runBlocking {
            val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
            assertFailsWith<IllegalStateException> { service.generatePassword() }
            service.create("master-password")
            assertEquals(20, service.generatePassword().length)
            service.lock()
            assertFailsWith<IllegalStateException> { service.generatePassword() }
        }
    }

    @Test
    fun secureTokenAndPassphraseUseRequestedShape() {
        var next = 0
        val token = generateSecureToken(12, "0123456789") { ByteArray(it) { (next++ * 17).toByte() } }
        assertEquals(12, token.length)
        assertTrue(token.all(Char::isDigit))

        val phrase = generateSecurePassphrase(4, ".") { ByteArray(it) { (next++ * 31).toByte() } }
        assertEquals(4, phrase.split('.').size)
        assertTrue(phrase.split('.').all { it.isNotBlank() })
    }

    @Test
    fun passphraseSupportsAndroidCapitalizationNumbersAndCustomWords() {
        var next = 0
        val phrase = generateSecurePassphrase(
            wordCount = 4,
            separator = "-",
            capitalize = true,
            includeNumber = true,
            customWord = "monica",
            customWords = listOf("alpha", "beta", "gamma"),
        ) { size -> ByteArray(size) { (next++ * 13).toByte() } }

        val words = phrase.split('-')
        assertEquals(4, words.size)
        assertTrue(words.any { word -> listOf("Monica", "Alpha", "Beta", "Gamma").any(word::startsWith) })
        assertTrue(words.all { it.first().isUpperCase() })
        assertEquals(1, words.count { it.takeLast(2).all(Char::isDigit) })
    }
}
