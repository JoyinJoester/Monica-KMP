package com.monicapass.kmp.exchange

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PasswordCsvCodecTest {
    @Test
    fun rfc4180FixturePreservesQuotesCommasAndMultilineFields() {
        val encoded = checkNotNull(
            javaClass.classLoader.getResourceAsStream("fixtures/passwords-rfc4180.csv"),
        ).use { it.readBytes() }

        val records = PasswordCsvCodec.decode(encoded)

        assertEquals(2, records.size)
        assertEquals("Account, Primary", records[0].title)
        assertEquals("p\"ass", records[0].password)
        assertEquals("line one\nline two", records[0].notes)
        assertEquals(true, records[0].isFavorite)
    }

    @Test
    fun encodeDecodeRoundTripPreservesSensitiveText() {
        val records = listOf(
            PasswordCsvRecord(
                title = "Account",
                username = "user",
                password = "secret,with,commas",
                website = "https://example.com",
                notes = "first\nsecond",
                category = "Work",
                isFavorite = true,
            ),
        )

        assertEquals(records, PasswordCsvCodec.decode(PasswordCsvCodec.encode(records)))
    }

    @Test
    fun malformedQuotedCsvIsRejected() {
        assertFailsWith<IllegalArgumentException> {
            PasswordCsvCodec.decode("name,password\n\"unterminated,secret".encodeToByteArray())
        }
    }
}
