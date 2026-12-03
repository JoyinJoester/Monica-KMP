package com.monicapass.kmp.ui.secondary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.CommonNameCandidate
import com.monicapass.kmp.presentation.VaultAppState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Original focus-scoped completion and common-name sheet, sharing one ephemeral index. */
@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun WalletCommonNameInput(field: WalletMigrationField, state: VaultAppState) {
    var inputGroupFocused by remember { mutableStateOf(false) }
    val inputFocus = remember { FocusRequester() }
    var showNames by remember { mutableStateOf(false) }
    var accepted by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf(TextFieldValue(field.value, TextRange(field.value.length))) }
    val nameType = stringResource(Res.string.common_account_type_name)
    val suggestions = rememberWalletCommonNames(state, showNames || (inputGroupFocused && field.value.isNotBlank()), nameType)
    LaunchedEffect(field.value) {
        if (text.text != field.value) text = TextFieldValue(field.value, TextRange(
            text.selection.start.coerceIn(0, field.value.length), text.selection.end.coerceIn(0, field.value.length)))
    }
    fun selectName(name: String) {
        if (!state.isUnlocked) return
        accepted = name
        text = TextFieldValue(name, TextRange(name.length))
        field.update(name)
        inputFocus.requestFocus()
    }
    var matches by remember(suggestions, field.value, inputGroupFocused, accepted, showNames) {
        mutableStateOf<List<CommonNameCandidate>>(emptyList())
    }
    LaunchedEffect(suggestions, field.value, inputGroupFocused, accepted, showNames) {
        if (inputGroupFocused && !showNames && accepted != field.value) {
            val query = field.value
            matches = withContext(Dispatchers.Default) { suggestions.match(query) }
        }
    }
    // A suggestion receives desktop pointer/keyboard focus before its click completes.
    // Keep it alive while focus moves within this field; leaving the group still hides it.
    Column(Modifier.fillMaxWidth().onFocusChanged { inputGroupFocused = it.hasFocus }.focusGroup()) {
        TextField(text, { value ->
            val changed = text.text != value.text
            text = value
            if (changed) { accepted = null; field.update(value.text) }
        }, modifier = Modifier.fillMaxWidth().testTag("common_name_input").focusRequester(inputFocus),
            placeholder = { Text(stringResource(field.label)) },
            label = if (field.value.isNotEmpty()) {{ Text(stringResource(field.label)) }} else null,
            enabled = state.isUnlocked, singleLine = true, textStyle = MaterialTheme.typography.bodyMedium,
            trailingIcon = { IconButton(onClick = { showNames = true }, enabled = state.isUnlocked,
                modifier = Modifier.testTag("common_name_open")) {
                Icon(Icons.Default.PersonAdd, stringResource(Res.string.common_name_fill_title))
            } },
            colors = TextFieldDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer, focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent),
            shape = RoundedCornerShape(24.dp))
        val bringIntoView = remember { BringIntoViewRequester() }
        var panelSize by remember { mutableStateOf(IntSize.Zero) }
        val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
        val clearance = with(LocalDensity.current) { 88.dp.toPx() }
        LaunchedEffect(matches.isNotEmpty(), imeBottom, panelSize) {
            if (matches.isNotEmpty() && panelSize.height > 0) {
                delay(180)
                bringIntoView.bringIntoView(Rect(0f, 0f, panelSize.width.toFloat(), panelSize.height + clearance))
            }
        }
        val motion = com.monicapass.kmp.ui.materialMotionEnabled()
        AnimatedVisibility(matches.isNotEmpty() && state.isUnlocked,
            enter = if (motion) androidx.compose.animation.expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()) +
                androidx.compose.animation.fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) else androidx.compose.animation.EnterTransition.None,
            exit = if (motion && state.isUnlocked) androidx.compose.animation.shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()) +
                androidx.compose.animation.fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) else androidx.compose.animation.ExitTransition.None,
        ) {
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).bringIntoViewRequester(bringIntoView)
                .onSizeChanged { panelSize = it }.testTag("common_name_suggestions"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                matches.forEachIndexed { index, candidate ->
                    Surface(onClick = { selectName(candidate.value) }, enabled = state.isUnlocked,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("common_name_suggestion_$index"),
                        shape = RoundedCornerShape(topStart = if (index == 0) 20.dp else 4.dp, topEnd = if (index == 0) 20.dp else 4.dp,
                            bottomStart = if (index == matches.lastIndex) 20.dp else 4.dp, bottomEnd = if (index == matches.lastIndex) 20.dp else 4.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Default.History, null, Modifier.size(18.dp))
                            Text(candidate.value, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
    if (showNames && state.isUnlocked) WalletCommonNameSheet(suggestions, field.value,
        onDismiss = { showNames = false }, onSelect = { selectName(it); showNames = false },
        onSave = { state.saveCommonNameTemplateConfirmed(it, nameType) })
}
