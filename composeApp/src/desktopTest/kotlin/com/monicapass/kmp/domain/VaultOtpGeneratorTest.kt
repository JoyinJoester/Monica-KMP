package com.monicapass.kmp.domain

import kotlin.test.Test
import kotlin.test.assertEquals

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
}
