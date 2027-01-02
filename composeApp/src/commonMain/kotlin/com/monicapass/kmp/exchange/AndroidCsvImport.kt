package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.TransferFormat.*

/** The selected source determines the schema. In particular login_totp alone is not a password row. */
internal fun readSourceCsv(source: TransferFormat, bytes: ByteArray, now: Long, id: () -> String): PortableVaultData {
    require(bytes.size <= ExchangeReadLimits.CSV)
    val rows = PasswordCsvCodec.parse(bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF"))
        .filter { row -> row.any(String::isNotBlank) }
    val signature = rows.first().first().trim().equals("SecretInputExportFile", true)
    if (signature) require(source == PASSWORD_KEYBOARD_CSV && rows.first()[1].lowercase() in setOf("password", "normal", "card"))
    val header = rows[if (signature) 1 else 0].map { it.trim().lowercase().filter(Char::isLetterOrDigit) }
    fun has(vararg labels: String) = header.containsAll(labels.toList())
    fun browserRow(row: List<String>) = row.size in 4..5 && ("://" in row[1] || ("://" !in row[0] &&
        (row[1].isBlank() || '.' in row[1] && '@' !in row[1] && row[1].none(Char::isWhitespace))))
    val headerless = source == CHROME_CSV && !has("username", "password") && browserRow(rows.first())
    val columns = if (headerless) listOf("name", "url", "username", "password", "note") else header
    require(columns.distinct().size == columns.size)
    val card = header.any { it in setOf("cardno", "cardnumber", "卡号") }
    val note = !card && header.none { it in setOf("password", "pass", "pwd", "密码") }
    require(when (source) {
        KEEPASS_CSV -> header.any { it in setOf("title", "account", "名称", "标题") } &&
            header.any { it in setOf("password", "pass", "pwd", "密码") }
        BITWARDEN_CSV -> has("name", "loginusername", "loginpassword")
        BITWARDEN_AUTHENTICATOR_CSV -> has("name", "logintotp") && "loginusername" !in header && "loginpassword" !in header
        PROTON_PASS_CSV -> has("type", "name", "url", "email", "username", "password", "totp")
        CHROME_CSV -> headerless || has("username", "password") && ("url" in header || "website" in header) && !has("type", "totp")
        PASSWORD_KEYBOARD_CSV -> signature || card || "title" in header && header.any { it in setOf("remarks", "remark", "notes", "note") }
        else -> false
    })
    val passwords = mutableListOf<VaultEntry>()
    val items = mutableListOf<VaultSecureItem>()
    val legacy = source == BITWARDEN_AUTHENTICATOR_CSV && header == listOf("folder", "favorite", "type", "name", "loginuri", "logintotp")
    val start = when {
        headerless -> 0
        signature -> 2
        else -> 1
    }
    for (row in rows.drop(start)) {
        require(if (headerless) browserRow(row) else row.size == columns.size || legacy && row.size == 9)
        fun value(vararg names: String) = names.firstNotNullOfOrNull { name -> row.getOrNull(columns.indexOf(name)) }.orEmpty()
        fun timestamp(name: String) = value(name).toLongOrNull()?.let { if (it in 1..9999999999L) it * 1000 else it } ?: now
        val title = value("name", "title", "account", "标题", "名称")
        val notes = value("notes", "note", "remarks", "remark", "comments", "comment", "description", "content", "备注", "说明")
        val tags = value("tag", "tags", "标签")
        val password = value("password", "loginpassword", "pass", "pwd", "pin", "密码")
        val favorite = value("favorite").lowercase() in setOf("1", "true", "yes")
        val raw = value("logintotp", "totp", "validator", "otp", "otpauth").trim()
        if (source == BITWARDEN_AUTHENTICATOR_CSV) {
            validateImportedOtpUri(raw)
            val preview = parseQrImport(raw, id, now) as QrImportPreview.Authenticator
            items += preview.item.copy(title = title.ifBlank { preview.item.title }, isFavorite = favorite, notes = notes)
            continue
        }
        if (source == PASSWORD_KEYBOARD_CSV && (note || card)) {
            val number = value("cardno", "cardnumber", "number", "卡号")
            val date = value("date", "expiry", "expire", "有效期").split('/', '-', '.')
            val yearFirst = date.first().length == 4
            val month = if (yearFirst) date.getOrNull(1) else date.first()
            val year = if (yearFirst) date.first() else date.getOrNull(1)
            items += VaultSecureItem(id(), if (card) VaultSecureItemType.BANK_CARD else VaultSecureItemType.NOTE,
                title.ifBlank { if (card) "Card" else "Note" }, notes = notes, createdAtEpochMillis = now, updatedAtEpochMillis = now,
                note = if (note) VaultNoteData(notes, tags.split(',', ';', '，').filter(String::isNotBlank)) else null,
                bankCard = if (card) VaultBankCardData(number, "", month.orEmpty(), year.orEmpty(), pin = password) else null)
            continue
        }
        if (source == BITWARDEN_CSV || source == PROTON_PASS_CSV) {
            if (value("type").lowercase() !in setOf("", "login")) continue
        }
        val email = value("email", "mail")
        val username = value("username", "loginusername", "loginname", "login", "用户名", "账号").ifBlank { email }
        val url = value("url", "website", "loginuri", "uri", "网址")
        val otp = if (raw.isBlank() || raw.startsWith("otpauth://", true)) raw else {
            buildOtpAuthUri(VaultAuthenticatorData(secret = importBase32Secret(raw), issuer = title, accountName = username))
        }
        if (otp.isNotBlank()) validateImportedOtpUri(otp)
        val custom = buildList {
            for (key in listOf("fields", "custom", "customfields", "vault", "tag", "tags")) {
                if (value(key).isNotBlank()) add(VaultCustomField(id(), key, value(key), isProtected = true))
            }
        }
        passwords += VaultEntry(id(), title.ifBlank { url.ifBlank { username } }, username, password,
            website = url, notes = notes, email = email, isFavorite = favorite, customFields = custom,
            createdAtEpochMillis = timestamp("createtime"), updatedAtEpochMillis = timestamp("modifytime"),
            hasAuthenticator = otp.isNotBlank(), authenticatorKey = otp)
    }
    require(passwords.isNotEmpty() || items.isNotEmpty())
    return PortableVaultData(exportedAtEpochMillis = now, entries = passwords, secureItems = items)
}
