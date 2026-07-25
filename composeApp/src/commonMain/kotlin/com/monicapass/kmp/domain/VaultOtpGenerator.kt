package com.monicapass.kmp.domain

expect fun generateVaultOtp(data: VaultAuthenticatorData, currentSeconds: Long): String

expect fun vaultOtpRemainingSeconds(data: VaultAuthenticatorData, currentSeconds: Long): Int

fun vaultOtpCodeForCopy(
    data: VaultAuthenticatorData,
    currentSeconds: Long,
    copyNextCodeWhenExpiring: Boolean,
): String {
    val currentCode = generateVaultOtp(data, currentSeconds)
    val remainingSeconds = vaultOtpRemainingSeconds(data, currentSeconds)
    return if (
        copyNextCodeWhenExpiring &&
        data.otpType != VaultOtpType.HOTP &&
        remainingSeconds in 1..5
    ) {
        generateVaultOtp(data, currentSeconds + data.period.coerceAtLeast(1))
    } else {
        currentCode
    }
}
