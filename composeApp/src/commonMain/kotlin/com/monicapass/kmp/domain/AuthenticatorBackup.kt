package com.monicapass.kmp.domain

import kotlinx.serialization.json.*

internal const val AUTHENTICATOR_BACKUP_LIMIT = 4 * 1024 * 1024

/** Only explicit, plaintext exports. Never expose parser messages containing input fragments. */
internal fun decodeAuthenticatorBackup(bytes: ByteArray, createId: () -> String, now: Long): List<VaultSecureItem> {
    try {
        require(bytes.size in 1..AUTHENTICATOR_BACKUP_LIMIT)
        val root = Json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")).jsonObject
        val aegis = "db" in root
        require(aegis != ("services" in root))
        require(root["servicesEncrypted"] == null || root["servicesEncrypted"] == JsonNull)
        val entries = if (aegis) {
            require(root.getValue("version").jsonPrimitive.int == 1)
            root.getValue("db").jsonObject.getValue("entries").jsonArray
        } else {
            require(root.getValue("schemaVersion").jsonPrimitive.int in 1..4)
            root.getValue("services").jsonArray
        }
        require(entries.size in 1..256)
        return entries.map { element ->
            val row = element.jsonObject
            val info = row.getValue(if (aegis) "info" else "otp").jsonObject
            val type = if (aegis) row.text("type") else info.text("tokenType") ?: "TOTP"
            val otpType = when (type?.uppercase()) {
                "TOTP" -> VaultOtpType.TOTP
                "HOTP" -> VaultOtpType.HOTP
                else -> error("Unsupported OTP type")
            }
            val issuer = if (aegis) row.text("issuer") else info.text("issuer").orEmpty().ifBlank { row.text("name").orEmpty() }
            val account = if (aegis) row.text("name") else info.text("account")
            val secret = if (aegis) info.text("secret") else row.text("secret")
            val data = VaultAuthenticatorData(
                secret = importBase32Secret(requireNotNull(secret)),
                issuer = issuer.orEmpty().trim(),
                accountName = account.orEmpty().trim(),
                otpType = otpType,
                algorithm = (info.text(if (aegis) "algo" else "algorithm") ?: "SHA1").uppercase(),
                digits = info.number("digits")?.int ?: 6,
                period = if (otpType == VaultOtpType.TOTP) info.number("period")?.int ?: 30 else 30,
                counter = if (otpType == VaultOtpType.HOTP) requireNotNull(info.number("counter")).long else 0L,
            )
            val label = listOf(data.issuer, data.accountName).filter(String::isNotBlank).joinToString(" - ")
            VaultSecureItem(
                id = createId(), itemType = VaultSecureItemType.AUTHENTICATOR,
                title = if (aegis) label else row.text("name").orEmpty().trim().ifBlank { label },
                notes = row.text("note").orEmpty(), authenticator = data,
                createdAtEpochMillis = now, updatedAtEpochMillis = now,
            ).also(::validateMigrationItem)
        }
    } catch (_: Exception) {
        throw AuthenticatorMigrationException(AuthenticatorMigrationFailure.BACKUP)
    }
}

private fun JsonObject.number(key: String): JsonPrimitive? = get(key)?.takeUnless { it == JsonNull }?.jsonPrimitive

private fun JsonObject.text(key: String): String? = get(key)?.takeUnless { it == JsonNull }?.jsonPrimitive?.let {
    require(it.isString)
    it.content
}

internal fun importBase32Secret(value: String): String {
    val encoded = value.filterNot { it.isWhitespace() || it == '-' }
    val secret = encoded.trimEnd('=')
    require(secret.length in 2..1640 && secret.length % 8 in setOf(0, 2, 4, 5, 7))
    require(encoded == secret || encoded.length == (secret.length + 7) / 8 * 8)
    require(secret.all { it in 'A'..'Z' || it in 'a'..'z' || it in '2'..'7' })
    return secret.uppercase()
}
