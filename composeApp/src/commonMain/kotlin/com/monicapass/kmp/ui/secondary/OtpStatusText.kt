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
    if (data.otpType == VaultOtpType.YANDEX && (!data.yandexAndroidTotp || data.pin.isNotBlank())) Res.string.kmp_otp_unsupported else Res.string.kmp_otp_invalid,
)

@Composable
internal fun localizedOtpValidation(message: String?): String? = when (message) {
    OTP_UNSUPPORTED_ERROR -> stringResource(Res.string.kmp_otp_unsupported)
    OTP_INVALID_ERROR -> stringResource(Res.string.kmp_otp_invalid)
    "请输入验证器密钥" -> stringResource(Res.string.kmp_ui_please_enter_the_authenticator_key)
    "密钥不是有效的 Base32 内容" -> stringResource(Res.string.kmp_ui_the_key_is_not_valid_base32)
    "mOTP PIN 必须是 4 位数字" -> stringResource(Res.string.kmp_ui_motp_pin_must_be_4_digits)
    "HOTP 计数器必须是非负整数" -> stringResource(Res.string.kmp_ui_hotp_counter_must_be_a_non_negative_integer)
    "otp:period" -> stringResource(Res.string.time_period_seconds) + " > 0"
    "otp:digits" -> stringResource(Res.string.code_digits) + ": 4–10"
    "请选择受支持的算法" -> stringResource(Res.string.kmp_ui_please_select_a_supported_algorithm)
    "请输入验证器名称" -> stringResource(Res.string.kmp_ui_enter_an_authenticator_name)
    else -> message
}
