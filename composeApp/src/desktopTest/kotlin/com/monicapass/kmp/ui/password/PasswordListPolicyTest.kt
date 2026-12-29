package com.monicapass.kmp.ui.password

import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.generateVaultOtp
import com.monicapass.kmp.presentation.PasswordSourceFilter
import com.monicapass.kmp.ui.navigation.passwordAddButtonConfig
import kotlin.test.Test
import kotlin.test.assertEquals

class PasswordListPolicyTest {
    @Test
    fun zeroNoStackMarkerKeepsAutomaticGroupingEnabled() {
        val unmarked = entry(id = "plain", title = "Example")
        val zeroMarked = entry(
            id = "zero",
            title = "Example",
            customFields = listOf(
                VaultCustomField(
                    id = "no-stack",
                    title = VaultCustomField.NO_STACK_FIELD_TITLE,
                    value = "0",
                ),
            ),
        )

        assertEquals(
            passwordGroupKey(
                unmarked,
                UiCustomizationPreferences.PASSWORD_GROUP_TITLE,
                UiCustomizationPreferences.WEBSITE_MATCH_STRICT,
            ),
            passwordGroupKey(
                zeroMarked,
                UiCustomizationPreferences.PASSWORD_GROUP_TITLE,
                UiCustomizationPreferences.WEBSITE_MATCH_STRICT,
            ),
        )
    }

    @Test
    fun manualStackGroupIdsPreserveTheirStoredCase() {
        val upper = entry(
            id = "upper",
            title = "One",
            customFields = listOf(manualGroupField("Group-A")),
        )
        val lower = entry(
            id = "lower",
            title = "Two",
            customFields = listOf(manualGroupField("group-a")),
        )

        val upperKey = passwordGroupKey(
            upper,
            UiCustomizationPreferences.PASSWORD_GROUP_TITLE,
            UiCustomizationPreferences.WEBSITE_MATCH_STRICT,
        )
        val lowerKey = passwordGroupKey(
            lower,
            UiCustomizationPreferences.PASSWORD_GROUP_TITLE,
            UiCustomizationPreferences.WEBSITE_MATCH_STRICT,
        )

        kotlin.test.assertNotEquals(upperKey, lowerKey)
    }

    @Test
    fun titleGroupingPreservesCaseLikeAndroid() {
        val upper = passwordGroupKey(
            entry(id = "upper-title", title = "Example"),
            UiCustomizationPreferences.PASSWORD_GROUP_TITLE,
            UiCustomizationPreferences.WEBSITE_MATCH_STRICT,
        )
        val lower = passwordGroupKey(
            entry(id = "lower-title", title = "example"),
            UiCustomizationPreferences.PASSWORD_GROUP_TITLE,
            UiCustomizationPreferences.WEBSITE_MATCH_STRICT,
        )

        kotlin.test.assertNotEquals(upper, lower)
    }

    @Test
    fun relaxedWebsiteGroupingKeepsRegistrableDomainForCountryCodeTlds() {
        assertEquals(
            "example.org.br",
            passwordGroupWebsite(
                "https://login.example.org.br/account",
                UiCustomizationPreferences.WEBSITE_MATCH_RELAXED,
            ),
        )
    }

    @Test
    fun stacksKeepFirstAppearanceOrderEvenWhenTheirCoverComesLast() {
        val groups = groupPasswordEntries(
            listOf(
                entry("one", "Single"), entry("a1", "A"), entry("b1", "B"),
                entry("b2", "B"), entry("two", "Other"), entry("a2", "A"),
                entry("a3", "A", isGroupCover = true),
            ),
            UiCustomizationPreferences.PASSWORD_GROUP_TITLE,
            UiCustomizationPreferences.WEBSITE_MATCH_STRICT,
        )
        assertEquals(
            listOf(listOf("a3", "a1", "a2"), listOf("b1", "b2"), listOf("one"), listOf("two")),
            groups.map { group -> group.entries.map { it.id } },
        )
    }

    @Test
    fun groupCoverIsTheCollapsedLeadEntry() {
        val grouped = groupPasswordEntries(
            entries = listOf(
                entry(id = "first", title = "Shared"),
                entry(id = "cover", title = "Shared", isGroupCover = true),
            ),
            groupMode = UiCustomizationPreferences.PASSWORD_GROUP_TITLE,
            websiteMatchMode = UiCustomizationPreferences.WEBSITE_MATCH_STRICT,
        )

        assertEquals(listOf("cover", "first"), grouped.single().entries.map(VaultEntry::id))
    }

    @Test
    fun passwordCardGeneratesCodesFromOtpAuthUris() {
        val secret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
        val entry = entry(id = "otp", title = "OTP").copy(
            hasAuthenticator = true,
            authenticatorKey = "otpauth://totp/Example:user?secret=$secret&issuer=Example&digits=8",
        )

        assertEquals(
            generateVaultOtp(VaultAuthenticatorData(secret = secret, digits = 8), currentSeconds = 59),
            entry.authenticatorCardCode(nowSeconds = 59),
        )
    }

