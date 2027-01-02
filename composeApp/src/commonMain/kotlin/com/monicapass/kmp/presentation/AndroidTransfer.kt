package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.exchange.TransferFormat.*
import com.monicapass.kmp.vault.ImportTarget
import com.monicapass.kmp.vault.SecureVaultService
import kotlinx.coroutines.CancellationException

internal suspend fun SecureVaultService.reviewSelectedFile(
    source: TransferFormat, file: ExchangeFile, password: String, key: ByteArray?, mode: PortableImportMode,
    target: ImportTarget, now: Long,
): FileImportReview.Records {
    try {
        val bytes = file.bytes
        val (format, data) = when (source) {
            MONICA_ZIP -> {
                require(hasAndroidEncryptedBackupPrefix(bytes) || bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4b.toByte())
                return reviewAndroidFile(file, password, mode, target, now)
            }
            MONICA_CSV -> {
                require(bytes.size <= ExchangeReadLimits.MIGRATION_CSV)
                val header = bytes.decodeToString(endIndex = minOf(bytes.size, 256)).removePrefix("\uFEFF")
                    .lineSequence().first().split(',', limit = 5).take(4).map { it.trim().removeSurrounding("\"").uppercase() }
                require(header == listOf("ID", "TYPE", "TITLE", "DATA"))
                return reviewAndroidFile(file, "", mode, target, now)
            }
            BITWARDEN_JSON -> {
                val root = readBitwardenJson(bytes, password)
                require("items" in root && "format" !in root && "entries" !in root)
                ImportFormat.BITWARDEN to BitwardenJsonCodec.decode(root, now, now).checkedImport()
            }
            ONE_PASSWORD -> ImportFormat.ONE_PASSWORD to readOnePassword(bytes, now)
            KDBX -> ImportFormat.KEEPASS to decodeKeePassKdbx(bytes, KdbxCredentials(password.ifEmpty { null }, key), now, now)
            AEGIS, STRATUM -> {
                val items = readAuthenticatorFile(bytes, password, source == AEGIS, now)
                val type = if (source == AEGIS) ImportFormat.AEGIS else ImportFormat.STRATUM
                type to PortableVaultData(exportedAtEpochMillis = now, secureItems = items)
            }
            in TransferFormat.csv -> ImportFormat.CSV_ITEMS to readSourceCsv(source, bytes, now, ::createEntryId)
            else -> throw TransferBlocked(TransferIssue.INCOMPLETE)
        }
        require(mode == PortableImportMode.MERGE || source == KDBX)
        return FileImportReview.Records(file.displayName, target, format, mode, data, reviewPortableImport(data, mode, target))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (blocked: TransferBlocked) {
        throw blocked
    } catch (_: Exception) {
        // Parser and decryption exceptions can quote private input.
        throw TransferBlocked(TransferIssue.INCOMPLETE)
    }
}

internal fun TransferFormat.eligibleAuthenticators(items: List<VaultSecureItem>) = items.filter { item ->
    val data = item.authenticator ?: return@filter false
    if (item.isDeleted || item.isArchived || item.itemType != VaultSecureItemType.AUTHENTICATOR || item.keepassDatabaseId != null ||
        item.mdbxDatabaseId != null || item.bitwardenVaultId != null) return@filter false
    when (this) {
        STEAM_MAFILE -> LocalSteamImportPolicy.local(item)
        TOTP_CSV -> data.otpType == VaultOtpType.TOTP
        GOOGLE_OTP_QR -> supportsGoogleTransfer(data)
        else -> false
    }
}

internal fun makeAndroidZip(data: PortableVaultData, password: String, protection: AndroidBackupFormat?): ByteArray {
    if (protection == null) {
        require(data.passkeys.isEmpty() && data.attachmentPayloads.isEmpty() && data.androidBackupExtras.isEmpty() &&
            data.entries.none { it.attachments.isNotEmpty() || it.passkeyBindings.isNotEmpty() } &&
            data.secureItems.none { it.attachments.isNotEmpty() || it.authenticator?.otpType == VaultOtpType.STEAM })
        return encodeAndroidArchive(data)
    }
    require(password.isNotBlank())
    val zip = encodeAndroidArchive(data)
    return try { AndroidBackupEncryption.encrypt(zip, password, protection) } finally { zip.fill(0) }
}
