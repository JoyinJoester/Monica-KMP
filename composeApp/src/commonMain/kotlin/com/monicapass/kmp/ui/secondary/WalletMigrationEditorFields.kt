package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.domain.*
import monica_kmp.composeapp.generated.resources.*

internal fun walletSectionOrder(type: VaultSecureItemType?, saved: List<String>, available: List<String>): List<String> {
    val defaults = when (type) {
        VaultSecureItemType.BANK_CARD -> listOf("billing", "extended", "name_parts", "custom", "notes", "photos", "attachments")
        VaultSecureItemType.DOCUMENT -> listOf("identity", "address", "home_contact", "work_contact", "custom", "photos", "notes", "attachments")
        VaultSecureItemType.BILLING_ADDRESS -> listOf("name_parts", "address_extra", "home_contact", "work_contact", "contact", "custom", "notes")
        else -> emptyList()
    }
    return ((saved + defaults).filter { it in available } + available).distinct()
}

internal val walletSectionTitles = mapOf(
    "name_parts" to Res.string.migration_wallet_wallet_name_parts,
    "billing" to Res.string.migration_wallet_billing_address,
    "extended" to Res.string.migration_wallet_extended_fields_title,
    "identity" to Res.string.migration_wallet_document_identity_extended_title,
    "address" to Res.string.migration_wallet_document_address_extra_title,
    "address_extra" to Res.string.migration_wallet_wallet_address_extra,
    "home_contact" to Res.string.migration_wallet_wallet_home_contact,
    "work_contact" to Res.string.migration_wallet_wallet_work_contact,
    "contact" to Res.string.migration_wallet_billing_address_contact_title,
)

internal fun walletBankFields(value: VaultBankCardData, update: (VaultBankCardData) -> Unit): Map<String, List<WalletMigrationField>> = linkedMapOf(
    "primary" to listOf(
        WalletMigrationField(Res.string.migration_wallet_card_number, value.cardNumber, { update(value.copy(cardNumber = it)) }),
        WalletMigrationField(Res.string.migration_wallet_cardholder_name, value.cardholderName, { update(value.copy(cardholderName = it)) }),
        WalletMigrationField(Res.string.migration_wallet_month, value.expiryMonth, { update(value.copy(expiryMonth = it)) }),
        WalletMigrationField(Res.string.migration_wallet_year, value.expiryYear, { update(value.copy(expiryYear = it)) }),
        WalletMigrationField(Res.string.migration_wallet_cvv, value.cvv, { update(value.copy(cvv = it)) }, hidden = true),
        WalletMigrationField(Res.string.migration_wallet_bank_name, value.bankName, { update(value.copy(bankName = it)) }),
        WalletMigrationField(Res.string.migration_wallet_bank_branch, value.bankBranch, { update(value.copy(bankBranch = it)) }),
    ),
    "name_parts" to listOf(
        WalletMigrationField(Res.string.migration_wallet_document_first_name_label, value.cardholderFirstName, { update(value.copy(cardholderFirstName = it)) }),
        WalletMigrationField(Res.string.migration_wallet_document_middle_name_label, value.cardholderMiddleName, { update(value.copy(cardholderMiddleName = it)) }),
        WalletMigrationField(Res.string.migration_wallet_document_last_name_label, value.cardholderLastName, { update(value.copy(cardholderLastName = it)) }),
    ),
    "billing" to listOf(
        WalletMigrationField(Res.string.migration_wallet_billing_address, value.billingAddress, { update(value.copy(billingAddress = it)) }),
    ),
    "extended" to listOf(
        WalletMigrationField(Res.string.migration_wallet_bank_card_nickname_label, value.nickname, { update(value.copy(nickname = it)) }),
        WalletMigrationField(Res.string.migration_wallet_bank_card_brand_label, value.brand, { update(value.copy(brand = it)) }),
        WalletMigrationField(Res.string.migration_wallet_bank_card_valid_from_month, value.validFromMonth, { update(value.copy(validFromMonth = it)) }),
        WalletMigrationField(Res.string.migration_wallet_bank_card_valid_from_year, value.validFromYear, { update(value.copy(validFromYear = it)) }),
        WalletMigrationField(Res.string.migration_wallet_payment_account_iban, value.iban, { update(value.copy(iban = it)) }),
        WalletMigrationField(Res.string.migration_wallet_payment_account_swift_bic, value.swiftBic, { update(value.copy(swiftBic = it)) }),
        WalletMigrationField(Res.string.migration_wallet_bank_card_account_number_label, value.accountNumber, { update(value.copy(accountNumber = it)) }, hidden = true),
        WalletMigrationField(Res.string.migration_wallet_bank_card_routing_number_label, value.routingNumber, { update(value.copy(routingNumber = it)) }, hidden = true),
        WalletMigrationField(Res.string.migration_wallet_bank_card_branch_code_label, value.branchCode, { update(value.copy(branchCode = it)) }),
        WalletMigrationField(Res.string.migration_wallet_bank_card_currency_label, value.currency, { update(value.copy(currency = it)) }),
        WalletMigrationField(Res.string.migration_wallet_bank_card_customer_service_phone_label, value.customerServicePhone, { update(value.copy(customerServicePhone = it)) }),
        WalletMigrationField(Res.string.migration_wallet_bank_card_pin_label, value.pin, { update(value.copy(pin = it)) }, hidden = true),
    ),
)


