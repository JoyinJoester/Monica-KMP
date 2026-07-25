package com.monicapass.kmp.domain

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

actual fun generateVaultOtp(data: VaultAuthenticatorData, currentSeconds: Long): String =
    JvmVaultOtpGenerator.generate(data, currentSeconds)

actual fun vaultOtpRemainingSeconds(data: VaultAuthenticatorData, currentSeconds: Long): Int =
    JvmVaultOtpGenerator.remainingSeconds(data, currentSeconds)

private object JvmVaultOtpGenerator {
    fun generate(data: VaultAuthenticatorData, currentSeconds: Long): String {
        val normalized = data.normalized()
        return runCatching {
            when (normalized.otpType) {
                VaultOtpType.TOTP,
                VaultOtpType.YANDEX,
                -> numericCode(normalized, currentSeconds / normalized.period)
                VaultOtpType.HOTP -> numericCode(normalized, normalized.counter)
                VaultOtpType.STEAM -> steamCode(normalized, currentSeconds / 30)
                VaultOtpType.MOTP -> mobileOtp(normalized.secret, normalized.pin, currentSeconds)
            }
        }.getOrElse {
            if (normalized.otpType == VaultOtpType.STEAM) "-----" else "0".repeat(normalized.digits)
        }
    }

    fun remainingSeconds(data: VaultAuthenticatorData, currentSeconds: Long): Int {
        val normalized = data.normalized()
        if (normalized.otpType == VaultOtpType.HOTP) return 0
        val period = if (normalized.otpType == VaultOtpType.STEAM) 30 else normalized.period
        val remainder = (currentSeconds % period).toInt()
        return if (remainder == 0) period else period - remainder
    }

    private fun numericCode(data: VaultAuthenticatorData, counter: Long): String {
        val hmac = hmac(decodeBase32(data.secret), counter, data.algorithm)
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
            data.steamSharedSecretBase64.isNotBlank() -> decodeBase64(data.steamSharedSecretBase64)
            data.secret.startsWith("steam://", ignoreCase = true) -> decodeBase64(
                data.secret.substringAfter("://").substringBefore('?').substringBefore('#'),
            )
            else -> decodeBase32(data.secret)
        }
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

    private fun mobileOtp(secret: String, pin: String, currentSeconds: Long): String {
        require(secret.isNotBlank() && pin.isNotBlank())
        val input = "${currentSeconds / 10}$secret$pin".encodeToByteArray()
        val digest = MessageDigest.getInstance("MD5").digest(input)
        val digits = digest.joinToString("") { byte ->
            (byte.toInt() and 0xff).toString(16).padStart(2, '0')
        }.filter(Char::isDigit)
        return digits.take(6).padEnd(6, '0')
    }

    private fun hmac(key: ByteArray, counter: Long, algorithm: String): ByteArray {
        require(key.isNotEmpty())
        val name = "Hmac$algorithm"
        return Mac.getInstance(name).run {
            init(SecretKeySpec(key, name))
            doFinal(ByteBuffer.allocate(Long.SIZE_BYTES).putLong(counter).array())
        }
    }

    private fun decodeBase32(value: String): ByteArray {
        val clean = value.filterNot { it.isWhitespace() || it == '-' || it == '=' }.uppercase()
        require(clean.isNotEmpty())
        val output = ArrayList<Byte>((clean.length * 5) / 8)
        var buffer = 0
        var bits = 0
        clean.forEach { character ->
            val decoded = BASE32_ALPHABET.indexOf(character)
            require(decoded >= 0) { "Invalid Base32 character" }
            buffer = (buffer shl 5) or decoded
            bits += 5
            if (bits >= 8) {
                bits -= 8
                output += ((buffer shr bits) and 0xff).toByte()
                buffer = buffer and ((1 shl bits) - 1)
            }
        }
        return output.toByteArray()
    }

    private fun decodeBase64(value: String): ByteArray {
        val clean = value.filterNot(Char::isWhitespace)
        require(clean.isNotEmpty())
        val padded = clean + "=".repeat((4 - clean.length % 4) % 4)
        return runCatching { Base64.getDecoder().decode(padded) }
            .getOrElse { Base64.getUrlDecoder().decode(padded) }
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
