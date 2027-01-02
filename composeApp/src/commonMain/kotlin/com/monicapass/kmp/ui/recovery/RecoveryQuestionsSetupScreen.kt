package com.monicapass.kmp.ui.recovery

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultRecoveryQuestions
import com.monicapass.kmp.presentation.VaultAppState
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RecoveryQuestionsSetupScreen(state: VaultAppState, onBack: () -> Unit, modifier: Modifier = Modifier) {
    var useKey by remember { mutableStateOf(state.hasRecoveryKey) }
    if (useKey) {
        RecoveryKeySetupScreen(state, onBack, modifier)
        return
    }
    val initial = remember { state.recoveryQuestions }
    var first by remember { mutableStateOf(initial?.firstId) }
    var second by remember { mutableStateOf(initial?.secondId) }
    var customFirst by remember { mutableStateOf(initial?.firstCustomText.orEmpty()) }
    var customSecond by remember { mutableStateOf(initial?.secondCustomText.orEmpty()) }
    var answerFirst by remember { mutableStateOf("") }
    var answerSecond by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var showValidation by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val title = stringResource(if (initial != null) Res.string.edit_security_questions else Res.string.setup_security_questions)
    val validation = when {
        first == null -> Res.string.select_first_question
        second == null -> Res.string.select_second_question
        first == CUSTOM_RECOVERY_QUESTION && customFirst.trim().isEmpty() -> Res.string.first_custom_question_required
        second == CUSTOM_RECOVERY_QUESTION && customSecond.trim().isEmpty() -> Res.string.second_custom_question_required
        first == CUSTOM_RECOVERY_QUESTION && second == CUSTOM_RECOVERY_QUESTION && customFirst.trim().equals(customSecond.trim(), ignoreCase = true) -> Res.string.custom_questions_must_be_different
        first == second && first != CUSTOM_RECOVERY_QUESTION -> Res.string.questions_must_be_different
        answerFirst.isBlank() -> Res.string.first_answer_required
        answerSecond.isBlank() -> Res.string.second_answer_required
        else -> null
    }
    val saveFailed = stringResource(Res.string.local_recovery_save_failed)
    fun changed() { showValidation = false; failure = null }
    RecoveryPage(title, busy, onBack, modifier) {
        FilledTonalButton(onClick = { useKey = true }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(Res.string.local_recovery_key_setup))
        }
        RecoveryHero(title, stringResource(Res.string.security_questions_description), setup = true, editing = initial != null)
        RecoveryQuestionEditor(stringResource(Res.string.security_question_1), first, second, customFirst, answerFirst, !busy,
            { first = it; if (it != CUSTOM_RECOVERY_QUESTION) customFirst = ""; changed() }, { customFirst = it; changed() }, { answerFirst = it; changed() }, stepNumber = 1)
        RecoveryQuestionEditor(stringResource(Res.string.security_question_2), second, first, customSecond, answerSecond, !busy,
            { second = it; if (it != CUSTOM_RECOVERY_QUESTION) customSecond = ""; changed() }, { customSecond = it; changed() }, { answerSecond = it; changed() }, stepNumber = 2)
        if (showValidation && validation != null) RecoveryError(stringResource(validation))
        failure?.let { RecoveryError(it) }
        Button(onClick = {
            showValidation = true
            if (validation == null) {
                busy = true
                scope.launch {
                    try {
                        val questions = VaultRecoveryQuestions(first!!, second!!, customFirst.trim(), customSecond.trim())
                        if (state.saveRecoveryQuestions(questions, answerFirst.trim(), answerSecond.trim())) {
                            answerFirst = ""; answerSecond = ""; onBack()
                        } else failure = state.operationError ?: saveFailed
                    } finally { busy = false }
                }
            }
        }, enabled = !busy && first != null && second != null && answerFirst.isNotBlank() && answerSecond.isNotBlank(), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shapes = ButtonDefaults.shapes()) {
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Check, null)
            Spacer(Modifier.width(8.dp)); Text(stringResource(if (initial != null) Res.string.update_questions else Res.string.save_questions))
        }
    }
}
