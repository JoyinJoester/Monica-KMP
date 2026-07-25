package com.monicapass.kmp.domain

import kotlinx.serialization.Serializable

@Serializable
data class GeneratedHistoryRecord(
    val id: String,
    val mode: String,
    val value: String,
    val createdAtEpochMillis: Long,
)

@Serializable
data class GeneratorUiPreferences(
    val mode: String = "PASSWORD",
    val length: Int = 20,
    val wordCount: Int = 5,
    val separator: String = "-",
    val sshAlgorithm: String = "ED25519",
    val sshRsaBits: Int = 3072,
    val sshComment: String = "monica-kmp",
    val uppercase: Boolean = true,
    val lowercase: Boolean = true,
    val digits: Boolean = true,
    val symbols: Boolean = true,
    val excludeSimilar: Boolean = true,
    val excludeAmbiguous: Boolean = true,
    val customSymbols: String = "",
    val uppercaseMin: Int = 1,
    val lowercaseMin: Int = 1,
    val digitsMin: Int = 1,
    val symbolsMin: Int = 1,
    val wordPasswordSegmentLength: Int = 0,
    val separatorCountsTowardsLength: Boolean = false,
    val passphraseCapitalize: Boolean = false,
    val passphraseIncludeNumber: Boolean = false,
    val passphraseCustomWord: String = "",
    val passphraseCustomWords: String = "",
)

@Serializable
data class VaultV2UiPreferences(
    val gridMode: Boolean = false,
    val filter: String = "ALL",
    val favoritesOnly: Boolean = false,
    val uncategorizedOnly: Boolean = false,
    val categoryId: String? = null,
)

@Serializable
data class VaultUiPreferences(
    val defaultsVersion: Int = 0,
    val themeMode: String = "SYSTEM",
    val colorScheme: String = "DEFAULT",
    val screenshotProtectionEnabled: Boolean = false,
    val autoLockSeconds: Int = 300,
    val clipboardClearSeconds: Int = 0,
    val destinationOrder: List<String> = emptyList(),
    val noteGridMode: Boolean = true,
    val generatorHistory: List<GeneratedHistoryRecord> = emptyList(),
    val generator: GeneratorUiPreferences = GeneratorUiPreferences(),
    val vaultV2: VaultV2UiPreferences = VaultV2UiPreferences(),
)
