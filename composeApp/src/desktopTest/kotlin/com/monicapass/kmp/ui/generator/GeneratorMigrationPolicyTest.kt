package com.monicapass.kmp.ui.generator

import com.monicapass.kmp.domain.GeneratorUiPreferences
import com.monicapass.kmp.domain.originalGeneratorDefaults
import com.monicapass.kmp.platform.keys.GpgKeyGenerator
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GeneratorMigrationPolicyTest {
    @Test
    fun oldSnapshotLoadsIndependentWordDefaultsWithoutChangingSymbolOptions() {
        val oldDefaults = Json.decodeFromString<GeneratorUiPreferences>("{}")
        assertEquals(20, oldDefaults.length)
        assertTrue(oldDefaults.excludeSimilar)
        assertTrue(oldDefaults.excludeAmbiguous)
        assertEquals(listOf(1, 1, 1, 1), listOf(oldDefaults.uppercaseMin, oldDefaults.lowercaseMin, oldDefaults.digitsMin, oldDefaults.symbolsMin))
        assertEquals(50, oldDefaults.analyzeWeight)
        assertEquals("-", oldDefaults.separator)
        val old = Json.decodeFromString<GeneratorUiPreferences>("""{"uppercase":false,"digits":false,"length":37}""")
        assertFalse(old.uppercase)
        assertFalse(old.digits)
        assertEquals(37, old.length)
        assertFalse(old.wordFirstLetterUppercase)
        assertTrue(old.wordIncludeNumbers)
        val independent = old.copy(wordFirstLetterUppercase = true, wordIncludeNumbers = false)
        assertEquals(independent, Json.decodeFromString<GeneratorUiPreferences>(Json.encodeToString(independent)))
    }

    @Test
    fun newVaultDefaultsMatchAllOriginalGeneratorModesWithoutChangingLegacyDecodeDefaults() {
        val fresh = originalGeneratorDefaults()
        assertEquals("PASSWORD", fresh.mode)
        assertEquals(12, fresh.length)
        assertTrue(fresh.uppercase && fresh.lowercase && fresh.digits && fresh.symbols)
        assertFalse(fresh.excludeSimilar || fresh.excludeAmbiguous || fresh.analyzeCommonPasswords)
        assertEquals(60, fresh.analyzeWeight)
        assertEquals(listOf(0, 0, 0, 0), listOf(fresh.uppercaseMin, fresh.lowercaseMin, fresh.digitsMin, fresh.symbolsMin))
        assertTrue(fresh.useSymbolExclusionMode)
        assertEquals("", fresh.excludedSymbols)
        assertEquals("!@#\$%^&*()_+-=[]{}|;:,.<>?", fresh.customSymbols)
        assertEquals(12, fresh.wordPasswordLength)
        assertFalse(fresh.wordFirstLetterUppercase)
        assertTrue(fresh.wordIncludeNumbers)
        assertEquals("", fresh.separator)
        assertFalse(fresh.separatorCountsTowardsLength)
        assertEquals(0, fresh.wordPasswordSegmentLength)
        assertEquals(5, fresh.wordCount)
        assertEquals("-", fresh.passphraseSeparator)
        assertFalse(fresh.passphraseCapitalize || fresh.passphraseIncludeNumber)
        assertEquals("", fresh.passphraseCustomWord)
        assertEquals("", fresh.passphraseCustomWords)
        assertEquals(6, fresh.pinLength)
        assertEquals("ED25519", fresh.sshAlgorithm)
        assertEquals(3072, fresh.sshRsaBits)
        assertEquals("", fresh.sshComment)
        val gpg = GeneratorForm(fresh)
        assertEquals("", gpg.gpgName)
        assertEquals("", gpg.gpgEmail)
        assertEquals("", gpg.gpgPassphrase)
        assertEquals(3072, gpg.gpgBits)
        assertEquals(365, gpg.gpgDays)
    }

    @Test
    fun sharedGpgValidationMatchesActualKeyGeneratorAtIdentityBoundaries() {
        val names = listOf("", " ", "Synthetic Name", "名字", "a".repeat(128), "a".repeat(129), "a<b", "a>b", "a\nb", "a\u0000b")
        names.forEach { assertEquals(GpgKeyGenerator.isValidName(it), isValidGeneratorGpgName(it), "Name boundary") }
        val emails = listOf("", "synthetic@example.invalid", "a+b@example.invalid", "no-at", "a@@b.invalid", "a@host", "a b@c.invalid", "<a@b.invalid>", "a@b.invalid\n", "a".repeat(242) + "@b.invalid", "a".repeat(245) + "@b.invalid")
        emails.forEach { assertEquals(GpgKeyGenerator.isValidEmail(it), isValidGeneratorGpgEmail(it), "Email boundary") }
        assertTrue(isValidGeneratorGpgName("Synthetic Name"))
        assertFalse(isValidGeneratorGpgName("a<b"))
        assertTrue(isValidGeneratorGpgEmail(""))
        assertFalse(isValidGeneratorGpgEmail("a@host"))
    }
}
