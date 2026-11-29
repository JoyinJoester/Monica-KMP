package com.monicapass.kmp.providers.mdbx

import kotlinx.serialization.Serializable

@Serializable
data class MdbxTreeInfo(val digest: String, val policy: String, val folders: Int, val items: Int, val files: Int, val bytes: Long)
@Serializable
data class MdbxTreeIntent(val source: String, val sourceIdentity: String, val sourceFrontier: String,
    val target: String, val targetIdentity: String, val targetFrontier: String, val root: String, val title: String,
    val move: Boolean, val info: MdbxTreeInfo, val installId: String, val retireId: String) {
    override fun toString() = "MdbxTreeIntent(<redacted>)"
}
