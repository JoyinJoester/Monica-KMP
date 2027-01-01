package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.CustomColorSeeds
import com.monicapass.kmp.domain.PaletteTuning
import com.monicapass.kmp.domain.VaultUiPreferences

/** Non-sensitive appearance shared by startup, authentication and the unlocked workspace. */
data class VaultAppearance(
    val themeMode: VaultThemeMode = VaultThemeMode.SYSTEM,
    val colorScheme: VaultColorScheme = VaultColorScheme.DEFAULT,
    val customColorSeeds: CustomColorSeeds = CustomColorSeeds(),
    val oledPureBlackEnabled: Boolean = false,
    val tuning: PaletteTuning = PaletteTuning.Default,
)

internal fun VaultUiPreferences.toAppearance() = VaultAppearance(
    themeMode = VaultThemeMode.entries.firstOrNull { it.name == themeMode } ?: VaultThemeMode.SYSTEM,
    colorScheme = VaultColorScheme.entries.firstOrNull { it.name == colorScheme } ?: VaultColorScheme.DEFAULT,
    customColorSeeds = customColorSeeds.normalized(),
    oledPureBlackEnabled = oledPureBlackEnabled,
    tuning = PaletteTuning.decode(paletteAdjustments[colorScheme]),
)
