package com.monicapass.kmp.domain

import kotlinx.serialization.Serializable

@Serializable
enum class VaultSecureItemType {
    AUTHENTICATOR,
    NOTE,
    BANK_CARD,
    DOCUMENT,
    BILLING_ADDRESS,
    PAYMENT_ACCOUNT,
}

@Serializable
enum class VaultOtpType { TOTP, HOTP, STEAM, YANDEX, MOTP }

internal val numericOtpDigits = 4..10

@Serializable
data class VaultAuthenticatorData(
    val secret: String,
    val issuer: String = "",
    val accountName: String = "",
    val period: Int = 30,
    val digits: Int = 6,
    val algorithm: String = "SHA1",
    val otpType: VaultOtpType = VaultOtpType.TOTP,
    val counter: Long = 0,
    val pin: String = "",
    val link: String = "",
    val associatedApp: String = "",
    val customIconType: String = VaultEntry.ICON_TYPE_NONE,
    val customIconValue: String? = null,
    val customIconUpdatedAt: Long = 0,
    val boundPasswordId: String? = null,
    val legacyBoundPasswordId: Long? = null,
    val steamFingerprint: String = "",
    val steamId: String = "",
    val steamDeviceId: String = "",
    val steamSerialNumber: String = "",
    val steamSharedSecretBase64: String = "",
    val steamRevocationCode: String = "",
    val steamIdentitySecret: String = "",
    val steamTokenGid: String = "",
    /** Encrypted Steam community session credentials imported from a maFile/login flow. */
    val steamAccessToken: String = "",
    val steamRefreshToken: String = "",
    val steamLoginSecure: String = "",
    val steamSessionId: String = "",
    val steamRawJson: String = "",
    /** Last accepted canonical maFile, encrypted with the item; used only for safe reimport. */
    val steamImportSourceJson: String = "",
    /** Explicit Monica Android TOTP compatibility; never infer a proprietary Yandex credential's algorithm. */
    val yandexAndroidTotp: Boolean = false,
    val mobileOtpAndroidDigits: Boolean = false,
) {
    fun normalized(): VaultAuthenticatorData = copy(
        secret = when (otpType) {
            VaultOtpType.MOTP,
            VaultOtpType.STEAM,
            -> secret.trim()
            // Keep an entered value editable even if it consists entirely of separators.
            else -> secret.filterNot { it.isWhitespace() || it == '-' }.uppercase().ifEmpty { secret.trim() }
        },
        issuer = issuer.trim(),
        accountName = accountName.trim(),
        period = period.coerceAtLeast(1),
        digits = digits.coerceIn(numericOtpDigits),
        algorithm = algorithm.trim().uppercase().let { if (it in SUPPORTED_ALGORITHMS) it else "SHA1" },
        counter = counter.coerceAtLeast(0),
        steamSharedSecretBase64 = steamSharedSecretBase64.trim(),
        steamId = steamId.trim(),
        steamAccessToken = steamAccessToken.trim(),
        steamRefreshToken = steamRefreshToken.trim(),
        steamLoginSecure = steamLoginSecure.trim(),
        steamSessionId = steamSessionId.trim(),
    )

    companion object {
        private val SUPPORTED_ALGORITHMS = setOf("SHA1", "SHA256", "SHA512")
    }
}

@Serializable
data class VaultNoteData(
    val content: String,
    val tags: List<String> = emptyList(),
    val isMarkdown: Boolean = false,
    val customFields: List<VaultSecureField> = emptyList(),
) {
    fun normalized(): VaultNoteData = copy(
        tags = tags.map(String::trim).filter(String::isNotBlank).distinct(),
    )
}

@Serializable
enum class VaultSecureFieldType { TEXT, HIDDEN, BOOLEAN }

@Serializable
data class VaultSecureField(
    val label: String,
    val value: String = "",
    val type: VaultSecureFieldType = VaultSecureFieldType.TEXT,
)

@Serializable
enum class VaultCardType { CREDIT, DEBIT, PREPAID }

