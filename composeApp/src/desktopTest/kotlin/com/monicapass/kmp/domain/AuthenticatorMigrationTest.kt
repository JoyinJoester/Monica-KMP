package com.monicapass.kmp.domain

import org.junit.Test
import kotlin.test.*

class AuthenticatorMigrationTest {
    @Test fun twoFasPreservesHotpAndRejectsEncryptedOrPartlyInvalidBackups() {
        val row = """{"name":"Lab","secret":"jbswy3dpehpk3pxp","otp":{"tokenType":"HOTP","counter":12345678901,"account":"dev","algorithm":"SHA512","digits":8}}"""
        fun parse(source: String) = decodeAuthenticatorBackup(source.encodeToByteArray(), { "id" }, 1000)
        val item = parse("""{"schemaVersion":4,"services":[$row]}""").single()
        kotlin.test.assertEquals(VaultAuthenticatorData("JBSWY3DPEHPK3PXP", issuer = "Lab", accountName = "dev",
            algorithm = "SHA512", digits = 8, counter = 12345678901, otpType = VaultOtpType.HOTP), item.authenticator)
        listOf(
            """{"schemaVersion":4,"services":[$row],"servicesEncrypted":"invalid"}""",
            """{"schemaVersion":4,"services":[$row,{}]}""",
            """{"schemaVersion":4,"services":[$row]}""".replace("HOTP", "UNKNOWN"),
            """{"schemaVersion":4,"services":[$row]}""".replace("SHA512", "UNKNOWN"),
            """{"version":1,"db":"encrypted"}""",
            """{"version":1,"db":{"entries":[]}}""",
        ).forEach { bad ->
            val error = kotlin.test.assertFailsWith<AuthenticatorMigrationException> { parse(bad) }
            kotlin.test.assertEquals(AuthenticatorMigrationFailure.BACKUP, error.reason)
            kotlin.test.assertEquals("BACKUP", error.message)
        }
    }

    @Test fun syntheticBatchPreservesNamesAlgorithmsDigitsCounterAndActualCode() {
        val items = GoogleMigrationFixture.items()
        assertEquals(listOf("Example", "Counter"), items.map { it.title })
        val first = requireNotNull(items[0].authenticator)
        assertEquals("first@example.test", first.accountName)
        assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", first.secret)
        assertEquals("287082", generateVaultOtp(first, 59))
        val second = requireNotNull(items[1].authenticator)
        assertEquals(VaultOtpType.HOTP, second.otpType)
        assertEquals("SHA512", second.algorithm)
        assertEquals(8, second.digits)
        assertEquals(9L, second.counter)
        assertEquals(30, second.period)
    }

    @Test fun singleEntryUsesSingleDraftAndBase64VariantsMatch() {
        val payload = GoogleMigrationFixture.payload(listOf(GoogleMigrationFixture.first))
        val expected = parseAuthenticatorMigration(GoogleMigrationFixture.uri(payload))
        assertEquals(expected, parseAuthenticatorMigration(GoogleMigrationFixture.uri(payload, urlSafe = true, padded = false)))
        assertIs<QrImportPreview.Authenticator>(parseQrImport(GoogleMigrationFixture.uri(payload), { "one" }, 1_000))
    }

    @Test fun malformedOrUnsupportedEntryRejectsWholeBatchWithoutBarcodeFallback() {
        fun bad(reason: AuthenticatorMigrationFailure, payload: ByteArray) {
            assertEquals(reason, assertFailsWith<AuthenticatorMigrationException> {
                parseQrImport(GoogleMigrationFixture.uri(payload), { error("Invalid payload must not allocate IDs") }, 1_000)
            }.reason)
        }
        bad(AuthenticatorMigrationFailure.ALGORITHM, GoogleMigrationFixture.payload(listOf(GoogleMigrationFixture.first, GoogleMigrationFixture.otp(algorithm = 4))))
        bad(AuthenticatorMigrationFailure.DIGITS, GoogleMigrationFixture.payload(listOf(GoogleMigrationFixture.otp(digits = 0))))
        bad(AuthenticatorMigrationFailure.OTP_TYPE, GoogleMigrationFixture.payload(listOf(GoogleMigrationFixture.otp(type = 9))))
        bad(AuthenticatorMigrationFailure.MISSING_NAME, GoogleMigrationFixture.payload(listOf(GoogleMigrationFixture.otp(account = "", issuer = ""))))
        bad(AuthenticatorMigrationFailure.VERSION, GoogleMigrationFixture.payload(version = 3))
        bad(AuthenticatorMigrationFailure.MULTIPLE_QR, GoogleMigrationFixture.payload(batchSize = 2))
        bad(AuthenticatorMigrationFailure.MALFORMED, GoogleMigrationFixture.payload(batchSize = 2, batchIndex = 2))
    }

