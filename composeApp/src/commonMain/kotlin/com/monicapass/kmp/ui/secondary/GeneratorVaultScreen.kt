package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.keys.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.components.DesktopPageToolbar
import com.monicapass.kmp.ui.generator.*
import com.monicapass.kmp.ui.desktop.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.navigation.rememberCurrentPageMotion
import com.monicapass.kmp.ui.password.PasswordEditorPane
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun GeneratorVaultScreen(state: VaultAppState, modifier: Modifier = Modifier) {
    val form = remember(state) { GeneratorForm(state.generatorPreferences) }
    val options = form.preferences(state.generatorPreferences)
    val scope = rememberCoroutineScope()
    val clipboard = LocalSensitiveClipboard.current
    val listState = rememberLazyListState()
    val results = remember { mutableStateMapOf<GeneratorMode, String>() }
    var sshKey by remember { mutableStateOf<Map<String, String>?>(null) }
    var gpgKey by remember { mutableStateOf<Map<String, String>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var generationJob by remember { mutableStateOf<Job?>(null) }
    var generationVersion by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var showHistory by remember { mutableStateOf(false) }
    var showHistoryFilter by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf<PasswordEntryDraft?>(null) }
    var savingDraft by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var regenerateAnimation by remember { mutableStateOf(false) }
    val chooseCharacterType = stringResource(Res.string.kmp_generator_choose_character_type)
    val emptySymbols = stringResource(Res.string.generator_custom_symbols_empty_error)
    val minimumTooLarge = stringResource(Res.string.kmp_generator_minimum_too_large)
    val gpgGenerationFailed = stringResource(Res.string.migration_gpg_generate_error)

    fun regenerate(manual: Boolean = false) {
        generationJob?.cancel()
        val version = ++generationVersion
        val current = form.preferences(state.generatorPreferences)
        val mode = form.mode
        val allowedSymbols = form.filteredSymbols
        busy = false
        error = null
        if (mode == GeneratorMode.GPG_KEY && !manual) return
        if (mode == GeneratorMode.GPG_KEY) {
            form.gpgValidationAttempted = true
            if (form.gpgNameInvalid || form.gpgEmailInvalid) return
        }
        val gpgRequest = PasswordGpgRequest(form.gpgName.trim(), form.gpgEmail.trim(), form.gpgBits, form.gpgDays, form.gpgPassphrase)
        generationJob = scope.launch {
            busy = mode in setOf(GeneratorMode.SSH_KEY, GeneratorMode.GPG_KEY)
            try {
                when (mode) {
                    GeneratorMode.SSH_KEY -> {
                        val generated = generatePasswordSshKey(current.sshAlgorithm, current.sshRsaBits, current.sshComment)
                        if (version == generationVersion && state.isUnlocked) sshKey = generated
                    }
                    GeneratorMode.GPG_KEY -> {
                        val generated = generatePasswordGpgKey(gpgRequest)
                        if (version == generationVersion && state.isUnlocked) {
                            gpgKey = generated
                            form.gpgPassphrase = ""
                        }
                    }
                    else -> {
                        val generated = when (mode) {
                            GeneratorMode.PASSWORD -> {
                                require(current.uppercase || current.lowercase || current.digits || current.symbols) { chooseCharacterType }
                                require(!current.symbols || allowedSymbols.isNotEmpty()) { emptySymbols }
                                val required = (if (current.uppercase) current.uppercaseMin else 0) + (if (current.lowercase) current.lowercaseMin else 0) +
                                    (if (current.digits) current.digitsMin else 0) + (if (current.symbols) current.symbolsMin else 0)
                                require(required <= current.length) { minimumTooLarge }
                                val policy = PasswordGeneratorPolicy(length = current.length, includeUppercase = current.uppercase,
                                    includeLowercase = current.lowercase, includeDigits = current.digits, includeSymbols = current.symbols,
                                    excludeSimilar = current.excludeSimilar, excludeAmbiguous = current.excludeAmbiguous, customSymbols = allowedSymbols,
                                    uppercaseMin = if (current.uppercase) current.uppercaseMin else 0, lowercaseMin = if (current.lowercase) current.lowercaseMin else 0,
                                    digitsMin = if (current.digits) current.digitsMin else 0, symbolsMin = if (current.symbols) current.symbolsMin else 0)
                                if (current.analyzeCommonPasswords) state.generateSimilarPassword(policy, current.analyzeWeight) else state.generatePassword(policy)
                            }
                            GeneratorMode.WORD_PASSWORD -> state.generateWordPassword(WordPasswordPolicy(current.wordPasswordLength, current.wordFirstLetterUppercase, current.wordIncludeNumbers, current.separator, current.separatorCountsTowardsLength, current.wordPasswordSegmentLength))
                            GeneratorMode.PASSPHRASE -> state.generatePassphrase(current.wordCount, current.passphraseSeparator, current.passphraseCapitalize,
                                current.passphraseIncludeNumber, current.passphraseCustomWord.takeIf(String::isNotBlank),
                                current.passphraseCustomWords.split(Regex("[\\s,;，；]+")).map(String::trim).filter(String::isNotBlank))
                            GeneratorMode.PIN -> state.generateToken(current.pinLength)
                            else -> kotlin.error("Unhandled key generator")
                        }
                        if (version == generationVersion && state.isUnlocked) {
                            results[mode] = generated
                            state.recordDisplayedGeneratedValue(mode.name, generated)
                        }
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (version == generationVersion && state.isUnlocked) {
                    error = if (mode == GeneratorMode.GPG_KEY) gpgGenerationFailed else failure.message; results.remove(mode)
                    if (mode == GeneratorMode.SSH_KEY) sshKey = null
                    if (mode == GeneratorMode.GPG_KEY) gpgKey = null
                }
            } finally { if (version == generationVersion) busy = false }
        }
    }

    // Replaced option requests cancel their work; GPG remains explicitly triggered.
    com.monicapass.kmp.ui.desktop.RegisterDesktopCommand(com.monicapass.kmp.ui.desktop.DesktopCommand.GENERATE,
        !busy && !savingDraft && draft == null && !showHistory && !showHistoryFilter) { regenerateAnimation = true; regenerate(true) }
    com.monicapass.kmp.ui.desktop.RegisterDesktopCommand(com.monicapass.kmp.ui.desktop.DesktopCommand.HISTORY,
        !busy && !savingDraft && draft == null) { showHistory = true }
    LaunchedEffect(options) {
        delay(100)
        if (options != state.generatorPreferences) state.updateGeneratorPreferences(options)
        regenerate()
    }
    val result = results[form.mode].orEmpty()
    val compact by remember(listState, form.mode, result) {
        derivedStateOf {
            if (result.isEmpty()) 0f else if (listState.firstVisibleItemIndex > 0) 1f else {
                val selectorHeight = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 0 }?.size?.coerceAtLeast(1) ?: 1
                (listState.firstVisibleItemScrollOffset.toFloat() / selectorHeight).coerceIn(0f, 1f)
            }
        }
    }
    fun copyResult(value: String) {
        val mode = form.mode.name
        scope.launch { state.copyGeneratedValue(mode, value) { clipboard.copySensitive(it) } }
    }
    val wordList = remember { monicaPassphraseWords.map(String::lowercase).toSet() }
    val colors = MaterialTheme.colorScheme
    Scaffold(modifier = modifier.fillMaxSize(), contentWindowInsets = WindowInsets(0), topBar = {
        if (isDesktopUi) {
            val visibleHistoryCount = state.generatorHistory.count { it.mode !in state.generatorPreferences.historyHiddenModes }
            val historyLabel = stringResource(Res.string.history)
            val historyCountText = if (visibleHistoryCount > 99) "99+" else visibleHistoryCount.toString()
            val historyShape = RoundedCornerShape(12.dp)
            DesktopPageToolbar(
                tag = "generator-toolbar",
                leading = { _, _ ->
                    Text(
                        text = stringResource(Res.string.generator_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = { compact, _ ->
                    DesktopTooltip("$historyLabel · ${DesktopCommand.HISTORY.shortcut}") {
                        if (compact) {
                            BadgedBox(
                                badge = {
                                    if (visibleHistoryCount > 0) {
                                        Badge(
                                            containerColor = colors.secondaryContainer,
                                            contentColor = colors.onSecondaryContainer,
                                        ) {
                                            Text(
                                                text = historyCountText,
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                    }
                                },
                            ) {
                                FilledTonalIconButton(
                                    onClick = { showHistory = true },
                                    modifier = Modifier.size(40.dp).testTag("generator-history"),
                                    shape = historyShape,
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = colors.surfaceContainerHigh,
                                        contentColor = colors.onSurfaceVariant,
                                    ),
                                ) {
                                    Icon(MonicaIcons.Action.history, historyLabel, Modifier.size(20.dp))
                                }
                            }
                        } else {
                            FilledTonalButton(
                                onClick = { showHistory = true },
                                modifier = Modifier
                                    .heightIn(min = 40.dp)
                                    .testTag("generator-history")
                                    .semantics { contentDescription = historyLabel },
                                shape = historyShape,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = colors.surfaceContainerHigh,
                                    contentColor = colors.onSurface,
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            ) {
                                Icon(MonicaIcons.Action.history, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = historyLabel,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (visibleHistoryCount > 0) {
                                    Spacer(Modifier.width(6.dp))
                                    Badge(
                                        containerColor = colors.secondaryContainer,
                                        contentColor = colors.onSecondaryContainer,
                                    ) {
                                        Text(
                                            text = historyCountText,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    com.monicapass.kmp.ui.navigation.StandaloneSettingsMenu(state)
                },
            )
        } else {
            TopAppBar(
                title = { Text(stringResource(Res.string.generator_title)) },
                actions = {
                    IconButton(onClick = { showHistory = true }) { Icon(MonicaIcons.Action.history, stringResource(Res.string.history)) }
                    com.monicapass.kmp.ui.navigation.StandaloneSettingsMenu(state)
                },
                windowInsets = WindowInsets(0),
            )
        }
    }, floatingActionButton = {
        if (!isDesktopUi) {
        val rotation by animateFloatAsState(if (regenerateAnimation) 360f else 0f,
            animationSpec = if (state.reduceAnimations) snap() else tween(500, easing = FastOutSlowInEasing),
            finishedListener = { regenerateAnimation = false })
        FloatingActionButton(onClick = { if (!busy) { regenerateAnimation = true; regenerate(true) } },
            modifier = Modifier.padding(bottom = com.monicapass.kmp.ui.navigation.LocalGeneratorFabBottomPadding.current)) {
            Icon(MonicaIcons.Action.refresh, stringResource(Res.string.regenerate), Modifier.size(24.dp).graphicsLayer { rotationZ = rotation })
        }
        }
    }) { padding ->
        val optionsContent: @Composable () -> Unit = {
            if (isDesktopUi) {
                GeneratorOptions(form, busy, state.reduceAnimations)
            } else {
                ElevatedCard(Modifier.fillMaxWidth(), colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp)) {
                    GeneratorOptions(form, busy, state.reduceAnimations)
                }
            }
        }
        val resultContent: @Composable (Float) -> Unit = { progress ->
            if (form.mode == GeneratorMode.SSH_KEY) {
                if (busy) Surface(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp),
                    shape = if (isDesktopUi) DesktopExpressive.pane else RoundedCornerShape(16.dp),
                    color = colors.surfaceContainerLow,
                ) {
                    Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        com.monicapass.kmp.ui.components.MonicaLoadingIndicator(Modifier.size(28.dp))
                        Text(stringResource(Res.string.ssh_key_generating), style = MaterialTheme.typography.titleSmall)
                    }
                } else sshKey?.let { key -> GeneratorSshResult(key, { value -> scope.launch { clipboard.copySensitive(value) } }, Modifier.padding(bottom = 20.dp)) }
            } else if (form.mode == GeneratorMode.GPG_KEY) {
                if (busy) Surface(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                    shape = if (isDesktopUi) DesktopExpressive.pane else RoundedCornerShape(16.dp),
                    color = colors.surfaceContainerLow,
                ) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
                gpgKey?.let { key -> GeneratorGpgResult(key, onCopy = { value -> scope.launch { clipboard.copySensitive(value) } },
                    onExport = { value -> scope.launch {
                        try { state.exportPasswordContentText("gpg-key.asc", value) }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (failure: Exception) { if (state.isUnlocked) error = failure.message }
                    } },
                    onCreateEntry = { draft = PasswordTemplateCodec.withGpgFields(PasswordEntryDraft(title = key["userId"].orEmpty()), key) },
                    modifier = Modifier.padding(bottom = 20.dp)) }
            } else if (result.isNotEmpty()) {
                GeneratorMigratedResultCard(result = result, compactProgress = progress, wordList = wordList, reduceAnimations = state.reduceAnimations,
                    modifier = Modifier.fillMaxWidth().padding(bottom = if (isDesktopUi) 16.dp else 20.dp - 12.dp * progress), onCopy = ::copyResult,
                    onCreateUsername = { draft = PasswordEntryDraft(username = it) }, onCreatePassword = { draft = PasswordEntryDraft(password = it) })
            }
        }
        val selector: @Composable () -> Unit = {
            Box(Modifier.fillMaxWidth().padding(bottom = if (isDesktopUi) 16.dp else 20.dp)) {
                GeneratorTypeSplitButton(form.mode, menu, { menu = it }, { if (!busy) regenerate(true) },
                    { menu = false; form.mode = it }, reduceAnimations = state.reduceAnimations, generationEnabled = !busy)
            }
        }
        if (isDesktopUi) {
            DesktopGeneratorPanels(Modifier.fillMaxSize().padding(padding), options = {
                val optionsScroll = rememberScrollState()
                Box(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(optionsScroll)
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        optionsContent()
                        Spacer(Modifier.height(24.dp))
                    }
                    DesktopContentScrollbar(optionsScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
            }, result = {
                val resultScroll = rememberScrollState()
                Box(Modifier.fillMaxSize()) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(resultScroll)
                            .padding(horizontal = 28.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Column(
                            Modifier.widthIn(max = 720.dp).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                GeneratorTypeSplitButton(
                                    form.mode, menu, { menu = it }, { if (!busy) regenerate(true) },
                                    { menu = false; form.mode = it },
                                    reduceAnimations = state.reduceAnimations, generationEnabled = !busy,
                                )
                            }
                            resultContent(0f)
                            if (form.mode !in setOf(GeneratorMode.SSH_KEY, GeneratorMode.GPG_KEY) && result.isNotEmpty()) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = DesktopExpressive.pane,
                                    color = colors.surfaceContainerLow,
                                ) {
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        FilledTonalButton(
                                            onClick = { draft = PasswordEntryDraft(password = result) },
                                            shapes = ButtonDefaults.shapes(),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        ) {
                                            Icon(MonicaIcons.Action.add, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(stringResource(Res.string.generator_create_password))
                                        }
                                        FilledTonalButton(
                                            onClick = { draft = PasswordEntryDraft(username = result) },
                                            shapes = ButtonDefaults.shapes(),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        ) {
                                            Icon(MonicaIcons.Field.account, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(stringResource(Res.string.generator_create_username))
                                        }
                                    }
                                }
                            }
                            if (error != null) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                    shape = RoundedCornerShape(16.dp),
                                    color = colors.errorContainer,
                                    contentColor = colors.onErrorContainer,
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(MonicaIcons.Settings.info, null, Modifier.size(18.dp))
                                        Text(error.orEmpty(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                            if (!busy && result.isEmpty() && (form.mode != GeneratorMode.SSH_KEY || sshKey == null) && (form.mode != GeneratorMode.GPG_KEY || gpgKey == null)) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                    shape = DesktopExpressive.identity,
                                    color = colors.surfaceContainerLow,
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 36.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(14.dp),
                                    ) {
                                        Surface(
                                            modifier = Modifier.size(64.dp),
                                            shape = MaterialShapes.Cookie9Sided.toShape(),
                                            color = colors.primaryContainer,
                                            contentColor = colors.onPrimaryContainer,
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(form.mode.icon, null, Modifier.size(28.dp))
                                            }
                                        }
                                        Text(
                                            text = stringResource(Res.string.desktop_generator_result_hint),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = colors.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.widthIn(max = 420.dp),
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(24.dp))
                        }
                    }
                    DesktopContentScrollbar(resultScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
            })
        } else {
                LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp), state = listState, contentPadding = PaddingValues(bottom = 96.dp)) {
                    item("selector") { selector() }
                    if (form.mode in setOf(GeneratorMode.SSH_KEY, GeneratorMode.GPG_KEY)) item("key-result") { resultContent(0f) }
                    else if (result.isNotEmpty()) stickyHeader { resultContent(compact) }
                    if (error != null) item("error") { Text(error.orEmpty(), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 12.dp)) }
                    item("options") { optionsContent() }
                }
        }
    }
    if (showHistory) GeneratorHistorySheet(state, { showHistory = false }, { showHistoryFilter = true })
    if (showHistoryFilter) GeneratorHistoryFilter(state) { showHistoryFilter = false; showHistory = true }
    draft?.let { initial ->
        Dialog(onDismissRequest = { if (!savingDraft) draft = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize().then(rememberCurrentPageMotion("generated-editor", !state.reduceAnimations))) {
                PasswordEditorPane(entry = null, initialDraft = initial, saveBusy = savingDraft,
                    onBack = { if (!savingDraft) draft = null }, onSave = { value ->
                        if (!savingDraft) { savingDraft = true; scope.launch {
                            try { if (state.saveGeneratedPasswordDraft(value)) draft = null else saveError = state.operationError }
                            finally { savingDraft = false }
                        } }
                    }, onGeneratePassword = state::generatePassword, appDiscoveryAvailable = state.appDiscoveryAvailable,
                    faviconDiscoveryAvailable = state.faviconDiscoveryAvailable, onDiscoverApps = state::discoverApps, onDiscoverFavicon = state::discoverFavicon,
                    customization = state.uiCustomizationPreferences, relatedEntries = state.entries.filterNot { it.isDeleted },
                    availableNotes = state.secureItems.filter { !it.isDeleted && it.itemType == VaultSecureItemType.NOTE }, categories = state.categoryRecords,
                    createId = state::createItemId, onPrepareAttachment = state::preparePasswordAttachmentDraft,
                    onLoadAttachmentPreview = state::loadPasswordDraftAttachmentBytes, onDiscardAttachmentDrafts = state::discardPasswordAttachmentDrafts,
                    reduceAnimations = state.reduceAnimations, commonAccountTemplates = state.commonAccountTemplates, commonBillingAddress = state.commonBillingAddress)
            }
            saveError?.let { message -> AlertDialog(onDismissRequest = { saveError = null }, shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog, title = { Text(stringResource(Res.string.save_failed)) }, text = { Text(message) }, confirmButton = { TextButton(onClick = { saveError = null }) { Text(stringResource(Res.string.ok)) } }) }
        }
    }
}
