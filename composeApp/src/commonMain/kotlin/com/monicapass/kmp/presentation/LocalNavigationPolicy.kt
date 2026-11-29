package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.ProductCapabilities
import com.monicapass.kmp.domain.ProductFeature

/** Codes and passkeys have independent, configurable Dock destinations. */
open class VaultNavigationPolicy(private val capabilities: ProductCapabilities) {
    private val destinationFeatures = mapOf(
        VaultDestination.PASSWORDS to ProductFeature.PASSWORDS,
        VaultDestination.AUTHENTICATOR to ProductFeature.AUTHENTICATOR,
        VaultDestination.WALLET to ProductFeature.WALLET,
        VaultDestination.NOTES to ProductFeature.NOTES,
        VaultDestination.PASSKEY to ProductFeature.PASSKEY_METADATA,
        VaultDestination.GENERATOR to ProductFeature.GENERATOR,
        VaultDestination.STEAM to ProductFeature.STEAM_GUARD_LOCAL,
        VaultDestination.SEND to ProductFeature.BITWARDEN_SEND,
    )

    private fun isDestinationEnabled(destination: VaultDestination): Boolean {
        // Settings is the always-reachable shell for locking and local preferences.
        if (destination == VaultDestination.SETTINGS) return true
        // The legacy multi-provider overview has no local-only destination capability.
        val feature = destinationFeatures[destination] ?: return false
        return capabilities.supports(feature)
    }

    val defaultDestinations: List<VaultDestination> = listOf(
        VaultDestination.PASSWORDS,
        VaultDestination.AUTHENTICATOR,
        VaultDestination.PASSKEY,
        VaultDestination.WALLET,
        VaultDestination.NOTES,
        VaultDestination.SETTINGS,
    ).filter(::isDestinationEnabled)

    val optionalDestinations: List<VaultDestination> = listOf(
        VaultDestination.GENERATOR,
        VaultDestination.STEAM,
        VaultDestination.SEND,
    ).filter(::isDestinationEnabled)

    val destinationOptions: List<VaultDestination> =
        defaultDestinations.dropLast(1) + optionalDestinations + VaultDestination.SETTINGS

    // SettingsManager's actual new-install defaults; legacy empty preferences keep defaultDestinations.
    val originalDefaultDestinations = listOf(VaultDestination.PASSWORDS, VaultDestination.AUTHENTICATOR, VaultDestination.PASSKEY, VaultDestination.WALLET, VaultDestination.SETTINGS)
    val originalDestinationOrder = listOf(VaultDestination.PASSWORDS, VaultDestination.AUTHENTICATOR,
        VaultDestination.PASSKEY, VaultDestination.WALLET, VaultDestination.NOTES, VaultDestination.STEAM, VaultDestination.GENERATOR)

    fun normalizeDestinationOrder(destinations: List<VaultDestination>): List<VaultDestination> =
        (destinations.map(::dockDestination) + originalDestinationOrder + optionalDestinations)
            .filter { it != VaultDestination.SETTINGS && it in destinationOptions }.distinct()

    fun dockDestination(destination: VaultDestination): VaultDestination = destination

    fun restoreDestinationOrder(destinations: List<VaultDestination>, defaultsVersion: Int): List<VaultDestination> {
        val normalized = normalizeDestinationOrder(destinations)
        if (defaultsVersion >= 3 || VaultDestination.PASSKEY in destinations || VaultDestination.PASSKEY !in normalized) return normalized
        return normalized.filterNot { it == VaultDestination.PASSKEY }.toMutableList().apply {
            val anchor = indexOf(VaultDestination.AUTHENTICATOR)
            add(if (anchor >= 0) anchor + 1 else size, VaultDestination.PASSKEY)
        }
    }

    /** Introduce the new page once; subsequent explicit hiding remains respected. */
    fun restoreDestinations(destinations: List<VaultDestination>, defaultsVersion: Int): List<VaultDestination> {
        val normalized = normalizeDestinations(destinations)
        if (defaultsVersion >= 3 || VaultDestination.PASSKEY in normalized ||
            !isDestinationEnabled(VaultDestination.PASSKEY)) return normalized
        return normalized.toMutableList().apply {
            val anchor = indexOf(VaultDestination.AUTHENTICATOR)
            add(if (anchor >= 0) anchor + 1 else lastIndex, VaultDestination.PASSKEY)
        }
    }

    /** Restore valid order without letting old provider-only tabs reappear. */
    fun normalizeDestinations(destinations: List<VaultDestination>): List<VaultDestination> {
        val content = destinations
            .filter(::isDestinationEnabled)
            .map(::dockDestination)
            .filter { it in destinationOptions && it != VaultDestination.SETTINGS }
            .distinct()
        return content.ifEmpty { defaultDestinations.dropLast(1) } + VaultDestination.SETTINGS
    }

    fun resolveRoute(destination: VaultDestination): VaultDestination =
        if (isDestinationEnabled(destination)) destination else VaultDestination.PASSWORDS
}

object LocalNavigationPolicy : VaultNavigationPolicy(ProductCapabilities.LocalOnly)
object DesktopNavigationPolicy : VaultNavigationPolicy(ProductCapabilities.Desktop)
