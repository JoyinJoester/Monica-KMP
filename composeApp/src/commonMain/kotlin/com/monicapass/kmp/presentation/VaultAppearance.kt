package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.CustomColorSeeds

/** Non-sensitive appearance shared by startup, authentication and the unlocked workspace. */
data class VaultAppearance(
    val themeMode: VaultThemeMode = VaultThemeMode.SYSTEM,
    val colorScheme: VaultColorScheme = VaultColorScheme.DEFAULT,
    val customColorSeeds: CustomColorSeeds = CustomColorSeeds(),
    val oledPureBlackEnabled: Boolean = false,
)
