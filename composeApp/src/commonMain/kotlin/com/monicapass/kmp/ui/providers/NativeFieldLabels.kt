package com.monicapass.kmp.ui.providers

import androidx.compose.runtime.Composable
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.monicapass.kmp.providers.bitwarden.BitwardenVaultCipher
import com.monicapass.kmp.providers.bitwarden.BitwardenVaultReadOnlyReason

internal fun sensitiveNativeField(name: String) = name.lowercase() in setOf("password", "totp", "code", "privatekey", "number", "ssn", "passportnumber", "licensenumber")

@Composable
internal fun bitwardenReadOnlyLabel(cipher: BitwardenVaultCipher): String = stringResource(when {
    cipher.readOnlyReason == BitwardenVaultReadOnlyReason.PASSWORD_REQUIRED -> Res.string.providers_bitwarden_password_required
    cipher.readOnlyReason == BitwardenVaultReadOnlyReason.VERIFIED_PROTECTED -> Res.string.providers_bitwarden_verified_read_only
    cipher.readOnlyReason == BitwardenVaultReadOnlyReason.KEY_UNAVAILABLE -> Res.string.providers_key_unavailable
    cipher.readOnlyReason in setOf(BitwardenVaultReadOnlyReason.UNREADABLE, BitwardenVaultReadOnlyReason.PARTIAL_FORMAT, BitwardenVaultReadOnlyReason.UNSUPPORTED_TYPE) -> Res.string.providers_retained_unreadable
    else -> Res.string.providers_read_only
})

internal fun bitwardenTypeFields(type: Int): Map<String, String> = when (type) {
    1 -> listOf("username", "password", "totp")
    2 -> emptyList()
    3 -> listOf("cardholderName", "brand", "number", "expMonth", "expYear", "code")
    4 -> listOf("title", "firstName", "middleName", "lastName", "address1", "address2", "address3", "city", "state", "postalCode", "country", "company", "email", "phone", "ssn", "username", "passportNumber", "licenseNumber")
    5 -> listOf("privateKey", "publicKey", "keyFingerprint")
    else -> emptyList()
}.associateWith { "" }

@Composable
internal fun bitwardenTypeLabel(type: Int): String = stringResource(when (type) {
    1 -> Res.string.providers_type_login
    2 -> Res.string.providers_type_note
    3 -> Res.string.providers_type_card
    4 -> Res.string.providers_type_identity
    5 -> Res.string.providers_type_ssh
    else -> Res.string.providers_name
})

@Composable
internal fun nativeFieldLabel(name: String): String {
    val resource = when (name.lowercase()) {
        "title" -> Res.string.title
        "username" -> Res.string.username
        "password" -> Res.string.password
        "url" -> Res.string.website
        "notes" -> Res.string.notes
        "totp" -> Res.string.providers_otp
        "cardholdername" -> Res.string.cardholder_name
        "brand" -> Res.string.bank_card_brand_label
        "number" -> Res.string.card_number
        "expmonth" -> Res.string.providers_expiry_month
        "expyear" -> Res.string.providers_expiry_year
        "code" -> Res.string.cvv
        "firstname" -> Res.string.document_first_name_label
        "middlename" -> Res.string.document_middle_name_label
        "lastname" -> Res.string.document_last_name_label
        "address1", "address2", "address3" -> Res.string.address_line
        "city" -> Res.string.city
        "state" -> Res.string.state_province
        "postalcode" -> Res.string.postal_code
        "country" -> Res.string.country
        "company" -> Res.string.document_company_label
        "email" -> Res.string.email
        "phone" -> Res.string.phone
        "ssn" -> Res.string.document_ssn_label
        "passportnumber" -> Res.string.document_passport_number_label
        "licensenumber" -> Res.string.document_license_number_label
        "privatekey" -> Res.string.ssh_key_private_key
        "publickey" -> Res.string.ssh_key_public_key
        "keyfingerprint" -> Res.string.ssh_key_fingerprint
        else -> null
    }
    return resource?.let { stringResource(it) } ?: name
}
