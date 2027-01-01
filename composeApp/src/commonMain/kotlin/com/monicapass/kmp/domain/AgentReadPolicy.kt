package com.monicapass.kmp.domain

import kotlinx.serialization.Serializable

/** A ceiling on an explicit approval, never an authorization by itself. */
@Serializable
data class AgentReadPolicy(
    val allowOnly: Boolean = false,
    val allow: Set<AgentLocation> = emptySet(),
    val deny: Set<AgentLocation> = emptySet(),
    val operations: Set<AgentOperation> = AgentOperation.entries.toSet(),
    val keepHistory: Boolean = false,
    val approvalSeconds: Int = 25,
    // Rotated on policy changes. Grants themselves stay in the device's secure store.
    val pairingScope: String? = null,
    val restrictSites: Boolean = false,
    val sites: Map<String, Set<AgentOperation>> = emptyMap(),
) {
    fun allows(operation: AgentOperation): Boolean {
        if (operation !in operations || operation == AgentOperation.OPEN && AgentOperation.SEARCH !in operations) return false
        return operation == AgentOperation.NAMES || !restrictSites || sites.values.any { allowed ->
            operation in allowed && (operation != AgentOperation.OPEN || AgentOperation.SEARCH in allowed)
        }
    }

    override fun toString() = "AgentReadPolicy(<redacted>)"

    fun permitsSource(source: String): Boolean =
        AgentLocation(source) !in deny && (!allowOnly || allow.any { it.source == source })

    fun permits(source: String, id: String, folders: List<String>): Boolean {
        fun Set<AgentLocation>.matches() = AgentLocation(source) in this ||
            AgentLocation(source, AgentLocation.Kind.ITEM, id) in this ||
            folders.any { AgentLocation(source, AgentLocation.Kind.FOLDER, it) in this }
        return !deny.matches() && (!allowOnly || allow.matches())
    }
}

@Serializable
enum class AgentOperation { SEARCH, OPEN, REVIEW, NAMES, REPORT }

@Serializable
data class AgentLocation(val source: String, val kind: Kind = Kind.VAULT, val id: String = "") {
    enum class Kind { VAULT, FOLDER, ITEM }
    override fun toString() = "AgentLocation($kind)"
}
