package com.monicapass.kmp.ui.recovery

import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource

internal const val CUSTOM_RECOVERY_QUESTION = 10_000
internal val recoveryQuestionIds = listOf(11) + (1..10) + CUSTOM_RECOVERY_QUESTION

/** Stable IDs match original PredefinedSecurityQuestions; display order is deliberately different. */
internal fun recoveryQuestionLabel(id: Int): StringResource = when (id) {
    11 -> Res.string.security_question_ultraman
    1 -> Res.string.security_question_preset_2
    2 -> Res.string.security_question_preset_1
    3 -> Res.string.security_question_born_city
    4 -> Res.string.security_question_preset_5
    5 -> Res.string.security_question_preset_10
    6 -> Res.string.security_question_first_car
    7 -> Res.string.security_question_preset_8
    8 -> Res.string.security_question_childhood_food
    9 -> Res.string.security_question_grew_up_street
    10 -> Res.string.security_question_hs_mascot
    else -> Res.string.security_question_custom
}
