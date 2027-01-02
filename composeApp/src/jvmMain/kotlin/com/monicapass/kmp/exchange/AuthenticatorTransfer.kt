package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.*
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal actual fun googleMigrationPages(items: List<VaultAuthenticatorData>): List<String> =
    AuthenticatorTransfer.googlePages(items)

internal actual fun totpCsv(items: List<VaultAuthenticatorData>): ByteArray =
    AuthenticatorTransfer.csv(items).encodeToByteArray()

internal actual fun steamArchive(items: List<VaultSecureItem>): ByteArray {
    val output = ByteArrayOutputStream()
    ZipOutputStream(output).use { zip ->
        items.forEachIndexed { index, item ->
            val bytes = LocalSteamFileCodec.encode(item)
            try {
                zip.putNextEntry(ZipEntry("$index-" + LocalSteamFileCodec.fileName(item)))
                zip.write(bytes)
                zip.closeEntry()
                require(output.size() <= ExchangeReadLimits.MIGRATION)
            } finally { bytes.fill(0) }
        }
    }
    return output.toByteArray()
}

// Same CSV quoting, protobuf fields and QR page budget as Monica Android's AuthenticatorTransfer.
internal object AuthenticatorTransfer {
    private const val prefix = "otpauth-migration://offline?data="
    // QR version 40-M carries 2331 bytes. Budget for the largest page metadata before splitting.
    private const val maxUri = 2300
    private val algorithms = mapOf("SHA1" to 1, "SHA256" to 2, "SHA512" to 3)

    private fun secret(item: VaultAuthenticatorData): String = importBase32Secret(item.secret)

    fun csv(items: List<VaultAuthenticatorData>): String = buildString {
        fun quote(value: String): String {
            val safe = if (value.trimStart().firstOrNull() in listOf('=', '+', '-', '@')) "'$value" else value
            return "\"" + safe.replace("\"", "\"\"") + "\""
        }
        append("issuer,account,secret,algorithm,digits,period\r\n")
        for (item in items) {
            require(item.otpType == VaultOtpType.TOTP && item.algorithm in algorithms)
            appendLineCsv(quote(item.issuer), quote(item.accountName), secret(item), item)
        }
    }

    private fun StringBuilder.appendLineCsv(issuer: String, name: String, key: String, item: VaultAuthenticatorData) {
        append(issuer).append(',').append(name).append(',').append(key).append(',')
        append(item.algorithm).append(',').append(item.digits).append(',').append(item.period).append("\r\n")
    }

    fun googlePages(items: List<VaultAuthenticatorData>): List<String> {
        val id = SecureRandom().nextInt(Int.MAX_VALUE)
        val groups = mutableListOf<MutableList<ByteArray>>()
        for (item in items) {
            val entry = requireNotNull(encodeItem(item))
            val current = groups.lastOrNull()
            if (current == null || current.size == 10 || uri(current + entry, 512, 511, id).length > maxUri) {
                require(uri(listOf(entry), 512, 511, id).length <= maxUri)
                require(groups.size < 512)
                groups.add(mutableListOf(entry))
            } else current.add(entry)
        }
        val pages = groups.mapIndexed { index, group ->
            uri(group, groups.size, index, id).also { require(it.length <= 2331) }
        }
        return pages
    }

    private fun encodeItem(item: VaultAuthenticatorData): ByteArray? {
        if (!supportsGoogleTransfer(item) || item.issuer.length > maxUri || item.accountName.length > maxUri) return null
        val key = secret(item)
        // Use the same complete bytes as the displayed OTP, including for legacy unpadded lengths.
        if (key.length.toLong() * 5 / 8 !in 1L..1024L) return null
        val raw = JvmVaultOtpGenerator.decodeBase32(key, strict = false)
        return try {
            Proto().apply {
                bytes(1, raw)
                bytes(2, (if (item.issuer.isBlank()) item.accountName else item.issuer + ":" + item.accountName).toByteArray())
                if (item.issuer.isNotBlank()) bytes(3, item.issuer.toByteArray())
                number(4, algorithms.getValue(item.algorithm).toLong())
                number(5, if (item.digits == 6) 1 else 2)
                number(6, if (item.otpType == VaultOtpType.HOTP) 1 else 2)
                if (item.otpType == VaultOtpType.HOTP) number(7, item.counter)
            }.toByteArray()
        } finally { raw.fill(0) }
    }

    private fun uri(entries: List<ByteArray>, size: Int, index: Int, id: Int): String {
        val payload = Proto().apply {
            entries.forEach { bytes(1, it) }
            number(2, 1)
            number(3, size.toLong())
            number(4, index.toLong())
            number(5, id.toLong())
        }.toByteArray()
        return prefix + URLEncoder.encode(Base64.getEncoder().encodeToString(payload), "UTF-8")
    }

    private class Proto : ByteArrayOutputStream() {
        private fun variable(value: Long) {
            var next = value
            while (next >= 128) {
                write((next.toInt() and 127) or 128)
                next = next ushr 7
            }
            write(next.toInt())
        }
        fun number(field: Int, value: Long) {
            write(field shl 3)
            variable(value)
        }
        fun bytes(field: Int, value: ByteArray) {
            write((field shl 3) or 2)
            variable(value.size.toLong())
            write(value)
        }
    }
}
