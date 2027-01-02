package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.VaultOtpType
import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultSecureItem
import kotlinx.serialization.json.JsonObject

internal expect fun protectBitwardenJson(plain: ByteArray, password: String): ByteArray
internal expect fun readBitwardenJson(bytes: ByteArray, password: String): JsonObject
internal expect fun encodeAndroidKdbx(data: PortableVaultData, credentials: KdbxCredentials): ByteArray
internal expect fun readOnePassword(bytes: ByteArray, now: Long): PortableVaultData
internal expect fun readAuthenticatorFile(bytes: ByteArray, password: String, aegis: Boolean, now: Long): List<VaultSecureItem>
internal expect fun googleMigrationPages(items: List<VaultAuthenticatorData>): List<String>
internal expect fun totpCsv(items: List<VaultAuthenticatorData>): ByteArray
internal expect fun steamArchive(items: List<VaultSecureItem>): ByteArray

internal enum class TransferFormat {
    BITWARDEN_JSON, GOOGLE_QR, ONE_PASSWORD, MONICA_ZIP, KDBX, CSV_GROUP, AEGIS, STRATUM,
    MONICA_CSV, KEEPASS_CSV, BITWARDEN_CSV, BITWARDEN_AUTHENTICATOR_CSV, PROTON_PASS_CSV, CHROME_CSV, PASSWORD_KEYBOARD_CSV,
    ZIP_BACKUP, GOOGLE_OTP_QR, TOTP_CSV, EXPORT_KDBX, STEAM_MAFILE, EXPORT_BITWARDEN, BITWARDEN_JSON_ENCRYPTED;

    companion object {
        val imports = listOf(BITWARDEN_JSON, GOOGLE_QR, ONE_PASSWORD, MONICA_ZIP, KDBX, CSV_GROUP, AEGIS, STRATUM)
        val csv = listOf(MONICA_CSV, KEEPASS_CSV, BITWARDEN_CSV, BITWARDEN_AUTHENTICATOR_CSV, PROTON_PASS_CSV,
            CHROME_CSV, PASSWORD_KEYBOARD_CSV)
        val exports = listOf(ZIP_BACKUP, GOOGLE_OTP_QR, TOTP_CSV, EXPORT_KDBX, STEAM_MAFILE, EXPORT_BITWARDEN,
            BITWARDEN_JSON_ENCRYPTED)
    }
}

internal fun supportsGoogleTransfer(item: VaultAuthenticatorData): Boolean =
    (item.otpType == VaultOtpType.HOTP || (item.otpType == VaultOtpType.TOTP && item.period == 30)) &&
        item.digits in listOf(6, 8) && item.algorithm in setOf("SHA1", "SHA256", "SHA512") && item.counter >= 0 &&
        (item.issuer.isNotBlank() || item.accountName.isNotBlank())
