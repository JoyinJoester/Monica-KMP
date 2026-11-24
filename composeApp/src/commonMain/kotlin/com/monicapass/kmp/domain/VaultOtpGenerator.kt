package com.monicapass.kmp.domain

enum class VaultOtpFailure { INVALID_CREDENTIAL, UNSUPPORTED_TYPE }

data class VaultOtpResult(val code: String? = null, val failure: VaultOtpFailure? = null)

expect fun evaluateVaultOtp(data: VaultAuthenticatorData, currentSeconds: Long): VaultOtpResult

/** Empty means unavailable, and must never be copied or treated as a generated code. */
fun generateVaultOtp(data: VaultAuthenticatorData, currentSeconds: Long): String =
    evaluateVaultOtp(data, currentSeconds).code.orEmpty()

fun vaultOtpPeriodSeconds(data: VaultAuthenticatorData): Int = when (data.otpType) {
    VaultOtpType.MOTP -> 10
    VaultOtpType.STEAM -> 30
    else -> data.period.coerceAtLeast(1)
}

/** The standard URI cannot preserve Steam/mOTP parameters or Yandex semantics. */
fun supportsOtpAuthExport(data: VaultAuthenticatorData): Boolean =
    data.otpType == VaultOtpType.TOTP || data.otpType == VaultOtpType.HOTP

expect fun vaultOtpRemainingSeconds(data: VaultAuthenticatorData, currentSeconds: Long): Int

fun vaultOtpCodeForCopy(
    data: VaultAuthenticatorData,
    currentSeconds: Long,
    copyNextCodeWhenExpiring: Boolean,
): String {
    val currentCode = generateVaultOtp(data, currentSeconds)
    if (currentCode.isEmpty()) return ""
    val remainingSeconds = vaultOtpRemainingSeconds(data, currentSeconds)
    return if (
        copyNextCodeWhenExpiring &&
        data.otpType != VaultOtpType.HOTP &&
        remainingSeconds in 1..5
    ) {
        generateVaultOtp(data, currentSeconds + vaultOtpPeriodSeconds(data))
    } else {
        currentCode
    }
}
