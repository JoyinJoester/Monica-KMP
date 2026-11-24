package com.monicapass.kmp.domain

import kotlinx.serialization.Serializable

/** Stored inside the encrypted vault, including PASSWORD template values. */
@Serializable
data class VaultCommonAccountTemplate(val id: String, val type: String, val content: String) {
    fun validate() {
        require(id.isNotBlank() && content.isNotBlank())
        require(type in setOf("EMAIL", "ACCOUNT", "PHONE", "PASSWORD", "NAME"))
    }
}
