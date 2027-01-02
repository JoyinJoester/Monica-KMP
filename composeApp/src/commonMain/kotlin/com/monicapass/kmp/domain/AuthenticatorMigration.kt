package com.monicapass.kmp.domain

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

enum class AuthenticatorMigrationFailure {
    BACKUP, MALFORMED, TOO_LARGE, VERSION, MULTIPLE_QR, ALGORITHM, DIGITS, OTP_TYPE, MISSING_NAME,
}

class AuthenticatorMigrationException(val reason: AuthenticatorMigrationFailure) : IllegalArgumentException(reason.name)
class AuthenticatorMigrationReviewChangedException : IllegalStateException("Authenticator import review changed")

data class AuthenticatorMigrationEntry(val title: String, val data: VaultAuthenticatorData)

/** A memory-only review. IDs are allocated once, so an observed committed write can be retried safely. */
data class AuthenticatorMigrationPlan(
    val items: List<VaultSecureItem>,
    val existingIds: Map<String, Set<String>>,
    val duplicateIds: Set<String>,
    val generation: Long,
    val fromEditor: Boolean,
)

fun sameMigrationAuthenticator(left: VaultAuthenticatorData, right: VaultAuthenticatorData): Boolean {
    fun secret(data: VaultAuthenticatorData) = data.secret.filterNot { it.isWhitespace() || it == '-' }.uppercase()
    return left.otpType == right.otpType && secret(left) == secret(right) &&
        left.algorithm.uppercase() == right.algorithm.uppercase() && left.digits == right.digits &&
        left.period == right.period && left.counter == right.counter && left.pin == right.pin
}

fun migrationExistingIds(item: VaultSecureItem, existing: List<VaultSecureItem>): Set<String> = existing.filter {
    !it.isDeleted && it.itemType == VaultSecureItemType.AUTHENTICATOR &&
        it.keepassDatabaseId == null && it.mdbxDatabaseId == null && it.bitwardenVaultId == null &&
        it.authenticator?.let { data -> sameMigrationAuthenticator(requireNotNull(item.authenticator), data) } == true
}.mapTo(linkedSetOf(), VaultSecureItem::id)

fun buildAuthenticatorMigrationPlan(items: List<VaultSecureItem>, existing: List<VaultSecureItem>,
    generation: Long, fromEditor: Boolean = false): AuthenticatorMigrationPlan {
    // Android can split migration exports into 512 pages of ten. The per-page parser keeps its smaller limit.
    require(items.isNotEmpty() && items.size <= 5120 && items.map { it.id }.distinct().size == items.size)
    items.forEach(::validateMigrationItem)
    val unique = mutableSetOf<VaultAuthenticatorData>()
    val duplicates = mutableSetOf<String>()
    items.forEach { item ->
        val data = requireNotNull(item.authenticator)
        val key = VaultAuthenticatorData(data.secret, otpType = data.otpType, algorithm = data.algorithm,
            digits = data.digits, period = data.period, counter = data.counter, pin = data.pin)
        if (!unique.add(key)) duplicates += item.id
    }
    return AuthenticatorMigrationPlan(items, items.associate { it.id to migrationExistingIds(it, existing) }, duplicates, generation, fromEditor)
}

fun validateMigrationItem(item: VaultSecureItem) {
    val data = requireNotNull(item.authenticator)
    require(item.id.isNotBlank() && item.title.isNotBlank() && item.itemType == VaultSecureItemType.AUTHENTICATOR &&
        !item.isDeleted && item.keepassDatabaseId == null && item.mdbxDatabaseId == null && item.bitwardenVaultId == null &&
        item.attachments.isEmpty() && item.imageReferences.isEmpty() && data.boundPasswordId == null)
    require(data.otpType in setOf(VaultOtpType.TOTP, VaultOtpType.HOTP) && data.secret.isNotBlank() &&
        data.secret.all { it in 'A'..'Z' || it in '2'..'7' } && data.secret.length <= 1640 &&
        data.algorithm in setOf("SHA1", "SHA256", "SHA512") && data.digits in setOf(6, 8) &&
        data.pin.isEmpty() && when (data.otpType) {
            VaultOtpType.HOTP -> data.period == 30 && data.counter >= 0
            VaultOtpType.TOTP -> data.period in 1..86400 && data.counter == 0L
            else -> false
        })
    require(item == item.normalized(item.updatedAtEpochMillis)) { "Import values must already be normalized" }
}

