package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.ProductCapabilities
import com.monicapass.kmp.domain.ProductFeature
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalNavigationPolicyTest {
    @Test fun desktopSendSurvivesNavigationRestoreWithoutEnablingAndroidSystemProvider() {
        assertEquals(VaultDestination.SEND, DesktopNavigationPolicy.resolveRoute(VaultDestination.SEND))
        assertEquals(listOf(VaultDestination.SEND, VaultDestination.SETTINGS),
            DesktopNavigationPolicy.normalizeDestinations(listOf(VaultDestination.SEND, VaultDestination.SEND)))
        assertTrue(VaultDestination.SEND in DesktopNavigationPolicy.normalizeDestinationOrder(emptyList()))
        assertFalse(ProductCapabilities.Desktop.supports(ProductFeature.PASSKEY_PROVIDER))
        assertEquals(VaultDestination.PASSWORDS, LocalNavigationPolicy.resolveRoute(VaultDestination.SEND))
    }
    @Test
    fun initialNavigationMatchesAndroidLocalDefaults() {
        assertEquals(
            listOf(
                VaultDestination.VAULT_V2, VaultDestination.PASSWORDS, VaultDestination.AUTHENTICATOR, VaultDestination.PASSKEY,
                VaultDestination.WALLET, VaultDestination.NOTES, VaultDestination.SETTINGS,
            ),
            LocalNavigationPolicy.defaultDestinations,
        )
        assertFalse(VaultDestination.GENERATOR in LocalNavigationPolicy.defaultDestinations)
        assertTrue(VaultDestination.GENERATOR in LocalNavigationPolicy.destinationOptions)
        assertTrue(VaultDestination.STEAM in LocalNavigationPolicy.destinationOptions)
    }

    @Test
    fun legacyTabsCannotRestoreProviderPagesOrDuplicateAuthenticator() {
        val restored = LocalNavigationPolicy.normalizeDestinations(
            listOf(
                VaultDestination.SEND, VaultDestination.PASSKEY, VaultDestination.SETTINGS,
                VaultDestination.AUTHENTICATOR, VaultDestination.VAULT_V2,
                VaultDestination.NOTES, VaultDestination.NOTES,
            ),
        )
        assertEquals(
            listOf(VaultDestination.PASSKEY, VaultDestination.AUTHENTICATOR, VaultDestination.VAULT_V2, VaultDestination.NOTES, VaultDestination.SETTINGS),
            restored,
        )
    }

    @Test
    fun emptyOrUnsupportedPreferencesRestoreUsableDefaultNavigation() {
        listOf(
            emptyList(),
            listOf(VaultDestination.SETTINGS),
            listOf(VaultDestination.SEND),
        ).forEach {
            assertEquals(LocalNavigationPolicy.defaultDestinations, LocalNavigationPolicy.normalizeDestinations(it))
        }
    }

    @Test
    fun selectedOrderAndOptionalToolsSurviveNormalization() {
        val custom = listOf(VaultDestination.NOTES, VaultDestination.STEAM, VaultDestination.GENERATOR)
        assertEquals(custom + VaultDestination.SETTINGS, LocalNavigationPolicy.normalizeDestinations(custom))
    }

    @Test
    fun passkeyHasItsOwnDockDestination() {
        assertTrue(ProductCapabilities.LocalOnly.supports(ProductFeature.PASSKEY_METADATA))
        assertFalse(ProductCapabilities.LocalOnly.supports(ProductFeature.PASSKEY_PROVIDER))
        assertEquals(VaultDestination.PASSKEY, LocalNavigationPolicy.resolveRoute(VaultDestination.PASSKEY))
        assertEquals(VaultDestination.PASSKEY, LocalNavigationPolicy.dockDestination(VaultDestination.PASSKEY))
    }

    @Test fun upgradeAddsPasskeyOnceAndHonorsLaterHiding() {
        val old = listOf(VaultDestination.NOTES, VaultDestination.AUTHENTICATOR, VaultDestination.SETTINGS)
        assertEquals(listOf(VaultDestination.VAULT_V2, VaultDestination.NOTES, VaultDestination.AUTHENTICATOR, VaultDestination.PASSKEY, VaultDestination.SETTINGS),
            LocalNavigationPolicy.restoreDestinations(old, 2))
        assertEquals(old, LocalNavigationPolicy.restoreDestinations(old, 4))
        assertEquals(listOf(VaultDestination.VAULT_V2) + old, LocalNavigationPolicy.restoreDestinations(old, 3))
        assertEquals(listOf(VaultDestination.VAULT_V2, VaultDestination.PASSKEY, VaultDestination.SETTINGS),
            LocalNavigationPolicy.restoreDestinations(listOf(VaultDestination.PASSKEY), 2))
    }

    @Test fun upgradeKeepsDockEditingOrderAlignedWithTheVisibleDock() {
        val old = listOf(VaultDestination.NOTES, VaultDestination.AUTHENTICATOR, VaultDestination.WALLET)
        val visible = LocalNavigationPolicy.restoreDestinations(old, 2).filterNot { it == VaultDestination.SETTINGS }
        val editable = LocalNavigationPolicy.restoreDestinationOrder(old, 2)
        assertEquals(visible, editable.filter { it in visible })
        assertEquals(editable.reversed(), LocalNavigationPolicy.restoreDestinationOrder(editable.reversed(), 3))
    }

    @Test
    fun oldDeepLinksFallBackToTheLocalPasswordList() {
        assertFalse(ProductCapabilities.LocalOnly.supports(ProductFeature.BITWARDEN_SEND))
        assertEquals(VaultDestination.PASSWORDS, LocalNavigationPolicy.resolveRoute(VaultDestination.SEND))
        assertEquals(VaultDestination.VAULT_V2, LocalNavigationPolicy.resolveRoute(VaultDestination.VAULT_V2))
    }
}
