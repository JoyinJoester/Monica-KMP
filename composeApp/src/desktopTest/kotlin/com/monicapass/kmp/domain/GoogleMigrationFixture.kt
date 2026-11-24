package com.monicapass.kmp.domain

import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64

/** Synthetic protobuf writer independent of the production reader. No user QR payloads. */
internal object GoogleMigrationFixture {
    val first = otp("12345678901234567890".toByteArray(), "Example:first@example.test", "Example")
    val second = otp("abcdefghij01234567890".toByteArray(), "Counter:second@example.test", "Counter", type = 1, algorithm = 3, digits = 2, counter = 9)
    fun payload(items: List<ByteArray> = listOf(first, second), version: Int = 1, batchSize: Int = 1, batchIndex: Int = 0): ByteArray = message {
        items.forEach { bytes(1, it) }; number(2, version.toLong()); number(3, batchSize.toLong()); number(4, batchIndex.toLong()); number(5, 42)
    }
    fun uri(payload: ByteArray = GoogleMigrationFixture.payload(), urlSafe: Boolean = false, padded: Boolean = true): String {
        var encoded = (if (urlSafe) Base64.getUrlEncoder() else Base64.getEncoder()).encodeToString(payload)
        if (!padded) encoded = encoded.trimEnd('=')
        return "otpauth-migration://offline?data=" + URLEncoder.encode(encoded, StandardCharsets.UTF_8)
    }
    fun otp(secret: ByteArray = "other synthetic secret".toByteArray(), account: String = "Account", issuer: String = "Issuer",
        type: Int = 2, algorithm: Int = 1, digits: Int = 1, counter: Long = 0): ByteArray = message {
        bytes(1, secret); bytes(2, account.toByteArray()); bytes(3, issuer.toByteArray())
        number(4, algorithm.toLong()); number(5, digits.toLong()); number(6, type.toLong()); number(7, counter)
    }
    fun message(block: Writer.() -> Unit): ByteArray = Writer().apply(block).toByteArray()
    class Writer : ByteArrayOutputStream() {
        fun bytes(field: Int, data: ByteArray) { varint((field.toLong() shl 3) or 2); varint(data.size.toLong()); write(data) }
        fun number(field: Int, value: Long) { varint(field.toLong() shl 3); varint(value) }
        fun varint(value: Long) {
            var remaining = value
            while (remaining and -128L != 0L) { write(((remaining and 127) or 128).toInt()); remaining = remaining ushr 7 }
            write(remaining.toInt())
        }
    }
    fun items(payload: ByteArray = GoogleMigrationFixture.payload()): List<VaultSecureItem> {
        var index = 0
        return when (val result = parseQrImport(uri(payload), { "synthetic-google-${index++}" }, 1_000)) {
            is QrImportPreview.AuthenticatorBatch -> result.items
            is QrImportPreview.Authenticator -> listOf(result.item)
            else -> error("Expected OTP import")
        }
    }
}