/** Google Authenticator's offline protobuf. No Android, JVM, network, or protobuf runtime dependency. */
@OptIn(ExperimentalEncodingApi::class)
fun parseAuthenticatorMigration(uri: String): List<AuthenticatorMigrationEntry> {
    val page = parseMigrationPage(uri)
    if (page.size > 1) throw AuthenticatorMigrationException(AuthenticatorMigrationFailure.MULTIPLE_QR)
    return page.items
}

internal class MigrationPage(val items: List<AuthenticatorMigrationEntry>, val size: Int, val index: Int, val id: ULong?)

@OptIn(ExperimentalEncodingApi::class)
internal fun parseMigrationPage(uri: String): MigrationPage {
    fun fail(reason: AuthenticatorMigrationFailure = AuthenticatorMigrationFailure.MALFORMED): Nothing = throw AuthenticatorMigrationException(reason)
    if (uri.length > 64 * 1024) fail(AuthenticatorMigrationFailure.TOO_LARGE)
    if (!uri.startsWith("otpauth-migration://", true) || '#' in uri) fail()
    val body = uri.substringAfter("://")
    if (!body.substringBefore('?').removeSuffix("/").equals("offline", true) || '?' !in body) fail()
    fun decode(value: String): String {
        val bytes = mutableListOf<Byte>()
        var index = 0
        while (index < value.length) {
            val c = value[index++]
            when {
                c == '%' -> {
                    if (index + 2 > value.length) fail()
                    val byte = value.substring(index, index + 2).toIntOrNull(16) ?: fail()
                    bytes += byte.toByte(); index += 2
                }
                c == '+' -> bytes += ' '.code.toByte()
                c.code in 0x21..0x7e -> bytes += c.code.toByte()
                else -> fail()
            }
        }
        return try { bytes.toByteArray().decodeToString(throwOnInvalidSequence = true) } catch (_: Exception) { fail() }
    }
    var encoded: String? = null
    body.substringAfter('?').split('&').forEach { part ->
        if (decode(part.substringBefore('=', "")) == "data") {
            if (encoded != null || '=' !in part) fail()
            encoded = decode(part.substringAfter('='))
        }
    }
    var base64 = (encoded ?: fail()).replace(' ', '+').replace('-', '+').replace('_', '/')
    if (base64.isEmpty()) fail()
    base64 += "=".repeat((4 - base64.length % 4) % 4)
    val payload = try { Base64.Default.decode(base64) } catch (_: Exception) { fail() }
    try {
        if (payload.isEmpty()) fail()
        if (payload.size > 48 * 1024) fail(AuthenticatorMigrationFailure.TOO_LARGE)
        val reader = MigrationProtoReader(payload)
        val entries = mutableListOf<AuthenticatorMigrationEntry>()
        val seen = mutableSetOf<Int>()
        var version: Int? = null
        var batchSize = 1
        var batchIndex = 0
        var batchId: ULong? = null
        while (!reader.atEnd) {
            val (field, wire) = reader.tag()
            if (field in 2..5 && !seen.add(field)) fail()
            when (field) {
                1 -> {
                    reader.wire(wire, 2)
                    if (entries.size == 256) fail(AuthenticatorMigrationFailure.TOO_LARGE)
                    val bytes = reader.bytes(48 * 1024)
                    try { entries += parseMigrationEntry(bytes) } finally { bytes.fill(0) }
                }
                2 -> { reader.wire(wire, 0); version = reader.int() }
                3 -> { reader.wire(wire, 0); batchSize = reader.int() }
                4 -> { reader.wire(wire, 0); batchIndex = reader.int() }
                5 -> { reader.wire(wire, 0); batchId = reader.varint() }
                else -> reader.skip(wire)
            }
        }
        if (entries.isEmpty()) fail()
        if (version != null && version !in 1..2) fail(AuthenticatorMigrationFailure.VERSION)
        if (batchSize <= 0 || batchIndex !in 0 until batchSize) fail()
        if (batchSize > 512) fail(AuthenticatorMigrationFailure.TOO_LARGE)
        return MigrationPage(entries, batchSize, batchIndex, batchId)
    } finally { payload.fill(0) }
}

