package com.monicapass.kmp.domain

import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Project identity follows Android; a visual/manual stack is not a credential project. */
@OptIn(ExperimentalUuidApi::class)
fun VaultEntry.localPasswordProjectIdentity(): String {
    val source = when {
        mdbxDatabaseId != null -> "mdbx:$mdbxDatabaseId"
        keepassDatabaseId != null -> "keepass:$keepassDatabaseId"
        bitwardenVaultId != null -> "bitwarden:$bitwardenVaultId"
        else -> "local"
    }
    val group = passwordGroupId?.takeIf(String::isNotBlank)
        ?: replicaGroupId?.takeIf { mdbxDatabaseId == null && runCatching { Uuid.parse(it) }.isSuccess }
    return "$source|${group?.let { "group:$it" } ?: "entry:$id"}"
}
