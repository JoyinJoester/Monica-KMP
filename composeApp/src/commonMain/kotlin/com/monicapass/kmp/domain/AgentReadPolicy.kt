package com.monicapass.kmp.domain

import kotlinx.serialization.Serializable

/** A ceiling on an explicit approval, never an authorization by itself. */
@Serializable
data class AgentReadPolicy(
    val allowOnly: Boolean = false,
    val allow: Set<AgentLocation> = emptySet(),
    val deny: Set<AgentLocation> = emptySet(),
) {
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
data class AgentLocation(val source: String, val kind: Kind = Kind.VAULT, val id: String = "") {
    enum class Kind { VAULT, FOLDER, ITEM }
    override fun toString() = "AgentLocation($kind)"
}