    @Test fun overflowTruncationDuplicateKnownFieldsAndInvalidUtf8AreRejected() {
        val malformed = listOf(
            byteArrayOf(10, 127, 1),
            byteArrayOf(10) + GoogleMigrationFixture.message { varint(0x1_0000_0000L) },
            byteArrayOf(0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 0x80.toByte(), 2),
            GoogleMigrationFixture.payload() + byteArrayOf(16, 1),
            GoogleMigrationFixture.payload(listOf(GoogleMigrationFixture.first + byteArrayOf(32, 1))),
            GoogleMigrationFixture.payload(listOf(GoogleMigrationFixture.message { bytes(1, byteArrayOf(1)); bytes(2, byteArrayOf(0xc3.toByte(), 0x28)); number(4, 1); number(5, 1); number(6, 2) })),
            GoogleMigrationFixture.payload(listOf(GoogleMigrationFixture.otp(counter = -1))),
        )
        malformed.forEach { assertFailsWith<AuthenticatorMigrationException> { parseAuthenticatorMigration(GoogleMigrationFixture.uri(it)) } }
        val uri = GoogleMigrationFixture.uri()
        listOf("$uri&data=AAAA", "$uri#fragment", uri.replace("offline", "online"), "otpauth-migration://offline?data=%zz").forEach {
            assertFailsWith<AuthenticatorMigrationException> { parseAuthenticatorMigration(it) }
        }
    }

    @Test fun payloadCountTextSecretAndUriLimitsAreEnforced() {
        val payloads = listOf(
            GoogleMigrationFixture.payload(List(257) { GoogleMigrationFixture.first }),
            GoogleMigrationFixture.payload(listOf(GoogleMigrationFixture.otp(secret = ByteArray(1025) { 1 }))),
            GoogleMigrationFixture.payload(listOf(GoogleMigrationFixture.otp(account = "a".repeat(4097)))),
        )
        payloads.forEach { assertEquals(AuthenticatorMigrationFailure.TOO_LARGE,
            assertFailsWith<AuthenticatorMigrationException> { parseAuthenticatorMigration(GoogleMigrationFixture.uri(it)) }.reason) }
        assertEquals(AuthenticatorMigrationFailure.TOO_LARGE,
            assertFailsWith<AuthenticatorMigrationException> { parseAuthenticatorMigration("otpauth-migration://offline?data=" + "A".repeat(65536)) }.reason)
    }

    @Test fun unknownFieldsAreSkippedAndDuplicateReviewIgnoresNamesButPreservesCounterDifferences() {
        val payload = GoogleMigrationFixture.payload() + GoogleMigrationFixture.message { bytes(20, byteArrayOf(1, 2)); number(21, 7) }
        assertEquals(GoogleMigrationFixture.items(), GoogleMigrationFixture.items(payload))
        val source = GoogleMigrationFixture.items()
        val duplicate = source[0].copy(id = "renamed", title = "Other name", authenticator = source[0].authenticator!!.copy(issuer = "Different", accountName = "Different"))
        val existing = source[1].copy(id = "existing", categoryId = "another-category")
        val plan = buildAuthenticatorMigrationPlan(source + duplicate, listOf(existing), 1)
        assertEquals(setOf("renamed"), plan.duplicateIds)
        assertEquals(setOf("existing"), plan.existingIds[source[1].id])
        val existingData = requireNotNull(existing.authenticator)
        assertFalse(sameMigrationAuthenticator(existingData, existingData.copy(counter = 10)))
        assertTrue(migrationExistingIds(source[1], listOf(existing.copy(isDeleted = true), existing.copy(keepassDatabaseId = 5))).isEmpty())
    }
}
