package com.monicapass.kmp.domain

import kotlinx.serialization.Serializable

@Serializable
data class VaultRecoveryQuestions(val firstId: Int, val secondId: Int, val firstCustomText: String = "", val secondCustomText: String = "") {
    fun validate() {
        require(firstId in 1..11 || firstId == CUSTOM)
        require(secondId in 1..11 || secondId == CUSTOM)
        require(firstCustomText.length <= 1024 && secondCustomText.length <= 1024)
        require(firstId != CUSTOM || firstCustomText.isNotBlank())
        require(secondId != CUSTOM || secondCustomText.isNotBlank())
        require(firstId != secondId || (firstId == CUSTOM && firstCustomText.trim().lowercase() != secondCustomText.trim().lowercase()))
    }
    companion object { const val CUSTOM = 10_000 }
}
