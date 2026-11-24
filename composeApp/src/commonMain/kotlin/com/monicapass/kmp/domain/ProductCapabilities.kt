package com.monicapass.kmp.domain

/** Product scope is independent of whether a platform happens to provide an adapter. */
enum class ProductFeature {
    PASSWORDS,
    AUTHENTICATOR,
    WALLET,
    NOTES,
    PASSKEY_METADATA,
    PASSWORD_AUTOFILL,
    PASSKEY_PROVIDER,
    GENERATOR,
    STEAM_GUARD_LOCAL,
    LOCAL_BACKUP,
    CATEGORIES,
    TRASH,
    SECURITY_ANALYSIS,
    APPEARANCE,
    BITWARDEN_VAULT,
    BITWARDEN_SEND,
    KEEPASS,
    MDBX,
    REMOTE_BACKUP,
    STEAM_ONLINE,
}

/**
 * A shared allowlist for navigation, settings, and dependency wiring.
 * Adding an enum entry does not enable it. Platform availability must still be checked
 * separately, for example before showing a biometric prompt or a credential provider.
 */
class ProductCapabilities private constructor(private val enabled: Set<ProductFeature>) {
    fun supports(feature: ProductFeature): Boolean = feature in enabled

    fun requireSupported(feature: ProductFeature) {
        check(supports(feature)) { "Feature is outside this product's scope: $feature" }
    }

    companion object {
        val Desktop by lazy { ProductCapabilities(LocalOnly.enabled + setOf(
            ProductFeature.BITWARDEN_VAULT, ProductFeature.BITWARDEN_SEND,
            ProductFeature.KEEPASS, ProductFeature.REMOTE_BACKUP, ProductFeature.STEAM_ONLINE,
        )) }

        val LocalOnly = ProductCapabilities(
            setOf(
                ProductFeature.PASSWORDS,
                ProductFeature.AUTHENTICATOR,
                ProductFeature.WALLET,
                ProductFeature.NOTES,
                ProductFeature.PASSKEY_METADATA,
                ProductFeature.PASSWORD_AUTOFILL,
                ProductFeature.GENERATOR,
                ProductFeature.STEAM_GUARD_LOCAL,
                ProductFeature.LOCAL_BACKUP,
                ProductFeature.CATEGORIES,
                ProductFeature.TRASH,
                ProductFeature.SECURITY_ANALYSIS,
                ProductFeature.APPEARANCE,
            ),
        )
    }
}
