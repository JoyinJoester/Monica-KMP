package com.monicapass.kmp.ui.settings

import com.monicapass.kmp.ui.ReferenceModalBottomSheet
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsInterfaceScaleSheet(state: VaultAppState, onDismiss: () -> Unit) {
    val appDensity = LocalDensity.current
    // App applies precisely this multiplier, so the sheet remains at system density while dragging.
    val systemDensity = remember(appDensity, state.interfaceScalePercent) {
        Density(appDensity.density * 100f / state.interfaceScalePercent, appDensity.fontScale)
    }
    CompositionLocalProvider(LocalDensity provides systemDensity) {
        ReferenceModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface) {
            var draft by remember(state.interfaceScalePercent) { mutableIntStateOf(state.interfaceScalePercent) }
            val effectiveDpi = (systemDensity.density * 160f * draft / 100f).roundToInt()
            Column(Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(Res.string.migration_settings_scale), style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(stringResource(Res.string.migration_settings_scale_desc), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onDismiss) { Icon(MonicaIcons.Action.clear, stringResource(Res.string.cancel)) }
                }
                Spacer(Modifier.height(24.dp))
                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.extraLarge) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("$draft%", style = MaterialTheme.typography.headlineMedium)
                        Text("$effectiveDpi DPI", style = MaterialTheme.typography.titleLarge)
                    }
                }
                Spacer(Modifier.height(20.dp))
                Slider(value = draft.toFloat(), onValueChange = { draft = it.roundToInt().coerceIn(80, 120) },
                    onValueChangeFinished = { if (draft != state.interfaceScalePercent) state.updateInterfaceScalePercent(draft) },
                    valueRange = 80f..120f, steps = 39, modifier = Modifier.fillMaxWidth().semantics { stateDescription = "$draft%, $effectiveDpi DPI" })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("80%"); Text("120%") }
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = { draft = 100; state.updateInterfaceScalePercent(100) }, enabled = draft != 100, modifier = Modifier.align(Alignment.End)) {
                    Icon(MonicaIcons.Action.refresh, null); Spacer(Modifier.width(8.dp)); Text(stringResource(Res.string.migration_settings_scale_reset))
                }
            }
        }
    }
}

@Composable
internal fun SettingsChangeMasterPasswordDialog(state:VaultAppState,onDismiss:()->Unit) {
    var old by remember{mutableStateOf("")};var next by remember{mutableStateOf("")};var confirmation by remember{mutableStateOf("")}
    val mismatch=confirmation.isNotEmpty()&&next!=confirmation
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<String?>(null)}
    val scope=rememberCoroutineScope()
    AlertDialog(onDismissRequest={if(!busy)onDismiss()},title={Text(stringResource(Res.string.reset_master_password))},text={
        Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
            OutlinedTextField(old,{old=it.filterNot(Char::isISOControl)},enabled=!busy,label={Text(stringResource(Res.string.current_password))},visualTransformation=PasswordVisualTransformation(),singleLine=true)
            OutlinedTextField(next,{next=it.filterNot(Char::isISOControl)},enabled=!busy,label={Text(stringResource(Res.string.new_password))},visualTransformation=PasswordVisualTransformation(),singleLine=true,
                supportingText={Text(stringResource(Res.string.password_min_6_digits))})
            OutlinedTextField(confirmation,{confirmation=it.filterNot(Char::isISOControl)},enabled=!busy,label={Text(stringResource(Res.string.confirm_new_password))},visualTransformation=PasswordVisualTransformation(),singleLine=true,
                isError=mismatch,supportingText={if(mismatch)Text(stringResource(Res.string.error_passwords_not_match))})
            error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
        }
    },confirmButton={TextButton(onClick={busy=true;scope.launch{try{if(state.changeMasterPasswordConfirmed(old,next,confirmation)){old="";next="";confirmation="";onDismiss()}else error=state.operationError}finally{busy=false}}},enabled=!busy&&old.isNotEmpty()&&next.length>=3&&confirmation==next){Text(stringResource(Res.string.save))}},dismissButton={TextButton(onClick=onDismiss,enabled=!busy){Text(stringResource(Res.string.cancel))}})
}
