package com.monicapass.kmp.ui.settings

import com.monicapass.kmp.ui.components.DisclosureIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.exchange.PortableImportMode
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.presentation.NewConnection
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.platform.LocalDensity
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.PlatformBackHandler
import com.monicapass.kmp.ui.secondary.AuthenticatorExpandableContent
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.*

private enum class SetupStep(val title:StringResource,val subtitle:StringResource) {
    WELCOME(Res.string.qs_step_welcome_title,Res.string.qs_welcome_description),
    PRESET(Res.string.qs_step_presets_title,Res.string.qs_step_presets_subtitle),
    BOTTOM_NAV(Res.string.qs_step_bottom_nav_title,Res.string.qs_dock_subtitle),
    CUSTOMIZE(Res.string.qs_step_customize_title,Res.string.qs_step_customize_subtitle),
    SECURITY(Res.string.qs_step_protect_title,Res.string.qs_step_protect_subtitle),
    DATA_IMPORT(Res.string.qs_step_data_import_title,Res.string.qs_step_data_import_subtitle),
    READY(Res.string.qs_ready_title,Res.string.qs_ready_subtitle),
}
private enum class LocalSetupPreset(val label:StringResource,val description:StringResource,val pages:List<VaultDestination>) {
    AUTHENTICATOR(Res.string.qs_preset_authenticator,Res.string.qs_preset_authenticator_desc,listOf(VaultDestination.AUTHENTICATOR,VaultDestination.STEAM)),
    PAGED(Res.string.qs_preset_paged,Res.string.qs_preset_paged_desc,listOf(VaultDestination.PASSWORDS,VaultDestination.AUTHENTICATOR,VaultDestination.WALLET,VaultDestination.NOTES)),
    EVERYDAY(Res.string.qs_preset_everyday,Res.string.qs_preset_everyday_desc,listOf(VaultDestination.PASSWORDS,VaultDestination.AUTHENTICATOR,VaultDestination.GENERATOR)),
    MINIMAL(Res.string.qs_preset_minimal,Res.string.qs_preset_minimal_desc,listOf(VaultDestination.PASSWORDS,VaultDestination.GENERATOR)),
}

