package com.monicapass.kmp.domain

import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProductCapabilitiesTest {
    @Test
    fun passkeyMetadataDoesNotEnableAnUnauditedSystemProvider() {
        val product = ProductCapabilities.LocalOnly
        assertTrue(product.supports(ProductFeature.PASSKEY_METADATA))
        assertFalse(product.supports(ProductFeature.PASSKEY_PROVIDER))
    }

    @Test
    fun localSteamCodesDoNotEnableOnlineAccountActions() {
        val product = ProductCapabilities.LocalOnly
        assertTrue(product.supports(ProductFeature.STEAM_GUARD_LOCAL))
        assertFalse(product.supports(ProductFeature.STEAM_ONLINE))
    }

    @Test
    fun externalAdaptersCannotBeInvokedThroughTheLocalProductGuard() {
        val product = ProductCapabilities.LocalOnly
        var invoked = false
        for (feature in listOf(
            ProductFeature.BITWARDEN_VAULT,
            ProductFeature.BITWARDEN_SEND,
            ProductFeature.KEEPASS,
            ProductFeature.MDBX,
            ProductFeature.REMOTE_BACKUP,
            ProductFeature.STEAM_ONLINE,
        )) {
            assertFailsWith<IllegalStateException> {
                product.requireSupported(feature)
                invoked = true
            }
        }
        assertFalse(invoked)
    }

    @Test
    fun localDataManagementRemainsAvailableWithoutAnyProvider() {
        val product = ProductCapabilities.LocalOnly
        listOf(
            ProductFeature.PASSWORDS,
            ProductFeature.AUTHENTICATOR,
            ProductFeature.NOTES,
            ProductFeature.WALLET,
            ProductFeature.GENERATOR,
            ProductFeature.LOCAL_BACKUP,
            ProductFeature.CATEGORIES,
            ProductFeature.TRASH,
            ProductFeature.SECURITY_ANALYSIS,
        ).forEach(product::requireSupported)
    }
}
