package com.monicapass.kmp.domain

expect fun generateVaultOtp(data: VaultAuthenticatorData, currentSeconds: Long): String

expect fun vaultOtpRemainingSeconds(data: VaultAuthenticatorData, currentSeconds: Long): Int