/** First-run actions share the same editor, connections and preferences as the main application. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun QuickSetupMigrationScreen(state:VaultAppState,onFinish:()->Unit={}) {
    var stepIndex by rememberSaveable{mutableIntStateOf(0)}
    var pendingName by rememberSaveable{mutableStateOf<String?>(null)}
    var saving by remember{mutableStateOf(false)}
    var dragging by remember{mutableStateOf(false)}
    var showLanguage by remember{mutableStateOf(false)}
    var passwordAction by remember{mutableStateOf<PasswordAction?>(null)}
    var showMasterPassword by remember{mutableStateOf(false)}
    var showRecoveryQuestions by remember { mutableStateOf(false) }
    var importMode by remember{mutableStateOf(PortableImportMode.MERGE)}
    val step=SetupStep.entries[stepIndex]
    val pending=LocalSetupPreset.entries.firstOrNull{it.name==pendingName}
    val scope=rememberCoroutineScope()
    val holder=rememberSaveableStateHolder()
    fun finishWith(action: () -> Unit) {
        if (saving || !state.isUnlocked || !state.isQuickSetupVisible) return
        saving = true
        scope.launch {
            try { if (state.finishQuickSetup()) { action(); onFinish() } }
            finally { saving = false }
        }
    }
    fun finish() = finishWith {}
    fun next(){if(saving||dragging)return
        if(step==SetupStep.READY)finish()
        else if(step==SetupStep.PRESET&&pending!=null){saving=true;scope.launch{try{
            if(state.applyQuickSetupNavigation(pending.pages,pending.pages)){pendingName=null;stepIndex++}
        }finally{saving=false}}}else stepIndex++
    }
    PlatformBackHandler(stepIndex>0||saving||dragging){if(!saving&&!dragging)stepIndex--}
    if (showRecoveryQuestions) {
        com.monicapass.kmp.ui.recovery.RecoveryQuestionsSetupScreen(state, { showRecoveryQuestions = false }, com.monicapass.kmp.ui.navigation.rememberCurrentPageMotion("recovery", !state.reduceAnimations))
        return
    }
    if (showMasterPassword) {
        com.monicapass.kmp.ui.recovery.MasterPasswordResetScreen(state, { showMasterPassword = false }, com.monicapass.kmp.ui.navigation.rememberCurrentPageMotion("reset", !state.reduceAnimations))
        return
    }
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    Scaffold(
        containerColor = if (desktop) colors.surfaceContainerLowest else colors.surface,
        topBar = {
            Box(Modifier.fillMaxWidth().statusBarsPadding(), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.then(if (desktop) Modifier.widthIn(max = 680.dp) else Modifier)
                        .fillMaxWidth()
                        .padding(horizontal = if (desktop) 24.dp else 12.dp, vertical = if (desktop) 12.dp else 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = CircleShape,
                            color = colors.surfaceContainerHigh,
                            contentColor = colors.onSurfaceVariant,
                        ) {
                            Text(
                                stringResource(Res.string.qs_step_counter, stepIndex + 1, 7),
                                Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = ::finish, enabled = !saving && !dragging) {
                            Text(stringResource(Res.string.qs_skip))
                        }
                    }
                    LinearProgressIndicator(
                        progress = { (stepIndex + 1f) / 7 },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape),
                        trackColor = colors.surfaceContainerHigh,
                    )
                }
            }
        },
        bottomBar = {
            Surface(color = if (desktop) colors.surfaceContainerLow else colors.surface, tonalElevation = if (desktop) 0.dp else 3.dp) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (desktop) HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.25f))
                    Row(
                        Modifier.then(if (desktop) Modifier.widthIn(max = 680.dp) else Modifier)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = if (desktop) 24.dp else 12.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (stepIndex > 0) OutlinedButton(
                            onClick = { stepIndex-- },
                            enabled = !saving && !dragging,
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.heightIn(min = 44.dp),
                        ) { Text(stringResource(Res.string.back)) }
                        Button(
                            onClick = ::next,
                            enabled = !saving && !dragging,
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                        ) {
                            if (saving) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            else Text(stringResource(when {
                                step == SetupStep.WELCOME -> Res.string.kmp_ui_customize
                                step == SetupStep.PRESET && pending != null -> Res.string.qs_use_preset
                                step == SetupStep.READY -> Res.string.qs_enter_monica
                                else -> Res.string.qs_next
                            }))
                        }
                    }
                }
            }
        },
    ) { padding ->
        AnimatedContent(targetState = step, label = "quick_setup_step", modifier = Modifier.fillMaxSize().padding(padding), transitionSpec = {
            if (state.reduceAnimations) EnterTransition.None togetherWith ExitTransition.None else {
                val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
                (slideInHorizontally(tween(220)) { it * direction / 8 } + fadeIn(tween(180))) togetherWith
                    (slideOutHorizontally(tween(180)) { -it * direction / 8 } + fadeOut(tween(140)))
            }
        }) { target ->
            holder.SaveableStateProvider(target.name) {
                if (target == SetupStep.BOTTOM_NAV) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.then(if (desktop) Modifier.widthIn(max = 680.dp) else Modifier).fillMaxSize()) {
                        SetupDockStep(state, !saving, { dragging = it })
                    }
                } else {
                    val stepScroll = rememberScrollState()
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.fillMaxSize().verticalScroll(stepScroll), contentAlignment = Alignment.TopCenter) {
                    Column(
                        Modifier.then(if (desktop) Modifier.widthIn(max = 680.dp) else Modifier)
                            .fillMaxWidth()
                            .padding(horizontal = if (desktop) 24.dp else 12.dp, vertical = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (target != SetupStep.WELCOME) {
                            Text(stringResource(target.title), style = if (desktop) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                            Text(stringResource(target.subtitle), style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
                        }
                when(target){
                    SetupStep.WELCOME->{
                        Text(stringResource(Res.string.qs_choose_task), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                        Text(stringResource(Res.string.providers_cache_note), style = MaterialTheme.typography.bodyMedium)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            SetupRoute(Res.string.qs_local_login, MonicaIcons.Field.key, "local", !saving) {
                                finishWith(state::requestNewLocalLogin)
                            }
                            for (connection in NewConnection.entries) if (state.providers.supports(connection)) {
                                val keepass = connection == NewConnection.KEEPASS
                                SetupRoute(if (keepass) Res.string.qs_open_kdbx else Res.string.qs_connect_bw,
                                    if (keepass) MonicaIcons.Action.folder else MonicaIcons.Action.login,
                                    connection.name, !saving && state.providers.canStartConnection) {
                                    finishWith { state.providers.startConnection(connection) }
                                }
                            }
                            if (state.providers.mdbx.available) SetupRoute(Res.string.qs_open_mdbx, MonicaIcons.Action.folder,
                                "mdbx", !saving && state.providers.canStartConnection) {
                                finishWith { state.providers.show(); state.providers.mdbx.show() }
                            }
                            SetupRoute(Res.string.qs_open_autofill_settings, MonicaIcons.Navigation.settings, "autofill", !saving) {
                                finishWith { state.openSettingsPage(SettingsPage.AUTOFILL.name) }
                            }
                        }
                        if (state.operationError != null) Text(stringResource(Res.string.qs_save_failed), color = MaterialTheme.colorScheme.error)
                        SetupAction(stringResource(Res.string.qs_language_selection),languageDisplayName(state.language),stringResource(Res.string.qs_change)){showLanguage=true}
                    }
                    SetupStep.PRESET->{
                        SettingsSectionCard(stringResource(Res.string.qs_bottom_preview)){SetupDockPreview(pending?.pages?:state.visibleDestinations)}
                        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            (LocalSetupPreset.entries.toList() + listOf(null)).forEach { preset ->
                                val selected = preset == pending
                                Card(
                                    modifier = Modifier.fillMaxWidth().selectable(selected = selected, enabled = !saving, role = Role.RadioButton, onClick = { pendingName = preset?.name }),
                                    shape = RoundedCornerShape(18.dp),
                                    border = when {
                                        selected -> BorderStroke(1.5.dp, colors.primary.copy(alpha = 0.6f))
                                        desktop -> desktopCardBorder()
                                        else -> null
                                    },
                                    colors = CardDefaults.cardColors(containerColor = if (selected) colors.secondaryContainer else colors.surfaceContainerLow),
                                ) {
                                    Row(Modifier.fillMaxWidth().heightIn(min = 84.dp).padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(stringResource(preset?.label ?: Res.string.qs_keep_layout), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                            Text(stringResource(preset?.description ?: Res.string.qs_keep_layout_desc), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                                        }
                                        RadioButton(selected, null)
                                    }
                                }
                            }
                        }
                        Text(stringResource(Res.string.qs_presets_hint),style=MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                    SetupStep.CUSTOMIZE->{
                        if(VaultDestination.PASSWORDS in state.visibleDestinations){
                            SetupExpandable(stringResource(Res.string.qs_step_password_list_title),state.reduceAnimations){PasswordListCustomizationContent(state)}
                            SetupExpandable(stringResource(Res.string.qs_step_password_card_title),state.reduceAnimations){PasswordCardCustomizationContent(state)}
                        }
                        if(VaultDestination.AUTHENTICATOR in state.visibleDestinations)SetupExpandable(stringResource(Res.string.qs_step_authenticator_card_title),state.reduceAnimations){AuthenticatorCardCustomizationContent(state)}
                        SetupExpandable(stringResource(Res.string.qs_step_appearance_title),state.reduceAnimations){SettingsThemeContent(state)}
                    }
                    SetupStep.SECURITY->{
                        SetupAction(stringResource(Res.string.master_password_and_locking),stringResource(Res.string.master_password_and_locking_description),stringResource(Res.string.qs_change)){showMasterPassword=true}
                        SetupAction(stringResource(Res.string.qs_security_questions), stringResource(if (state.recoveryQuestions != null) Res.string.qs_security_questions_set else Res.string.qs_security_questions_unset), stringResource(Res.string.qs_change)) { showRecoveryQuestions = true }
                        SettingsDetailItem(MonicaIcons.Field.biometric,stringResource(if(state.usesWindowsHello)Res.string.windows_hello_title else Res.string.biometric_unlock),stringResource(if(state.biometricAvailable){if(state.usesWindowsHello)Res.string.use_windows_hello else Res.string.use_biometric}else Res.string.biometric_not_available),enabled=state.biometricAvailable || state.biometricEnabled,
                            onClick={if(state.biometricEnabled)state.disableBiometric()else passwordAction=PasswordAction.ENABLE_BIOMETRIC},trailing={Switch(state.biometricEnabled,{if(it)passwordAction=PasswordAction.ENABLE_BIOMETRIC else state.disableBiometric()},enabled=state.biometricAvailable || state.biometricEnabled)})
                        SettingsScreenshotProtectionContent(state)
                        SettingsCapabilitiesContent(state)
                        PlatformAutofillSettings(state.browserBridgeCapability.available)
                    }
                    SetupStep.DATA_IMPORT -> {
                        Text(stringResource(Res.string.qs_data_optional))
                        SettingsDataContent(importing = true, state = state, importMode = importMode,
                            onImportModeChange = { importMode = it }, onPasswordAction = { passwordAction = it })
                    }
                    SetupStep.READY->{
                        SettingsSectionCard(stringResource(Res.string.qs_bottom_preview)){SetupDockPreview(state.visibleDestinations)}
                        SetupAction(stringResource(Res.string.qs_step_customize_title),stringResource(Res.string.qs_step_customize_subtitle),stringResource(Res.string.qs_change)){stepIndex=SetupStep.CUSTOMIZE.ordinal}
                        SetupAction(stringResource(Res.string.qs_step_protect_title),stringResource(Res.string.qs_step_protect_subtitle),stringResource(Res.string.qs_change)){stepIndex=SetupStep.SECURITY.ordinal}
                        SetupAction(stringResource(Res.string.qs_step_data_import_title),stringResource(Res.string.qs_data_optional),stringResource(Res.string.qs_go_import)){stepIndex=SetupStep.DATA_IMPORT.ordinal}
                    }
                    SetupStep.BOTTOM_NAV->Unit
                }
                }
                }
                if (desktop) {
                    DesktopContentScrollbar(stepScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
                }
            }
        }}
    }
    if(showLanguage)LanguageSelectionDialog(state.language,{state.updateLanguage(it);showLanguage=false},{showLanguage=false})
    passwordAction?.let { action ->
        PasswordActionDialog(action = action, onDismiss = { passwordAction = null },
            biometricTitle = if (state.usesWindowsHello) stringResource(Res.string.windows_hello_title) else null,
            onConfirm = { password ->
                passwordAction = null
                when (action) {
                    PasswordAction.ENABLE_BIOMETRIC -> state.enableBiometric(password)
                    PasswordAction.IMPORT_MONICA_MIGRATION -> state.previewMonicaAndroidMigration(password, importMode)
                    PasswordAction.EXPORT_ANDROID_V2 -> state.exportAndroidBackup(password)
                    PasswordAction.EXPORT_ANDROID_V1 -> state.exportAndroidBackup(password, enhanced = false)
                }
            })
    }
}

@Composable
private fun SetupRoute(label: StringResource, icon: ImageVector, tag: String, enabled: Boolean, onClick: () -> Unit) {
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().testTag("setup-$tag"),
        shape = RoundedCornerShape(if (desktop) 18.dp else 16.dp),
        color = if (desktop) colors.surfaceContainerLow else colors.surfaceContainer,
        border = if (desktop) desktopCardBorder() else null,
    ) {
        Row(
            Modifier.heightIn(min = 58.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (desktop) {
                Surface(
                    modifier = Modifier.size(36.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = colors.primaryContainer,
                    contentColor = colors.onPrimaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(19.dp)) }
                }
            } else {
                Icon(icon, null)
            }
            Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
            Icon(MonicaIcons.Navigation.forward, null, tint = colors.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SetupAction(title:String,subtitle:String,action:String,onClick:()->Unit){
    val desktop = isDesktopUi
    val fontScale = LocalDensity.current.fontScale
    Card(
        onClick = onClick,
        shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(24.dp),
        border = if (desktop) desktopCardBorder() else null,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ){
        BoxWithConstraints(Modifier.fillMaxWidth().padding(16.dp)) {
            if (fontScale > 1.25f || maxWidth < 400.dp) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FilledTonalButton(onClick = onClick, shapes = ButtonDefaults.shapes()) {
                        Text(action, maxLines = 1, softWrap = false)
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FilledTonalButton(onClick = onClick, shapes = ButtonDefaults.shapes()) {
                        Text(action, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupDockPreview(destinations:List<VaultDestination>){NavigationBar{(destinations.filterNot{it==VaultDestination.SETTINGS}+VaultDestination.SETTINGS).forEachIndexed{index,destination->NavigationBarItem(selected=index==0,onClick={},icon={Icon(settingsDestinationIcon(destination),null)},label={Text(destinationLabel(destination),maxLines=1)})}}}

@Composable
private fun SetupExpandable(title:String,reduce:Boolean,content:@Composable ColumnScope.() -> Unit){
    var expanded by rememberSaveable{mutableStateOf(false)}
    val desktop = isDesktopUi
    val interactions = remember { MutableInteractionSource() }
    val rotation by animateFloatAsState(if(expanded)180f else 0f,animationSpec=if(reduce)snap()else spring(dampingRatio=Spring.DampingRatioNoBouncy,stiffness=Spring.StiffnessMediumLow))
    Surface(
        shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = if (desktop) desktopCardBorder() else null,
    ){Column{
        Row(Modifier.fillMaxWidth().clickable(interactionSource = interactions, indication = null, role = Role.Button){expanded=!expanded}.padding(16.dp),verticalAlignment=Alignment.CenterVertically){Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold);DisclosureIcon(interactions, MonicaIcons.Action.expandMore, Modifier.size(24.dp).graphicsLayer { rotationZ = rotation })}
        AuthenticatorExpandableContent(expanded, reduce) { Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){content()} }
    }}
}

@Composable
private fun SetupDockStep(state:VaultAppState,enabled:Boolean,onDragging:(Boolean)->Unit){
    var order by remember{mutableStateOf(state.navigationDestinationOrder)}
    val shown=state.visibleDestinations.filterNot{it==VaultDestination.SETTINGS}
    val lazyState=rememberLazyListState()
    val reorder=rememberReorderableLazyListState(lazyState){from,to->order=order.toMutableList().apply{add(to.index,removeAt(from.index))}}
    var wasDragging by remember{mutableStateOf(false)}
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun persist(visible: List<VaultDestination>) {
        if (saving) return
        saving = true
        onDragging(true)
        scope.launch {
            try {
                if (!state.applyQuickSetupNavigation(order, visible)) {
                    order = state.navigationDestinationOrder
                }
            } finally { saving = false; onDragging(false) }
        }
    }
    LaunchedEffect(reorder.isAnyItemDragging) {
        if (reorder.isAnyItemDragging) { wasDragging = true; onDragging(true) }
        else if (wasDragging) { wasDragging = false; persist(shown) }
    }
    Column(Modifier.fillMaxSize().padding(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Text(stringResource(Res.string.qs_step_bottom_nav_title),style=MaterialTheme.typography.headlineLarge,fontWeight=FontWeight.Bold)
        Text(stringResource(Res.string.qs_dock_subtitle))
        SetupDockPreview(shown)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(state = lazyState, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(order, key = { it.name }) { destination ->
                    ReorderableItem(reorder, destination.name, enabled = enabled && !saving) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = if (isDesktopUi) desktopCardBorder() else null,
                        ) {
                            Row(
                                Modifier.fillMaxWidth().then(if (enabled && !saving) Modifier.longPressDraggableHandle() else Modifier).padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(settingsDestinationIcon(destination), null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Text(destinationLabel(destination), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                Switch(
                                    destination in shown,
                                    { checked -> val updated = if (checked) shown + destination else shown - destination; if (updated.isNotEmpty()) persist(updated) },
                                    enabled = enabled && !saving && (destination !in shown || shown.size > 1),
                                )
                            }
                        }
                    }
                }
            }
            if (isDesktopUi) {
                DesktopListScrollbar(lazyState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
}
