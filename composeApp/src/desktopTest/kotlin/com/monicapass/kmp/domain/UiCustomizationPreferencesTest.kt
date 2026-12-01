package com.monicapass.kmp.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UiCustomizationPreferencesTest {
    @Test
    fun defaultsExposeDesktopQuickFiltersAndKeepOtherAndroidDefaults() {
        val preferences = UiCustomizationPreferences()

        assertTrue(preferences.passwordListQuickFiltersEnabled)
        assertTrue(preferences.passwordListCategoryQuickFiltersEnabled)
        assertTrue(preferences.smartDeduplicationEnabled)
        assertEquals(
            listOf(
                UiCustomizationPreferences.PASSWORD_FIELD_USERNAME,
                UiCustomizationPreferences.PASSWORD_FIELD_WEBSITE,
            ),
            preferences.passwordCardDisplayFields,
        )
        assertEquals(
            listOf(UiCustomizationPreferences.AUTHENTICATOR_FIELD_ACCOUNT_NAME),
            preferences.authenticatorCardDisplayFields,
        )
        assertEquals(UiCustomizationPreferences.PROGRESS_STYLE_LINEAR, preferences.validatorProgressBarStyle)
        assertEquals(UiCustomizationPreferences.UNIFIED_PROGRESS_ENABLED, preferences.validatorUnifiedProgressBar)
        assertFalse(preferences.copyNextCodeWhenExpiring)
    }

    @Test
    fun passwordCardModesAndFieldsStayCanonical() {
        val defaults = UiCustomizationPreferences()

        assertEquals(
            emptyList(),
            defaults.withPasswordCardDisplayMode(UiCustomizationPreferences.PASSWORD_CARD_TITLE_ONLY)
                .passwordCardDisplayFields,
        )
        assertEquals(
            listOf(UiCustomizationPreferences.PASSWORD_FIELD_USERNAME),
            defaults.withPasswordCardDisplayMode(UiCustomizationPreferences.PASSWORD_CARD_TITLE_USERNAME)
                .passwordCardDisplayFields,
        )
        assertEquals(
            UiCustomizationPreferences.PASSWORD_CARD_SHOW_ALL,
            defaults.withPasswordCardDisplayFields(
                listOf(
                    UiCustomizationPreferences.PASSWORD_FIELD_WEBSITE,
                    UiCustomizationPreferences.PASSWORD_FIELD_USERNAME,
                ),
            ).passwordCardDisplayMode,
        )
    }

    @Test
    fun normalizationRejectsUnknownValuesAndPreservesRequiredItems() {
        val normalized = UiCustomizationPreferences(
            passwordPageVisibleContentTypes = listOf("UNKNOWN", UiCustomizationPreferences.PASSWORD_CONTENT_NOTE),
            passwordListQuickFilterItems = listOf(
                UiCustomizationPreferences.QUICK_FILTER_AUTHENTICATOR,
                "UNKNOWN",
                UiCustomizationPreferences.QUICK_FILTER_FAVORITE,
            ),
            addButtonMenuOrder = listOf(UiCustomizationPreferences.ADD_ACTION_NOTE, "UNKNOWN"),
            addButtonMenuEnabledActions = emptyList(),
            validatorProgressBarStyle = "ROUND",
            validatorUnifiedProgressBar = "AUTO",
            presetCustomFields = listOf(
                PresetCustomFieldPreference(" preset ", "  Recovery code  ", fieldType = "UNKNOWN"),
                PresetCustomFieldPreference("", "ignored"),
            ),
        ).normalized()

        assertEquals(
            listOf(
                UiCustomizationPreferences.PASSWORD_CONTENT_PASSWORD,
                UiCustomizationPreferences.PASSWORD_CONTENT_NOTE,
            ),
            normalized.passwordPageVisibleContentTypes,
        )
        assertEquals(
            listOf(
                UiCustomizationPreferences.QUICK_FILTER_TWO_FA,
                UiCustomizationPreferences.QUICK_FILTER_FAVORITE,
            ),
            normalized.passwordListQuickFilterItems,
        )
        assertEquals(
            listOf(
                UiCustomizationPreferences.ADD_ACTION_PASSWORD,
                UiCustomizationPreferences.ADD_ACTION_NOTE,
            ),
            normalized.addButtonMenuEnabledActions,
        )
        assertEquals(
            listOf(
                UiCustomizationPreferences.ADD_ACTION_PASSWORD,
                UiCustomizationPreferences.ADD_ACTION_NOTE,
                UiCustomizationPreferences.ADD_ACTION_BANK_CARD,
                UiCustomizationPreferences.ADD_ACTION_AUTHENTICATOR,
            ),
            normalized.addButtonMenuOrder,
        )
        assertEquals(UiCustomizationPreferences.ADD_BUTTON_DIRECT_PASSWORD, normalized.addButtonBehaviorMode)
        assertEquals(UiCustomizationPreferences.PROGRESS_STYLE_LINEAR, normalized.validatorProgressBarStyle)
        assertEquals(UiCustomizationPreferences.UNIFIED_PROGRESS_ENABLED, normalized.validatorUnifiedProgressBar)
        assertEquals("preset", normalized.presetCustomFields.single().id)
        assertEquals("Recovery code", normalized.presetCustomFields.single().fieldName)
        assertEquals(PresetCustomFieldPreference.TYPE_TEXT, normalized.presetCustomFields.single().fieldType)
    }

    @Test
    fun legacyCombinedViewOpensAsPasswordsOnlyWithoutDiscardingTheOtherPreferences() {
        val normalized = UiCustomizationPreferences(
            passwordPageAggregateEnabled = true,
            passwordPageVisibleContentTypes = listOf(
                UiCustomizationPreferences.PASSWORD_CONTENT_PASSWORD,
                UiCustomizationPreferences.PASSWORD_CONTENT_AUTHENTICATOR,
                UiCustomizationPreferences.PASSWORD_CONTENT_CARD_WALLET,
            ),
            addButtonBehaviorMode = UiCustomizationPreferences.ADD_BUTTON_DIRECT_PASSWORD,
            addButtonMenuOrder = listOf(UiCustomizationPreferences.ADD_ACTION_NOTE),
            addButtonMenuEnabledActions = listOf(UiCustomizationPreferences.ADD_ACTION_NOTE),
        ).normalized()

        assertEquals(false, normalized.passwordPageAggregateEnabled)
        assertEquals(UiCustomizationPreferences.ADD_BUTTON_DIRECT_PASSWORD, normalized.addButtonBehaviorMode)
        assertEquals(
            listOf(
                UiCustomizationPreferences.ADD_ACTION_PASSWORD,
                UiCustomizationPreferences.ADD_ACTION_AUTHENTICATOR,
                UiCustomizationPreferences.ADD_ACTION_BANK_CARD,
            ),
            normalized.addButtonMenuEnabledActions,
        )
        assertEquals(
            listOf(
                UiCustomizationPreferences.ADD_ACTION_PASSWORD,
                UiCustomizationPreferences.ADD_ACTION_AUTHENTICATOR,
                UiCustomizationPreferences.ADD_ACTION_BANK_CARD,
                UiCustomizationPreferences.ADD_ACTION_NOTE,
            ),
            normalized.addButtonMenuOrder,
        )
    }
}
