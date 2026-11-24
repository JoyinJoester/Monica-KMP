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

        // Git may check this text fixture out as LF or CRLF. Exercise both actual inputs,
        // and require the quoted field to retain the exact newline it was given.
        val lfFixture = encoded.decodeToString().replace("\r\n", "\n")
        listOf("\n", "\r\n").forEach { newline ->
            val input = lfFixture.replace("\n", newline).encodeToByteArray()
            val records = PasswordCsvCodec.decode(input)

            assertEquals(2, records.size)
            assertEquals("Account, Primary", records[0].title)
            assertEquals("p\"ass", records[0].password)
            assertEquals("line one${newline}line two", records[0].notes)
            assertEquals(true, records[0].isFavorite)
        }
    }

    @Test
    fun encodeDecodeRoundTripPreservesSensitiveText() {
        val records = listOf(
            PasswordCsvRecord(
                title = "Account",
                username = "user",
                password = "secret,with,commas",
                website = "https://example.com",
                notes = "first\nsecond\r\nthird\rfourth",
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
