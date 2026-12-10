package com.monicapass.kmp.ui.recovery

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LockReset
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.desktop.DesktopMetaPill
import com.monicapass.kmp.ui.desktop.isDesktopUi
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RecoveryVerificationScreen(state: VaultAppState, onBack: () -> Unit, onVerified: (String, String) -> Unit, modifier: Modifier = Modifier) {
    val questions = state.recoveryQuestions ?: return
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var attempts by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val desktop = isDesktopUi
    val firstQuestion = if (questions.firstId == CUSTOM_RECOVERY_QUESTION) questions.firstCustomText else stringResource(recoveryQuestionLabel(questions.firstId))
    val secondQuestion = if (questions.secondId == CUSTOM_RECOVERY_QUESTION) questions.secondCustomText else stringResource(recoveryQuestionLabel(questions.secondId))
    RecoveryPage(stringResource(Res.string.verify_identity), busy, onBack, modifier) {
        RecoveryHero(stringResource(Res.string.answer_security_questions), stringResource(Res.string.security_questions_verify_description), setup = false)
        listOf(Triple(Res.string.question_1, firstQuestion, true), Triple(Res.string.question_2, secondQuestion, false)).forEachIndexed { index, (title, question, isFirst) ->
            RecoveryQuestionCard(stringResource(title), setup = false, stepNumber = index + 1) {
                if (desktop) {
                    Text(
                        text = question,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .42f)) {
                        Text(question, Modifier.padding(14.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                }
                RecoveryAnswerField(if (isFirst) first else second, { if (isFirst) first = it else second = it; failed = false }, !busy)
            }
        }
        if (failed) RecoveryError(stringResource(if (attempts >= 3) Res.string.too_many_attempts else Res.string.incorrect_answers))
        if (attempts > 0) {
            if (desktop) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    DesktopMetaPill(
                        label = stringResource(Res.string.verification_attempts, attempts, 3),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Text(stringResource(Res.string.verification_attempts, attempts, 3), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
            }
        }
        Button(onClick = {
            busy = true; failed = false
            val firstAnswer = first.trim(); val secondAnswer = second.trim()
            scope.launch {
                try {
                    if (state.verifyRecoveryAnswers(firstAnswer, secondAnswer)) {
                        first = ""; second = ""; onVerified(firstAnswer, secondAnswer)
                    } else { attempts++; failed = true }
                } finally { busy = false }
            }
        }, enabled = !busy && first.isNotBlank() && second.isNotBlank() && attempts < 3, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp), shapes = ButtonDefaults.shapes()) {
            if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) else Icon(Icons.Default.LockReset, null)
            Spacer(Modifier.width(8.dp)); Text(stringResource(Res.string.verify_answers))
        }
        if (attempts >= 3) OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.back_to_login)) }
    }
}
