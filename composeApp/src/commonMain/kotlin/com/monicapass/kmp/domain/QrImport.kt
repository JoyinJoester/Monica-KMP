package com.monicapass.kmp.domain

sealed interface QrImportPreview {
    val title: String
    val summary: String

    data class Authenticator(
        val item: VaultSecureItem,
        override val title: String,
        override val summary: String,
    ) : QrImportPreview

    data class Password(
        val entry: VaultEntry,
        override val title: String,
        override val summary: String,
    ) : QrImportPreview
}

fun parseQrImport(
    payload: String,
    createId: () -> String,
    nowEpochMillis: Long,
): QrImportPreview {
    val value = payload.trim()
    require(value.isNotBlank()) { "二维码内容为空" }
    return when {
        value.startsWith("otpauth://", ignoreCase = true) -> parseOtp(value, createId, nowEpochMillis)
        value.startsWith("WIFI:", ignoreCase = true) -> parseWifi(value, createId, nowEpochMillis)
        else -> QrImportPreview.Password(
            entry = VaultEntry(
                id = createId(),
                title = "条码",
                username = "",
                password = "",
                loginType = VaultEntry.LOGIN_TYPE_BARCODE,
                barcodePayload = value,
                createdAtEpochMillis = nowEpochMillis,
                updatedAtEpochMillis = nowEpochMillis,
            ),
            title = "条码",
            summary = value.take(120),
        )
    }
}

fun buildOtpAuthUri(data: VaultAuthenticatorData): String {
    val normalized = data.normalized()
    val issuer = normalized.issuer.ifBlank {
        if (normalized.otpType == VaultOtpType.STEAM) "Steam" else ""
    }
    val account = normalized.accountName.ifBlank { issuer.ifBlank { "Authenticator" } }
    val label = listOf(issuer, account).filter(String::isNotBlank).joinToString(":")
    val type = if (normalized.otpType == VaultOtpType.HOTP) "hotp" else "totp"
    val parameters = buildList {
        add("secret=${percentEncode(normalized.secret)}")
        if (issuer.isNotBlank()) add("issuer=${percentEncode(issuer)}")
        add("algorithm=${percentEncode(normalized.algorithm.uppercase())}")
        add("digits=${normalized.digits}")
        if (normalized.otpType == VaultOtpType.HOTP) {
            add("counter=${normalized.counter}")
        } else {
            add("period=${normalized.period}")
        }
    }
    return "otpauth://$type/${percentEncode(label)}?${parameters.joinToString("&")}" 
}

private fun parseOtp(value: String, createId: () -> String, now: Long): QrImportPreview.Authenticator {
    val body = value.substringAfter("://")
    val type = body.substringBefore('/').lowercase()
    require(type == "totp" || type == "hotp") { "不支持的 OTP 类型" }
    val label = percentDecode(body.substringAfter('/', "").substringBefore('?'))
    val query = parseQuery(body.substringAfter('?', ""))
    val secret = query["secret"].orEmpty().filterNot { it.isWhitespace() || it == '-' }.uppercase()
    require(secret.isNotBlank()) { "OTP 缺少密钥" }
    val labelIssuer = label.substringBefore(':', "")
    val account = label.substringAfter(':', label)
    val issuer = query["issuer"].orEmpty().ifBlank { labelIssuer }
    val otpType = when {
        issuer.equals("steam", ignoreCase = true) -> VaultOtpType.STEAM
        type == "hotp" -> VaultOtpType.HOTP
        else -> VaultOtpType.TOTP
    }
    val data = VaultAuthenticatorData(
        secret = secret,
        issuer = issuer,
        accountName = account,
        period = query["period"]?.toIntOrNull() ?: 30,
        digits = query["digits"]?.toIntOrNull() ?: if (otpType == VaultOtpType.STEAM) 5 else 6,
        algorithm = query["algorithm"].orEmpty().ifBlank { "SHA1" }.uppercase(),
        otpType = otpType,
        counter = query["counter"]?.toLongOrNull() ?: 0,
        link = value,
    ).normalized()
    val title = listOf(issuer, account).filter(String::isNotBlank).joinToString(" - ").ifBlank { "验证器" }
    return QrImportPreview.Authenticator(
        item = VaultSecureItem(
            id = createId(),
            itemType = VaultSecureItemType.AUTHENTICATOR,
            title = title,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
            authenticator = data,
        ),
        title = "验证器",
        summary = listOf(issuer, account).filter(String::isNotBlank).joinToString(" · "),
    )
}

private fun parseWifi(value: String, createId: () -> String, now: Long): QrImportPreview.Password {
    val fields = parseWifiFields(value.substring(5).removeSuffix(";;"))
    val ssid = fields["S"].orEmpty()
    require(ssid.isNotBlank()) { "Wi-Fi 二维码缺少名称" }
    val security = fields["T"].orEmpty().ifBlank { "nopass" }
    return QrImportPreview.Password(
        entry = VaultEntry(
            id = createId(),
            title = ssid,
            username = "",
            password = fields["P"].orEmpty(),
            notes = "Wi-Fi $security",
            loginType = VaultEntry.LOGIN_TYPE_WIFI,
            wifiMetadata = value,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        ),
        title = "Wi-Fi",
        summary = "$ssid · $security",
    )
}

private fun parseQuery(value: String): Map<String, String> = value.split('&').mapNotNull { part ->
    val separator = part.indexOf('=')
    if (separator <= 0) null else part.substring(0, separator).lowercase() to percentDecode(part.substring(separator + 1))
}.toMap()

private fun parseWifiFields(value: String): Map<String, String> {
    val result = linkedMapOf<String, String>()
    val token = StringBuilder()
    var escaped = false
    fun consume() {
        val raw = token.toString()
        token.clear()
        val separator = raw.indexOf(':')
        if (separator > 0) result[raw.substring(0, separator).uppercase()] = raw.substring(separator + 1)
    }
    value.forEach { char ->
        when {
            escaped -> {
                token.append(char)
                escaped = false
            }
            char == '\\' -> escaped = true
            char == ';' -> consume()
            else -> token.append(char)
        }
    }
    if (token.isNotEmpty()) consume()
    return result
}

private fun percentDecode(value: String): String {
    val bytes = mutableListOf<Byte>()
    var index = 0
    while (index < value.length) {
        when {
            value[index] == '%' && index + 2 < value.length -> {
                val decoded = value.substring(index + 1, index + 3).toIntOrNull(16)
                if (decoded != null) {
                    bytes += decoded.toByte()
                    index += 3
                } else {
                    bytes += value[index++].code.toByte()
                }
            }
            value[index] == '+' -> {
                bytes += ' '.code.toByte()
                index++
            }
            else -> {
                value[index].toString().encodeToByteArray().forEach(bytes::add)
                index++
            }
        }
    }
    return bytes.toByteArray().decodeToString()
}

private fun percentEncode(value: String): String = buildString {
    value.encodeToByteArray().forEach { byte ->
        val unsigned = byte.toInt() and 0xff
        val safe = unsigned in 'a'.code..'z'.code || unsigned in 'A'.code..'Z'.code ||
            unsigned in '0'.code..'9'.code || unsigned in listOf('-'.code, '_'.code, '.'.code, '~'.code)
        if (safe) append(unsigned.toChar()) else append('%').append(unsigned.toString(16).uppercase().padStart(2, '0'))
    }
}
