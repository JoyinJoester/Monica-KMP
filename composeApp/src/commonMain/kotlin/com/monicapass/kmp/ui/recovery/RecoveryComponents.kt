package com.monicapass.kmp.ui.recovery

import com.monicapass.kmp.ui.components.MonicaExposedDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.PlatformBackHandler
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecoveryPage(title: String, busy: Boolean, onBack: () -> Unit, modifier: Modifier = Modifier, centeredTitle: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    PlatformBackHandler(true) { if (!busy) onBack() }
    Scaffold(modifier.fillMaxSize(), contentWindowInsets = WindowInsets(0), topBar = {
        val back: @Composable () -> Unit = { IconButton(onClick = onBack, enabled = !busy) { Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back)) } }
        if (centeredTitle) CenterAlignedTopAppBar(title = { Text(title) }, navigationIcon = back)
        else TopAppBar(title = { Text(title) }, navigationIcon = back)
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).imePadding()
            .padding(horizontal = if (centeredTitle) 20.dp else 16.dp, vertical = if (centeredTitle) 14.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (centeredTitle) 18.dp else 16.dp), content = content)
    }
}

@Composable
internal fun RecoveryHero(title: String, description: String, setup: Boolean, editing: Boolean = false) {
    val background = if (setup) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .68f) else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = .56f)
    val foreground = if (setup) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = background) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(foreground.copy(alpha = .12f)), contentAlignment = Alignment.Center) {
                Icon(if (editing) Icons.Default.Edit else Icons.Default.Security, null, tint = foreground)
            }
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = foreground)
            Text(description, style = MaterialTheme.typography.bodyMedium, color = foreground.copy(alpha = .9f))
            if (setup) Surface(shape = RoundedCornerShape(999.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = .8f)) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.LockReset, null, tint = MaterialTheme.colorScheme.primary)
                    Text(stringResource(Res.string.security_questions_must_choose_two), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
internal fun RecoveryQuestionCard(title: String, setup: Boolean, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 1.dp) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).clip(CircleShape).background(if (setup) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.tertiaryContainer), contentAlignment = Alignment.Center) {
                    Icon(if (setup) Icons.Default.Shield else Icons.Default.QuestionAnswer, null)
                }
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecoveryQuestionEditor(title: String, selected: Int?, excluded: Int?, custom: String, answer: String,
    enabled: Boolean, onSelect: (Int) -> Unit, onCustom: (String) -> Unit, onAnswer: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    RecoveryQuestionCard(title, true) {
        ExposedDropdownMenuBox(expanded, { if (enabled) expanded = it }) {
            OutlinedTextField(selected?.let { stringResource(recoveryQuestionLabel(it)) }.orEmpty(), {}, readOnly = true, enabled = enabled,
                label = { Text(stringResource(Res.string.select_question)) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = enabled), shape = RoundedCornerShape(22.dp))
            MonicaExposedDropdownMenu(expanded, { expanded = false }) {
                recoveryQuestionIds.filter { it != excluded || it == selected || it == CUSTOM_RECOVERY_QUESTION }.forEach { id ->
                    MonicaDropdownMenuItem(text = { Text(stringResource(recoveryQuestionLabel(id))) }, onClick = { expanded = false; onSelect(id) },
                        selected = selected == id)
                }
            }
        }
        if (selected == CUSTOM_RECOVERY_QUESTION) OutlinedTextField(custom, onCustom, enabled = enabled, singleLine = true,
            label = { Text(stringResource(Res.string.security_question_custom_label)) }, placeholder = { Text(stringResource(Res.string.security_question_custom_placeholder)) },
            leadingIcon = { Icon(Icons.Default.Edit, null) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp))
        RecoveryAnswerField(answer, onAnswer, enabled)
    }
}

@Composable
internal fun RecoveryAnswerField(value: String, change: (String) -> Unit, enabled: Boolean) {
    OutlinedTextField(value, change, modifier = Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
        label = { Text(stringResource(Res.string.your_answer)) }, placeholder = { Text(stringResource(Res.string.enter_answer_hint)) },
        leadingIcon = { Icon(Icons.Default.HelpOutline, null) }, shape = RoundedCornerShape(22.dp))
}

@Composable
internal fun RecoveryError(message: String) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.errorContainer) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Error, null, tint = MaterialTheme.colorScheme.error)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
        }
    }
}