@Serializable
data class VaultBankCardData(
    val cardNumber: String,
    val cardholderName: String,
    val expiryMonth: String,
    val expiryYear: String,
    val cvv: String = "",
    val bankName: String = "",
    val cardType: VaultCardType = VaultCardType.CREDIT,
    val billingAddress: String = "",
    val brand: String = "",
    val nickname: String = "",
    val validFromMonth: String = "",
    val validFromYear: String = "",
    val pin: String = "",
    val iban: String = "",
    val swiftBic: String = "",
    val routingNumber: String = "",
    val accountNumber: String = "",
    val branchCode: String = "",
    val currency: String = "",
    val customerServicePhone: String = "",
    val customFields: List<VaultSecureField> = emptyList(),
    val cardFace: VaultCardFaceConfig? = null,
    val editorSectionOrder: List<String> = emptyList(),
    val bankBranch: String = "",
    val cardholderFirstName: String = "",
    val cardholderMiddleName: String = "",
    val cardholderLastName: String = "",
)

@Serializable
enum class VaultDocumentType { ID_CARD, PASSPORT, DRIVER_LICENSE, SOCIAL_SECURITY, OTHER }

@Serializable
data class VaultDocumentData(
    val documentType: VaultDocumentType,
    val documentNumber: String,
    val fullName: String,
    val issuedDate: String = "",
    val expiryDate: String = "",
    val issuedBy: String = "",
    val nationality: String = "",
    val additionalInfo: String = "",
    val title: String = "",
    val firstName: String = "",
    val middleName: String = "",
    val lastName: String = "",
    val address1: String = "",
    val address2: String = "",
    val address3: String = "",
    val city: String = "",
    val stateProvince: String = "",
    val postalCode: String = "",
    val country: String = "",
    val company: String = "",
    val email: String = "",
    val phone: String = "",
    val ssn: String = "",
    val username: String = "",
    val passportNumber: String = "",
    val licenseNumber: String = "",
    val customFields: List<VaultSecureField> = emptyList(),
    val cardFace: VaultCardFaceConfig? = null,
    val editorSectionOrder: List<String> = emptyList(),
    val district: String = "",
    val homeEmail: String = "",
    val homePhone: String = "",
    val workEmail: String = "",
    val workPhone: String = "",
    val walletTemplate: String = "",
    val walletFields: Map<String, String> = emptyMap(),
    val boardingPassBarcode: VaultBoardingPassBarcode? = null,
)

@Serializable
data class VaultBillingAddressData(
    val fullName: String = "",
    val company: String = "",
    val streetAddress: String = "",
    val apartment: String = "",
    val city: String = "",
    val stateProvince: String = "",
    val postalCode: String = "",
    val country: String = "",
    val phone: String = "",
    val email: String = "",
    val isDefault: Boolean = false,
    val customFields: List<VaultSecureField> = emptyList(),
    val cardFace: VaultCardFaceConfig? = null,
    val editorSectionOrder: List<String> = emptyList(),
    val firstName: String = "",
    val middleName: String = "",
    val lastName: String = "",
    val addressLine3: String = "",
    val district: String = "",
    val homeEmail: String = "",
    val homePhone: String = "",
    val workEmail: String = "",
    val workPhone: String = "",
)

@Serializable
enum class VaultPaymentAccountType {
    DIGITAL_WALLET,
    BANK_ACCOUNT,
    PAYMENT_APP,
    BUY_NOW_PAY_LATER,
    CRYPTO_WALLET,
    OTHER,
}

@Serializable
data class VaultPaymentAccountData(
    val paymentType: VaultPaymentAccountType = VaultPaymentAccountType.DIGITAL_WALLET,
    val provider: String = "",
    val accountName: String = "",
    val accountHolderName: String = "",
    val email: String = "",
    val phone: String = "",
    val username: String = "",
    val accountId: String = "",
    val maskedAccountNumber: String = "",
    val linkedCardLast4: String = "",
    val routingNumber: String = "",
    val iban: String = "",
    val swiftBic: String = "",
    val billingAddress: String = "",
    val website: String = "",
    val currency: String = "",
    val notes: String = "",
    val isDefault: Boolean = false,
    val customFields: List<VaultSecureField> = emptyList(),
)

