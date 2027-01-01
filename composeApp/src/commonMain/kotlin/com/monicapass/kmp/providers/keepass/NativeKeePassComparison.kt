package com.monicapass.kmp.providers.keepass

import com.monicapass.kmp.exchange.KdbxCredentials

/** Native formats share a review model, never a lossy intermediary storage format. */
internal enum class CompareFormat(val extension: String) { KDBX("kdbx") }

internal enum class CompareChange { ONLY_LEFT, ONLY_RIGHT, CHANGED, UNCHANGED, DELETION, BLOCKED }
internal enum class CompareChoice { LEFT, RIGHT, BOTH }
internal enum class CompareProblem {
    UNSUPPORTED_CONTENT, INCOMPLETE_CONTENT, IDENTITY_CONFLICT, UNRESOLVED_REFERENCE,
    HISTORY_INCOMPATIBLE, POLICY_RESTRICTED, SOURCE_CHANGED, TOO_LARGE, INVALID_SELECTION
}

/** Values are transient, hidden by default, and must never enter saved instance state or logs. */
internal data class CompareField(
    val name: String,
    val left: String?,
    val right: String?,
    val sensitive: Boolean = true,
    val generatedLabel: Boolean = true,
    val historyIndex: Int? = null,
    val protectedFlag: Boolean = false
)

internal data class CompareRow(
    val id: String,
    val title: String,
    val path: String,
    val kind: String,
    val change: CompareChange,
    val fields: List<CompareField> = emptyList(),
    val allowedChoices: Set<CompareChoice> = setOf(CompareChoice.LEFT, CompareChoice.RIGHT),
    val defaultChoice: CompareChoice? = null,
    val problem: CompareProblem? = null,
    val note: CompareProblem? = null
)

internal data class ComparePlan(
    val format: CompareFormat,
    val leftName: String,
    val rightName: String,
    val rows: List<CompareRow>,
    val blockers: Set<CompareProblem> = emptySet()
) {
    fun validateChoices(choices: Map<String, CompareChoice>) {
        require(blockers.isEmpty()) { "Comparison contains unsupported content" }
        val ids = rows.mapTo(mutableSetOf()) { it.id }
        require(ids.size == rows.size) { "Duplicate comparison row" }
        require(ids.containsAll(choices.keys)) { "Unknown comparison selection" }
        rows.forEach { row ->
            require(row.problem == null && row.change != CompareChange.BLOCKED) { "Blocked comparison row" }
            require((choices[row.id] ?: row.defaultChoice) in row.allowedChoices) { "Unresolved comparison selection" }
        }
    }
}

internal interface NativeKeePassComparison {
    val plan: ComparePlan
    val canSynchronize: Boolean get() = false
    suspend fun synchronize(choices: Map<String, CompareChoice>): NativeKeePassWorkspace =
        throw KeePassProviderException(KeePassFailureCode.READ_ONLY)
    suspend fun writeResult(output: KeePassSource, choices: Map<String, CompareChoice>, password: String)
    fun close()
}

internal expect suspend fun compareNativeKeePass(
    current: NativeKeePassSession, revision: String, name: String,
    other: KeePassSource, otherName: String, credentials: KdbxCredentials,
): NativeKeePassComparison