internal fun walletDocumentFields(value: VaultDocumentData, update: (VaultDocumentData) -> Unit): Map<String, List<WalletMigrationField>> = linkedMapOf(
    "primary" to listOf(
        WalletMigrationField(Res.string.migration_wallet_document_number, value.documentNumber, { update(value.copy(documentNumber = it)) }, hidden = true),
        WalletMigrationField(Res.string.migration_wallet_full_name, value.fullName, { update(value.copy(fullName = it)) }),
        WalletMigrationField(Res.string.migration_wallet_issued_date, value.issuedDate, { update(value.copy(issuedDate = it)) }),
        WalletMigrationField(Res.string.migration_wallet_expiry_date_label, value.expiryDate, { update(value.copy(expiryDate = it)) }),
        WalletMigrationField(Res.string.migration_wallet_issued_by, value.issuedBy, { update(value.copy(issuedBy = it)) }),
        WalletMigrationField(Res.string.migration_wallet_nationality, value.nationality, { update(value.copy(nationality = it)) }),
    ),
    "identity" to listOf(
        WalletMigrationField(Res.string.migration_wallet_document_title_prefix_label, value.title, { update(value.copy(title = it)) }),
        WalletMigrationField(Res.string.migration_wallet_document_first_name_label, value.firstName, { update(value.copy(firstName = it)) }),
        WalletMigrationField(Res.string.migration_wallet_document_middle_name_label, value.middleName, { update(value.copy(middleName = it)) }),
        WalletMigrationField(Res.string.migration_wallet_document_last_name_label, value.lastName, { update(value.copy(lastName = it)) }),
        WalletMigrationField(Res.string.migration_wallet_document_company_label, value.company, { update(value.copy(company = it)) }),
        WalletMigrationField(Res.string.migration_wallet_username, value.username, { update(value.copy(username = it)) }),
        WalletMigrationField(Res.string.migration_wallet_email, value.email, { update(value.copy(email = it)) }),
        WalletMigrationField(Res.string.migration_wallet_phone, value.phone, { update(value.copy(phone = it)) }),
    ),
    "address" to listOf(
        WalletMigrationField(Res.string.migration_wallet_wallet_district, value.district, { update(value.copy(district = it)) }),
        WalletMigrationField(Res.string.migration_wallet_document_address_line_1, value.address1, { update(value.copy(address1 = it)) }),
        WalletMigrationField(Res.string.migration_wallet_document_address_line_2, value.address2, { update(value.copy(address2 = it)) }),
        WalletMigrationField(Res.string.migration_wallet_document_address_line_3, value.address3, { update(value.copy(address3 = it)) }),
        WalletMigrationField(Res.string.migration_wallet_city, value.city, { update(value.copy(city = it)) }),
        WalletMigrationField(Res.string.migration_wallet_state, value.stateProvince, { update(value.copy(stateProvince = it)) }),
        WalletMigrationField(Res.string.migration_wallet_postal_code, value.postalCode, { update(value.copy(postalCode = it)) }),
        WalletMigrationField(Res.string.migration_wallet_country, value.country, { update(value.copy(country = it)) }),
        WalletMigrationField(Res.string.migration_wallet_document_passport_number_label, value.passportNumber, { update(value.copy(passportNumber = it)) }),
        WalletMigrationField(Res.string.migration_wallet_document_license_number_label, value.licenseNumber, { update(value.copy(licenseNumber = it)) }),
        WalletMigrationField(Res.string.migration_wallet_document_ssn_label, value.ssn, { update(value.copy(ssn = it)) }),
        WalletMigrationField(Res.string.migration_wallet_document_additional_info_label, value.additionalInfo, { update(value.copy(additionalInfo = it)) }),
    ),
    "home_contact" to listOf(
        WalletMigrationField(Res.string.migration_wallet_email, value.homeEmail, { update(value.copy(homeEmail = it)) }),
        WalletMigrationField(Res.string.migration_wallet_phone, value.homePhone, { update(value.copy(homePhone = it)) }),
    ),
    "work_contact" to listOf(
        WalletMigrationField(Res.string.migration_wallet_email, value.workEmail, { update(value.copy(workEmail = it)) }),
        WalletMigrationField(Res.string.migration_wallet_phone, value.workPhone, { update(value.copy(workPhone = it)) }),
    ),
)