@Serializable
data class VaultSecureItem(
    val id: String,
    val itemType: VaultSecureItemType,
    val title: String,
    val notes: String = "",
    val isFavorite: Boolean = false,
    val sortOrder: Int = 0,
    val createdAtEpochMillis: Long = 0,
    val updatedAtEpochMillis: Long = 0,
    val imageReferences: List<String> = emptyList(),
    val attachments: List<VaultAttachment> = emptyList(),
    val categoryId: String? = null,
    val legacyAndroidId: Long? = null,
    val legacyCategoryId: Long? = null,
    val keepassDatabaseId: Long? = null,
    val keepassGroupPath: String? = null,
    val keepassEntryUuid: String? = null,
    val keepassGroupUuid: String? = null,
    val mdbxDatabaseId: Long? = null,
    val mdbxFolderId: String? = null,
    val isDeleted: Boolean = false,
    val deletedAtEpochMillis: Long? = null,
    val replicaGroupId: String? = null,
    val bitwardenVaultId: Long? = null,
    val bitwardenCipherId: String? = null,
    val bitwardenFolderId: String? = null,
    val bitwardenRevisionDate: String? = null,
    val bitwardenLocalModified: Boolean = false,
    val syncStatus: String = "NONE",
    val authenticator: VaultAuthenticatorData? = null,
    val note: VaultNoteData? = null,
    val bankCard: VaultBankCardData? = null,
    val document: VaultDocumentData? = null,
    val billingAddress: VaultBillingAddressData? = null,
    val paymentAccount: VaultPaymentAccountData? = null,
    val isArchived: Boolean = false,
    val archivedAtEpochMillis: Long? = null,
    val androidBackupMetadata: kotlinx.serialization.json.JsonObject? = null,
) {
    fun normalized(nowEpochMillis: Long, existing: VaultSecureItem? = null): VaultSecureItem {
        require(title.isNotBlank()) { "Secure item title is required" }
        require(payloadCount() == 1 && hasExpectedPayload()) { "Secure item payload does not match its type" }
        return copy(
            title = title.trim(),
            notes = if (note != null && existing?.androidBackupMetadata != null &&
                notes == existing.notes && notes == existing.note?.content
            ) note.content else notes,
            createdAtEpochMillis = existing?.createdAtEpochMillis
                ?: createdAtEpochMillis.takeIf { it > 0 }
                ?: nowEpochMillis,
            updatedAtEpochMillis = nowEpochMillis,
            imageReferences = imageReferences.map(String::trim).filter(String::isNotBlank).distinct(),
            attachments = attachments.filter { it.sizeBytes >= 0 },
            authenticator = authenticator?.normalized(),
            note = note?.normalized(),
        )
    }

    private fun payloadCount(): Int = listOf(
        authenticator,
        note,
        bankCard,
        document,
        billingAddress,
        paymentAccount,
    ).count { it != null }

    private fun hasExpectedPayload(): Boolean = when (itemType) {
        VaultSecureItemType.AUTHENTICATOR -> authenticator != null
        VaultSecureItemType.NOTE -> note != null
        VaultSecureItemType.BANK_CARD -> bankCard != null
        VaultSecureItemType.DOCUMENT -> document != null
        VaultSecureItemType.BILLING_ADDRESS -> billingAddress != null
        VaultSecureItemType.PAYMENT_ACCOUNT -> paymentAccount != null
    }
}

