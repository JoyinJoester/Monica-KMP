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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.DesktopBannerTone
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopInlineBanner
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.desktopHairlineColor
import com.monicapass.kmp.ui.desktop.desktopHeroContainer
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.PlatformBackHandler
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecoveryPage(title: String, busy: Boolean, onBack: () -> Unit, modifier: Modifier = Modifier, centeredTitle: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    PlatformBackHandler(true) { if (!busy) onBack() }
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    val pageBg = if (desktop) colors.surfaceContainerLowest else colors.surface
    val scrollState = rememberScrollState()
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = pageBg,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            if (desktop) {
                Surface(color = pageBg, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth()) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Row(
                                modifier = Modifier
                                    .widthIn(max = 640.dp)
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                IconButton(onClick = onBack, enabled = !busy) {
                                    Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                                }
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        HorizontalDivider(color = desktopHairlineColor())
                    }
                }
            } else {
                val back: @Composable () -> Unit = { IconButton(onClick = onBack, enabled = !busy) { Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back)) } }
                val topBarColors = TopAppBarDefaults.topAppBarColors(containerColor = pageBg)
                if (centeredTitle) CenterAlignedTopAppBar(title = { Text(title) }, navigationIcon = back, colors = topBarColors)
                else TopAppBar(title = { Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium) }, navigationIcon = back, colors = topBarColors)
            }
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding).imePadding()) {
            Box(
                modifier = Modifier.fillMaxSize().verticalScroll(scrollState),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .then(if (desktop) Modifier.widthIn(max = 640.dp) else Modifier)
                        .fillMaxWidth()
                        .padding(horizontal = if (desktop) 24.dp else if (centeredTitle) 20.dp else 16.dp, vertical = if (desktop) 24.dp else if (centeredTitle) 14.dp else 16.dp),
                    verticalArrangement = Arrangement.spacedBy(if (desktop) 18.dp else if (centeredTitle) 18.dp else 16.dp),
                    content = content,
                )
            }
            if (desktop) {
                DesktopContentScrollbar(scrollState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
}

@Composable
internal fun RecoveryHero(title: String, description: String, setup: Boolean, editing: Boolean = false) {
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    if (desktop) {
        Column(
            modifier = Modifier.fillMaxWidth().desktopHeroContainer().padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Surface(
                    modifier = Modifier.size(48.dp),
                    shape = DesktopExpressive.badge,
                    color = if (setup) colors.primaryContainer else colors.secondaryContainer,
                    contentColor = if (setup) colors.onPrimaryContainer else colors.onSecondaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(if (editing) Icons.Default.Edit else Icons.Default.Security, null, modifier = Modifier.size(22.dp))
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = colors.onSurface)
                    Text(description, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
            }
            if (setup) Surface(shape = CircleShape, color = colors.surfaceContainerHigh) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.LockReset, null, modifier = Modifier.size(16.dp), tint = colors.primary)
                    Text(stringResource(Res.string.security_questions_must_choose_two), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
            }
        }
        return
    }
    val background = if (setup) colors.primaryContainer.copy(alpha = .68f) else colors.secondaryContainer.copy(alpha = .56f)
    val foreground = if (setup) colors.onPrimaryContainer else colors.onSecondaryContainer
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = background) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(foreground.copy(alpha = .12f)), contentAlignment = Alignment.Center) {
                Icon(if (editing) Icons.Default.Edit else Icons.Default.Security, null, tint = foreground)
            }
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = foreground)
            Text(description, style = MaterialTheme.typography.bodyMedium, color = foreground.copy(alpha = .9f))
            if (setup) Surface(shape = RoundedCornerShape(999.dp), color = colors.surface.copy(alpha = .8f)) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.LockReset, null, tint = colors.primary)
                    Text(stringResource(Res.string.security_questions_must_choose_two), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
internal fun RecoveryQuestionCard(title: String, setup: Boolean, stepNumber: Int? = null, content: @Composable ColumnScope.() -> Unit) {
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth(),
        shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(28.dp),
        color = colors.surfaceContainerLow,
        border = if (desktop) desktopCardBorder() else null,
        tonalElevation = if (desktop) 0.dp else 1.dp,
    ) {
        Column(Modifier.padding(if (desktop) 20.dp else 18.dp), verticalArrangement = Arrangement.spacedBy(if (desktop) 12.dp else 14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (desktop && stepNumber != null) {
                    Surface(
                        modifier = Modifier.size(28.dp),
                        shape = CircleShape,
                        color = if (setup) colors.primaryContainer else colors.secondaryContainer,
                        contentColor = if (setup) colors.onPrimaryContainer else colors.onSecondaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(stepNumber.toString(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    Box(Modifier.size(34.dp).clip(CircleShape).background(if (setup) colors.secondaryContainer else colors.tertiaryContainer), contentAlignment = Alignment.Center) {
                        Icon(if (setup) Icons.Default.Shield else Icons.Default.QuestionAnswer, null, modifier = Modifier.size(18.dp))
                    }
                }
                Text(
                    title,
                    style = if (desktop) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (desktop) colors.primary else colors.onSurface,
                )
            }
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecoveryQuestionEditor(title: String, selected: Int?, excluded: Int?, custom: String, answer: String,
    enabled: Boolean, onSelect: (Int) -> Unit, onCustom: (String) -> Unit, onAnswer: (String) -> Unit, stepNumber: Int? = null) {
    var expanded by remember { mutableStateOf(false) }
    val fieldShape = RoundedCornerShape(if (isDesktopUi) 14.dp else 22.dp)
    RecoveryQuestionCard(title, true, stepNumber = stepNumber) {
        ExposedDropdownMenuBox(expanded, { if (enabled) expanded = it }) {
            OutlinedTextField(selected?.let { stringResource(recoveryQuestionLabel(it)) }.orEmpty(), {}, readOnly = true, enabled = enabled,
                label = { Text(stringResource(Res.string.select_question)) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = enabled), shape = fieldShape)
            MonicaExposedDropdownMenu(expanded, { expanded = false }) {
                recoveryQuestionIds.filter { it != excluded || it == selected || it == CUSTOM_RECOVERY_QUESTION }.forEach { id ->
                    MonicaDropdownMenuItem(text = { Text(stringResource(recoveryQuestionLabel(id))) }, onClick = { expanded = false; onSelect(id) },
                        selected = selected == id)
                }
            }
        }
        if (selected == CUSTOM_RECOVERY_QUESTION) OutlinedTextField(custom, onCustom, enabled = enabled, singleLine = true,
            label = { Text(stringResource(Res.string.security_question_custom_label)) }, placeholder = { Text(stringResource(Res.string.security_question_custom_placeholder)) },
            leadingIcon = { Icon(Icons.Default.Edit, null) }, modifier = Modifier.fillMaxWidth(), shape = fieldShape)
        RecoveryAnswerField(answer, onAnswer, enabled)
    }
}

@Composable
internal fun RecoveryAnswerField(value: String, change: (String) -> Unit, enabled: Boolean) {
    OutlinedTextField(value, change, modifier = Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
        label = { Text(stringResource(Res.string.your_answer)) }, placeholder = { Text(stringResource(Res.string.enter_answer_hint)) },
        leadingIcon = { Icon(Icons.Default.HelpOutline, null) }, shape = RoundedCornerShape(if (isDesktopUi) 14.dp else 22.dp))
}

@Composable
internal fun RecoveryError(message: String) {
    if (isDesktopUi) {
        DesktopInlineBanner(icon = Icons.Default.Error, message = message, tone = DesktopBannerTone.ERROR)
        return
    }
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.errorContainer) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Error, null, tint = MaterialTheme.colorScheme.error)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
        }
    }
}
