package com.monicapass.kmp.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VaultOtpGeneratorTest {
    private val rfcSecret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"

    @Test
    fun rfc4226HotpReferenceVectors() {
        val expected = listOf(
            "755224",
            "287082",
            "359152",
            "969429",
            "338314",
            "254676",
            "287922",
            "162583",
            "399871",
            "520489",
        )

        assertEquals(
            expected,
            expected.indices.map { counter ->
                generateVaultOtp(
                    VaultAuthenticatorData(
                        secret = rfcSecret,
                        otpType = VaultOtpType.HOTP,
                        counter = counter.toLong(),
                    ),
                    currentSeconds = 0,
                )
            },
        )
    }

    @Test
    fun rfc6238Sha1TotpReferenceVectors() {
        val vectors = linkedMapOf(
            59L to "94287082",
            1_111_111_109L to "07081804",
            1_111_111_111L to "14050471",
            1_234_567_890L to "89005924",
            2_000_000_000L to "69279037",
            20_000_000_000L to "65353130",
        )

        vectors.forEach { (seconds, expected) ->
            assertEquals(
                expected,
                generateVaultOtp(
                    VaultAuthenticatorData(
                        secret = rfcSecret,
                        digits = 8,
                        algorithm = "SHA1",
                    ),
                    currentSeconds = seconds,
                ),
            )
        }
    }

    @Test
    fun hotpHasNoCountdownAndTimedCodesUseConfiguredPeriods() {
        assertEquals(
            0,
            vaultOtpRemainingSeconds(
                VaultAuthenticatorData(rfcSecret, otpType = VaultOtpType.HOTP),
                currentSeconds = 17,
            ),
        )
        assertEquals(
            13,
            vaultOtpRemainingSeconds(
                VaultAuthenticatorData(rfcSecret, period = 30),
                currentSeconds = 17,
            ),
        )
    }

    @Test
    fun steamAcceptsAndroidMaFileBase64SecretFormats() {
        val expected = generateVaultOtp(
            VaultAuthenticatorData(secret = rfcSecret, otpType = VaultOtpType.STEAM),
            currentSeconds = 59,
        )

        assertEquals(
            expected,
            generateVaultOtp(
                VaultAuthenticatorData(
                    secret = "steam://MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=",
                    otpType = VaultOtpType.STEAM,
                ),
                currentSeconds = 59,
            ),
        )
        assertEquals(
            expected,
            generateVaultOtp(
                VaultAuthenticatorData(
                    secret = "",
                    otpType = VaultOtpType.STEAM,
                    steamSharedSecretBase64 = "MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=",
                ),
                currentSeconds = 59,
            ),
        )
    }

    @Test
    fun copyPolicyUsesNextTimedCodeOnlyInsideFiveSecondWindow() {
        val data = VaultAuthenticatorData(secret = rfcSecret, period = 30)

        assertEquals(generateVaultOtp(data, 24), vaultOtpCodeForCopy(data, 24, true))
        assertEquals(generateVaultOtp(data, 30), vaultOtpCodeForCopy(data, 25, true))
        assertEquals(generateVaultOtp(data, 30), vaultOtpCodeForCopy(data, 29, true))
        assertEquals(generateVaultOtp(data, 29), vaultOtpCodeForCopy(data, 29, false))
    }

    @Test
    fun copyPolicyNeverAdvancesHotp() {
        val data = VaultAuthenticatorData(secret = rfcSecret, otpType = VaultOtpType.HOTP, counter = 2)

        assertEquals(generateVaultOtp(data, 0), vaultOtpCodeForCopy(data, 0, true))
    }
    @Test
    fun mobileOtpUsesFirstSixHexCharactersAndTenSecondSteps() {
        // Official MobileOTP.java: MD5(epoch/10 + secret + PIN).asHex().substring(0, 6).
        // Fixed expected values independently calculated with Python hashlib.
        val data = VaultAuthenticatorData("0123456789abcdef", otpType = VaultOtpType.MOTP, pin = "1234", period = 60)
        val expected = mapOf(0L to "41e571", 9L to "41e571", 10L to "1c50d9", 59L to "3982c0", 1234567890L to "f41e13")
        expected.forEach { (seconds, code) -> assertEquals(code, generateVaultOtp(data, seconds)) }
        assertEquals(1, vaultOtpRemainingSeconds(data, 9))
        assertEquals(10, vaultOtpRemainingSeconds(data, 10))
        assertEquals("1c50d9", vaultOtpCodeForCopy(data, 9, true))
    }

    @Test
    fun steamMatchesIndependentHmacVector() {
        val data = VaultAuthenticatorData("steam://MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=", otpType = VaultOtpType.STEAM)
        assertEquals("PV9M4", generateVaultOtp(data, 59))
        assertEquals(1, vaultOtpRemainingSeconds(data.copy(period = 60), 59))
    }

    @Test
    fun numericOtpMatchesAndroidForMixedDigitsAndPartialBase32Bytes() {
        // Android uses the complete bytes D6 F9 DF from the valid symbols 23456.
        for (type in listOf(VaultOtpType.TOTP, VaultOtpType.HOTP, VaultOtpType.YANDEX)) {
            val data = VaultAuthenticatorData("1023408956", otpType = type, counter = 1, yandexAndroidTotp = true)
            assertEquals("313546", generateVaultOtp(data, 59), type.name)
        }
    }

    @Test
    fun invalidCredentialsNeverProducePlausibleOrCopyableCodes() {
        val invalid = listOf(
            VaultAuthenticatorData("!"),
            VaultAuthenticatorData("A"),
            VaultAuthenticatorData("01989"),
            VaultAuthenticatorData(rfcSecret, algorithm = "UNKNOWN"),
            VaultAuthenticatorData(rfcSecret, period = 0),
            VaultAuthenticatorData(rfcSecret, otpType = VaultOtpType.HOTP, counter = -1),
            VaultAuthenticatorData("steam://c2VjcmV0", otpType = VaultOtpType.STEAM),
            VaultAuthenticatorData(rfcSecret + "1", otpType = VaultOtpType.STEAM),
            VaultAuthenticatorData("0123456789abcdef", otpType = VaultOtpType.MOTP, pin = "abc1"),
        )
        invalid.forEach { data ->
            assertEquals(VaultOtpFailure.INVALID_CREDENTIAL, evaluateVaultOtp(data, 59).failure)
            assertNull(evaluateVaultOtp(data, 59).code)
            assertEquals("", vaultOtpCodeForCopy(data, 59, true))
        }
    }

    @Test
    fun yandexIsExplicitlyUnsupportedWithoutChangingStoredData() {
        val data = VaultAuthenticatorData(rfcSecret, otpType = VaultOtpType.YANDEX, pin = "1234")
        assertEquals(VaultOtpFailure.UNSUPPORTED_TYPE, evaluateVaultOtp(data, 59).failure)
        assertEquals("", generateVaultOtp(data, 59))
        assertEquals(rfcSecret, data.secret)
        assertEquals("1234", data.pin)
        assertEquals(0, vaultOtpRemainingSeconds(data, 59))
    }

    @Test
    fun androidCompatibilityModesMatchIndependentVectors() {
        val yandex = VaultAuthenticatorData(rfcSecret, otpType = VaultOtpType.YANDEX, yandexAndroidTotp = true, digits = 10)
        assertEquals("1094287082", generateVaultOtp(yandex, 59))
        assertEquals("7082", generateVaultOtp(yandex.copy(digits = 4, period = 301), 301))
        assertEquals(1, vaultOtpRemainingSeconds(yandex, 59))
        assertEquals("", generateVaultOtp(yandex.copy(pin = "1234"), 59))
        val mobile = VaultAuthenticatorData("0123456789abcdef", otpType = VaultOtpType.MOTP, pin = "1234")
        assertEquals("398209", generateVaultOtp(mobile.copy(mobileOtpAndroidDigits = true), 59))
        assertEquals("3982c0", generateVaultOtp(mobile, 59))
    }

    @Test
    fun exportOnlyOffersTypesRepresentableByStandardOtpAuth() {
        assertTrue(supportsOtpAuthExport(VaultAuthenticatorData(rfcSecret)))
        assertTrue(supportsOtpAuthExport(VaultAuthenticatorData(rfcSecret, otpType = VaultOtpType.HOTP)))
        listOf(VaultOtpType.STEAM, VaultOtpType.MOTP, VaultOtpType.YANDEX).forEach {
            assertFalse(supportsOtpAuthExport(VaultAuthenticatorData(rfcSecret, otpType = it)))
        }
    }
}