@Serializable
data class VaultPasskey(
    val id: String,
    val credentialId: String,
    val rpId: String,
    val rpName: String,
    val userId: String,
    val userName: String,
    val userDisplayName: String,
    val publicKeyAlgorithm: Int = -7,
    val publicKey: String,
    val privateKeyReference: String,
    val createdAtEpochMillis: Long = 0,
    val lastUsedAtEpochMillis: Long = 0,
    val useCount: Int = 0,
    val iconUrl: String? = null,
    val isDiscoverable: Boolean = true,
    val isUserVerificationRequired: Boolean = true,
    val transports: List<String> = listOf("internal"),
    val aaguid: String = "",
    val signCount: Long = 0,
    val isBackedUp: Boolean = false,
    val notes: String = "",
    val isFavorite: Boolean = false,
    val boundPasswordId: String? = null,
    val legacyAndroidId: Long? = null,
    val legacyBoundPasswordId: Long? = null,
    val categoryId: String? = null,
    val legacyCategoryId: Long? = null,
    val keepassDatabaseId: Long? = null,
    val keepassGroupPath: String? = null,
    val mdbxDatabaseId: Long? = null,
    val mdbxFolderId: String? = null,
    val bitwardenVaultId: Long? = null,
    val bitwardenFolderId: String? = null,
    val bitwardenCipherId: String? = null,
    val syncStatus: String = "NONE",
    val passkeyMode: String = MODE_LEGACY,
    /** Base64URL of the original PKCS#8 DER, only inside a protected software record. */
    val privateKeyPkcs8: String? = null,
    val isBackupEligible: Boolean = false,
    val androidBackupMetadata: kotlinx.serialization.json.JsonObject? = null,
    val fido2Extensions: kotlinx.serialization.json.JsonElement? = null,
    val mdbxMetadata: kotlinx.serialization.json.JsonObject? = null,
    val mdbxEntryId: String? = null,
) {
    // Legacy Android archives omitted one or both flags. Runtime defaults are not backup evidence.
    fun hasBackupFlag(name: String): Boolean = androidBackupMetadata?.let {
        it[name] != null && it[name] != kotlinx.serialization.json.JsonNull
    } ?: true

    val software: Boolean get() = passkeyMode == MODE_SOFTWARE_ES256 || passkeyMode == MODE_SOFTWARE

    fun normalized(nowEpochMillis: Long, existing: VaultPasskey? = null): VaultPasskey {
        require(credentialId.isNotBlank()) { "Passkey credential ID is required" }
        require(rpId.isNotBlank()) { "Passkey relying-party ID is required" }
        require(publicKey.isNotBlank()) { "Passkey public key is required" }
        if (software) {
            require(!privateKeyPkcs8.isNullOrBlank() && privateKeyReference.isBlank()) { "Invalid software passkey material" }
            require(publicKeyAlgorithm in SOFTWARE_ALGORITHMS && (passkeyMode != MODE_SOFTWARE_ES256 || publicKeyAlgorithm == -7))
        } else {
            require(privateKeyReference.isNotBlank() && privateKeyPkcs8 == null) { "Passkey platform key reference is required" }
        }
        require(signCount in 0..0xffff_ffffL && (!isBackedUp || isBackupEligible || !software)) { "Invalid passkey counter or backup state" }
        if (existing != null && (existing.software || software)) {
            require(existing.software && software && credentialId == existing.credentialId && rpId == existing.rpId &&
                userId == existing.userId && publicKeyAlgorithm == existing.publicKeyAlgorithm && publicKey == existing.publicKey &&
                privateKeyPkcs8 == existing.privateKeyPkcs8 && isBackupEligible == existing.isBackupEligible &&
                fido2Extensions == existing.fido2Extensions) { "Registered credential changed" }
        }
        return copy(
            legacyBoundPasswordId = legacyBoundPasswordId.takeIf { boundPasswordId != null },
            credentialId = credentialId.trim(),
            rpId = rpId.trim().lowercase(),
            // Keep imported account labels verbatim so an unchanged Android archive can be merged again.
            rpName = if (androidBackupMetadata != null) rpName else rpName.trim(),
            userName = if (androidBackupMetadata != null) userName else userName.trim(),
            userDisplayName = if (androidBackupMetadata != null) userDisplayName else userDisplayName.trim(),
            createdAtEpochMillis = existing?.createdAtEpochMillis
                ?: createdAtEpochMillis.takeIf { it > 0 }
                ?: nowEpochMillis,
            lastUsedAtEpochMillis = lastUsedAtEpochMillis.takeIf { it > 0 } ?: nowEpochMillis,
            useCount = maxOf(useCount, existing?.useCount ?: 0),
            signCount = maxOf(signCount, existing?.signCount ?: 0L),
            transports = transports.map(String::trim).filter(String::isNotBlank).distinct(),
        )
    }

    fun displayTitle(): String = notes.trim()
        .ifBlank { userDisplayName.trim() }
        .ifBlank { userName.trim() }
        .ifBlank { rpName.trim() }
        .ifBlank { rpId.trim() }

    override fun toString(): String = "VaultPasskey(id=$id, mode=$passkeyMode, privateMaterial=<redacted>)"

    companion object {
        const val MODE_LEGACY = "LEGACY"
        const val MODE_BITWARDEN = "BW_COMPAT"
        const val MODE_KEEPASS = "KEEPASS_COMPAT"
        const val MODE_ANDROID_KEYSTORE = "ANDROID_KEYSTORE_V1"
        const val MODE_SOFTWARE_ES256 = "SOFTWARE_ES256_V1"
        const val MODE_SOFTWARE = "SOFTWARE_PKCS8_V2"
        val SOFTWARE_ALGORITHMS = setOf(-7, -35, -51, -257, -48, -49, -50)
        fun softwareMode(algorithm: Int) = if (algorithm == -7) MODE_SOFTWARE_ES256 else MODE_SOFTWARE
    }
}