private fun parseMigrationEntry(bytes: ByteArray): AuthenticatorMigrationEntry {
    val reader = MigrationProtoReader(bytes)
    val seen = mutableSetOf<Int>()
    var secret = byteArrayOf()
    var account = ""
    var issuer = ""
    var algorithm: Int? = null
    var digits: Int? = null
    var type: Int? = null
    var counter = 0L
    try {
        while (!reader.atEnd) {
            val (field, wire) = reader.tag()
            if (field in 1..7 && !seen.add(field)) migrationMalformed()
            when (field) {
                1 -> { reader.wire(wire, 2); secret = reader.bytes(1024) }
                2 -> { reader.wire(wire, 2); account = reader.text() }
                3 -> { reader.wire(wire, 2); issuer = reader.text() }
                4 -> { reader.wire(wire, 0); algorithm = reader.int() }
                5 -> { reader.wire(wire, 0); digits = reader.int() }
                6 -> { reader.wire(wire, 0); type = reader.int() }
                7 -> { reader.wire(wire, 0); counter = reader.varint().let { if (it > Long.MAX_VALUE.toULong()) migrationMalformed() else it.toLong() } }
                else -> reader.skip(wire)
            }
        }
        if (secret.isEmpty()) migrationMalformed()
        val otpType = when (type) { 1 -> VaultOtpType.HOTP; 2 -> VaultOtpType.TOTP; else -> throw AuthenticatorMigrationException(AuthenticatorMigrationFailure.OTP_TYPE) }
        val algorithmName = when (algorithm) { 1 -> "SHA1"; 2 -> "SHA256"; 3 -> "SHA512"; else -> throw AuthenticatorMigrationException(AuthenticatorMigrationFailure.ALGORITHM) }
        val digitCount = when (digits) { 1 -> 6; 2 -> 8; else -> throw AuthenticatorMigrationException(AuthenticatorMigrationFailure.DIGITS) }
        issuer = issuer.trim(); account = account.trim()
        if (issuer.isNotBlank() && account.startsWith("$issuer:", true)) account = account.substring(issuer.length + 1).trim()
        if (issuer.isEmpty() && account.isEmpty()) throw AuthenticatorMigrationException(AuthenticatorMigrationFailure.MISSING_NAME)
        return AuthenticatorMigrationEntry(issuer.ifBlank { account }, VaultAuthenticatorData(
            secret = migrationBase32(secret), issuer = issuer, accountName = account, algorithm = algorithmName,
            digits = digitCount, otpType = otpType, counter = if (otpType == VaultOtpType.HOTP) counter else 0,
        ))
    } finally { secret.fill(0) }
}

private fun migrationBase32(bytes: ByteArray): String = buildString {
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    var buffer = 0
    var bits = 0
    bytes.forEach { byte ->
        buffer = (buffer shl 8) or (byte.toInt() and 255); bits += 8
        while (bits >= 5) { bits -= 5; append(alphabet[(buffer ushr bits) and 31]) }
    }
    if (bits > 0) append(alphabet[(buffer shl (5 - bits)) and 31])
}

private fun migrationMalformed(): Nothing = throw AuthenticatorMigrationException(AuthenticatorMigrationFailure.MALFORMED)

private class MigrationProtoReader(private val data: ByteArray) {
    private var position = 0
    val atEnd get() = position == data.size
    fun wire(actual: Int, expected: Int) { if (actual != expected) migrationMalformed() }
    fun varint(): ULong {
        var result = 0uL
        repeat(10) { index ->
            if (position == data.size) migrationMalformed()
            val byte = data[position++].toInt() and 255
            if (index == 9 && byte > 1) migrationMalformed()
            result = result or ((byte and 127).toULong() shl (index * 7))
            if (byte and 128 == 0) return result
        }
        migrationMalformed()
    }
    fun int(): Int = varint().let { if (it > Int.MAX_VALUE.toULong()) migrationMalformed() else it.toInt() }
    fun tag(): Pair<Int, Int> {
        val tag = varint()
        if (tag > UInt.MAX_VALUE.toULong() || tag shr 3 == 0uL) migrationMalformed()
        return (tag shr 3).toInt() to (tag and 7uL).toInt()
    }
    fun bytes(limit: Int): ByteArray {
        val length = int()
        if (length > limit) throw AuthenticatorMigrationException(AuthenticatorMigrationFailure.TOO_LARGE)
        if (length > data.size - position) migrationMalformed()
        return data.copyOfRange(position, position + length).also { position += length }
    }
    fun text(): String {
        val bytes = bytes(4096)
        return try { bytes.decodeToString(throwOnInvalidSequence = true) } catch (_: Exception) { migrationMalformed() }
        finally { bytes.fill(0) }
    }
    fun skip(wire: Int) {
        val count = when (wire) { 0 -> { varint(); return }; 1 -> 8; 2 -> int(); 5 -> 4; else -> migrationMalformed() }
        if (count > data.size - position) migrationMalformed()
        position += count
    }
}
