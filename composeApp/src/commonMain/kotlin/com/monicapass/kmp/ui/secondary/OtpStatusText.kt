package com.monicapass.kmp.ui.secondary

import androidx.compose.runtime.Composable
import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultOtpType
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal const val OTP_UNSUPPORTED_ERROR = "otp:unsupported"
internal const val OTP_INVALID_ERROR = "otp:invalid"

@Composable
internal fun otpUnavailableText(data: VaultAuthenticatorData): String = stringResource(
    if (data.otpType == VaultOtpType.YANDEX) Res.string.kmp_otp_unsupported else Res.string.kmp_otp_invalid,
)

@Composable
internal fun localizedOtpValidation(message: String?): String? = when (message) {
    OTP_UNSUPPORTED_ERROR -> stringResource(Res.string.kmp_otp_unsupported)
    OTP_INVALID_ERROR -> stringResource(Res.string.kmp_otp_invalid)
    else -> message
}
