package com.monicapass.kmp.steam

import kotlinx.serialization.Serializable

/** These records, including recovery material, live only inside the encrypted vault. */
@Serializable
enum class SteamEnrollmentStage { REQUESTED, AWAITING_CODE, FINALIZING, CONFIRMED, REJECTED }

@Serializable
data class SteamEnrollment(
    val id: String,
    val session: SteamAuthenticatedSession,
    val deviceId: String,
    val createdAtEpochMillis: Long,
    val stage: SteamEnrollmentStage = SteamEnrollmentStage.REQUESTED,
    val payload: String = "",
    val confirmationType: Int = 0,
    val hint: String = "",
    val resultCode: Int? = null,
    val remark: String = "",
) {
    override fun toString() = "SteamEnrollment(<redacted>)"
}

/** Bounded, unlocked-session recovery only when a received response could not be saved. */
data class SteamEnrollmentUnsaved(val value: SteamEnrollment, val expected: SteamEnrollment, val generation: Long) {
    override fun toString() = "SteamEnrollmentUnsaved(<redacted>)"
}

sealed interface SteamEnrollmentStart {
    data class Activation(val payload: String, val confirmationType: Int, val hint: String) : SteamEnrollmentStart {
        override fun toString() = "Activation(<redacted>)"
    }
    data class Rejected(val code: Int) : SteamEnrollmentStart
}

sealed interface SteamEnrollmentFinish {
    data object Confirmed : SteamEnrollmentFinish
    data class CodeRequired(val code: Int) : SteamEnrollmentFinish
}
