package com.monicapass.kmp.domain

import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

actual fun evaluateVaultOtp(data: VaultAuthenticatorData, currentSeconds: Long): VaultOtpResult =
    JvmVaultOtpGenerator.generate(data, currentSeconds)

actual fun vaultOtpRemainingSeconds(data: VaultAuthenticatorData, currentSeconds: Long): Int =
    JvmVaultOtpGenerator.remainingSeconds(data, currentSeconds)

internal object JvmVaultOtpGenerator {
    fun generate(data: VaultAuthenticatorData, currentSeconds: Long): VaultOtpResult {
        if (data.otpType == VaultOtpType.YANDEX && (!data.yandexAndroidTotp || data.pin.isNotBlank())) {
            return VaultOtpResult(failure = VaultOtpFailure.UNSUPPORTED_TYPE)
        }
        val normalized = data.normalized()
        return runCatching {
            require(currentSeconds >= 0)
            if (data.otpType in setOf(VaultOtpType.TOTP, VaultOtpType.HOTP, VaultOtpType.YANDEX)) {
                require(data.algorithm.trim().uppercase() in setOf("SHA1", "SHA256", "SHA512"))
                require(data.digits in numericOtpDigits && data.counter >= 0)
                if (data.otpType != VaultOtpType.HOTP) require(data.period > 0)
            }
            when (normalized.otpType) {
                VaultOtpType.TOTP, VaultOtpType.YANDEX -> numericCode(normalized, currentSeconds / normalized.period)
                VaultOtpType.HOTP -> numericCode(normalized, normalized.counter)
                VaultOtpType.STEAM -> steamCode(normalized, currentSeconds / 30)
                VaultOtpType.MOTP -> mobileOtp(normalized.secret, normalized.pin, currentSeconds, normalized.mobileOtpAndroidDigits)
            }
        }.fold(
            onSuccess = { VaultOtpResult(code = it) },
            onFailure = { VaultOtpResult(failure = VaultOtpFailure.INVALID_CREDENTIAL) },
        )
    }

    fun remainingSeconds(data: VaultAuthenticatorData, currentSeconds: Long): Int {
        val normalized = data.normalized()
        if (normalized.otpType == VaultOtpType.HOTP) return 0
        if ((normalized.otpType == VaultOtpType.YANDEX && (!data.yandexAndroidTotp || data.pin.isNotBlank())) || currentSeconds < 0) return 0
        val period = vaultOtpPeriodSeconds(normalized)
        val remainder = (currentSeconds % period).toInt()
        return if (remainder == 0) period else period - remainder
    }

    private fun numericCode(data: VaultAuthenticatorData, counter: Long): String {
        // Match Monica Android's numeric OTP decoder: skip unknown symbols and use complete bytes.
        val hmac = hmac(decodeBase32(data.secret, strict = false), counter, data.algorithm)
        val offset = hmac.last().toInt() and 0x0f
        val binary = ((hmac[offset].toInt() and 0x7f) shl 24) or
            ((hmac[offset + 1].toInt() and 0xff) shl 16) or
            ((hmac[offset + 2].toInt() and 0xff) shl 8) or
            (hmac[offset + 3].toInt() and 0xff)
        val modulus = POWERS_OF_TEN[data.digits]
        return (binary.toLong() % modulus).toString().padStart(data.digits, '0')
    }

    private fun steamCode(data: VaultAuthenticatorData, counter: Long): String {
        val key = when {
            data.steamSharedSecretBase64.isNotBlank() -> decodeSteamSharedSecret(data.steamSharedSecretBase64)
            data.secret.startsWith("steam://", ignoreCase = true) -> decodeSteamSharedSecret(
                data.secret.substringAfter("://").substringBefore('?').substringBefore('#'),
            )
            else -> decodeBase32(data.secret)
        }
        require(key.size == 20)
        val hmac = hmac(key, counter, "SHA1")
        val offset = hmac.last().toInt() and 0x0f
        var binary = ((hmac[offset].toInt() and 0x7f) shl 24) or
            ((hmac[offset + 1].toInt() and 0xff) shl 16) or
            ((hmac[offset + 2].toInt() and 0xff) shl 8) or
            (hmac[offset + 3].toInt() and 0xff)
        return buildString(5) {
            repeat(5) {
                append(STEAM_ALPHABET[binary % STEAM_ALPHABET.length])
                binary /= STEAM_ALPHABET.length
            }
        }
    }

    private fun mobileOtp(secret: String, pin: String, currentSeconds: Long, androidDigits: Boolean): String {
        require(secret.isNotBlank() && pin.length == 4 && pin.all { it in '0'..'9' })
        val input = "${currentSeconds / 10}$secret$pin".encodeToByteArray()
        val digest = MessageDigest.getInstance("MD5").digest(input)
        // Mobile-OTP's reference MIDlet takes the first six hexadecimal characters.
        // https://motp.sourceforge.net/MobileOTP.java
        val hex = digest.joinToString("") { byte ->
            (byte.toInt() and 0xff).toString(16).padStart(2, '0')
        }
        return if (androidDigits) hex.filter { it in '0'..'9' }.take(6).padEnd(6, '0') else hex.take(6)
    }

    private fun hmac(key: ByteArray, counter: Long, algorithm: String): ByteArray {
        require(key.isNotEmpty())
        val name = "Hmac$algorithm"
        return Mac.getInstance(name).run {
            init(SecretKeySpec(key, name))
            doFinal(ByteBuffer.allocate(Long.SIZE_BYTES).putLong(counter).array())
        }
    }

    internal fun decodeBase32(value: String, strict: Boolean = true): ByteArray {
        val padded = value.filterNot { it.isWhitespace() || it == '-' }.uppercase()
        val clean = if (strict) padded.trimEnd('=') else padded
        if (strict) {
            require('=' !in clean)
            require(clean.length % 8 in setOf(0, 2, 4, 5, 7))
            if (padded.length != clean.length) require(padded.length % 8 == 0 && padded.length - clean.length < 8)
        }
        val output = ArrayList<Byte>((clean.length * 5) / 8)
        var buffer = 0
        var bits = 0
        for (character in clean) {
            val decoded = BASE32_ALPHABET.indexOf(character)
            if (decoded < 0) {
                require(!strict) { "Invalid Base32 character" }
                continue
            }
            buffer = (buffer shl 5) or decoded
            bits += 5
            if (bits >= 8) {
                bits -= 8
                output += ((buffer shr bits) and 0xff).toByte()
                buffer = buffer and ((1 shl bits) - 1)
            }
        }
        require(output.isNotEmpty() && (!strict || buffer == 0))
        return output.toByteArray()
    }

    private val POWERS_OF_TEN = longArrayOf(
        1,
        10,
        100,
        1_000,
        10_000,
        100_000,
        1_000_000,
        10_000_000,
        100_000_000,
        1_000_000_000,
        10_000_000_000,
    )
    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    private const val STEAM_ALPHABET = "23456789BCDFGHJKMNPQRTVWXY"
}
