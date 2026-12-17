package com.monicapass.kmp.ui.settings

import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.exchange.PortableImportMode
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.presentation.NewConnection
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.platform.LocalDensity
import com.monicapass.kmp.ui.components.MonicaExpandableBody
import com.monicapass.kmp.ui.components.MonicaExpressiveToggleButton
import com.monicapass.kmp.ui.components.MonicaLoadingIndicator
import com.monicapass.kmp.ui.components.MorphPolygonShape
import com.monicapass.kmp.ui.components.rememberConnectedRowShape
import com.monicapass.kmp.ui.components.rememberMonicaExpansionClock
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.materialMotionEnabled
import com.monicapass.kmp.ui.platform.PlatformBackHandler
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
    val motionEnabled = materialMotionEnabled() && !state.reduceAnimations
    Scaffold(
        containerColor = if (desktop) colors.surfaceContainerLowest else colors.surface,
        topBar = {
            Box(Modifier.fillMaxWidth().statusBarsPadding(), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.then(if (desktop) Modifier.widthIn(max = 680.dp) else Modifier)
                        .fillMaxWidth()
                        .padding(horizontal = if (desktop) 24.dp else 12.dp, vertical = if (desktop) 14.dp else 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        QuickSetupStepEmblem(step = step, motionEnabled = motionEnabled)
                        Surface(
                            shape = CircleShape,
                            color = colors.surfaceContainerHigh,
                            contentColor = colors.onSurfaceVariant,
                        ) {
                            Text(
                                stringResource(Res.string.qs_step_counter, stepIndex + 1, 7),
                                Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = ::finish, enabled = !saving && !dragging, shapes = ButtonDefaults.shapes()) {
                            Text(stringResource(Res.string.qs_skip))
                        }
                    }
                    QuickSetupStepPillProgress(
                        currentIndex = stepIndex,
                        totalSteps = SetupStep.entries.size,
                        motionEnabled = motionEnabled,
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
                        if (stepIndex > 0) FilledTonalButton(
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
                            if (saving) MonicaLoadingIndicator(Modifier.size(20.dp), color = colors.onPrimary)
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
        val motionScheme = MaterialTheme.motionScheme
        AnimatedContent(targetState = step, label = "quick_setup_step", modifier = Modifier.fillMaxSize().padding(padding), transitionSpec = {
            if (!motionEnabled) EnterTransition.None togetherWith ExitTransition.None else {
                val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
                (slideInHorizontally(motionScheme.defaultSpatialSpec()) { it * direction / 9 } + fadeIn(motionScheme.fastEffectsSpec())) togetherWith
                    (slideOutHorizontally(motionScheme.fastSpatialSpec()) { -it * direction / 12 } + fadeOut(motionScheme.fastEffectsSpec()))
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
                        Text(stringResource(Res.string.providers_cache_note), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        val routes = buildList {
                            add(QuickSetupRouteSpec(Res.string.qs_local_login, MonicaIcons.Field.key, "local", !saving) {
                                finishWith(state::requestNewLocalLogin)
                            })
                            for (connection in NewConnection.entries) if (state.providers.supports(connection)) {
                                val keepass = connection == NewConnection.KEEPASS
                                add(QuickSetupRouteSpec(
                                    if (keepass) Res.string.qs_open_kdbx else Res.string.qs_connect_bw,
                                    if (keepass) MonicaIcons.Action.folder else MonicaIcons.Action.login,
                                    connection.name,
                                    !saving && state.providers.canStartConnection,
                                ) {
                                    finishWith { state.providers.startConnection(connection) }
                                })
                            }
                            if (state.providers.mdbx.available) {
                                add(QuickSetupRouteSpec(
                                    Res.string.qs_open_mdbx,
                                    MonicaIcons.Action.folder,
                                    "mdbx",
                                    !saving && state.providers.canStartConnection,
                                ) {
                                    finishWith { state.providers.show(); state.providers.mdbx.show() }
                                })
                            }
                            add(QuickSetupRouteSpec(Res.string.qs_open_autofill_settings, MonicaIcons.Navigation.settings, "autofill", !saving) {
                                finishWith { state.openSettingsPage(SettingsPage.AUTOFILL.name) }
                            })
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            routes.forEachIndexed { idx, route ->
                                SetupRoute(
                                    label = route.label,
                                    icon = route.icon,
                                    tag = route.tag,
                                    enabled = route.enabled,
                                    index = idx,
                                    count = routes.size,
                                    reduceAnimations = state.reduceAnimations,
                                    onClick = route.onClick,
                                )
                            }
                        }
                        if (state.operationError != null) Text(stringResource(Res.string.qs_save_failed), color = MaterialTheme.colorScheme.error)
                        SetupAction(stringResource(Res.string.qs_language_selection),languageDisplayName(state.language),stringResource(Res.string.qs_change)){showLanguage=true}
                    }
                    SetupStep.PRESET->{
                        SettingsSectionCard(stringResource(Res.string.qs_bottom_preview)){SetupDockPreview(pending?.pages?:state.visibleDestinations)}
                        val presets = LocalSetupPreset.entries.toList() + listOf(null)
                        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            presets.forEachIndexed { idx, preset ->
                                val selected = preset == pending
                                val interaction = remember { MutableInteractionSource() }
                                val rowShape = rememberConnectedRowShape(
                                    index = idx,
                                    count = presets.size,
                                    interactionSource = interaction,
                                    selected = selected,
                                    reduceAnimations = state.reduceAnimations,
                                )
                                val targetBg = if (selected) colors.secondaryContainer else colors.surfaceContainerLow
                                val bg by animateColorAsState(
                                    targetValue = targetBg,
                                    animationSpec = if (motionEnabled) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
                                    label = "presetCardBg",
                                )
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .hoverable(interaction, enabled = !saving)
                                        .selectable(selected = selected, interactionSource = interaction, indication = null, enabled = !saving, role = Role.RadioButton, onClick = { pendingName = preset?.name }),
                                    shape = rowShape,
                                    colors = CardDefaults.cardColors(containerColor = if (motionEnabled) bg else targetBg),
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

private data class QuickSetupRouteSpec(
    val label: StringResource,
    val icon: ImageVector,
    val tag: String,
    val enabled: Boolean,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun QuickSetupStepEmblem(step: SetupStep, motionEnabled: Boolean) {
    val colors = MaterialTheme.colorScheme
    val polygon = when (step) {
        SetupStep.WELCOME -> MaterialShapes.Cookie9Sided
        SetupStep.PRESET -> MaterialShapes.Clover4Leaf
        SetupStep.BOTTOM_NAV -> MaterialShapes.Cookie6Sided
        SetupStep.CUSTOMIZE -> MaterialShapes.Sunny
        SetupStep.SECURITY -> MaterialShapes.Cookie7Sided
        SetupStep.DATA_IMPORT -> MaterialShapes.SoftBurst
        SetupStep.READY -> MaterialShapes.Cookie12Sided
    }
    val icon = when (step) {
        SetupStep.WELCOME -> MonicaIcons.Settings.quickSetup
        SetupStep.PRESET -> MonicaIcons.Action.grid
        SetupStep.BOTTOM_NAV -> MonicaIcons.Navigation.dashboard
        SetupStep.CUSTOMIZE -> MonicaIcons.Settings.palette
        SetupStep.SECURITY -> MonicaIcons.Field.security
        SetupStep.DATA_IMPORT -> MonicaIcons.Action.importFile
        SetupStep.READY -> MonicaIcons.Action.check
    }
    var previousPolygon by remember { mutableStateOf(polygon) }
    val morphProgress = remember { Animatable(1f) }
    val spin = remember { Animatable(0f) }
    LaunchedEffect(step, motionEnabled) {
        if (!motionEnabled) {
            previousPolygon = polygon
            morphProgress.snapTo(1f)
            spin.snapTo(0f)
        } else {
            morphProgress.snapTo(0f)
            spin.snapTo(-18f)
            launch {
                morphProgress.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 420f))
                previousPolygon = polygon
            }
            launch {
                spin.animateTo(0f, spring(dampingRatio = 0.78f, stiffness = 420f))
            }
        }
    }
    val morph = remember(previousPolygon, polygon) {
        if (previousPolygon === polygon) null else Morph(previousPolygon, polygon)
    }
    val staticShape = polygon.toShape()
    Box(
        modifier = Modifier
            .size(34.dp)
            .graphicsLayer {
                rotationZ = if (motionEnabled) spin.value else 0f
                shape = if (morph != null && motionEnabled) MorphPolygonShape(morph, morphProgress.value) else staticShape
                clip = true
            }
            .background(colors.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.onPrimaryContainer)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun QuickSetupStepPillProgress(currentIndex: Int, totalSteps: Int, motionEnabled: Boolean) {
    val colors = MaterialTheme.colorScheme
    val spatialSpec = if (motionEnabled) MaterialTheme.motionScheme.fastSpatialSpec<Float>() else snap()
    val effectSpec = if (motionEnabled) MaterialTheme.motionScheme.fastEffectsSpec<Color>() else snap()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (index in 0 until totalSteps) {
            val active = index == currentIndex
            val completed = index < currentIndex
            val targetWeight = if (active) 2.2f else 1f
            val weight by animateFloatAsState(targetWeight, spatialSpec, label = "setupStepWeight_$index")
            val targetColor = when {
                active -> colors.primary
                completed -> colors.primary.copy(alpha = 0.55f)
                else -> colors.surfaceContainerHigh
            }
            val fill by animateColorAsState(targetColor, effectSpec, label = "setupStepColor_$index")
            Box(
                modifier = Modifier
                    .weight(if (motionEnabled) weight.coerceAtLeast(0.5f) else targetWeight)
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(if (motionEnabled) fill else targetColor),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SetupRoute(
    label: StringResource,
    icon: ImageVector,
    tag: String,
    enabled: Boolean,
    index: Int,
    count: Int,
    reduceAnimations: Boolean,
    onClick: () -> Unit,
) {
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val shape = rememberConnectedRowShape(
        index = index,
        count = count,
        interactionSource = interaction,
        outerRadius = if (desktop) 22.dp else 18.dp,
        innerRadius = 6.dp,
        reduceAnimations = reduceAnimations,
    )
    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        modifier = Modifier.fillMaxWidth().hoverable(interaction, enabled = enabled).testTag("setup-$tag"),
        shape = shape,
        color = if (desktop) colors.surfaceContainerLow else colors.surfaceContainer,
    ) {
        Row(
            Modifier.heightIn(min = 58.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (desktop) {
                Surface(
                    modifier = Modifier.size(38.dp),
                    shape = MaterialShapes.Cookie6Sided.toShape(),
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
    val clock = rememberMonicaExpansionClock(expanded = expanded, reduceAnimations = reduce)
    val toggleLabel = stringResource(if (expanded) Res.string.collapse else Res.string.expand)
    Surface(
        shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ){Column{
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(interactionSource = interactions, indication = null, role = Role.Button) { expanded = !expanded }
                .padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            MonicaExpressiveToggleButton(
                expanded = expanded,
                clock = clock,
                contentDescriptionText = toggleLabel,
                onClick = { expanded = !expanded },
            )
        }
        MonicaExpandableBody(clock = clock, interactive = expanded) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                content()
            }
        }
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