    @Test
    fun aggregateTypeFilterClearsWhenItsControlOrSourceIsHidden() {
        val visible = UiCustomizationPreferences(
            passwordPageAggregateEnabled = true,
            passwordPageVisibleContentTypes = listOf(
                UiCustomizationPreferences.PASSWORD_CONTENT_PASSWORD,
                UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY,
            ),
            passwordListQuickFiltersEnabled = true,
            passwordListQuickFilterItems = listOf(UiCustomizationPreferences.QUICK_FILTER_PASSKEY),
        )

        assertEquals(
            UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY,
            retainedAggregateTypeFilter(
                UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY,
                visible,
                PasswordSourceFilter.ALL,
            ),
        )
        assertEquals(
            null,
            retainedAggregateTypeFilter(
                UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY,
                visible,
                PasswordSourceFilter.LOCAL,
            ),
        )
        assertEquals(
            null,
            retainedAggregateTypeFilter(
                UiCustomizationPreferences.PASSWORD_CONTENT_PASSKEY,
                visible.copy(passwordListQuickFiltersEnabled = false),
                PasswordSourceFilter.ALL,
            ),
        )
    }

    @Test
    fun boundAuthenticatorAndPasskeyDoNotDuplicateTheirPasswordCard() {
        val authenticator = VaultSecureItem(
            id = "auth",
            itemType = VaultSecureItemType.AUTHENTICATOR,
            title = "Authenticator",
            authenticator = VaultAuthenticatorData(secret = "ABC", boundPasswordId = "password"),
        )
        val passkey = VaultPasskey(
            id = "passkey",
            credentialId = "credential",
            rpId = "example.com",
            rpName = "Example",
            userId = "user-id",
            userName = "user",
            userDisplayName = "User",
            publicKey = "public",
            privateKeyReference = "private",
            boundPasswordId = "password",
        )

        assertEquals(false, authenticator.isStandalonePasswordSupplemental())
        assertEquals(false, passkey.isStandalonePasswordSupplemental())
        assertEquals(true, authenticator.copy(authenticator = authenticator.authenticator?.copy(boundPasswordId = null))
            .isStandalonePasswordSupplemental())
        assertEquals(true, passkey.copy(boundPasswordId = null).isStandalonePasswordSupplemental())
    }

    @Test
    fun addButtonUsesConfiguredBehaviorOrderAndEnabledActions() {
        val customization = UiCustomizationPreferences(
            passwordPageVisibleContentTypes = listOf(
                UiCustomizationPreferences.PASSWORD_CONTENT_PASSWORD,
                UiCustomizationPreferences.PASSWORD_CONTENT_NOTE,
                UiCustomizationPreferences.PASSWORD_CONTENT_AUTHENTICATOR,
                UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET,
            ),
            addButtonBehaviorMode = UiCustomizationPreferences.ADD_BUTTON_EXPANDABLE_MENU,
            addButtonMenuOrder = listOf(
                UiCustomizationPreferences.ADD_ACTION_NOTE,
                UiCustomizationPreferences.ADD_ACTION_BANK_CARD,
                UiCustomizationPreferences.ADD_ACTION_PASSWORD,
                UiCustomizationPreferences.ADD_ACTION_AUTHENTICATOR,
            ),
            addButtonMenuEnabledActions = listOf(
                UiCustomizationPreferences.ADD_ACTION_PASSWORD,
                UiCustomizationPreferences.ADD_ACTION_AUTHENTICATOR,
                UiCustomizationPreferences.ADD_ACTION_NOTE,
            ),
        )

        val menu = passwordAddButtonConfig(customization)

        assertEquals(
            listOf(
                UiCustomizationPreferences.ADD_ACTION_NOTE,
                UiCustomizationPreferences.ADD_ACTION_PASSWORD,
                UiCustomizationPreferences.ADD_ACTION_AUTHENTICATOR,
            ),
            menu.actions,
        )
        assertEquals(true, menu.useExpandableMenu)
        assertEquals(
            false,
            passwordAddButtonConfig(
                customization.copy(addButtonBehaviorMode = UiCustomizationPreferences.ADD_BUTTON_DIRECT_PASSWORD),
            ).useExpandableMenu,
        )
    }

    @Test
    fun passwordCardPoliciesAreSharedByPasswordAndAggregateCards() {
        val fields = listOf(
            UiCustomizationPreferences.PASSWORD_FIELD_WEBSITE,
            UiCustomizationPreferences.PASSWORD_FIELD_USERNAME,
        )
        val customization = UiCustomizationPreferences(
            passwordCardDisplayFields = fields,
            passwordCardHideOtherContentWhenAuthenticator = true,
            unmatchedIconHandlingStrategy = UiCustomizationPreferences.UNMATCHED_HIDE,
        )

        assertEquals(fields, visiblePasswordCardFields(customization, hasAuthenticator = false))
        assertEquals(emptyList(), visiblePasswordCardFields(customization, hasAuthenticator = true))
        assertEquals(false, shouldShowPasswordPageCardIcon(customization, hasSourceIcon = false))
        assertEquals(true, shouldShowPasswordPageCardIcon(customization, hasSourceIcon = true))
        assertEquals(
            false,
            shouldShowPasswordPageCardIcon(
                customization.copy(passwordPageIconEnabled = false),
                hasSourceIcon = true,
            ),
        )
        assertEquals(
            true,
            shouldShowPasswordPageCardIcon(
                customization.copy(
                    unmatchedIconHandlingStrategy = UiCustomizationPreferences.UNMATCHED_DEFAULT_ICON,
                ),
                hasSourceIcon = false,
            ),
        )
    }

    private fun manualGroupField(value: String) = VaultCustomField(
        id = "manual-$value",
        title = VaultCustomField.MANUAL_STACK_GROUP_FIELD_TITLE,
        value = value,
    )

    private fun entry(
        id: String,
        title: String,
        customFields: List<VaultCustomField> = emptyList(),
        isGroupCover: Boolean = false,
    ): VaultEntry = VaultEntry(
        id = id,
        title = title,
        username = "user",
        password = "secret",
        customFields = customFields,
        isGroupCover = isGroupCover,
    )
}