internal fun walletAddressFields(value: VaultBillingAddressData, update: (VaultBillingAddressData) -> Unit): Map<String, List<WalletMigrationField>> = linkedMapOf(
    "primary" to listOf(
        WalletMigrationField(Res.string.migration_wallet_full_name, value.fullName, { update(value.copy(fullName = it)) }),
        WalletMigrationField(Res.string.migration_wallet_document_company_label, value.company, { update(value.copy(company = it)) }),
        WalletMigrationField(Res.string.migration_wallet_street_address, value.streetAddress, { update(value.copy(streetAddress = it)) }),
        WalletMigrationField(Res.string.migration_wallet_apartment, value.apartment, { update(value.copy(apartment = it)) }),
        WalletMigrationField(Res.string.migration_wallet_city, value.city, { update(value.copy(city = it)) }),
        WalletMigrationField(Res.string.migration_wallet_state_province, value.stateProvince, { update(value.copy(stateProvince = it)) }),
        WalletMigrationField(Res.string.migration_wallet_postal_code, value.postalCode, { update(value.copy(postalCode = it)) }),
        WalletMigrationField(Res.string.migration_wallet_country, value.country, { update(value.copy(country = it)) }),
    ),
    "name_parts" to listOf(
        WalletMigrationField(Res.string.migration_wallet_document_first_name_label, value.firstName, { update(value.copy(firstName = it)) }),
        WalletMigrationField(Res.string.migration_wallet_document_middle_name_label, value.middleName, { update(value.copy(middleName = it)) }),
        WalletMigrationField(Res.string.migration_wallet_document_last_name_label, value.lastName, { update(value.copy(lastName = it)) }),
    ),
    "address_extra" to listOf(
        WalletMigrationField(Res.string.migration_wallet_wallet_district, value.district, { update(value.copy(district = it)) }),
        WalletMigrationField(Res.string.migration_wallet_document_address_line_3, value.addressLine3, { update(value.copy(addressLine3 = it)) }),
    ),
    "contact" to listOf(
        WalletMigrationField(Res.string.migration_wallet_email, value.email, { update(value.copy(email = it)) }),
        WalletMigrationField(Res.string.migration_wallet_phone, value.phone, { update(value.copy(phone = it)) }),
    ),
    "home_contact" to listOf(
        WalletMigrationField(Res.string.migration_wallet_email, value.homeEmail, { update(value.copy(homeEmail = it)) }),
        WalletMigrationField(Res.string.migration_wallet_phone, value.homePhone, { update(value.copy(homePhone = it)) }),
    ),
    "work_contact" to listOf(
        WalletMigrationField(Res.string.migration_wallet_email, value.workEmail, { update(value.copy(workEmail = it)) }),
        WalletMigrationField(Res.string.migration_wallet_phone, value.workPhone, { update(value.copy(workPhone = it)) }),
    ),
)

