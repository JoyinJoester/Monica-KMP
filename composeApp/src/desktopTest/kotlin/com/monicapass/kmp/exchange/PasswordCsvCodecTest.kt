package com.monicapass.kmp.exchange

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import com.monicapass.kmp.ui.password.authenticatorCardCode

class PasswordCsvCodecTest {
    @Test fun lastPassAndBitwardenCsvPreserveGroupsAndCodesAndReportUnmappedColumns() {
        val seed = "JBSWY3DPEHPK3PXP"
        val lastPass = PasswordCsvCodec.decodeText(
            "url,username,password,extra,name,grouping,fav,totp,other\nhttps://example.org,demo,pw,notes,Demo,Work,1,$seed,unused",
            strict = true,
        )
        assertEquals(1, lastPass.omittedColumns)
        val entry = lastPass.records.single().toVaultEntry("demo")
        assertEquals("Work", entry.category)
        assertEquals("notes", entry.notes)
        assertTrue(entry.isFavorite)
        assertEquals(6, entry.authenticatorCardCode(23L)?.length)
        val uri = "otpauth://totp/Demo?secret=$seed&digits=8&period=45"
        val bitwarden = PasswordCsvCodec.decodeText(
            "folder,favorite,name,login_uri,login_username,login_password,login_totp\nWork,1,Demo,example.org,user,pw,$uri",
            strict = true,
        )
        assertEquals(uri, bitwarden.records.single().otpAuth)
        assertEquals(0, bitwarden.omittedColumns)
        for (row in listOf("bad!seed,", "$seed,$uri", ",$uri&algorithm=unknown", ",$uri&secret=$seed",
            "," + uri.replace("digits=8", "digits=abc"), "," + uri.replace("period=45", "period=0"),
            "," + uri.replace("totp/", "hotp/"), "," + uri.replace(seed, "invalid!"))) {
            assertFailsWith<IllegalArgumentException> {
                PasswordCsvCodec.decodeText("title,password,totp,login_totp\nDemo,pw,$row", strict = true)
            }
        }
    }

    @Test fun onePasswordImportPreservesMetadataAndUsesOtpParametersWithoutExportingTheSeed() {
        val uri = "otpauth://totp/Example%3Ademo?secret=JBSWY3DPEHPK3PXP&issuer=Example&algorithm=SHA256&digits=8&period=45"
        val csv = "\uFEFFTitle,Url,Username,Password,OTPAuth,Favorite,Archived,Tags,Notes\r\n" +
            "\"Demo, Work\",https://example.com,demo,\"a\"\"b\",$uri,1,true,\"team, blue\",\"one\r\ntwo\""
        val entry = PasswordCsvCodec.decode(csv.encodeToByteArray()).single().toVaultEntry("example")
        assertEquals("Demo, Work", entry.title)
        assertEquals("https://example.com", entry.website)
        assertEquals("demo", entry.username)
        assertEquals("a\"b", entry.password)
        assertEquals("one\r\ntwo", entry.notes)
        assertEquals("team, blue", entry.customFields.single().value)
        assertTrue(entry.isFavorite && entry.isArchived && entry.hasAuthenticator)
        assertEquals(uri, entry.authenticatorKey)
        assertEquals(8, entry.authenticatorCardCode(33L)?.length)
        assertEquals(entry.authenticatorCardCode(1L), entry.authenticatorCardCode(33L))
        val exported = PasswordCsvCodec.encode(listOf(PasswordCsvRecord.fromEntry(entry))).decodeToString()
        assertFalse(exported.contains("JBSWY3DPEHPK3PXP"))
    }

    @Test fun malformedOtpAuthAbortsTheImportWithoutEchoingFieldValues() {
        val csv = "Title,Password,OTPAuth\nValid,example,\nInvalid,private,otpauth://totp/example?issuer=private"
        val error = assertFailsWith<IllegalArgumentException> { PasswordCsvCodec.decode(csv.encodeToByteArray()) }
        assertFalse(error.message.orEmpty().contains("private"))
    }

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
