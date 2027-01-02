package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.MigrationPage
import com.monicapass.kmp.domain.parseMigrationPage
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.ui.password.AndroidTokenArchive
import com.monicapass.kmp.ui.password.TokenReview
import com.monicapass.kmp.ui.password.TokenSummary
import com.monicapass.kmp.ui.password.PasswordDetailScope
import com.monicapass.kmp.ui.password.resolvePasswordDetailScope

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.PasswordTags
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.toEntry
import com.monicapass.kmp.domain.localPasswordProjectIdentity
import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.domain.PasswordGeneratorPolicy
import com.monicapass.kmp.domain.PasswordSecurityReport
import com.monicapass.kmp.domain.analyzePasswordSecurity
import com.monicapass.kmp.domain.QrImportPreview
import com.monicapass.kmp.domain.AuthenticatorMigrationPlan
import com.monicapass.kmp.domain.AuthenticatorMigrationFailure
import com.monicapass.kmp.domain.AuthenticatorMigrationException
import com.monicapass.kmp.domain.AuthenticatorMigrationReviewChangedException
import com.monicapass.kmp.domain.AUTHENTICATOR_BACKUP_LIMIT
import com.monicapass.kmp.domain.decodeAuthenticatorBackup
import com.monicapass.kmp.domain.buildAuthenticatorMigrationPlan
import com.monicapass.kmp.domain.parseQrImport
import com.monicapass.kmp.domain.supportsOtpAuthExport
import com.monicapass.kmp.domain.buildOtpAuthUri
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultOtpType
import com.monicapass.kmp.domain.GeneratedHistoryRecord
import com.monicapass.kmp.domain.GeneratorUiPreferences
import com.monicapass.kmp.domain.CustomColorSeeds
import com.monicapass.kmp.domain.PaletteTuning
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.domain.VaultV2UiPreferences
import com.monicapass.kmp.domain.VaultUiPreferences
import com.monicapass.kmp.domain.VaultPasswordOwnership
import com.monicapass.kmp.domain.walletSearchMatches
import com.monicapass.kmp.vault.SecureVaultService
import com.monicapass.kmp.vault.VaultCreateResult
import com.monicapass.kmp.vault.VaultOpenResult
import com.monicapass.kmp.exchange.BitwardenExportReview
import com.monicapass.kmp.exchange.BitwardenJsonCodec
import com.monicapass.kmp.exchange.ExchangeFile
import com.monicapass.kmp.exchange.ExchangeReadLimits
import com.monicapass.kmp.exchange.ExchangeFileGateway
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.exchange.TransferBlocked
import com.monicapass.kmp.exchange.TransferIssue
import com.monicapass.kmp.vault.ImportTarget
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import com.monicapass.kmp.exchange.ExchangeFileType
import com.monicapass.kmp.exchange.ExchangeSaveRequest
import com.monicapass.kmp.exchange.KdbxCredentials
import com.monicapass.kmp.exchange.PasswordCsvCodec
import com.monicapass.kmp.exchange.PasswordCsvRecord
import com.monicapass.kmp.exchange.PortableImportMode
import com.monicapass.kmp.exchange.PortableVaultCodec
import com.monicapass.kmp.exchange.PortableVaultData
import com.monicapass.kmp.exchange.SteamMaFileParser
import com.monicapass.kmp.steam.SteamCommunityService
import com.monicapass.kmp.steam.SteamConfirmation
import com.monicapass.kmp.steam.SteamInventoryOverview
import com.monicapass.kmp.steam.SteamInventoryPage
import com.monicapass.kmp.steam.SteamMarketHistoryPoint
import com.monicapass.kmp.steam.SteamMarketListingsPage
import com.monicapass.kmp.steam.SteamMarketPrice
import com.monicapass.kmp.steam.SteamMarketSellResult
import com.monicapass.kmp.steam.SteamMarketListing
import com.monicapass.kmp.steam.SteamInventoryItem
import com.monicapass.kmp.steam.SteamSession
import com.monicapass.kmp.steam.UnavailableSteamCommunityService
import com.monicapass.kmp.steam.SteamAuthenticationService
import com.monicapass.kmp.steam.SteamAuthenticatedSession
import com.monicapass.kmp.steam.SteamCredentialLoginResult
import com.monicapass.kmp.steam.SteamQrLoginResult
import com.monicapass.kmp.steam.UnavailableSteamAuthenticationService
import com.monicapass.kmp.send.BitwardenLoginResult
import com.monicapass.kmp.platform.UpdateDelivery
import com.monicapass.kmp.platform.isSupportedBoardingPass
import com.monicapass.kmp.platform.UpdateRelease
import com.monicapass.kmp.platform.UnavailableUpdateDelivery
import com.monicapass.kmp.send.BitwardenFileSendDraft
import com.monicapass.kmp.send.BitwardenSendConnection
import com.monicapass.kmp.providers.providerIdentity
import com.monicapass.kmp.providers.NativeItemCatalog
import com.monicapass.kmp.providers.NativeItemSummary
import com.monicapass.kmp.providers.NativeLoginSource
import com.monicapass.kmp.send.BitwardenSendItem
import com.monicapass.kmp.send.BitwardenSendPreferences
import com.monicapass.kmp.send.BitwardenSendService
import com.monicapass.kmp.send.BitwardenTextSendDraft
import com.monicapass.kmp.send.BitwardenTwoFactorChallenge
import com.monicapass.kmp.send.UnavailableBitwardenSendService
import com.monicapass.kmp.exchange.decodeKeePassKdbx
import com.monicapass.kmp.exchange.encodeKeePassKdbx
import com.monicapass.kmp.vault.VaultRestoreResult
import com.monicapass.kmp.sync.OneDriveConnection
import com.monicapass.kmp.sync.RemoteObjectPath
import com.monicapass.kmp.sync.RemoteReadResult
import com.monicapass.kmp.sync.RemoteTransportFactory
import com.monicapass.kmp.sync.RemoteWriteCondition
import com.monicapass.kmp.sync.RemoteWriteResult
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.sync.WebDavConnection
import com.monicapass.kmp.platform.BiometricAuthenticator
import com.monicapass.kmp.platform.SecureSecretStore
import com.monicapass.kmp.platform.UnavailableBiometricAuthenticator
import com.monicapass.kmp.platform.UnavailableSecureSecretStore
import com.monicapass.kmp.platform.ShareInput
import com.monicapass.kmp.platform.QrScanner
import com.monicapass.kmp.platform.UnavailableQrScanner
import com.monicapass.kmp.platform.PhotoCaptureGateway
import com.monicapass.kmp.platform.UnavailablePhotoCaptureGateway
import com.monicapass.kmp.platform.DiscoveredApp
import com.monicapass.kmp.platform.DiscoveredFavicon
import com.monicapass.kmp.platform.PresentationDiscovery
import com.monicapass.kmp.platform.UnavailablePresentationDiscovery
import com.monicapass.kmp.platform.ScheduledBackupController
import com.monicapass.kmp.platform.ScheduledBackupSettings
import com.monicapass.kmp.platform.UnavailableScheduledBackupController
import com.monicapass.kmp.platform.SshKeyGenerator
import com.monicapass.kmp.platform.SshKeyRequest
import com.monicapass.kmp.platform.SshKeyResult
import com.monicapass.kmp.platform.UnavailableSshKeyGenerator
import com.monicapass.kmp.platform.BrowserBridgeCapability
import com.monicapass.kmp.platform.renderQrCodePng
import com.monicapass.kmp.platform.revokeSessionResource
import com.monicapass.kmp.nearby.*
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class VaultAppState(
    private val vault: SecureVaultService,
    private val scope: CoroutineScope,
    private val nowEpochMillis: () -> Long,
    private val fileGateway: ExchangeFileGateway = UnavailableExchangeFileGateway,
    private val remoteTransportFactory: RemoteTransportFactory = UnavailableRemoteTransportFactory,
    private val biometricAuthenticator: BiometricAuthenticator = UnavailableBiometricAuthenticator,
    private val secureSecretStore: SecureSecretStore = UnavailableSecureSecretStore,
    private val qrScanner: QrScanner = UnavailableQrScanner,
    private val photoCaptureGateway: PhotoCaptureGateway = UnavailablePhotoCaptureGateway,
    private val presentationDiscovery: PresentationDiscovery = UnavailablePresentationDiscovery,
    private val scheduledBackupController: ScheduledBackupController = UnavailableScheduledBackupController,
    private val sshKeyGenerator: SshKeyGenerator = UnavailableSshKeyGenerator,
    val browserBridgeCapability: BrowserBridgeCapability = BrowserBridgeCapability(),
    private val steamCommunityService: SteamCommunityService = UnavailableSteamCommunityService,
    private val steamAuthenticationService: SteamAuthenticationService = UnavailableSteamAuthenticationService,
    private val steamAccountSecurityService: com.monicapass.kmp.steam.SteamAccountSecurityService = com.monicapass.kmp.steam.UnavailableSteamAccountSecurityService,
    private val bitwardenSendService: BitwardenSendService = UnavailableBitwardenSendService,
    val sendReceiverFactory: com.monicapass.kmp.send.receiver.SendReceiverFactory = com.monicapass.kmp.send.receiver.UnavailableSendReceiverFactory,
    private val updateDelivery: UpdateDelivery = UnavailableUpdateDelivery,
    initialAppearance: VaultAppearance = VaultAppearance(),
    localKeePassGateway: com.monicapass.kmp.providers.LocalKeePassGateway = com.monicapass.kmp.providers.UnavailableLocalKeePassGateway,
    bitwardenVaultService: com.monicapass.kmp.providers.bitwarden.BitwardenVaultService = com.monicapass.kmp.providers.bitwarden.UnavailableBitwardenVaultService,
    backupPayloadStore: com.monicapass.kmp.providers.backup.BackupPayloadStore = com.monicapass.kmp.providers.backup.UnavailableBackupPayloadStore,
    val navigationPolicy: VaultNavigationPolicy = LocalNavigationPolicy,
    mdbxGateway: com.monicapass.kmp.providers.mdbx.MdbxWorkspaceGateway = com.monicapass.kmp.providers.mdbx.UnavailableMdbxWorkspaceGateway,
    cloudGateway: com.monicapass.kmp.providers.cloud.CloudGateway = com.monicapass.kmp.providers.cloud.UnavailableCloudGateway,
    folderBackupGateway: com.monicapass.kmp.providers.backup.FolderBackupGateway = com.monicapass.kmp.providers.backup.NoFolderBackupGateway,
    private val startupProbeContext: kotlin.coroutines.CoroutineContext = kotlin.coroutines.EmptyCoroutineContext,
    private val clearSensitiveClipboard: () -> Unit = {},
) {
    fun currentEpochMillis(): Long = nowEpochMillis()
    val providers = ProviderWorkspaceState(vault, scope, fileGateway, localKeePassGateway, bitwardenVaultService, onVaultRestored = ::lockAfterRestore,
        backupPayloads = backupPayloadStore, backupClock = nowEpochMillis, onLocalChanged = ::refreshAll, mdbxGateway = mdbxGateway,
        cloudGateway = cloudGateway, folderBackupGateway = folderBackupGateway)
    var isInitialized by mutableStateOf(false)
        private set
    var initializationFailed by mutableStateOf(false)
        private set
    var vaultExists by mutableStateOf(false)
        private set
    val desktopWorkspace = DesktopWorkspaceState()
    val desktopSecurityTool = DesktopToolState()
    var isUnlocked by mutableStateOf(false)
        private set
    var isBusy by mutableStateOf(false)
        private set
    var autoLockSeconds by mutableStateOf(300)
        private set
    var walletStackLoopEnabled by mutableStateOf(false)
        private set
    fun updateWalletStackLoopEnabled(enabled: Boolean) { walletStackLoopEnabled = enabled; persistUiPreferences() }
    var oledPureBlackEnabled by mutableStateOf(initialAppearance.oledPureBlackEnabled)
        private set
    var interfaceScalePercent by mutableStateOf(100)
        private set
    var reduceAnimations by mutableStateOf(false)
        private set

    fun updateOledPureBlackEnabled(enabled: Boolean) { oledPureBlackEnabled = enabled; persistUiPreferences() }
    fun updateInterfaceScalePercent(percent: Int) { interfaceScalePercent = percent.coerceIn(80, 120); persistUiPreferences() }
    fun updateReduceAnimations(enabled: Boolean) { reduceAnimations = enabled; persistUiPreferences() }
    var clipboardClearSeconds by mutableStateOf(0)
        private set
    var accessError by mutableStateOf<String?>(null)
        private set
    var operationError by mutableStateOf<String?>(null)
        private set
    var exchangeBusy by mutableStateOf(false)
        private set
    var exchangeMessage by mutableStateOf<String?>(null)
        private set
    var exchangeError by mutableStateOf<String?>(null)
        private set
    var localSteamExchangeIsExport by mutableStateOf(false)
        private set
    internal var importFeedback by mutableStateOf(false)
        private set
    internal var fileReview by mutableStateOf<FileImportReview?>(null)
        private set
    private var fileReviewRequest = 0L

    internal fun cancelFileReview() {
        fileReviewRequest++
        fileReview?.clear()
        fileReview = null
    }

    var biometricAvailable by mutableStateOf(false)
        private set
    var biometricEnabled by mutableStateOf(false)
        private set
    val usesWindowsHello: Boolean get() = biometricAuthenticator.kind == com.monicapass.kmp.platform.BiometricAuthenticationKind.WINDOWS_HELLO
    private val biometricSecretMutex = Mutex()
    private var biometricRequestVersion = 0L
    private var biometricAccessJob: Job? = null
    private var biometricEnableJob: Job? = null
    var pendingShareInput by mutableStateOf<ShareInput?>(null)
        private set
    var qrScanAvailable by mutableStateOf(false)
        private set
    var pendingQrImport by mutableStateOf<QrImportPreview?>(null)
        private set
    var pendingAuthenticatorMigration by mutableStateOf<AuthenticatorMigrationPlan?>(null)
        private set
    var authenticatorMigrationBusy by mutableStateOf(false)
        private set
    var authenticatorMigrationFailure by mutableStateOf<AuthenticatorMigrationFailure?>(null)
        private set
    var authenticatorMigrationSaveFailed by mutableStateOf(false)
        private set
    var authenticatorMigrationReviewChanged by mutableStateOf(false)
        private set
    var authenticatorMigrationImportedCount by mutableStateOf<Int?>(null)
        private set
    var passwordAuthenticatorMigrationCount by mutableStateOf<Int?>(null)
        private set
    private var authenticatorScanRequest = 0L
    var scheduledBackupSettings by mutableStateOf(ScheduledBackupSettings())
        private set
    internal var loginNoteHistory by mutableStateOf<Map<String, List<com.monicapass.kmp.vault.LoginNoteVersion>>>(emptyMap())
        private set
    var entries by mutableStateOf<List<VaultEntry>>(emptyList())
        private set
    var categoryRecords by mutableStateOf<List<VaultCategory>>(emptyList())
        private set
    var secureItems by mutableStateOf<List<VaultSecureItem>>(emptyList())
        private set
    var passkeys by mutableStateOf<List<VaultPasskey>>(emptyList())
        private set
    private var passwordViewGeneration by mutableStateOf(0L)
    internal val passwordDetailGeneration: Long get() = passwordViewGeneration
    private var selectedPasswordId by mutableStateOf<String?>(null)
    var selectedEntryId: String?
        get() = selectedPasswordId
        private set(value) {
            if (selectedPasswordId != value) passwordViewGeneration += 1
            selectedPasswordId = value
        }
    private val destinationSearchQueries = androidx.compose.runtime.mutableStateMapOf<VaultDestination, String>()
    var searchQuery: String
        get() = destinationSearchQueries[currentDestination].orEmpty()
        set(value) { destinationSearchQueries[currentDestination] = value }
    private var passwordEditorOpen by mutableStateOf(false)
    private var activePasswordContentEdit: PasswordContentEditSession? = null
    var isAddDialogOpen: Boolean
        get() = passwordEditorOpen
        set(value) {
            if (passwordEditorOpen != value) passwordViewGeneration += 1
            passwordEditorOpen = value
            if (!value) activePasswordContentEdit = null
        }
    var isSecondaryEditorOpen by mutableStateOf(false)
        private set
    var secondaryEditorItemId by mutableStateOf<String?>(null)
        private set
    var secondaryDetailItemId by mutableStateOf<String?>(null)
        private set
    var passkeyDetailItemId by mutableStateOf<String?>(null)
        private set
    var currentDestination by mutableStateOf(VaultDestination.PASSWORDS)
        private set
    var favoriteOnly by mutableStateOf(false)
    var notesOnly by mutableStateOf(false)
    var authenticatorOnly by mutableStateOf(false)
    var attachmentsOnly by mutableStateOf(false)
    var selectedPasswordSource by mutableStateOf(PasswordSourceFilter.ALL)
    var selectedCategory by mutableStateOf<String?>(null)
    var selectedPasswordSourceKey by mutableStateOf<String?>(null)
    var passwordFolderFilter by mutableStateOf<PasswordFolderFilter?>(null)
    var passwordExtraFilters by mutableStateOf<Set<String>>(emptySet())
    var selectedTags by mutableStateOf<Set<String>>(emptySet())
    var passwordCredentialTypes by mutableStateOf<Set<String>>(emptySet())
    val passwordFilterOptions: PasswordFilterOptions get() = PasswordFilterOptions(
        passwordExtraFilters + buildSet {
            if (favoriteOnly) add(UiCustomizationPreferences.QUICK_FILTER_FAVORITE)
            if (authenticatorOnly) add(UiCustomizationPreferences.QUICK_FILTER_TWO_FA)
            if (notesOnly) add(UiCustomizationPreferences.QUICK_FILTER_NOTES)
            if (attachmentsOnly) add(UiCustomizationPreferences.QUICK_FILTER_ATTACHMENTS)
        }, passwordCredentialTypes)
    fun togglePasswordFilter(id: String) {
        when (id) {
            UiCustomizationPreferences.QUICK_FILTER_FAVORITE -> favoriteOnly = !favoriteOnly
            UiCustomizationPreferences.QUICK_FILTER_TWO_FA -> authenticatorOnly = !authenticatorOnly
            UiCustomizationPreferences.QUICK_FILTER_NOTES -> notesOnly = !notesOnly
            UiCustomizationPreferences.QUICK_FILTER_ATTACHMENTS -> attachmentsOnly = !attachmentsOnly
            else -> if (id in PasswordFilterOptions.QUICK_FILTERS)
                passwordExtraFilters = if (id in passwordExtraFilters) passwordExtraFilters - id else passwordExtraFilters + id
        }
    }
    fun selectPasswordDatabase(key: String?, kind: PasswordSourceFilter = PasswordSourceFilter.ALL) {
        closeNativeRecord()
        selectedPasswordSourceKey = key
        selectedPasswordSource = kind
        selectedCategory = null
        passwordFolderFilter = null
    }
    fun selectPasswordFolder(folder: PasswordFolderFilter?) {
        passwordFolderFilter = folder
        selectedCategory = null
    }
    var themeMode by mutableStateOf(initialAppearance.themeMode)
        private set
    var language by mutableStateOf(VaultLanguage.SYSTEM)
        private set
    var colorScheme by mutableStateOf(initialAppearance.colorScheme)
        private set
    var customColorSeeds by mutableStateOf(initialAppearance.customColorSeeds.normalized())
        private set
    private var paletteAdjustments by mutableStateOf(mapOf(initialAppearance.colorScheme.name to initialAppearance.tuning))

    fun tuningFor(scheme: VaultColorScheme) = paletteAdjustments[scheme.name] ?: PaletteTuning.Default

    val appearance: VaultAppearance
        get() = VaultAppearance(themeMode, colorScheme, customColorSeeds, oledPureBlackEnabled, tuningFor(colorScheme))
    var screenshotProtectionEnabled by mutableStateOf(true)
        private set
    var visibleDestinations by mutableStateOf(navigationPolicy.defaultDestinations)
        private set
    var navigationDestinationOrder by mutableStateOf(navigationPolicy.originalDestinationOrder)
        private set
    var autoHideBottomNavWhenSingleTab by mutableStateOf(false)
        private set
    var settingsDetailVisible by mutableStateOf(false)
        private set
    fun updateSettingsDetailVisibility(visible: Boolean) { settingsDetailVisible = visible }
    val shouldAutoHideBottomNavigation: Boolean
        get() = autoHideBottomNavWhenSingleTab && visibleDestinations.count { it != VaultDestination.SETTINGS } == 1
    var walletStacks by mutableStateOf<List<com.monicapass.kmp.domain.VaultWalletStack>>(emptyList())
        private set
    var noteTileOrder by mutableStateOf<List<String>>(emptyList())
        private set
    var walletItemOrder by mutableStateOf<List<String>>(emptyList())
        private set
    var authenticatorLayoutMode by mutableStateOf("LIST")
        private set
    var totpTimeOffsetSeconds by mutableStateOf(0)
        private set

    var noteGridMode by mutableStateOf(true)
        private set
    var generatorHistory by mutableStateOf<List<GeneratedHistoryRecord>>(emptyList())
        private set
    var generatorPreferences by mutableStateOf(GeneratorUiPreferences())
        private set
    var vaultV2Preferences by mutableStateOf(VaultV2UiPreferences())
        private set
    var uiCustomizationPreferences by mutableStateOf(UiCustomizationPreferences())
        private set

    var steamNetworkBusy by mutableStateOf(false)
        private set
    private var steamNativeReloadRequested by mutableStateOf(false)
    val steamNativeReloading get() = steamNetworkBusy && steamNativeReloadRequested
    var steamNetworkError by mutableStateOf<String?>(null)
        private set
    var steamNetworkMessage by mutableStateOf<String?>(null)
        private set
    var steamNetworkItemId by mutableStateOf<String?>(null)
        private set
    var steamConfirmations by mutableStateOf<List<SteamConfirmation>>(emptyList())
        private set
    var steamInventoryOverview by mutableStateOf<SteamInventoryOverview?>(null)
        private set
    var steamInventoryPage by mutableStateOf<SteamInventoryPage?>(null)
        private set
    var steamMarketPrice by mutableStateOf<SteamMarketPrice?>(null)
        private set
    var steamMarketHistory by mutableStateOf<List<SteamMarketHistoryPoint>>(emptyList())
        private set
    var steamMarketListings by mutableStateOf<SteamMarketListingsPage?>(null)
        private set
    var steamMarketSellResult by mutableStateOf<SteamMarketSellResult?>(null)
        private set
    var steamPendingLogins by mutableStateOf<List<com.monicapass.kmp.steam.SteamPendingLogin>>(emptyList())
        private set
    var steamAuthorizedDevices by mutableStateOf<List<com.monicapass.kmp.steam.SteamAuthorizedDevice>>(emptyList())
        private set
    private var steamNetworkJob: Job? = null
    var steamOperations by mutableStateOf(com.monicapass.kmp.steam.SteamOperationJournal())
        private set
    var steamReviewReady by mutableStateOf<Set<String>>(emptySet())
        private set
    var steamForeground by mutableStateOf(true)
        private set
    val steamOnlineAvailable get() = steamCommunityService !== UnavailableSteamCommunityService
    fun pendingSteamAction(itemId: String?) = itemId?.let(::steamSession)?.steamId?.let { id ->
        steamOperations.pending.firstOrNull { it.steamId == id }
    }
    fun updateSteamForeground(foreground: Boolean) {
        if (steamForeground == foreground) return
        steamForeground = foreground
        if (!foreground) {
            if (steamNativeSource != null) clearSteamNativeSource()
            providers.mdbx.finishSteam()
            clearSteamNetworkResults(); cancelSteamAuthentication(); steamEnrollmentUnsaved = null
        }
    }
    private var steamNetworkRequestToken = 0L
    val steamAuthenticationAvailable: Boolean
        get() = steamAuthenticationService !== UnavailableSteamAuthenticationService
    var steamAuthBusy by mutableStateOf(false)
        private set
    var steamAuthError by mutableStateOf<String?>(null)
        private set
    var steamAuthMessage by mutableStateOf<String?>(null)
        private set
    var steamAuthIssue by mutableStateOf<SteamAuthenticationIssue?>(null)
        private set
    var steamAuthTargetItemId by mutableStateOf<String?>(null)
        private set
    var steamCredentialChallenge by mutableStateOf<SteamCredentialLoginResult.ChallengeRequired?>(null)
        private set
    var steamQrChallenge by mutableStateOf<SteamQrLoginResult.ChallengeRequired?>(null)
        private set
    private var steamAuthRequestToken = 0L
    private var steamAuthJob: Job? = null
    private var steamAuthExpectedItem: VaultSecureItem? = null
    private var steamAuthExpectedNative: com.monicapass.kmp.steam.NativeSteamAccount? = null
    private var steamAuthExpectedGeneration: Long = -1L
    private var steamCompletingNativeIdentity = false
    var steamNativeIdentityReview by mutableStateOf<com.monicapass.kmp.steam.NativeSteamIdentityReview?>(null)
        private set
    /** Completion notice only; never a source lease or a grant for another operation. */
    var steamCompletedNativeIdentityId by mutableStateOf<String?>(null)
        private set
    var steamNewAccountSession by mutableStateOf<SteamAuthenticatedSession?>(null)
        private set
    var steamEnrollments by mutableStateOf<List<com.monicapass.kmp.steam.SteamEnrollment>>(emptyList())
        private set
    var steamEnrollmentUnsaved by mutableStateOf<com.monicapass.kmp.steam.SteamEnrollmentUnsaved?>(null)
        private set
    val bitwardenSendAvailable: Boolean
        get() = bitwardenSendService !== UnavailableBitwardenSendService
    var bitwardenSendPreferences by mutableStateOf(BitwardenSendPreferences())
        private set
    val bitwardenSendConnection: BitwardenSendConnection?
        get() = bitwardenSendPreferences.connection?.takeIf(BitwardenSendConnection::isConfigured)
    val bitwardenSends: List<BitwardenSendItem>
        get() = bitwardenSendPreferences.cachedItems
    val bitwardenSendWriteFrozen get() = bitwardenSendPreferences.pendingOperation != null
    var bitwardenSendReviewReady by mutableStateOf(false)
        private set
    var bitwardenSendBusy by mutableStateOf(false)
        private set
    var bitwardenSendError by mutableStateOf<String?>(null)
        private set
    var bitwardenSendMessage by mutableStateOf<String?>(null)
        private set
    var bitwardenSendLoginChallenge by mutableStateOf<BitwardenTwoFactorChallenge?>(null)
        private set
    var bitwardenSendCaptchaMessage by mutableStateOf<String?>(null)
        private set
    var bitwardenSendCaptchaSiteKey by mutableStateOf<String?>(null)
        private set
    private var bitwardenSendRequestToken = 0L
    private var bitwardenSendJob: Job? = null
    enum class UpdateCheckStatus { IDLE, CHECKING, AVAILABLE, UP_TO_DATE, CHANNEL_UNAVAILABLE, PLATFORM_UNAVAILABLE, FAILED }
    var updateCheckStatus by mutableStateOf(UpdateCheckStatus.IDLE)
        private set
    var updateRelease by mutableStateOf<UpdateRelease?>(null)
        private set
    var updateCheckError by mutableStateOf<String?>(null)
        private set
    val updateDeliveryAvailable: Boolean
        get() = updateDelivery.isAvailable
    val navigationDestinationOptions: List<VaultDestination>
        get() = navigationPolicy.destinationOptions

    val selectedEntry: VaultEntry?
        get() = entries.firstOrNull { it.id == selectedEntryId }

    private var visibleEntriesState by mutableStateOf(deriveVisibleEntries())
    val visibleEntries: List<VaultEntry> get() = visibleEntriesState.value

    private fun deriveVisibleEntries(): androidx.compose.runtime.State<List<VaultEntry>> {
        // Keep only the default list for this session. Searches must include rows hidden by deduplication.
        val defaultList = derivedStateOf { visiblePasswords("") }
        return derivedStateOf {
            val query = searchQuery
            if (query.isBlank()) defaultList.value else visiblePasswords(query)
        }
    }

    private fun visiblePasswords(query: String): List<VaultEntry> {
        if (selectedPasswordSourceKey != null && selectedPasswordSourceKey != "local") return emptyList()
        val folder = passwordFolderFilter
        if (folder != null && folder.sourceKey != "local") return emptyList()
        val options = passwordFilterOptions
        val matching = passwordCandidates(folder, options)
        return filterVaultEntries(
            entries = matching, query = query, category = selectedCategory,
            sourceFilter = selectedPasswordSource,
            smartDeduplicationEnabled = uiCustomizationPreferences.smartDeduplicationEnabled,
            applyAllViewDeduplication = selectedTags.isEmpty() && options.quick.isEmpty() && passwordCredentialTypes.isEmpty() && folder == null,
        )
    }

    private fun passwordCandidates(folder: PasswordFolderFilter?, options: PasswordFilterOptions): List<VaultEntry> {
        val tags = selectedTags
        val checkFacts = options.quick.isNotEmpty() || options.types.isNotEmpty()
        // The common search path already excludes archived/deleted rows in filterVaultEntries.
        if (folder == null && tags.isEmpty() && !checkFacts) return entries

        val unstacked = if (UiCustomizationPreferences.QUICK_FILTER_UNSTACKED in options.quick) {
            val live = entries.filter { !it.isDeleted && !it.isArchived }
            val preferences = uiCustomizationPreferences
            val projects = live.distinctBy { it.localPasswordProjectIdentity() }
                .groupBy { passwordGroupKey(it, preferences.passwordGroupMode, preferences.passwordWebsiteStackMatchMode) }
                .values.mapNotNullTo(hashSetOf()) { it.singleOrNull()?.localPasswordProjectIdentity() }
            live.filter { it.localPasswordProjectIdentity() in projects }.mapTo(hashSetOf()) { it.id }
        } else emptySet()
        val boundPasskeys = if (UiCustomizationPreferences.QUICK_FILTER_PASSKEY in options.quick) {
            passkeys.mapNotNullTo(hashSetOf()) { it.boundPasswordId }
        } else emptySet()
        val boundAuthenticators = if (UiCustomizationPreferences.QUICK_FILTER_TWO_FA in options.quick) {
            secureItems.mapNotNullTo(hashSetOf()) { it.activeAuthenticatorPasswordId() }
        } else emptySet()
        val folderIds = folder?.let { selected ->
            categoryRecords.filter { it.id == selected.id || it.name.startsWith(selected.name + "/") }
                .mapTo(hashSetOf()) { it.id }
        }.orEmpty()
        return entries.filter { entry ->
            !entry.isDeleted && !entry.isArchived &&
                (folder == null || entry.resolveOwnership() is VaultPasswordOwnership.MonicaLocal &&
                    (entry.categoryId in folderIds || entry.categoryId == null &&
                        (entry.category == folder.name || entry.category.startsWith(folder.name + "/")))) &&
                (tags.isEmpty() || PasswordTags.read(entry.customFields).containsAll(tags)) &&
                (!checkFacts || options.matches(entry.filterFacts(boundPasskeys, unstacked, boundAuthenticators)))
        }
    }

    val categories: List<String>
        get() = (categoryRecords.map(VaultCategory::name) + entries.map(VaultEntry::category))
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()

    fun visibleSecureItems(vararg types: VaultSecureItemType): List<VaultSecureItem> {
        val allowedTypes = types.toSet()
        return filterSecureItems(secureItems, searchQuery)
            .filter { allowedTypes.isEmpty() || it.itemType in allowedTypes }
    }

    val visiblePasskeys: List<VaultPasskey>
        get() = filterPasskeys(passkeys, searchQuery)

    val passwordSecurityReport: PasswordSecurityReport
        get() = analyzePasswordSecurity(entries, nowEpochMillis())

    private var startupVersion = 0L
    private var backupSettingsVersion = 0L
    private enum class StartupProbe {
        AUTHENTICATOR, ENROLLMENT, SCANNER, BACKUP;
        val slot = Mutex()
    }

    /** One worker per optional service, even if a native provider ignores cancellation. */
    private fun <T : Any> probe(service: StartupProbe, current: () -> Boolean, read: suspend () -> T, publish: (T) -> Unit) {
        scope.launch {
            // Keep the slot across Activity/window recreation until the underlying call actually returns.
            if (!service.slot.tryLock()) return@launch
            val result = try {
                kotlinx.coroutines.withTimeoutOrNull(3_000) { withContext(startupProbeContext) { read() } }
            } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { null }
            finally { service.slot.unlock() }
            if (result != null && current()) publish(result)
        }
    }

    fun initialize() {
        val request = ++startupVersion
        isInitialized = false
        initializationFailed = false
        scope.launch {
            try {
                val exists = vault.hasVault()
                val recovery = vault.recoveryMetadata()
                if (request != startupVersion) return@launch
                vaultExists = exists
                recoveryQuestions = recovery.questions
                hasRecoveryKey = recovery.hasKey
                isInitialized = true
                val generation = uiGeneration
                val biometric = biometricRequestVersion
                val backup = backupSettingsVersion
                fun current() = request == startupVersion && generation == uiGeneration
                probe(StartupProbe.AUTHENTICATOR, ::current, { biometricAuthenticator.checkAvailability() }) { biometricAvailable = it }
                probe(StartupProbe.ENROLLMENT, { current() && biometric == biometricRequestVersion }, { secureSecretStore.contains(BIOMETRIC_MASTER_ALIAS) }) { biometricEnabled = it }
                probe(StartupProbe.SCANNER, ::current, { qrScanner.isAvailable }) { qrScanAvailable = it }
                probe(StartupProbe.BACKUP, { current() && backup == backupSettingsVersion }, { scheduledBackupController.load() }) { scheduledBackupSettings = it }
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Throwable) {
                if (request != startupVersion) return@launch
                accessError = failure.message ?: "无法读取保险库"
                initializationFailed = true
            } finally {
                if (request == startupVersion) isInitialized = true
            }
        }
    }

    var recoveryQuestions by mutableStateOf<com.monicapass.kmp.domain.VaultRecoveryQuestions?>(null)
        private set
    var hasRecoveryKey by mutableStateOf(false)
        private set
    internal fun generateRecoveryKey() = try { vault.generateRecoveryKey() }
        catch (_: com.monicapass.kmp.vault.VaultLockedException) { null }

    internal suspend fun activateRecoveryKey(
        pending: SecureVaultService.PendingRecoveryKey,
        confirmation: String,
        password: String,
    ): org.jetbrains.compose.resources.StringResource? {
        val generation = uiGeneration
        if (!isUnlocked) return Res.string.save_failed
        if (!pending.matches(confirmation)) return Res.string.local_recovery_key_invalid
        val saved = try { vault.activateRecoveryKey(pending, confirmation, password) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { return Res.string.save_failed }
        if (generation != uiGeneration || !isUnlocked) return Res.string.save_failed
        if (!saved) return Res.string.password_incorrect
        recoveryQuestions = null
        hasRecoveryKey = true
        return null
    }

    suspend fun saveRecoveryQuestions(questions: com.monicapass.kmp.domain.VaultRecoveryQuestions, firstAnswer: String, secondAnswer: String): Boolean = runConfirmedSessionOperation {
        val generation = uiGeneration
        vault.setRecoveryQuestions(questions, firstAnswer, secondAnswer)
        if (generation == uiGeneration && isUnlocked) {
            recoveryQuestions = questions
            hasRecoveryKey = false
        }
    }
    suspend fun verifyRecoveryAnswers(firstAnswer: String, secondAnswer: String?): Boolean {
        val generation = uiGeneration
        return try { vault.verifyRecoveryAnswers(firstAnswer, secondAnswer) && generation == uiGeneration }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { if (generation == uiGeneration) accessError = failure.message; false }
    }
    suspend fun resetPasswordWithRecovery(firstAnswer: String, secondAnswer: String?, newPassword: String, confirmation: String): Boolean {
        if (isUnlocked || isBusy || newPassword != confirmation) return false
        val generation = uiGeneration
        isBusy = true
        return try {
            val success = vault.recoverMasterPassword(firstAnswer, secondAnswer, newPassword)
            if (success && generation == uiGeneration) {
                revokeBiometricRequests()
                deleteBiometricSecret()
                biometricEnabled = false
                accessError = null
            }
            success && generation == uiGeneration
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { if (generation == uiGeneration) accessError = failure.message; false }
        finally { if (generation == uiGeneration) isBusy = false }
    }

    var quickSetupCompleted by mutableStateOf(false)
        private set
    var isQuickSetupVisible by mutableStateOf(false)
        private set

    fun openQuickSetup() { if (isUnlocked) isQuickSetupVisible = true }
    fun completeQuickSetup() { launchInSession { finishQuickSetup() } }
    suspend fun finishQuickSetup(): Boolean = runConfirmedSessionOperation {
        val generation = uiGeneration
        vault.saveUiPreferences(buildUiPreferences().copy(quickSetupCompleted = true))
        if (generation != uiGeneration || !isUnlocked) throw com.monicapass.kmp.vault.VaultLockedException()
        quickSetupCompleted = true
        isQuickSetupVisible = false
    }
    fun updateQuickSetupNavigation(order: List<VaultDestination>, visible: List<VaultDestination>) {
        launchInSession { applyQuickSetupNavigation(order, visible) }
    }
    suspend fun applyQuickSetupNavigation(order: List<VaultDestination>, visible: List<VaultDestination>): Boolean =
        applyNavigationSettings(order, visible, false)

    suspend fun applyNavigationSettings(order: List<VaultDestination>, visible: List<VaultDestination>, autoHide: Boolean = autoHideBottomNavWhenSingleTab,
        keepCurrentDestination: Boolean = false): Boolean = runConfirmedSessionOperation {
        val generation = uiGeneration
        val normalizedOrder = navigationPolicy.normalizeDestinationOrder(order)
        val shown = visible.toSet()
        require(normalizedOrder.any { it in shown }) { "At least one tab must remain visible" }
        val next = navigationPolicy.normalizeDestinations(normalizedOrder.filter { it in shown })
        vault.saveUiPreferences(buildUiPreferences().copy(destinationOrder = next.map(VaultDestination::name),
            navigationDestinationOrder = normalizedOrder.map(VaultDestination::name), autoHideBottomNavWhenSingleTab = autoHide))
        if (generation != uiGeneration || !isUnlocked) throw com.monicapass.kmp.vault.VaultLockedException()
        navigationDestinationOrder = normalizedOrder
        visibleDestinations = next
        autoHideBottomNavWhenSingleTab = autoHide
        if (!keepCurrentDestination && currentDestination !in visibleDestinations) currentDestination = visibleDestinations.first()
    }

    private suspend fun runConfirmedSessionOperation(block: suspend () -> Unit): Boolean {
        if (!isUnlocked) return false
        val generation = uiGeneration
        operationError = null
        return try {
            block()
            generation == uiGeneration && isUnlocked
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            if (generation == uiGeneration && isUnlocked) operationError = failure.message
            false
        }
    }

    fun createVault(masterPassword: String, confirmation: String) {
        if (masterPassword != confirmation) {
            accessError = "两次输入的主密码不一致"
            return
        }
        launchAccessOperation {
            when (val result = vault.create(masterPassword)) {
                VaultCreateResult.Success -> {
                    vaultExists = true
                    vault.saveUiPreferences(vault.getUiPreferences().copy(generator = com.monicapass.kmp.domain.originalGeneratorDefaults(),
                        destinationOrder = navigationPolicy.originalDefaultDestinations.map(VaultDestination::name),
                        navigationDestinationOrder = navigationPolicy.originalDestinationOrder.map(VaultDestination::name)))
                    loadUnlockedEntries()
                }
                VaultCreateResult.AlreadyExists -> {
                    vaultExists = true
                    accessError = "保险库已经存在，请使用主密码解锁"
                }
                is VaultCreateResult.InvalidPassword -> {
                    accessError = "主密码至少需要 ${result.minimumLength} 个字符"
                }
                is VaultCreateResult.StorageFailure -> accessError = result.message
            }
        }
    }

    fun unlock(masterPassword: String) {
        launchAccessOperation {
            when (val result = vault.unlock(masterPassword)) {
                VaultOpenResult.Success -> loadUnlockedEntries()
                VaultOpenResult.Missing -> {
                    vaultExists = false
                    accessError = "保险库文件不存在"
                }
                VaultOpenResult.InvalidCredentials -> accessError = "主密码错误"
                is VaultOpenResult.Corrupted -> accessError = "保险库已损坏：${result.message}"
                is VaultOpenResult.StorageFailure -> accessError = result.message
            }
        }
    }

    fun changeMasterPassword(oldPassword: String, newPassword: String, confirmation: String) {
        launchInSession { changeMasterPasswordConfirmed(oldPassword, newPassword, confirmation) }
    }
    suspend fun changeMasterPasswordConfirmed(oldPassword: String, newPassword: String, confirmation: String): Boolean = runConfirmedSessionOperation {
        require(newPassword == confirmation) { "Passwords do not match" }
        vault.changeMasterPassword(oldPassword, newPassword)
        revokeBiometricRequests()
        biometricEnabled = false
        deleteBiometricSecret()
    }

    fun unlockWithBiometric() {
        if (!biometricAvailable || !biometricEnabled || isBusy || isUnlocked) return
        val generation = uiGeneration
        val request = ++biometricRequestVersion
        val vaultGeneration = vault.sessionGeneration
        launchAccessOperation {
            biometricAccessJob = currentCoroutineContext()[Job]
            try {
                ensureBiometricRequest(generation, request)
                val accepted = biometricAuthenticator.authenticate("验证身份以解锁 Monica 保险库")
                ensureBiometricRequest(generation, request)
                if (!accepted) {
                    accessError = if (usesWindowsHello) "Windows Hello 验证未通过，请使用主密码" else "生物识别验证未通过"
                    return@launchAccessOperation
                }
                val result = biometricSecretMutex.withLock {
                    ensureBiometricRequest(generation, request)
                    secureSecretStore.withSecret(BIOMETRIC_MASTER_ALIAS) { passwordBytes ->
                        currentCoroutineContext().ensureActive()
                        if (passwordBytes == null) null
                        else vault.unlock(passwordBytes.decodeToString(), expectedSessionGeneration = vaultGeneration)
                    }.also { ensureBiometricRequest(generation, request) }
                }
                when (result) {
                    VaultOpenResult.Success -> { ensureBiometricRequest(generation, request); loadUnlockedEntries() }
                    null -> {
                        biometricEnabled = false
                        accessError = "生物识别凭据不存在，请使用主密码"
                    }
                    VaultOpenResult.InvalidCredentials -> {
                        deleteBiometricSecret()
                        ensureBiometricRequest(generation, request)
                        biometricEnabled = false
                        accessError = "生物识别凭据已失效，请使用主密码"
                    }
                    else -> accessError = "无法读取保险库，请使用主密码重试"
                }
            } finally {
                if (biometricAccessJob === currentCoroutineContext()[Job]) biometricAccessJob = null
            }
        }
    }

    fun enableBiometric(masterPassword: String) {
        if (!biometricAvailable) {
            exchangeError = "当前设备不支持生物识别"
            return
        }
        if (biometricEnabled || exchangeBusy || isBusy || !isUnlocked) return
        val generation = uiGeneration
        val request = ++biometricRequestVersion
        val vaultGeneration = vault.sessionGeneration
        launchExchange {
            biometricEnableJob = currentCoroutineContext()[Job]
            try {
                ensureBiometricRequest(generation, request, requireUnlocked = true)
                val passwordAccepted = vault.verifyMasterPassword(masterPassword)
                ensureBiometricRequest(generation, request, requireUnlocked = true)
                require(passwordAccepted) { "主密码错误" }
                val accepted = biometricAuthenticator.authenticate("确认启用 Monica 保险库快捷解锁")
                ensureBiometricRequest(generation, request, requireUnlocked = true)
                require(accepted) { if (usesWindowsHello) "Windows Hello 验证未通过" else "生物识别验证未通过" }
                val passwordBytes = masterPassword.encodeToByteArray()
                try {
                    biometricSecretMutex.withLock {
                        ensureBiometricRequest(generation, request, requireUnlocked = true)
                        var committed = false
                        try {
                            // Install rollback before put dispatches. The same alias lease
                            // prevents this old cleanup from deleting a later enablement.
                            withContext(NonCancellable) {
                                if (generation != uiGeneration || request != biometricRequestVersion ||
                                    !vault.isUnlocked || vaultGeneration != vault.sessionGeneration) throw CancellationException()
                                secureSecretStore.put(BIOMETRIC_MASTER_ALIAS, passwordBytes)
                            }
                            ensureBiometricRequest(generation, request, requireUnlocked = true)
                            if (vaultGeneration != vault.sessionGeneration) throw CancellationException()
                            biometricEnabled = true
                            committed = true
                        } finally {
                            if (!committed) withContext(NonCancellable) { secureSecretStore.delete(BIOMETRIC_MASTER_ALIAS) }
                        }
                    }
                } finally { passwordBytes.fill(0) }
                if (usesWindowsHello) "Windows Hello 解锁已启用" else "生物识别解锁已启用"
            } finally {
                if (biometricEnableJob === currentCoroutineContext()[Job]) biometricEnableJob = null
            }
        }
    }

    fun disableBiometric() {
        biometricRequestVersion++
        biometricEnableJob?.cancel()
        biometricAccessJob?.let { job ->
            job.cancel()
            if (accessJob === job) { accessJob = null; isBusy = false }
        }
        biometricEnabled = false
        val generation = uiGeneration
        // Start the ordered removal even if a pending enablement is being cancelled.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                deleteBiometricSecret()
                if (generation == uiGeneration) exchangeMessage = if (usesWindowsHello) "Windows Hello 解锁已关闭" else "生物识别解锁已关闭"
            } catch (failure: Exception) {
                if (generation == uiGeneration) exchangeError = "无法移除快捷解锁凭据，请重试"
            }
        }
    }

    private suspend fun ensureBiometricRequest(generation: Long, request: Long, requireUnlocked: Boolean = false) {
        currentCoroutineContext().ensureActive()
        if (generation != uiGeneration || request != biometricRequestVersion ||
            requireUnlocked && (!isUnlocked || !vault.isUnlocked)) throw CancellationException("Biometric request is no longer current")
    }

    private suspend fun deleteBiometricSecret() = withContext(NonCancellable) {
        biometricSecretMutex.withLock { secureSecretStore.delete(BIOMETRIC_MASTER_ALIAS) }
    }

    private fun revokeBiometricRequests() {
        biometricRequestVersion++
        biometricAccessJob?.cancel()
        biometricEnableJob?.cancel()
    }

    fun receiveShareInput(input: ShareInput) {
        if (pendingShareInput !== input) releaseDesktopDrop()
        pendingShareInput = input
    }

    fun dismissShareInput() {
        releaseDesktopDrop()
        pendingShareInput = null
    }

    private var ownedDesktopDrop: ShareInput? = null
    private fun releaseDesktopDrop() { ownedDesktopDrop?.bytes?.fill(0); ownedDesktopDrop = null }
    val canReceiveDesktopDrop: Boolean get() = isUnlocked && !isBusy && !exchangeBusy && !editorSaveBusy &&
        !isAddDialogOpen && !isSecondaryEditorOpen && pendingShareInput == null && fileReview == null &&
        csvReview == null && bitwardenReview == null
    fun receiveDesktopDrop(fileName: String, read: suspend () -> ByteArray): Boolean {
        if (!canReceiveDesktopDrop || !fileName.endsWith(".csv", true) && !fileName.endsWith(".json", true)) return false
        val generation = uiGeneration
        launchExchange {
            val bytes = read()
            if (generation != uiGeneration || !isUnlocked || isAddDialogOpen || isSecondaryEditorOpen || pendingShareInput != null) {
                bytes.fill(0)
            } else {
                val input = ShareInput(if (fileName.endsWith(".csv", true)) "text/csv" else "application/json", fileName = fileName, bytes = bytes)
                receiveShareInput(input)
                ownedDesktopDrop = input
            }
            null
        }
        return true
    }

    fun chooseAuthenticatorBackup(categoryId: String? = null) {
        if (!isUnlocked || authenticatorMigrationBusy || pendingAuthenticatorMigration != null) return
        val request = ++authenticatorScanRequest
        val generation = uiGeneration
        fun current() = generation == uiGeneration && isUnlocked && request == authenticatorScanRequest &&
            !authenticatorMigrationBusy && pendingAuthenticatorMigration == null
        launchInSession {
            try {
                val type = ExchangeFileType("Aegis / 2FAS", listOf("json", "2fas"), listOf("*/*"))
                val file = fileGateway.openBounded(listOf(type), AUTHENTICATOR_BACKUP_LIMIT) ?: return@launchInSession
                val items = try {
                    if (!current()) return@launchInSession
                    val now = nowEpochMillis()
                    withContext(startupProbeContext) { decodeAuthenticatorBackup(file.bytes, vault::createEntryId, now) }
                } finally {
                    file.bytes.fill(0)
                }
                if (current()) previewAuthenticatorMigration(items, categoryId, false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (current()) authenticatorMigrationFailure = AuthenticatorMigrationFailure.BACKUP
            }
        }
    }

    fun scanQrCode(categoryId: String? = null) {
        if (!isUnlocked || authenticatorMigrationBusy) return
        val request = ++authenticatorScanRequest
        val generation = uiGeneration
        launchInSession {
            persistOperation {
                require(qrScanner.isAvailable) { "当前设备没有可用相机" }
                val payload = qrScanner.scan() ?: return@persistOperation
                if (generation == uiGeneration && isUnlocked && request == authenticatorScanRequest) previewQrPayload(payload, categoryId)
            }
        }
    }

    fun scanAuthenticatorForEditor(categoryId: String? = null, onResult: (VaultSecureItem) -> Unit) {
        if (!isUnlocked || authenticatorMigrationBusy) return
        val request = ++authenticatorScanRequest
        val generation = uiGeneration
        launchInSession {
            persistOperation {
                require(qrScanner.isAvailable) { "当前设备没有可用相机" }
                val payload = qrScanner.scan() ?: return@persistOperation
                if (generation == uiGeneration && isUnlocked && request == authenticatorScanRequest) previewAuthenticatorForEditor(payload, categoryId, onResult)
            }
        }
    }

    /** The password OTP field fills only its draft, including the first entry of a migration QR. */
    fun scanPasswordAuthenticatorForEditor(onResult: (VaultSecureItem) -> Unit) {
        if (!isUnlocked || !isAddDialogOpen || editorSaveBusy || authenticatorMigrationBusy) return
        val request = ++authenticatorScanRequest
        val generation = uiGeneration
        passwordAuthenticatorMigrationCount = null
        operationError = null
        fun isCurrentRequest() = generation == uiGeneration && isUnlocked && isAddDialogOpen && !editorSaveBusy &&
            currentDestination == VaultDestination.PASSWORDS && request == authenticatorScanRequest
        launchInSession {
            try {
                require(qrScanner.isAvailable) { "当前设备没有可用相机" }
                val payload = qrScanner.scan() ?: return@launchInSession
                if (!isCurrentRequest()) return@launchInSession
                when (val preview = parseQrImport(payload, vault::createEntryId, nowEpochMillis())) {
                    is QrImportPreview.Authenticator -> onResult(preview.item)
                    is QrImportPreview.AuthenticatorBatch -> {
                        onResult(preview.items.first())
                        passwordAuthenticatorMigrationCount = preview.items.size
                    }
                    else -> error("二维码不是受支持的验证器")
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: AuthenticatorMigrationException) {
                if (isCurrentRequest()) authenticatorMigrationFailure = failure.reason
            } catch (failure: Exception) {
                if (isCurrentRequest()) operationError = failure.message ?: "无法解析二维码内容"
            }
        }
    }

    fun cancelPasswordAuthenticatorScan() {
        authenticatorScanRequest++
        passwordAuthenticatorMigrationCount = null
    }

    fun previewQrPayload(payload: String, categoryId: String? = null) {
        if (!isUnlocked || authenticatorMigrationBusy) return
        authenticatorScanRequest++
        runCatching {
            parseQrImport(payload, vault::createEntryId, nowEpochMillis())
        }.onSuccess { preview ->
            if (preview is QrImportPreview.AuthenticatorBatch) previewAuthenticatorMigration(preview.items, categoryId, false)
            else pendingQrImport = preview
            operationError = null
        }.onFailure { failure ->
            if (failure is AuthenticatorMigrationException) authenticatorMigrationFailure = failure.reason
            else operationError = failure.message ?: "无法解析二维码内容"
        }
    }

    fun previewAuthenticatorForEditor(payload: String, categoryId: String?, onSingle: (VaultSecureItem) -> Unit): Boolean {
        if (!isUnlocked || authenticatorMigrationBusy) return false
        authenticatorScanRequest++
        return try {
            when (val preview = parseQrImport(payload, vault::createEntryId, nowEpochMillis())) {
                is QrImportPreview.Authenticator -> onSingle(preview.item)
                is QrImportPreview.AuthenticatorBatch -> previewAuthenticatorMigration(preview.items, categoryId, true)
                else -> error("二维码不是受支持的验证器")
            }
            true
        } catch (failure: AuthenticatorMigrationException) {
            authenticatorMigrationFailure = failure.reason
            false
        } catch (_: Exception) {
            authenticatorMigrationFailure = AuthenticatorMigrationFailure.MALFORMED
            false
        }
    }

    private fun previewAuthenticatorMigration(items: List<VaultSecureItem>, categoryId: String?, fromEditor: Boolean) {
        val firstSortOrder = (secureItems.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val candidates = items.mapIndexed { index, item -> item.copy(categoryId = categoryId, sortOrder = firstSortOrder + index) }
        pendingQrImport = null
        pendingAuthenticatorMigration = buildAuthenticatorMigrationPlan(candidates, secureItems, vault.sessionGeneration, fromEditor)
        authenticatorMigrationSaveFailed = false
        authenticatorMigrationReviewChanged = false
    }

    fun dismissAuthenticatorMigration() {
        if (!authenticatorMigrationBusy) {
            authenticatorScanRequest++
            pendingAuthenticatorMigration = null
            authenticatorMigrationSaveFailed = false
            authenticatorMigrationReviewChanged = false
        }
    }

    fun dismissAuthenticatorMigrationMessage() {
        authenticatorMigrationFailure = null
        authenticatorMigrationImportedCount = null
        passwordAuthenticatorMigrationCount = null
    }

    fun confirmAuthenticatorMigration(selectedIds: Set<String>) {
        val plan = pendingAuthenticatorMigration ?: return
        if (!isUnlocked || authenticatorMigrationBusy) return
        val selection = selectedIds.toSet()
        authenticatorMigrationBusy = true
        authenticatorMigrationSaveFailed = false
        authenticatorMigrationReviewChanged = false
        val generation = uiGeneration
        launchInSession {
            try {
                val count = vault.importAuthenticatorMigrationBatch(plan, selection)
                if (generation != uiGeneration || !isUnlocked || pendingAuthenticatorMigration !== plan) return@launchInSession
                refreshAll()
                if (generation != uiGeneration || !isUnlocked) return@launchInSession
                pendingAuthenticatorMigration = null
                authenticatorMigrationImportedCount = count
                if (plan.fromEditor) closeSecondaryEditor()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: AuthenticatorMigrationReviewChangedException) {
                if (generation == uiGeneration && isUnlocked) {
                    val refreshed = try { refreshAll(); true } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) {
                        if (generation == uiGeneration && isUnlocked) {
                            if (!vault.isUnlocked) lock() else authenticatorMigrationSaveFailed = true
                        }
                        false
                    }
                    if (refreshed && generation == uiGeneration && isUnlocked) {
                        pendingAuthenticatorMigration = buildAuthenticatorMigrationPlan(plan.items, secureItems, vault.sessionGeneration, plan.fromEditor)
                        authenticatorMigrationReviewChanged = true
                    }
                }
            } catch (_: Exception) {
                if (generation == uiGeneration && isUnlocked) {
                    if (!vault.isUnlocked) lock() else authenticatorMigrationSaveFailed = true
                }
            } finally {
                if (generation == uiGeneration) authenticatorMigrationBusy = false
            }
        }
    }

    fun exportAuthenticatorQr(itemId: String) = launchExchange {
        val item = secureItems.firstOrNull { it.id == itemId && !it.isDeleted }
            ?: error("验证器不存在")
        val data = item.authenticator ?: error("验证器数据无效")
        require(supportsOtpAuthExport(data)) { "此验证器类型不能无损导出为 otpauth 二维码" }
        val fileName = item.title.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
            .ifBlank { "authenticator" }
        val bytes = renderQrCodePng(buildOtpAuthUri(data.copy(accountName = data.accountName.ifBlank { item.title })))
        val path = try { fileGateway.save(ExchangeSaveRequest("$fileName-qr.png", bytes, "image/png")) }
            finally { bytes.fill(0) }
        if (path == null) return@launchExchange null

        "二维码已导出到 $path"
    }

    suspend fun scanWalletBarcode(): com.monicapass.kmp.domain.VaultBoardingPassBarcode? {
        if (!isUnlocked) return null
        val generation = uiGeneration
        val result = if (qrScanner.isAvailable) qrScanner.scanBoardingPass() else {
            val selected = fileGateway.open(listOf(IMAGE_ATTACHMENT_FILE_TYPE)) ?: return null
            try {
                require(selected.bytes.size <= MAX_ATTACHMENT_BYTES)
                com.monicapass.kmp.platform.decodeBarcodeImage(selected.bytes)
            } finally { selected.bytes.fill(0) }
        }
        if (generation != uiGeneration || !isUnlocked) return null
        return result?.takeIf { it.isSupportedBoardingPass() }
            ?.let { com.monicapass.kmp.domain.VaultBoardingPassBarcode(it.rawValue, it.format) }
    }

    fun importSteamMaFile(password: String = "", useManifest: Boolean = false) = launchExchange {
        localSteamExchangeIsExport = false
        val generation = vault.sessionGeneration
        val uiRequest = uiGeneration
        val expectedItems = vault.getSecureItems()
        val source = fileGateway.openBounded(listOf(ExchangeFileType(
            label = "Steam maFile", extensions = listOf("maFile", "json"),
            mimeTypes = listOf("application/json", "text/plain"),
        )), com.monicapass.kmp.exchange.LocalSteamImportPolicy.MAX_BYTES) ?: return@launchExchange null
        try {
            val manifest = if (useManifest) fileGateway.openBounded(listOf(ExchangeFileType(
                label = "SDA manifest.json", extensions = listOf("json"), mimeTypes = listOf("application/json", "text/plain"),
            )), com.monicapass.kmp.exchange.LocalSteamImportPolicy.MAX_BYTES) ?: return@launchExchange null else null
            try {
                val payload = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    com.monicapass.kmp.exchange.LocalSteamFileCodec.decode(source.bytes, source.displayName, manifest?.bytes, password)
                }
                if (uiRequest != uiGeneration || !isUnlocked) return@launchExchange null
                val item = vault.upsertLocalSteamImport(payload, expectedItems, generation, nowEpochMillis())
                if (uiRequest != uiGeneration || !isUnlocked) return@launchExchange null
                refreshAll()
                "已导入 Steam Guard：${item.title}"
            } finally { manifest?.bytes?.fill(0) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (uiRequest == uiGeneration && !vault.isUnlocked) lock()
            throw failure
        } finally { source.bytes.fill(0) }
    }

    fun exportLocalSteamMaFile(id: String) = launchExchange {
        localSteamExchangeIsExport = true
        val item = requireNotNull(secureItems.firstOrNull { it.id == id && !it.isDeleted })
        val bytes = com.monicapass.kmp.exchange.LocalSteamFileCodec.encode(item)
        try {
            fileGateway.save(ExchangeSaveRequest(
                com.monicapass.kmp.exchange.LocalSteamFileCodec.fileName(item), bytes, "application/json",
            )) ?: return@launchExchange null
            "Steam maFile 已导出"
        } finally { bytes.fill(0) }
    }

    internal val nearbyGeneration get() = vault.sessionGeneration
    internal var nearbyDialogOpen by mutableStateOf(false)
    internal suspend fun rtcDevices(generation: Long) = vault.rtcDevices(generation)
    internal suspend fun scanRtcCode() = qrScanner.scanRtcCode()

    internal suspend fun syncRtc(generation: Long, sync: NearbySync, peer: NearbyPeer?, options: RtcOptions,
        ui: RtcInteraction, current: () -> Boolean) {
        val session = RtcSession(options, ui, vault, generation, peer, providers.mdbx.nearbyDatabase(),
            authorized = { isUnlocked && steamForeground && current() }, refresh = { refreshNearby(generation) })
        RtcExecutor(sync, session, ::currentEpochMillis).run()
    }

    internal suspend fun nearbySnapshot(generation: Long, pairId: String? = null) =
        vault.nearbySnapshot(generation, pairId, providers.mdbx.nearbyDatabase())

    internal suspend fun transferNearby(generation: Long, sync: NearbySync, mode: NearbyMode,
        current: NearbySnapshot, invitation: String, showCode: suspend (String) -> Unit): NearbyReview? {
        var peer = current.peer
        var review: NearbyReview? = null
        if (mode != NearbyMode.PAIR) {
            val fresh = nearbySnapshot(generation, checkNotNull(peer).pairId)
            check(!fresh.unavailable && fresh.peer == peer && fresh.selected(mode) == current.selected(mode))
        }
        val delivered = sync.transfer(mode, current, invitation, showCode,
            savePeer = { next ->
                vault.saveNearbyPeer(generation, peer, next)
                peer = next
            },
            receive = { incoming ->
                val result = receiveNearby(generation, checkNotNull(peer), incoming)
                peer = result.peer
                review = result
            })
        if (delivered) {
            val confirmed = vault.confirmNearbyRecords(generation, checkNotNull(peer), current.selected(mode))
            review = review?.let { NearbyReview(confirmed, it.added, it.skipped, it.changes) }
        }
        return review
    }

    internal suspend fun automaticNearby(sync: NearbySync) {
        val generation = nearbyGeneration
        while (isUnlocked && generation == nearbyGeneration && !nearbyDialogOpen && steamForeground) {
            val devices = vault.automaticDevices(generation)
            if (devices.isEmpty()) return
            for (id in devices) {
                try {
                    val current = nearbySnapshot(generation, id)
                    if (current.peer?.automatic != true || nearbyDialogOpen || !steamForeground) return
                    if (current.unavailable) continue
                    val review = kotlinx.coroutines.withTimeoutOrNull(45_000L) {
                        transferNearby(generation, sync, NearbyMode.BOTH, current, "") { error("Unexpected pairing") }
                    } ?: continue
                    val updates = review.changes.filter {
                        current.peer.database == null && !it.conflict && it.local.isDeleted == it.remote.isDeleted && it.local.id !in current.peer.reviews
                    }
                    if (updates.isNotEmpty()) {
                        applyNearby(generation, NearbyReview(review.peer, 0, 0, updates), updates.mapTo(hashSetOf()) { it.local.id })
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { /* A disconnected peer can be retried next cycle. */ }
            }
            kotlinx.coroutines.delay(60_000L)
        }
    }
    internal suspend fun saveNearbyPeer(generation: Long, expected: com.monicapass.kmp.nearby.NearbyPeer?,
        next: com.monicapass.kmp.nearby.NearbyPeer?) = vault.saveNearbyPeer(generation, expected, next)

    internal suspend fun receiveNearby(generation: Long, peer: com.monicapass.kmp.nearby.NearbyPeer,
        rows: com.monicapass.kmp.nearby.NearbyReceived): com.monicapass.kmp.nearby.NearbyReview {
        val review = vault.receiveNearby(generation, peer, rows, providers.mdbx.nearbyDatabase())
        if (review.added > 0) refreshNearby(generation)
        return review
    }

    internal suspend fun applyNearby(generation: Long, review: com.monicapass.kmp.nearby.NearbyReview, selected: Set<String>) {
        vault.applyNearby(generation, review, selected, currentEpochMillis(), providers.mdbx.nearbyDatabase())
        refreshNearby(generation)
    }

    private suspend fun refreshNearby(generation: Long) {
        kotlinx.coroutines.withContext(scope.coroutineContext.minusKey(Job)) {
            if (isUnlocked && generation == vault.sessionGeneration) {
                val latest = vault.getAll()
                val items = vault.getSecureItems()
                val categories = vault.getCategories()
                if (isUnlocked && generation == vault.sessionGeneration) {
                    entries = latest
                    secureItems = items
                    categoryRecords = categories
                }
            }
        }
    }

    val localSteamEditGeneration: Long get() = vault.sessionGeneration

    suspend fun saveLocalSteamKeyOnly(account: String, secret: String, remark: String,
        expectedItems: List<VaultSecureItem>, expectedGeneration: Long): Boolean = localSteamEdit(expectedGeneration) {
        val payload = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            localSteamKeyOnlyPayload(account, secret, remark)
        }
        vault.upsertLocalSteamImport(payload, expectedItems, expectedGeneration, nowEpochMillis())
    }

    suspend fun saveLocalSteamRemark(expectedItem: VaultSecureItem, remark: String,
        expectedGeneration: Long): Boolean = localSteamEdit(expectedGeneration) {
        vault.updateLocalSteamRemark(expectedItem, remark, expectedGeneration, nowEpochMillis())
    }

    internal suspend fun saveLocalSteamBinding(expectedItem: VaultSecureItem, expectedTarget: VaultEntry?,
        expectedGeneration: Long): Boolean = localSteamEdit(expectedGeneration) {
        vault.updateLocalSteamBinding(expectedItem, expectedTarget, expectedGeneration, nowEpochMillis())
    }

    private suspend fun localSteamEdit(expectedGeneration: Long, action: suspend () -> Unit): Boolean {
        if (!isUnlocked || vault.sessionGeneration != expectedGeneration) return false
        val request = uiGeneration
        return try {
            action()
            if (request != uiGeneration || !isUnlocked) false else { refreshAll(); true }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            if (request == uiGeneration && !vault.isUnlocked) lock()
            false
        }
    }

    internal suspend fun moveLocalSteamItems(ids: Set<String>, target: VaultCategory?, expectedItems: List<VaultSecureItem>,
        expectedGeneration: Long): Boolean = localSteamEdit(expectedGeneration) {
        vault.moveLocalSteamItems(ids, target, expectedItems, expectedGeneration, nowEpochMillis())
    }

    internal suspend fun applyLocalSteamSortOrders(orderedIds: List<String>, expectedItems: List<VaultSecureItem>,
        expectedGeneration: Long): Boolean {
        val request = uiGeneration
        operationError = null
        val saved = localSteamEdit(expectedGeneration) {
            vault.reorderLocalSteamAccounts(orderedIds, expectedItems, expectedGeneration, nowEpochMillis())
        }
        if (!saved && request == uiGeneration && isUnlocked) operationError = "Steam order could not be saved; review the current accounts and retry"
        return saved
    }

    var steamNativeSource by mutableStateOf<com.monicapass.kmp.steam.NativeSteamSource?>(null)
        private set
    private var nativeSteamAccounts by mutableStateOf<List<com.monicapass.kmp.steam.NativeSteamAccount>>(emptyList())
    private var nativeSteamSourceRejected by mutableStateOf(false)
    internal val nativeSteamGuard = com.monicapass.kmp.steam.NativeSteamGuard(
        accounts = { if (steamNativeSourceCurrent) nativeSteamAccounts else emptyList() },
        reject = { rejectNativeSteamSource(IllegalArgumentException("Source validation failed", it)) }, offset = { totpTimeOffsetSeconds },
        nextWhenExpiring = { uiCustomizationPreferences.copyNextCodeWhenExpiring })
    val steamNativeSourceCurrent get() = steamNativeSource?.current == true && !nativeSteamSourceRejected && isUnlocked && steamForeground
    // Online content search must not revoke the selected account or its loaded results.
    val steamOnlineAccounts: List<com.monicapass.kmp.steam.SteamOnlineAccount> get() =
        if (steamNativeSource != null) {
            if (steamNativeSourceCurrent) nativeSteamAccounts.map { it.online } else emptyList()
        } else filterSecureItems(secureItems, "").filter {
            it.itemType == VaultSecureItemType.AUTHENTICATOR && it.authenticator?.otpType == VaultOtpType.STEAM
        }
            .map { com.monicapass.kmp.steam.SteamOnlineAccount(it.id, it.title, it.authenticator?.accountName.orEmpty()) }

    fun clearSteamNativeSource() {
        cancelProtectedSteamOnline()
        nativeSteamGuard.clear()
        steamNativeSource?.close()
        steamNativeSource = null; nativeSteamAccounts = emptyList(); nativeSteamSourceRejected = false
        clearSteamNetworkResults(); cancelSteamAuthentication(); steamNetworkItemId = null
    }
    fun leaveSteamSources() { clearSteamNativeSource(); providers.mdbx.finishSteam() }
    var protectedSteamOnlineReview by mutableStateOf<ProtectedSteamOnlineReview?>(null)
        private set
    var protectedSteamOnlineBusy by mutableStateOf(false)
        private set
    private var protectedSteamOnlineJob: Job? = null
    private var protectedSteamOnlineOwner = 0L
    fun beginProtectedSteamOnline() {
        if (!steamOnlineAvailable || protectedSteamOnlineBusy) return
        val review = providers.protectedSteamOnlineReview() ?: return
        cancelProtectedSteamOnline(); protectedSteamOnlineReview = review
    }
    fun cancelProtectedSteamOnline() {
        protectedSteamOnlineOwner++; protectedSteamOnlineJob?.cancel(); protectedSteamOnlineJob = null
        protectedSteamOnlineReview = null; protectedSteamOnlineBusy = false
    }
    fun confirmProtectedSteamOnline(review: ProtectedSteamOnlineReview, password: String) {
        if (password.isBlank() || protectedSteamOnlineBusy || protectedSteamOnlineReview !== review ||
            !providers.protectedSteamOnlineReviewCurrent(review)) return
        val owner = ++protectedSteamOnlineOwner
        protectedSteamOnlineBusy = true
        protectedSteamOnlineJob = scope.launch {
            var source: com.monicapass.kmp.steam.NativeSteamSource? = null
            try {
                source = providers.acquireProtectedSteamSource(review, password)
                currentCoroutineContext().ensureActive()
                check(owner == protectedSteamOnlineOwner && protectedSteamOnlineReview === review && isUnlocked && source.current)
                protectedSteamOnlineReview = null
                // Keep acquisition busy until the source and its account load have
                // been published; observers must not see an idle, empty handoff.
                openNativeSteamSource(source)
                source = null
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* Provider problem is localized by the owning password dialog. */ }
            finally {
                source?.close()
                if (owner == protectedSteamOnlineOwner) { protectedSteamOnlineBusy = false; protectedSteamOnlineJob = null }
            }
        }
    }
    fun expireProtectedSteamOnline() {
        val review = protectedSteamOnlineReview
        if (review != null && !providers.protectedSteamOnlineReviewCurrent(review)) cancelProtectedSteamOnline()
        val source = steamNativeSource ?: return
        if (source.expiresAtEpochMillis != null && !source.current && !steamNativeSessionWritePending) clearSteamNativeSource()
    }
    fun openNativeSteamSource(source: com.monicapass.kmp.steam.NativeSteamSource?) {
        if (source == null || !source.current || !steamOnlineAvailable) return
        if (source.key.startsWith("mdbx:")) providers.mdbx.retainForSteam()
        providers.hide(); selectDestination(VaultDestination.STEAM); selectSteamNativeSource(source)
    }
    fun selectSteamNativeSource(source: com.monicapass.kmp.steam.NativeSteamSource?, nativeReload: Boolean = false) {
        clearSteamNativeSource()
        if (source == null || !source.current || !isUnlocked || !steamForeground) return
        steamNativeSource = source
        launchSteamNetwork(nativeReload = nativeReload) { token ->
            val accounts = source.accounts()
            check(isCurrentSteamRequest(token) && steamNativeSource === source && source.current)
            nativeSteamAccounts = accounts
            steamNetworkItemId = accounts.firstOrNull()?.id
        }
    }
    fun refreshSteamNativeAccounts() {
        val source = steamNativeSource ?: return
        val key = source.key
        if (key.startsWith("bitwarden:") && providers.busy) return
        if (source.expiresAtEpochMillis != null) {
            // Reload only verifies the account in the existing read grant. Rebuilding
            // the ordinary provider source would discard its scope and deadline.
            if (!steamNativeSourceCurrent) { clearSteamNativeSource(); return }
            launchSteamNetwork(nativeReload = true) { token ->
                // The network wrapper validates a selected account before this block.
                if (steamNetworkItemId == null) source.validateCurrent()
                check(isCurrentSteamRequest(token) && steamNativeSource === source && source.current)
            }
            return
        }
        val candidate = listOfNotNull(providers.nativeSteamSource(), providers.mdbx.nativeSteamSource()).firstOrNull { it.key == key }
        if (candidate == null) { clearSteamNativeSource(); return }
        selectSteamNativeSource(candidate, nativeReload = true)
    }
    private fun nativeSteamAccount(itemId: String) = nativeSteamAccounts.firstOrNull { it.id == itemId }
        ?.takeIf { steamNativeSourceCurrent }
    fun canUpdateNativeSteamSession(itemId: String) = nativeSteamAccount(itemId)?.let { it.writable && it.session.hasRealSteamId } == true
    fun canCompleteNativeSteamIdentity(itemId: String) = nativeSteamAccount(itemId)?.let {
        it.writable && (it.payload.steamId.isBlank() || it.payload.steamId.matches(Regex("monica-missing-steamid-[0-9a-f]{16,64}")))
    } == true
    fun beginNativeSteamIdentityLogin(itemId: String, accountName: String, password: String) {
        if (!steamAuthenticationAvailable || steamAuthBusy || steamNetworkBusy || !canCompleteNativeSteamIdentity(itemId)) return
        prepareSteamAuthentication(itemId)
        steamCompletingNativeIdentity = true
        launchSteamAuthentication { token ->
            handleSteamCredentialResult(token, steamAuthenticationService.beginCredentialLogin(accountName, password))
        }
    }
    fun confirmNativeSteamIdentity(review: com.monicapass.kmp.steam.NativeSteamIdentityReview) {
        if (steamAuthBusy || steamNetworkBusy || steamNativeIdentityReview !== review ||
            !canCompleteNativeSteamIdentity(review.account.id)) return
        steamNativeIdentityReview = null
        launchSteamAuthentication { token ->
            check(steamCompletingNativeIdentity && steamAuthExpectedNative === review.account &&
                vault.sessionGeneration == steamAuthExpectedGeneration)
            check(nativeSteamAccounts.none { it !== review.account && it.payload.steamId == review.steamId })
            saveNativeSteamAuthentication(token, review.account, review.authenticated, true)
        }
    }
    fun canRefreshNativeSteamSession(itemId: String) = canUpdateNativeSteamSession(itemId) && nativeSteamAccount(itemId)?.payload?.refreshToken?.isNotBlank() == true
    var steamNativeSessionReview by mutableStateOf<com.monicapass.kmp.steam.NativeSteamSessionReview?>(null)
        private set
    var steamNativeSessionWritePending by mutableStateOf(false)
        private set
    fun confirmNativeSteamSession(review: com.monicapass.kmp.steam.NativeSteamSessionReview, password: String? = null) {
        if (steamAuthBusy || steamNetworkBusy || steamNativeSessionReview !== review ||
            review.requiresPassword && password.isNullOrBlank() ||
            steamAuthRequestToken != review.requestToken || vault.sessionGeneration != review.generation ||
            steamAuthExpectedNative !== review.account || nativeSteamAccount(review.account.id) !== review.account ||
            (if (review.completingIdentity) !canCompleteNativeSteamIdentity(review.account.id) else !canUpdateNativeSteamSession(review.account.id))) return
        steamNativeSessionReview = null
        steamNativeSessionWritePending = true
        launchSteamAuthentication { token ->
            try {
                check(vault.sessionGeneration == review.generation && steamAuthExpectedNative === review.account)
                if (review.completingIdentity) check(nativeSteamAccounts.none { it !== review.account && it.payload.steamId == review.steamId })
                saveNativeSteamAuthentication(token, review.account, review.authenticated, review.completingIdentity, password)
            } finally { if (token == steamAuthRequestToken) steamNativeSessionWritePending = false }
        }
    }
    private suspend fun validateSteamSource(itemId: String) {
        if (steamNativeSource != null || itemId.startsWith("native-steam:")) {
            val account = requireNotNull(nativeSteamAccount(itemId)) { "Steam source was locked or changed" }
            account.owner.validate(account)
            check(nativeSteamAccount(itemId) === account)
        }
    }
    private fun steamSourceKey(itemId: String) = nativeSteamAccount(itemId)?.owner?.key ?: "local"
    private fun rejectNativeSteamSource(failure: Throwable) {
        if (steamNativeSource != null && (failure is com.monicapass.kmp.providers.keepass.KeePassProviderException ||
                failure is com.monicapass.kmp.providers.bitwarden.BitwardenVaultException ||
                failure is com.monicapass.kmp.providers.mdbx.MdbxWorkspaceException || failure is IllegalArgumentException)) {
            nativeSteamSourceRejected = true; nativeSteamAccounts = emptyList(); steamReviewReady = emptySet()
            steamNativeSource?.close()
            steamNativeIdentityReview = null
            steamNativeSessionReview = null
            steamNativeSessionWritePending = false
            steamCompletedNativeIdentityId = null
            nativeSteamGuard.clear()
            steamConfirmations = emptyList(); steamPendingLogins = emptyList(); steamAuthorizedDevices = emptyList()
            steamInventoryOverview = null; steamInventoryPage = null; steamMarketListings = null; steamBatchQuotes = emptyList()
        }
    }

    fun steamSession(itemId: String): SteamSession? {
        if (steamNativeSource != null || itemId.startsWith("native-steam:")) return nativeSteamAccount(itemId)?.session
        val data = secureItems.firstOrNull { it.id == itemId && !it.isDeleted }?.authenticator
            ?.takeIf { it.otpType == VaultOtpType.STEAM }
            ?: return null
        return SteamSession(
            steamId = data.steamId,
            deviceId = data.steamDeviceId,
            identitySecret = data.steamIdentitySecret,
            accessToken = data.steamAccessToken,
            steamLoginSecure = data.steamLoginSecure,
            sessionId = data.steamSessionId,
            sharedSecret = data.steamSharedSecretBase64,
            revocationCode = data.steamRevocationCode,
        ).takeIf { it.steamId.isNotBlank() || it.accessToken.isNotBlank() || it.steamLoginSecure.isNotBlank() }
    }

    internal suspend fun steamItemImage(url: String): ByteArray? {
        val generation = desktopSessionVersion
        if (!isUnlocked || !steamForeground) return null
        val bytes = steamCommunityService.fetchItemImage(url)
        if (!isUnlocked || !steamForeground || generation != desktopSessionVersion) { bytes?.fill(0); return null }
        return bytes
    }

    fun beginSteamCredentialLogin(itemId: String, accountName: String, password: String) {
        if (!steamAuthenticationAvailable || steamAuthBusy || steamNetworkBusy) return
        prepareSteamAuthentication(itemId)
        launchSteamAuthentication { requestToken ->
            handleSteamCredentialResult(
                requestToken,
                steamAuthenticationService.beginCredentialLogin(accountName, password),
            )
        }
    }

    private var steamNewAccountRemark: String = ""

    fun beginSteamNewAccountLogin(accountName: String, password: String, qr: Boolean = false, remark: String = "") {
        if (!steamAuthenticationAvailable || steamAuthBusy || steamNetworkBusy || !isUnlocked || !steamForeground || steamEnrollmentUnsaved != null) return
        cancelSteamAuthentication()
        steamNewAccountRemark = remark.trim().take(1024)
        clearSteamNetworkResults()
        steamAuthTargetItemId = "new-steam-account"
        steamAuthExpectedGeneration = vault.sessionGeneration
        launchSteamAuthentication { token ->
            if (qr) handleSteamQrResult(token, steamAuthenticationService.beginQrLogin())
            else handleSteamCredentialResult(token, steamAuthenticationService.beginCredentialLogin(accountName, password))
        }
    }

    fun requestSteamAuthenticator(expected: SteamAuthenticatedSession, password: String) {
        if (steamAuthBusy || steamNetworkBusy || steamNewAccountSession != expected) return
        launchSteamAuthentication { token ->
            check(verifyOperationPassword(password))
            check(isCurrentSteamAuthentication(token) && steamNewAccountSession == expected &&
                steamAuthExpectedGeneration == vault.sessionGeneration)
            val id = createItemId()
            val device = createItemId().let { "android:${it.take(8)}-${it.substring(8, 12)}-${it.substring(12, 16)}-${it.substring(16, 20)}-${it.substring(20)}" }
            val draft = com.monicapass.kmp.steam.SteamEnrollment(id, expected, device, nowEpochMillis(), remark = steamNewAccountRemark)
            val generation = vault.sessionGeneration
            vault.saveSteamEnrollment(draft, null, generation)
            refreshAll()
            check(isCurrentSteamAuthentication(token))
            vault.checkSteamEnrollment(draft, generation)
            val result = steamAuthenticationService.beginAuthenticator(draft)
            check(isCurrentSteamAuthentication(token))
            val updated = when (result) {
                is com.monicapass.kmp.steam.SteamEnrollmentStart.Activation -> draft.copy(
                    stage = com.monicapass.kmp.steam.SteamEnrollmentStage.AWAITING_CODE,
                    payload = result.payload, confirmationType = result.confirmationType, hint = result.hint)
                is com.monicapass.kmp.steam.SteamEnrollmentStart.Rejected -> draft.copy(
                    stage = com.monicapass.kmp.steam.SteamEnrollmentStage.REJECTED, resultCode = result.code)
            }
            persistReceivedSteamEnrollment(updated, draft, generation)
            refreshAll()
            steamNewAccountSession = null
        }
    }

    fun finalizeSteamAuthenticator(expected: com.monicapass.kmp.steam.SteamEnrollment, code: String, password: String) {
        if (steamAuthBusy || steamNetworkBusy || expected !in steamEnrollments ||
            expected.stage !in setOf(com.monicapass.kmp.steam.SteamEnrollmentStage.AWAITING_CODE,
                com.monicapass.kmp.steam.SteamEnrollmentStage.CONFIRMED)) return
        val generation = vault.sessionGeneration
        launchSteamAuthentication { token ->
            check(verifyOperationPassword(password))
            check(isCurrentSteamAuthentication(token) && generation == vault.sessionGeneration && expected in steamEnrollments)
            var confirmed = expected
            if (expected.stage == com.monicapass.kmp.steam.SteamEnrollmentStage.AWAITING_CODE) {
                require(code.trim().matches(Regex("[A-Za-z0-9]{4,16}")))
                val pending = expected.copy(stage = com.monicapass.kmp.steam.SteamEnrollmentStage.FINALIZING)
                vault.saveSteamEnrollment(pending, expected, generation)
                refreshAll()
                check(isCurrentSteamAuthentication(token))
                vault.checkSteamEnrollment(pending, generation)
                val result = steamAuthenticationService.finalizeAuthenticator(pending, code)
                check(isCurrentSteamAuthentication(token))
                confirmed = when (result) {
                    com.monicapass.kmp.steam.SteamEnrollmentFinish.Confirmed -> pending.copy(stage = com.monicapass.kmp.steam.SteamEnrollmentStage.CONFIRMED,
                        payload = (kotlinx.serialization.json.Json.parseToJsonElement(pending.payload) as kotlinx.serialization.json.JsonObject).let {
                            kotlinx.serialization.json.JsonObject(it + ("fully_enrolled" to kotlinx.serialization.json.JsonPrimitive(true))).toString()
                        })
                    is com.monicapass.kmp.steam.SteamEnrollmentFinish.CodeRequired -> pending.copy(
                        stage = com.monicapass.kmp.steam.SteamEnrollmentStage.AWAITING_CODE, resultCode = result.code)
                }
                persistReceivedSteamEnrollment(confirmed, pending, generation)
                refreshAll()
                if (confirmed.stage != com.monicapass.kmp.steam.SteamEnrollmentStage.CONFIRMED) return@launchSteamAuthentication
            }
            check(isCurrentSteamAuthentication(token))
            vault.completeSteamEnrollment(confirmed, generation, nowEpochMillis())
            refreshAll()
            if (isCurrentSteamAuthentication(token)) steamAuthMessage = "completed"
        }
    }

    private suspend fun persistReceivedSteamEnrollment(value: com.monicapass.kmp.steam.SteamEnrollment,
        expected: com.monicapass.kmp.steam.SteamEnrollment, generation: Long) {
        try { vault.saveSteamEnrollment(value, expected, generation) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            if (isUnlocked && vault.isUnlocked && steamForeground && vault.sessionGeneration == generation)
                steamEnrollmentUnsaved = com.monicapass.kmp.steam.SteamEnrollmentUnsaved(value, expected, generation)
            throw failure
        }
    }

    fun retrySteamEnrollmentSave(expected: com.monicapass.kmp.steam.SteamEnrollmentUnsaved, password: String) {
        if (steamAuthBusy || steamNetworkBusy || steamEnrollmentUnsaved != expected) return
        launchSteamAuthentication { token ->
            check(verifyOperationPassword(password))
            check(isCurrentSteamAuthentication(token) && steamEnrollmentUnsaved == expected && vault.sessionGeneration == expected.generation)
            vault.saveSteamEnrollment(expected.value, expected.expected, expected.generation)
            refreshAll()
            if (isCurrentSteamAuthentication(token)) { steamEnrollmentUnsaved = null; steamNewAccountSession = null }
        }
    }

    fun dismissRejectedSteamEnrollment(expected: com.monicapass.kmp.steam.SteamEnrollment) {
        if (steamAuthBusy || steamNetworkBusy || expected.stage != com.monicapass.kmp.steam.SteamEnrollmentStage.REJECTED) return
        val generation = vault.sessionGeneration
        launchSteamAuthentication {
            vault.dismissRejectedSteamEnrollment(expected, generation)
            refreshAll()
        }
    }

    fun exportSteamEnrollmentRecovery(expected: com.monicapass.kmp.steam.SteamEnrollment, password: String) {
        if (steamAuthBusy || expected.payload.isBlank() || expected !in steamEnrollments) return
        launchSteamAuthentication { token ->
            check(verifyOperationPassword(password))
            check(isCurrentSteamAuthentication(token) && expected in steamEnrollments)
            val bytes = expected.payload.encodeToByteArray()
            try { fileGateway.save(ExchangeSaveRequest("steam-activation-recovery.maFile", bytes, "application/json")) }
            finally { bytes.fill(0) }
        }
    }

    fun submitSteamCredentialCode(code: String, confirmationType: Int) {
        val challenge = steamCredentialChallenge ?: return
        if (steamAuthBusy) return
        launchSteamAuthentication { requestToken ->
            handleSteamCredentialResult(
                requestToken,
                steamAuthenticationService.submitCredentialCode(
                    challenge.pendingSessionId,
                    code,
                    confirmationType,
                ),
            )
        }
    }

    fun pollSteamCredentialLogin() {
        val challenge = steamCredentialChallenge ?: return
        if (steamAuthBusy) return
        launchSteamAuthentication { requestToken ->
            handleSteamCredentialResult(
                requestToken,
                steamAuthenticationService.pollCredentialLogin(challenge.pendingSessionId),
            )
        }
    }

    fun beginSteamQrLogin(itemId: String) {
        if (!steamAuthenticationAvailable || steamAuthBusy || steamNetworkBusy) return
        prepareSteamAuthentication(itemId)
        launchSteamAuthentication { requestToken ->
            handleSteamQrResult(requestToken, steamAuthenticationService.beginQrLogin())
        }
    }

    fun pollSteamQrLogin() {
        val challenge = steamQrChallenge ?: return
        if (steamAuthBusy) return
        launchSteamAuthentication { requestToken ->
            handleSteamQrResult(
                requestToken,
                steamAuthenticationService.pollQrLogin(challenge.pendingSessionId),
            )
        }
    }

    fun cancelSteamAuthentication() {
        steamCredentialChallenge?.pendingSessionId?.let(steamAuthenticationService::cancel)
        steamQrChallenge?.pendingSessionId?.let(steamAuthenticationService::cancel)
        steamAuthRequestToken++
        steamAuthJob?.cancel()
        steamAuthJob = null
        steamAuthBusy = false
        steamAuthError = null
        steamAuthMessage = null
        steamAuthIssue = null
        steamAuthTargetItemId = null
        steamAuthExpectedItem = null
        steamAuthExpectedNative = null
        steamCompletingNativeIdentity = false; steamNativeIdentityReview = null; steamNativeSessionReview = null; steamNativeSessionWritePending = false
        steamCompletedNativeIdentityId = null
        steamAuthExpectedGeneration = -1L
        steamNewAccountSession = null
        steamNewAccountRemark = ""
        steamCredentialChallenge = null
        steamQrChallenge = null
    }

    private fun prepareSteamAuthentication(itemId: String) {
        cancelSteamAuthentication()
        nativeSteamAccount(itemId)?.let { account ->
            require(account.writable)
            clearSteamNetworkResults()
            steamAuthExpectedNative = account; steamAuthExpectedGeneration = vault.sessionGeneration; steamAuthTargetItemId = itemId
            return
        }
        val item = requireNotNull(secureItems.firstOrNull { item ->
            item.id == itemId && !item.isDeleted && item.authenticator?.otpType == VaultOtpType.STEAM
        }) { "Steam authenticator is unavailable" }
        clearSteamNetworkResults()
        steamAuthExpectedItem = item
        steamAuthExpectedGeneration = vault.sessionGeneration
        steamAuthTargetItemId = itemId
    }

    fun refreshSteamSession(itemId: String) {
        if (!steamAuthenticationAvailable || steamAuthBusy || steamNetworkBusy || !isUnlocked || !steamForeground) return
        nativeSteamAccount(itemId)?.let { account ->
            if (!account.writable || account.payload.refreshToken.isBlank()) return
            prepareSteamAuthentication(itemId)
            launchSteamAuthentication { token ->
                validateSteamSource(itemId)
                val result = requireNotNull(steamAuthenticationService.refreshSession(account.payload.steamId, account.payload.refreshToken))
                completeSteamAuthentication(token, result)
            }
            return
        }
        val data = secureItems.firstOrNull { it.id == itemId && !it.isDeleted }?.authenticator ?: return
        if (data.steamRefreshToken.isBlank() || data.steamId.isBlank()) return
        prepareSteamAuthentication(itemId)
        launchSteamAuthentication { token ->
            val result = requireNotNull(steamAuthenticationService.refreshSession(data.steamId, data.steamRefreshToken)) { "Steam session refresh failed" }
            completeSteamAuthentication(token, result)
        }
    }

    fun timeoutSteamAuthentication() {
        if (steamAuthTargetItemId == null) return
        steamCredentialChallenge?.pendingSessionId?.let(steamAuthenticationService::cancel)
        steamQrChallenge?.pendingSessionId?.let(steamAuthenticationService::cancel)
        steamAuthRequestToken++
        steamAuthJob?.cancel()
        steamAuthJob = null
        steamAuthBusy = false
        steamAuthError = null
        steamAuthMessage = null
        steamAuthIssue = SteamAuthenticationIssue.TIMEOUT
        steamNativeIdentityReview = null
        steamNativeSessionReview = null
        steamNativeSessionWritePending = false
        steamCompletedNativeIdentityId = null
        steamCredentialChallenge = null
        steamQrChallenge = null
    }

    private fun launchSteamAuthentication(block: suspend (Long) -> Unit) {
        if (!steamForeground || !isUnlocked) return
        steamAuthJob?.cancel()
        val requestToken = ++steamAuthRequestToken
        steamAuthBusy = true
        steamAuthError = null
        steamAuthMessage = null
        steamCompletedNativeIdentityId = null
        steamAuthIssue = null
        steamAuthJob = launchInSession {
            try {
                steamAuthExpectedNative?.let { validateSteamSource(it.id) }
                block(requestToken)
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Throwable) {
                if (isCurrentSteamAuthentication(requestToken)) {
                    steamAuthError = failure.message ?: "Steam authentication failed"
                    rejectNativeSteamSource(failure)
                }
            } finally {
                if (requestToken == steamAuthRequestToken) {
                    steamAuthBusy = false
                    steamAuthJob = null
                    steamNativeSessionWritePending = false
                }
            }
        }
    }

    private suspend fun handleSteamCredentialResult(
        requestToken: Long,
        result: SteamCredentialLoginResult,
    ) {
        if (!isCurrentSteamAuthentication(requestToken)) {
            if (result is SteamCredentialLoginResult.ChallengeRequired) {
                steamAuthenticationService.cancel(result.pendingSessionId)
            }
            return
        }
        when (result) {
            is SteamCredentialLoginResult.ChallengeRequired -> {
                steamCredentialChallenge = result
                steamQrChallenge = null
            }
            is SteamCredentialLoginResult.Ready -> completeSteamAuthentication(requestToken, result.session)
            is SteamCredentialLoginResult.Failure -> {
                steamAuthError = result.message
                if (!result.retryable) {
                    steamCredentialChallenge?.pendingSessionId?.let(steamAuthenticationService::cancel)
                    steamCredentialChallenge = null
                }
            }
        }
    }

    private suspend fun handleSteamQrResult(
        requestToken: Long,
        result: SteamQrLoginResult,
    ) {
        if (!isCurrentSteamAuthentication(requestToken)) {
            if (result is SteamQrLoginResult.ChallengeRequired) {
                steamAuthenticationService.cancel(result.pendingSessionId)
            }
            return
        }
        when (result) {
            is SteamQrLoginResult.ChallengeRequired -> {
                steamQrChallenge = result
                steamCredentialChallenge = null
            }
            is SteamQrLoginResult.Ready -> completeSteamAuthentication(requestToken, result.session)
            is SteamQrLoginResult.Failure -> {
                steamAuthError = result.message
                if (!result.retryable) {
                    steamQrChallenge?.pendingSessionId?.let(steamAuthenticationService::cancel)
                    steamQrChallenge = null
                }
            }
        }
    }

    private suspend fun completeSteamAuthentication(
        requestToken: Long,
        authenticated: SteamAuthenticatedSession,
    ) {
        if (!isCurrentSteamAuthentication(requestToken)) return
        if (steamAuthTargetItemId == "new-steam-account") {
            check(steamAuthExpectedGeneration == vault.sessionGeneration)
            require(authenticated.steamId.matches(Regex("7656119[0-9]{10}")) && authenticated.accessToken.isNotBlank())
            check(secureItems.none { it.authenticator?.steamId == authenticated.steamId } &&
                steamEnrollments.none { it.session.steamId == authenticated.steamId }) { "Steam account or activation already exists" }
            steamNewAccountSession = authenticated
            steamCredentialChallenge = null
            steamQrChallenge = null
            return
        }
        val itemId = steamAuthTargetItemId ?: return
        steamAuthExpectedNative?.let { account ->
            check(vault.sessionGeneration == steamAuthExpectedGeneration && nativeSteamAccount(itemId) === account)
            if (account.owner.requiresSessionReview) {
                if (steamCompletingNativeIdentity) {
                    check(canCompleteNativeSteamIdentity(itemId))
                    check(nativeSteamAccounts.none { it !== account && it.payload.steamId == authenticated.steamId })
                } else check(account.payload.steamId == authenticated.steamId) { "This Steam login belongs to a different account" }
                val checked = if (steamCompletingNativeIdentity) com.monicapass.kmp.steam.SteamMaFileSessionUpdate.completeIdentity(account.payload, authenticated, com.monicapass.kmp.steam.BitwardenSteamPayload.MAX_BYTES)
                    else com.monicapass.kmp.steam.SteamMaFileSessionUpdate.encode(account.payload, authenticated, com.monicapass.kmp.steam.BitwardenSteamPayload.MAX_BYTES)
                checked.fill(0)
                validateSteamSource(itemId)
                if (!isCurrentSteamAuthentication(requestToken)) return
                steamNativeSessionReview = com.monicapass.kmp.steam.NativeSteamSessionReview(account, authenticated,
                    requestToken, steamAuthExpectedGeneration, steamCompletingNativeIdentity)
                steamCredentialChallenge = null; steamQrChallenge = null
                return
            }
            if (steamCompletingNativeIdentity) {
                check(canCompleteNativeSteamIdentity(itemId))
                require(authenticated.steamId.matches(Regex("7656119[0-9]{10}")) && authenticated.accountName.isNotBlank() && authenticated.accessToken.isNotBlank())
                check(nativeSteamAccounts.none { it !== account && it.payload.steamId == authenticated.steamId })
                validateSteamSource(itemId)
                if (!isCurrentSteamAuthentication(requestToken)) return
                steamNativeIdentityReview = com.monicapass.kmp.steam.NativeSteamIdentityReview(account, authenticated)
                steamCredentialChallenge = null; steamQrChallenge = null
                return
            }
            if (account.payload.steamId != authenticated.steamId) {
                steamAuthIssue = SteamAuthenticationIssue.ACCOUNT_MISMATCH
                steamCredentialChallenge = null; steamQrChallenge = null
                error("This Steam login belongs to a different account")
            }
            saveNativeSteamAuthentication(requestToken, account, authenticated, false)
            return
        }
        val item = steamAuthExpectedItem ?: return
        check(secureItems.firstOrNull { it.id == itemId } == item && vault.sessionGeneration == steamAuthExpectedGeneration) { "Steam account changed" }
        val data = item.authenticator?.takeIf { it.otpType == VaultOtpType.STEAM }
            ?: error("Steam authenticator is unavailable")
        if (data.steamId.isNotBlank() && data.steamId != authenticated.steamId) {
            steamAuthIssue = SteamAuthenticationIssue.ACCOUNT_MISMATCH
            steamCredentialChallenge = null
            steamQrChallenge = null
            error("This Steam login belongs to a different account")
        }
        vault.saveSteamSession(item, authenticated, steamAuthExpectedGeneration, nowEpochMillis())
        refreshAll()
        if (!isCurrentSteamAuthentication(requestToken)) return
        clearSteamNetworkResults()
        steamNetworkItemId = itemId
        steamCredentialChallenge = null
        steamQrChallenge = null
        steamAuthError = null
        steamAuthIssue = null
        steamAuthMessage = "Steam session saved"
    }

    private suspend fun saveNativeSteamAuthentication(requestToken: Long, account: com.monicapass.kmp.steam.NativeSteamAccount,
        authenticated: SteamAuthenticatedSession, completeIdentity: Boolean, password: String? = null) {
        val itemId = account.id
        validateSteamSource(itemId)
        if (!isCurrentSteamAuthentication(requestToken)) return
        account.owner.saveSessionAuthorized(account, authenticated, password, completeIdentity)
        if (!isCurrentSteamAuthentication(requestToken)) return
        val source = listOfNotNull(providers.nativeSteamSource(), providers.mdbx.nativeSteamSource()).single { it.key == account.owner.key }
        val accounts = source.accounts()
        if (!isCurrentSteamAuthentication(requestToken)) return
        steamNativeSource?.close(); steamNativeSource = source; nativeSteamAccounts = accounts
        clearSteamNetworkResults(); steamNetworkItemId = itemId
        steamAuthExpectedNative = accounts.singleOrNull { it.id == itemId }
        steamCredentialChallenge = null; steamQrChallenge = null; steamAuthError = null; steamAuthIssue = null
        steamCompletingNativeIdentity = false; steamNativeIdentityReview = null; steamNativeSessionReview = null
        steamCompletedNativeIdentityId = itemId.takeIf { completeIdentity }
        steamAuthMessage = "Steam session saved"
    }

    private fun isCurrentSteamAuthentication(requestToken: Long): Boolean =
        requestToken == steamAuthRequestToken && isUnlocked && steamForeground

    // Retain only the local ID while the user connects a Send account. Resolve the note again on entry.
    internal var requestedSendNoteId by mutableStateOf<String?>(null)
        private set

    internal val canStartNoteSend: Boolean
        get() = isUnlocked && bitwardenSendAvailable && !bitwardenSendWriteFrozen && !bitwardenSendBusy &&
            VaultDestination.SEND in navigationPolicy.destinationOptions

    internal fun startNoteSend(item: VaultSecureItem) {
        if (!canStartNoteSend || editorSaveBusy || item.isDeleted || item.note == null || item !in secureItems) return
        val session = desktopSessionVersion
        desktopWorkspace.requestLeave {
            if (session == desktopSessionVersion && canStartNoteSend && item in secureItems) {
                desktopWorkspace.resetEditors()
                selectDestination(VaultDestination.SEND)
                if (currentDestination != VaultDestination.SEND) return@requestLeave
                searchQuery = ""
                requestedSendNoteId = item.id
            }
        }
    }

    internal fun clearNoteSendRequest() { requestedSendNoteId = null }

    fun beginBitwardenSendLogin(
        vaultUrl: String,
        email: String,
        password: String,
        captchaResponse: String? = null,
    ) {
        if (!bitwardenSendAvailable || bitwardenSendBusy || bitwardenSendWriteFrozen) return
        providers.connections.bitwarden.firstOrNull {
            it.account.vaultUrl.trimEnd('/') == vaultUrl.trim().trimEnd('/') && it.account.email.equals(email.trim(), true)
        }?.let {
            useBitwardenAccountForSend(it.account.providerIdentity())
            return
        }
        cancelBitwardenSendLogin()
        launchBitwardenSend { requestToken ->
            handleBitwardenLoginResult(
                requestToken,
                bitwardenSendService.beginLogin(vaultUrl, email, password, captchaResponse),
            )
        }
    }

    fun submitBitwardenSendTwoFactor(code: String, provider: Int, remember: Boolean = false) {
        val challenge = bitwardenSendLoginChallenge ?: return
        if (bitwardenSendBusy) return
        launchBitwardenSend { requestToken ->
            handleBitwardenLoginResult(
                requestToken,
                bitwardenSendService.submitTwoFactor(
                    pendingSessionId = challenge.pendingSessionId,
                    code = code,
                    provider = provider,
                    remember = remember,
                ),
            )
        }
    }

    fun requestBitwardenSendEmailCode() {
        val challenge = bitwardenSendLoginChallenge ?: return
        if (bitwardenSendBusy) return
        launchBitwardenSend { requestToken ->
            val sent = bitwardenSendService.requestEmailCode(challenge.pendingSessionId)
            if (!isCurrentBitwardenSendRequest(requestToken)) return@launchBitwardenSend
            require(sent) { "Bitwarden did not accept the email-code request" }
            bitwardenSendMessage = "Bitwarden verification email requested"
        }
    }

    fun refreshBitwardenSends() {
        val connection = bitwardenSendConnection ?: return
        if (bitwardenSendBusy) return
        launchBitwardenSend { requestToken ->
            val result = bindSendAccount()?.let {
                val shared = providers.performSend(it, com.monicapass.kmp.providers.bitwarden.BitwardenAccountSendCommand.Sync, connection)
                com.monicapass.kmp.send.BitwardenSendSyncResult(shared.connection, shared.items)
            } ?: bitwardenSendService.sync(connection)
            if (!isCurrentBitwardenSendRequest(requestToken)) return@launchBitwardenSend
            updateBitwardenSendPreferences(
                bitwardenSendPreferences.copy(
                    connection = result.connection,
                    cachedItems = result.items,
                    lastSyncAtEpochMillis = nowEpochMillis(),
                ),
            )
            bitwardenSendReviewReady = bitwardenSendWriteFrozen
            bitwardenSendMessage = "Bitwarden Send synchronized"
        }
    }

    fun createBitwardenTextSend(draft: BitwardenTextSendDraft) {
        val connection = bitwardenSendConnection ?: return
        if (!draft.canCreate || bitwardenSendBusy || bitwardenSendWriteFrozen) return
        launchBitwardenSend { requestToken ->
            recordSendSubmission(requestToken, "create-text", draft.name)
            val result = bindSendAccount()?.let {
                val shared = providers.performSend(it, com.monicapass.kmp.providers.bitwarden.BitwardenAccountSendCommand.CreateText(draft, nowEpochMillis()), connection)
                com.monicapass.kmp.send.BitwardenSendCreateResult(shared.connection, shared.items.single())
            } ?: bitwardenSendService.createTextSend(connection, draft, nowEpochMillis())
            if (!isCurrentBitwardenSendRequest(requestToken)) return@launchBitwardenSend
            updateBitwardenSendPreferences(
                bitwardenSendPreferences.copy(
                    connection = result.connection,
                    cachedItems = listOf(result.item) + bitwardenSendPreferences.cachedItems.filterNot { it.id == result.item.id },
                    lastSyncAtEpochMillis = nowEpochMillis(),
                    pendingOperation = null,
                ),
            )
            bitwardenSendMessage = "Bitwarden Send created"
        }
    }

    suspend fun chooseBitwardenSendFile() =
        fileGateway.openBounded(listOf(ATTACHMENT_FILE_TYPE), BitwardenFileSendDraft.MAX_FILE_BYTES)

    fun createBitwardenFileSend(draft: BitwardenFileSendDraft) {
        val connection = bitwardenSendConnection
        if (!sendForeground || connection == null || !connection.premium || !draft.canCreate || bitwardenSendBusy || bitwardenSendWriteFrozen) {
            draft.fileBytes.fill(0)
            return
        }
        launchBitwardenSend { requestToken ->
            try {
                recordSendSubmission(requestToken, "create-file", draft.name)
                val result = bindSendAccount()?.let {
                    val shared = providers.performSend(it, com.monicapass.kmp.providers.bitwarden.BitwardenAccountSendCommand.CreateFile(draft, nowEpochMillis()), connection)
                    com.monicapass.kmp.send.BitwardenSendCreateResult(shared.connection, shared.items.single())
                } ?: bitwardenSendService.createFileSend(connection, draft, nowEpochMillis())
                if (!isCurrentBitwardenSendRequest(requestToken)) return@launchBitwardenSend
                updateBitwardenSendPreferences(
                    bitwardenSendPreferences.copy(
                        connection = result.connection,
                        cachedItems = listOf(result.item) +
                            bitwardenSendPreferences.cachedItems.filterNot { it.id == result.item.id },
                        lastSyncAtEpochMillis = nowEpochMillis(),
                        pendingOperation = null,
                    ),
                )
                bitwardenSendMessage = "Bitwarden file Send created"
            } finally {
                draft.fileBytes.fill(0)
            }
        }
    }

    fun deleteBitwardenSend(sendId: String) {
        val connection = bitwardenSendConnection ?: return
        val item = bitwardenSends.singleOrNull { it.id == sendId } ?: return
        if (bitwardenSendBusy || bitwardenSendWriteFrozen) return
        launchBitwardenSend { requestToken ->
            recordSendSubmission(requestToken, "delete", item.name, sendId)
            val updatedConnection = bindSendAccount()?.let {
                providers.performSend(it, com.monicapass.kmp.providers.bitwarden.BitwardenAccountSendCommand.Delete(sendId), connection).connection
            } ?: bitwardenSendService.deleteSend(connection, sendId)
            if (!isCurrentBitwardenSendRequest(requestToken)) return@launchBitwardenSend
            updateBitwardenSendPreferences(
                bitwardenSendPreferences.copy(
                    connection = updatedConnection,
                    cachedItems = bitwardenSendPreferences.cachedItems.filterNot { it.id == sendId },
                    pendingOperation = null,
                ),
            )
            bitwardenSendMessage = "Bitwarden Send deleted"
        }
    }

    fun disconnectBitwardenSend() {
        if (bitwardenSendBusy || bitwardenSendWriteFrozen) return
        cancelBitwardenSendLogin()
        launchBitwardenSend { updateBitwardenSendPreferences(BitwardenSendPreferences()) }
    }

    fun useBitwardenAccountForSend(identity: String) {
        if (bitwardenSendBusy || bitwardenSendWriteFrozen || providers.busy) return
        launchBitwardenSend { token ->
            val result = providers.performSend(identity, com.monicapass.kmp.providers.bitwarden.BitwardenAccountSendCommand.Sync)
            if (!isCurrentBitwardenSendRequest(token)) return@launchBitwardenSend
            updateBitwardenSendPreferences(BitwardenSendPreferences(connection = result.connection,
                cachedItems = result.items, lastSyncAtEpochMillis = nowEpochMillis(), providerAccountIdentity = identity))
        }
    }

    private suspend fun bindSendAccount(): String? {
        val identity = com.monicapass.kmp.providers.bitwarden.resolveSendAccount(bitwardenSendPreferences, providers.connections)
        check(identity == null || providers.sendAccounts.any { it.account.providerIdentity() == identity }) {
            "Send account requires review or authentication"
        }
        if (identity != null && identity != bitwardenSendPreferences.providerAccountIdentity) {
            updateBitwardenSendPreferences(bitwardenSendPreferences.copy(providerAccountIdentity = identity))
        }
        return identity
    }

    private suspend fun recordSendSubmission(token: Long, action: String, title: String, sendId: String? = null) {
        check(isCurrentBitwardenSendRequest(token) && !bitwardenSendWriteFrozen)
        bindSendAccount()
        val pending = com.monicapass.kmp.send.BitwardenSendPendingOperation(createItemId(), action, title,
            sendId, nowEpochMillis(), bitwardenSends.mapTo(hashSetOf()) { it.id })
        updateBitwardenSendPreferences(bitwardenSendPreferences.copy(pendingOperation = pending))
        bitwardenSendReviewReady = false
        currentCoroutineContext().ensureActive()
        check(isCurrentBitwardenSendRequest(token))
    }

    fun acknowledgeReviewedSendSubmission() {
        val pending = bitwardenSendPreferences.pendingOperation ?: return
        if (bitwardenSendBusy || !bitwardenSendReviewReady) return
        launchBitwardenSend {
            updateBitwardenSendPreferences(bitwardenSendPreferences.copy(pendingOperation = null,
                reviewedOperations = bitwardenSendPreferences.reviewedOperations + pending))
            bitwardenSendReviewReady = false
        }
    }

    fun editBitwardenSend(expected: BitwardenSendItem, draft: com.monicapass.kmp.send.BitwardenSendEditDraft) {
        val connection = bitwardenSendConnection ?: return
        if (bitwardenSendBusy || bitwardenSendWriteFrozen || expected !in bitwardenSends ||
            !draft.valid(nowEpochMillis(), expected.isTextType)) return
        launchBitwardenSend { token ->
            recordSendSubmission(token, "edit", expected.name, expected.id)
            val result = bindSendAccount()?.let {
                val shared = providers.performSend(it, com.monicapass.kmp.providers.bitwarden.BitwardenAccountSendCommand.Edit(expected, draft, nowEpochMillis()), connection)
                com.monicapass.kmp.send.BitwardenSendCreateResult(shared.connection, shared.items.single())
            } ?: bitwardenSendService.editSend(connection, expected, draft, nowEpochMillis())
            if (!isCurrentBitwardenSendRequest(token)) return@launchBitwardenSend
            updateBitwardenSendPreferences(bitwardenSendPreferences.copy(connection = result.connection,
                cachedItems = bitwardenSends.map { if (it.id == expected.id) result.item else it }, pendingOperation = null))
            bitwardenSendMessage = "Bitwarden Send updated"
        }
    }

    fun cancelBitwardenSendLogin() {
        bitwardenSendReviewReady = false
        bitwardenSendLoginChallenge?.pendingSessionId?.let(bitwardenSendService::cancel)
        bitwardenSendRequestToken++
        bitwardenSendJob?.cancel()
        bitwardenSendJob = null
        bitwardenSendBusy = false
        bitwardenSendError = null
        bitwardenSendMessage = null
        bitwardenSendLoginChallenge = null
        bitwardenSendCaptchaMessage = null
        bitwardenSendCaptchaSiteKey = null
    }

    fun clearBitwardenSendResult() {
        bitwardenSendError = null
        bitwardenSendMessage = null
    }

    fun checkForUpdates() {
        if (!updateDelivery.isAvailable || updateCheckStatus == UpdateCheckStatus.CHECKING) return
        updateCheckStatus = UpdateCheckStatus.CHECKING
        updateRelease = null
        updateCheckError = null
        launchInSession {
            updateDelivery.checkLatestRelease(CURRENT_VERSION)
                .onSuccess { release ->
                    updateRelease = release
                    updateCheckStatus = when {
                        !release.channelAvailable -> UpdateCheckStatus.CHANNEL_UNAVAILABLE
                        release.isUpdateAvailable -> UpdateCheckStatus.AVAILABLE
                        release.downloadUrl == null && com.monicapass.kmp.platform.compareReleaseVersions(release.latestVersion, release.currentVersion) > 0 -> UpdateCheckStatus.PLATFORM_UNAVAILABLE
                        else -> UpdateCheckStatus.UP_TO_DATE
                    }
                }
                .onFailure { failure ->
                    updateCheckError = failure.message ?: "Update check failed"
                    updateCheckStatus = UpdateCheckStatus.FAILED
                }
        }
    }

    private fun launchBitwardenSend(block: suspend (Long) -> Unit) {
        if (!sendForeground || !isUnlocked) return
        val requestToken = ++bitwardenSendRequestToken
        bitwardenSendBusy = true
        bitwardenSendError = null
        bitwardenSendMessage = null
        bitwardenSendCaptchaMessage = null
        bitwardenSendCaptchaSiteKey = null
        bitwardenSendJob = launchInSession {
            try {
                block(requestToken)
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Throwable) {
                if (isCurrentBitwardenSendRequest(requestToken)) {
                    bitwardenSendError = failure.message ?: "Bitwarden Send operation failed"
                }
            } finally {
                if (requestToken == bitwardenSendRequestToken) {
                    bitwardenSendBusy = false
                    bitwardenSendJob = null
                }
            }
        }
    }

    private suspend fun handleBitwardenLoginResult(
        requestToken: Long,
        result: BitwardenLoginResult,
    ) {
        if (!isCurrentBitwardenSendRequest(requestToken)) {
            if (result is BitwardenLoginResult.ChallengeRequired) {
                bitwardenSendService.cancel(result.challenge.pendingSessionId)
            }
            return
        }
        when (result) {
            is BitwardenLoginResult.Ready -> {
                bitwardenSendLoginChallenge?.pendingSessionId?.let(bitwardenSendService::cancel)
                bitwardenSendLoginChallenge = null
                updateBitwardenSendPreferences(
                    BitwardenSendPreferences(connection = result.connection),
                )
                if (!isCurrentBitwardenSendRequest(requestToken)) return
                val synced = bindSendAccount()?.let { identity ->
                    val shared = providers.performSend(identity, com.monicapass.kmp.providers.bitwarden.BitwardenAccountSendCommand.Sync, result.connection)
                    com.monicapass.kmp.send.BitwardenSendSyncResult(shared.connection, shared.items)
                } ?: bitwardenSendService.sync(result.connection)
                if (!isCurrentBitwardenSendRequest(requestToken)) return
                updateBitwardenSendPreferences(
                    bitwardenSendPreferences.copy(
                        connection = synced.connection,
                        cachedItems = synced.items,
                        lastSyncAtEpochMillis = nowEpochMillis(),
                    ),
                )
                bitwardenSendMessage = "Bitwarden connected"
            }
            is BitwardenLoginResult.ChallengeRequired -> {
                bitwardenSendLoginChallenge = result.challenge
            }
            is BitwardenLoginResult.CaptchaRequired -> {
                bitwardenSendLoginChallenge?.pendingSessionId?.let(bitwardenSendService::cancel)
                bitwardenSendLoginChallenge = null
                bitwardenSendCaptchaMessage = result.message
                bitwardenSendCaptchaSiteKey = result.siteKey
            }
            is BitwardenLoginResult.Failure -> {
                bitwardenSendError = result.message
                if (!result.retryable) {
                    bitwardenSendLoginChallenge?.pendingSessionId?.let(bitwardenSendService::cancel)
                    bitwardenSendLoginChallenge = null
                }
            }
        }
    }

    private suspend fun updateBitwardenSendPreferences(preferences: BitwardenSendPreferences) {
        val generation = vault.sessionGeneration
        vault.saveSendPreferences(preferences, generation, bitwardenSendPreferences)
        currentCoroutineContext().ensureActive()
        check(isUnlocked && generation == vault.sessionGeneration)
        bitwardenSendPreferences = preferences
    }

    private fun isCurrentBitwardenSendRequest(requestToken: Long): Boolean =
        requestToken == bitwardenSendRequestToken && isUnlocked && sendForeground

    var sendForeground by mutableStateOf(true)
        private set
    fun updateSendForeground(foreground: Boolean) {
        if (sendForeground == foreground) return
        sendForeground = foreground
        if (!foreground) cancelBitwardenSendLogin()
    }

    fun selectSteamNetworkItem(itemId: String?) {
        cancelSteamAuthentication()
        steamNetworkItemId = itemId
        clearSteamNetworkResults()
    }

    fun clearSteamNetworkResults() {
        steamNetworkRequestToken++
        steamNetworkJob?.cancel(); steamNetworkJob = null
        steamReviewReady = emptySet()
        steamNetworkBusy = false
        steamNativeReloadRequested = false
        steamNetworkError = null
        steamNetworkMessage = null
        steamConfirmations = emptyList()
        steamPendingLogins = emptyList()
        steamAuthorizedDevices = emptyList()
        steamInventoryOverview = null
        steamInventoryPage = null
        steamMarketPrice = null
        steamMarketPriceTarget = null
        steamMarketHistory = emptyList()
        steamMarketHistoryTarget = null
        steamMarketListings = null
        steamMarketSellResult = null
        steamBatchQuotes = emptyList()
    }

    var steamBatchQuotes by mutableStateOf<List<com.monicapass.kmp.steam.SteamItemQuote>>(emptyList())
        private set
    private var steamBatchQuoteToken: Long? = null

    fun cancelSteamBatchQuotes() {
        if (steamBatchQuoteToken == steamNetworkRequestToken) {
            steamNetworkRequestToken++
            steamNetworkJob?.cancel(); steamNetworkJob = null; steamNetworkBusy = false
        }
        steamBatchQuoteToken = null
    }

    fun loadSteamBatchQuotes(itemId: String, items: List<SteamInventoryItem>, wallet: com.monicapass.kmp.steam.SteamWalletInfo) {
        val reviewed = items.toList()
        if (reviewed.isEmpty() || reviewed.size > 100 || steamNetworkItemId != itemId || wallet.currencyCode == null) return
        launchSteamNetwork { token ->
            steamBatchQuoteToken = token
            val session = requireNotNull(steamSession(itemId))
            steamBatchQuotes = emptyList()
            try { for (item in reviewed) {
                check(steamInventoryOverview?.wallet == wallet && item in steamInventoryPage?.items.orEmpty())
                val price = steamCommunityService.fetchMarketPrice(item.appId, item.marketHashName, wallet.currency)
                val history = steamCommunityService.fetchMarketHistory(session, item.appId, item.marketHashName)
                check(isCurrentSteamRequest(token) && steamSession(itemId) == session && steamInventoryOverview?.wallet == wallet)
                steamBatchQuotes = steamBatchQuotes + com.monicapass.kmp.steam.SteamItemQuote(item, wallet, price, history)
            } } finally { if (steamBatchQuoteToken == token) steamBatchQuoteToken = null }
        }
    }

    fun refreshSteamPendingLogins(itemId: String) = launchSteamNetwork { token ->
        val session = requireNotNull(steamSession(itemId))
        val rows = steamAccountSecurityService.pendingLogins(session)
        if (!isCurrentSteamRequest(token) || steamSession(itemId) != session) return@launchSteamNetwork
        steamNetworkItemId = itemId
        steamPendingLogins = rows
        markSteamReview(itemId, "login")
        steamNetworkMessage = "completed"
    }

    fun inspectSteamLoginQr(itemId: String, raw: String) = launchSteamNetwork { token ->
        val session = requireNotNull(steamSession(itemId))
        val row = steamAccountSecurityService.inspectQr(session, raw)
        if (!isCurrentSteamRequest(token) || steamSession(itemId) != session) return@launchSteamNetwork
        steamNetworkItemId = itemId
        steamPendingLogins = listOf(row)
    }

    fun respondSteamLogin(itemId: String, login: com.monicapass.kmp.steam.SteamPendingLogin, approve: Boolean, password: String) =
        launchSteamMutation(itemId, if (approve) "login-approve" else "login-reject", login.clientId, login.deviceName, password,
            valid = { login in steamPendingLogins && steamSession(itemId)?.sharedSecret?.isNotBlank() == true }) { session, current ->
            steamAccountSecurityService.respondLogin(session, login, approve); current()
            steamPendingLogins = steamPendingLogins.filterNot { it.clientId == login.clientId }
        }

    fun refreshSteamAuthorizedDevices(itemId: String) = launchSteamNetwork { token ->
        val session = requireNotNull(steamSession(itemId))
        val rows = steamAccountSecurityService.authorizedDevices(session)
        if (!isCurrentSteamRequest(token) || steamSession(itemId) != session) return@launchSteamNetwork
        steamNetworkItemId = itemId
        steamAuthorizedDevices = rows
        markSteamReview(itemId, "device")
        steamNetworkMessage = "completed"
    }

    fun revokeSteamDevice(itemId: String, device: com.monicapass.kmp.steam.SteamAuthorizedDevice,
        accountName: String, steamPassword: String, password: String) =
        launchSteamMutation(itemId, "revoke-device", device.tokenId, device.description, password,
            valid = { !device.isCurrent && device in steamAuthorizedDevices && steamSession(itemId)?.sharedSecret?.isNotBlank() == true &&
                accountName.isNotBlank() && steamPassword.isNotBlank() }) { session, current ->
            steamAuthenticationService.revokeDevice(session, device.tokenId, accountName, steamPassword); current()
            steamAuthorizedDevices = steamAuthorizedDevices.filterNot { it.tokenId == device.tokenId }
        }

    fun removeSteamAuthenticator(itemId: String, password: String) =
        launchSteamMutation(itemId, "remove-authenticator", "authenticator", steamSession(itemId)?.steamId.orEmpty(), password,
            valid = { steamSession(itemId)?.revocationCode?.isNotBlank() == true }) { session, current ->
            steamAccountSecurityService.removeAuthenticator(session); current()
        }

    fun refreshSteamConfirmations(itemId: String) = launchSteamNetwork { requestToken ->
        val session = requireNotNull(steamSession(itemId)) { "Steam 项目缺少会话字段" }
        val result = steamCommunityService.fetchConfirmations(session, nowEpochMillis() / 1_000L)
        if (!isCurrentSteamRequest(requestToken)) return@launchSteamNetwork
        steamNetworkItemId = itemId
        steamConfirmations = result
        markSteamReview(itemId, "confirmation")
        steamNetworkMessage = "completed"
    }

    fun respondSteamConfirmation(itemId: String, confirmation: SteamConfirmation, accept: Boolean, password: String) =
        respondSteamConfirmations(itemId, listOf(confirmation), accept, password)

    fun respondSteamConfirmations(itemId: String, confirmations: List<SteamConfirmation>, accept: Boolean, password: String) =
        launchSteamMutations(itemId, confirmations.map { confirmation ->
            SteamMutation(if (accept) "confirmation-allow" else "confirmation-reject", confirmation.id, confirmation.headline,
                valid = { confirmation in steamConfirmations }) { session, current ->
                check(steamCommunityService.respondConfirmation(session, confirmation, accept, nowEpochMillis() / 1_000L)); current()
                steamConfirmations = steamConfirmations.filterNot { it.id == confirmation.id }
            }
        }, password)

    fun refreshSteamInventory(itemId: String) = launchSteamNetwork { requestToken ->
        val session = requireNotNull(steamSession(itemId)) { "Steam 项目缺少社区会话" }
        val result = steamCommunityService.fetchInventoryOverview(session)
        if (!isCurrentSteamRequest(requestToken)) return@launchSteamNetwork
        steamNetworkItemId = itemId
        steamInventoryOverview = result
        steamInventoryPage = null
        steamNetworkMessage = "completed"
    }

    fun loadSteamInventory(itemId: String, appId: Int, contextId: String, startAssetId: String? = null) = launchSteamNetwork { requestToken ->
        val session = requireNotNull(steamSession(itemId)) { "Steam 项目缺少社区会话" }
        val result = steamCommunityService.fetchInventory(
            session = session,
            appId = appId,
            contextId = contextId,
            startAssetId = startAssetId,
        )
        if (!isCurrentSteamRequest(requestToken)) return@launchSteamNetwork
        steamNetworkItemId = itemId
        val previous = steamInventoryPage
        steamInventoryPage = if (startAssetId != null && previous?.lastAssetId == startAssetId &&
            previous.items.all { it.appId == appId && it.contextId == contextId })
            result.copy(items = (previous.items + result.items).distinctBy { it.assetId }) else result
        steamNetworkMessage = "completed"
    }

    var steamMarketPriceTarget by mutableStateOf<Pair<Int, String>?>(null)
        private set
    var steamMarketHistoryTarget by mutableStateOf<Pair<Int, String>?>(null)
        private set

    fun loadSteamMarketPrice(appId: Int, marketHashName: String) = launchSteamNetwork { requestToken ->
        val wallet = requireNotNull(steamInventoryOverview?.wallet)
        check(wallet.currencyCode != null)
        steamMarketPrice = null; steamMarketPriceTarget = null
        val result = steamCommunityService.fetchMarketPrice(appId, marketHashName, wallet.currency)
        if (!isCurrentSteamRequest(requestToken)) return@launchSteamNetwork
        check(steamInventoryOverview?.wallet == wallet)
        steamMarketPrice = result
        steamMarketPriceTarget = appId to marketHashName
        steamNetworkMessage = "completed"
    }

    fun refreshSteamMarket(itemId: String, start: Int = 0) = launchSteamNetwork { requestToken ->
        val previous = steamMarketListings
        require(start == 0 || (steamNetworkItemId == itemId && previous?.hasMore == true && previous.nextStart == start))
        val session = requireNotNull(steamSession(itemId)) { "Steam 项目缺少社区会话" }
        val result = steamCommunityService.fetchMyListings(session, start = start)
        if (!isCurrentSteamRequest(requestToken)) return@launchSteamNetwork
        steamNetworkItemId = itemId
        steamMarketListings = if (start > 0 && previous != null) result.copy(items =
            (previous.items + result.items).distinctBy { it.listingId }) else result
        steamMarketHistory = emptyList()
        if (start == 0) markSteamReview(itemId, "market")
        steamNetworkMessage = "completed"
    }

    fun loadSteamMarketHistory(itemId: String, appId: Int, marketHashName: String) = launchSteamNetwork { requestToken ->
        steamMarketHistory = emptyList(); steamMarketHistoryTarget = null
        val session = requireNotNull(steamSession(itemId)) { "Steam 项目缺少社区会话" }
        val result = steamCommunityService.fetchMarketHistory(session, appId, marketHashName)
        if (!isCurrentSteamRequest(requestToken)) return@launchSteamNetwork
        steamNetworkItemId = itemId
        steamMarketHistory = result
        steamMarketHistoryTarget = appId to marketHashName
        steamNetworkMessage = "completed"
    }

    fun sellSteamInventoryItem(itemId: String, item: SteamInventoryItem, priceReceive: Int, reviewedWallet: com.monicapass.kmp.steam.SteamWalletInfo, password: String) =
        sellSteamInventoryItems(itemId, listOf(com.monicapass.kmp.steam.SteamSaleEntry(item, priceReceive)), reviewedWallet, password)

    fun sellSteamInventoryItems(itemId: String, entries: List<com.monicapass.kmp.steam.SteamSaleEntry>,
        wallet: com.monicapass.kmp.steam.SteamWalletInfo, password: String) =
        launchSteamMutations(itemId, entries.map { (item, price) ->
            SteamMutation("sell", "${item.appId}/${item.contextId}/${item.assetId}", item.name, price,
                valid = { steamInventoryOverview?.wallet == wallet && item in steamInventoryPage?.items.orEmpty() &&
                    item.marketable && item.tradable && item.amount > 0 &&
                    com.monicapass.kmp.steam.SteamBatchPricing.buyerPays(price, wallet, item.publisherFeePercent) != null }) { session, current ->
                val result = steamCommunityService.sellInventoryItem(session, item, price)
                current(); check(result.success)
                steamMarketSellResult = result
                steamInventoryPage = steamInventoryPage?.let { page -> page.copy(items = page.items.mapNotNull { row ->
                    if (row != item) row else if (row.amount > 1) row.copy(amount = row.amount - 1) else null
                }, totalCount = (page.totalCount - 1).coerceAtLeast(0)) }
            }
        }, password)

    fun cancelSteamMarketListing(itemId: String, listing: SteamMarketListing, password: String) =
        cancelSteamMarketListings(itemId, listOf(listing), password)

    fun cancelSteamMarketListings(itemId: String, listings: List<SteamMarketListing>, password: String) =
        launchSteamMutations(itemId, listings.map { listing ->
            SteamMutation("cancel-listing", listing.listingId, listing.name,
                valid = { listing in steamMarketListings?.items.orEmpty() && listing.active }) { session, current ->
                check(steamCommunityService.cancelMarketListing(session, listing)); current()
                steamMarketListings = steamMarketListings?.let { it.copy(items = it.items.filterNot { row -> row.listingId == listing.listingId },
                    totalActive = (it.totalActive - 1).coerceAtLeast(0)) }
            }
        }, password)

    private class SteamMutation(val action: String, val targetId: String, val title: String, val price: Int? = null,
        val valid: () -> Boolean, val execute: suspend (SteamSession, () -> Unit) -> Unit)

    private fun launchSteamMutation(itemId: String, action: String, targetId: String, title: String, password: String,
        price: Int? = null, valid: () -> Boolean, execute: suspend (SteamSession, () -> Unit) -> Unit) =
        launchSteamMutations(itemId, listOf(SteamMutation(action, targetId, title, price, valid, execute)), password)

    private fun launchSteamMutations(itemId: String, actions: List<SteamMutation>, password: String) {
        val expectedSession = steamSession(itemId) ?: return
        if (actions.isEmpty() || actions.size > 100 || actions.map { it.action to it.targetId }.distinct().size != actions.size ||
            pendingSteamAction(itemId) != null || steamNetworkItemId != itemId || actions.any { !it.valid() }) return
        launchSteamNetwork { token ->
            check(verifyOperationPassword(password))
            fun requireCurrent() = check(isCurrentSteamRequest(token) && steamNetworkItemId == itemId && steamSession(itemId) == expectedSession)
            requireCurrent()
            check(actions.all { it.valid() })
            // Each member is its own durable intent. A failed/unknown member stops the loop;
            // acknowledged earlier members stay applied and later members never start.
            for (action in actions) {
                currentCoroutineContext().ensureActive()
                requireCurrent()
                check(pendingSteamAction(itemId) == null && action.valid())
                val intent = com.monicapass.kmp.steam.SteamOperationIntent(createItemId(), itemId, expectedSession.steamId,
                    action.action, action.targetId, action.title, nowEpochMillis(), action.price, steamInventoryOverview?.wallet?.currency)
                val sourcedIntent = intent.copy(sourceKey = steamSourceKey(itemId))
                saveSteamJournal(steamOperations.copy(pending = steamOperations.pending + sourcedIntent))
                requireCurrent()
                check(action.valid())
                validateSteamSource(itemId); requireCurrent()
                action.execute(expectedSession, ::requireCurrent)
                currentCoroutineContext().ensureActive()
                requireCurrent()
                saveSteamJournal(steamOperations.copy(pending = steamOperations.pending.filterNot { it.id == intent.id }))
            }
            steamNetworkMessage = "completed"
        }
    }

    private fun markSteamReview(itemId: String, list: String) {
        pendingSteamAction(itemId)?.let { pending ->
            if (pending.sourceKey != steamSourceKey(itemId)) return
            if ((pending.action.startsWith("confirmation-") && list == "confirmation") ||
                (pending.action in setOf("sell", "cancel-listing") && list == "market") ||
                (pending.action.startsWith("login-") && list == "login") ||
                (pending.action in setOf("remove-authenticator", "revoke-device") && list == "device")) steamReviewReady += pending.id
        }
    }

    fun acknowledgeSteamReview(itemId: String) {
        val pending = pendingSteamAction(itemId) ?: return
        if (pending.id !in steamReviewReady || pending.sourceKey != steamSourceKey(itemId)) return
        launchSteamNetwork {
            check(pending == pendingSteamAction(itemId) && pending.id in steamReviewReady)
            saveSteamJournal(steamOperations.copy(pending = steamOperations.pending - pending,
                reviewed = steamOperations.reviewed + pending))
            steamReviewReady -= pending.id
        }
    }

    private suspend fun saveSteamJournal(value: com.monicapass.kmp.steam.SteamOperationJournal) {
        val generation = vault.sessionGeneration
        vault.saveSteamOperations(value, steamOperations, generation)
        currentCoroutineContext().ensureActive()
        check(isUnlocked && generation == vault.sessionGeneration)
        steamOperations = value
    }

    private fun launchSteamNetwork(nativeReload: Boolean = false, block: suspend (Long) -> Unit) {
        if (steamNetworkBusy || steamAuthBusy || !steamForeground || !isUnlocked) return
        val requestToken = ++steamNetworkRequestToken
        steamNativeReloadRequested = nativeReload
        steamNetworkBusy = true
        steamNetworkError = null
        steamNetworkMessage = null
        steamNetworkJob = launchInSession {
            try {
                steamNetworkItemId?.let { validateSteamSource(it) }
                block(requestToken)
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Throwable) {
                if (isCurrentSteamRequest(requestToken)) {
                    steamNetworkError = failure.message ?: "Steam 网络操作失败"
                    rejectNativeSteamSource(failure)
                }
            } finally {
                if (requestToken == steamNetworkRequestToken) {
                    steamNetworkBusy = false; steamNativeReloadRequested = false; steamNetworkJob = null
                }
            }
        }
    }

    private fun isCurrentSteamRequest(requestToken: Long): Boolean =
        requestToken == steamNetworkRequestToken && isUnlocked && steamForeground && (steamNativeSource == null || steamNativeSourceCurrent)

    fun dismissQrImport() {
        pendingQrImport = null
    }

    fun confirmQrImport() {
        val preview = pendingQrImport ?: return
        pendingQrImport = null
        launchInSession {
            persistOperation {
                when (preview) {
                    is QrImportPreview.Authenticator -> vault.saveSecureItem(preview.item, nowEpochMillis())
                    is QrImportPreview.Password -> vault.saveEntry(preview.entry, nowEpochMillis())
                    is QrImportPreview.AuthenticatorBatch -> error("Batch import requires review")
                }
                refreshAll()
            }
        }
    }

    fun importPendingShare() {
        if (exchangeBusy || !isUnlocked || fileReview != null) return
        val input = pendingShareInput ?: return
        val ownsBytes = input === ownedDesktopDrop
        if (ownsBytes) ownedDesktopDrop = null
        pendingShareInput = null
        pendingQrImport = null
        previewFile(PortableImportMode.MERGE, onCompletion = { if (ownsBytes) input.bytes?.fill(0) }) {
            val bytes = input.bytes?.let { if (ownsBytes) it else it.copyOf() }
                ?: input.text?.encodeToByteArray() ?: throw TransferBlocked(TransferIssue.INCOMPLETE)
            ExchangeFile(input.fileName ?: input.mimeType, bytes, input.mimeType)
        }
    }

    fun clearAccessError() {
        accessError = null
    }

    fun clearOperationError() {
        operationError = null
    }

    fun clearExchangeResult() {
        importFeedback = false
        exchangeMessage = null
        exchangeError = null
        localSteamExchangeIsExport = false
    }

    fun exportEncryptedBackup() = launchExchange {
        val bytes = vault.exportEncryptedBackup()
        fileGateway.save(
            ExchangeSaveRequest(
                suggestedName = "monica-backup-${nowEpochMillis()}.mkv",
                bytes = bytes,
                mimeType = "application/octet-stream",
            ),
        )?.let { "加密备份已保存\n$it" }
    }

    internal fun chooseRestoreBackup() {
        if (exchangeBusy || !isUnlocked) return
        cancelFileReview()
        val request = fileReviewRequest
        launchExchange(importing = true) {
            val target = vault.importTarget(forRestore = true)
            val file = fileGateway.openBounded(listOf(BACKUP_FILE_TYPE), ExchangeReadLimits.BACKUP) ?: return@launchExchange null
            if (request == fileReviewRequest && target.generation == vault.sessionGeneration && isUnlocked)
                fileReview = FileImportReview.Backup(file.displayName, file.modifiedMillis, target, file.bytes)
            else file.bytes.fill(0)
            null
        }
    }

    internal fun chooseImportFile(mode: PortableImportMode) = previewFile(mode) {
        fileGateway.openBounded(listOf(JSON_FILE_TYPE, CSV_FILE_TYPE), ExchangeReadLimits.JSON)
    }

    private suspend fun chooseKeyFile() = fileGateway.openBounded(
        listOf(ExchangeFileType("KeePass", listOf("*"), listOf("*/*"))), ExchangeReadLimits.ATTACHMENT,
    )?.bytes

    internal fun chooseTransferFile(source: TransferFormat, mode: PortableImportMode, password: String = "", useKey: Boolean = false) {
        var key: ByteArray? = null
        previewFile(mode, onCompletion = { key?.fill(0) }, decode = { file, target, now ->
            vault.reviewSelectedFile(source, file, password, key, mode, target, now)
        }) {
            if (source == TransferFormat.KDBX && useKey) key = chooseKeyFile() ?: return@previewFile null
            val type = when (source) {
                TransferFormat.MONICA_ZIP -> ExchangeFileType("ZIP", listOf("zip", "enc.zip"), listOf("application/zip", "application/octet-stream"))
                TransferFormat.KDBX -> KDBX_FILE_TYPE
                TransferFormat.ONE_PASSWORD -> ExchangeFileType("1Password", listOf("1pux"), listOf("application/zip", "application/octet-stream"))
                TransferFormat.BITWARDEN_JSON, TransferFormat.AEGIS -> JSON_FILE_TYPE
                TransferFormat.STRATUM -> ExchangeFileType("Stratum", listOf("stratum", "txt", "html"), listOf("application/octet-stream", "application/json", "text/plain", "text/html"))
                in TransferFormat.csv -> CSV_FILE_TYPE
                else -> error("Invalid import format")
            }
            fileGateway.openBounded(listOf(type), ExchangeReadLimits.forSelection(listOf(type), null))
        }
    }

    internal fun scanGoogleTransfer() {
        if (!isUnlocked || exchangeBusy) return
        cancelFileReview()
        val request = fileReviewRequest
        launchExchange(importing = true) {
            val target = vault.importTarget()
            val pages = mutableMapOf<Int, MigrationPage>()
            var total = 0
            try {
                do {
                    val payload = qrScanner.scan() ?: return@launchExchange null
                    if (request != fileReviewRequest || !isUnlocked || target.generation != vault.sessionGeneration) return@launchExchange null
                    val page = parseMigrationPage(payload)
                    val first = pages.values.firstOrNull() ?: page
                    require(page.size == first.size && page.id == first.id && (page.size == 1 || page.id != null))
                    val previous = pages.put(page.index, page)
                    require(previous == null || previous.items == page.items)
                    if (previous == null) total += page.items.size
                    require(total <= 5120)
                } while (pages.size < page.size)
                val now = nowEpochMillis()
                val items = (0 until pages.size).flatMap { pages.getValue(it).items }.map {
                    VaultSecureItem(vault.createEntryId(), VaultSecureItemType.AUTHENTICATOR, it.title,
                        authenticator = it.data, createdAtEpochMillis = now, updatedAtEpochMillis = now)
                }
                previewAuthenticatorMigration(items, null, false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                throw TransferBlocked(TransferIssue.INCOMPLETE)
            }
            null
        }
    }

    private fun previewFile(
        mode: PortableImportMode,
        onCompletion: () -> Unit = {},
        decode: suspend (ExchangeFile, ImportTarget, Long) -> FileImportReview.Records = { file, target, now ->
            vault.reviewImportFile(file, mode, target, now)
        },
        select: suspend () -> ExchangeFile?,
    ) {
        if (exchangeBusy || !isUnlocked) { onCompletion(); return }
        cancelFileReview()
        val request = fileReviewRequest
        launchExchange(onCompletion, importing = true) {
            val target = vault.importTarget()
            if (request != fileReviewRequest) return@launchExchange null
            val file = select() ?: return@launchExchange null
            try {
                if (request != fileReviewRequest || !isUnlocked) return@launchExchange null
                val now = nowEpochMillis()
                val review = withContext(startupProbeContext) { decode(file, target, now) }
                if (request == fileReviewRequest && isUnlocked && target.generation == vault.sessionGeneration)
                    fileReview = review
            } finally { file.bytes.fill(0) }
            null
        }
    }

    internal fun confirmFileReview(review: FileImportReview, password: String = "") {
        if (fileReview !== review || exchangeBusy) return
        fileReview = null
        launchExchange(onCompletion = review::clear, importing = true) {
            when (review) {
                is FileImportReview.Backup -> {
                    require(password.isNotBlank())
                    when (val result = vault.restoreEncryptedBackup(review.bytes, password, target = review.target)) {
                        VaultRestoreResult.Success -> {
                            pendingNoteDrafts.clear()
                            loadUnlockedEntries()
                            "备份已恢复"
                        }
                        VaultRestoreResult.InvalidCredentials -> error("备份主密码错误")
                        is VaultRestoreResult.Corrupted -> error("备份文件损坏：${result.message}")
                        is VaultRestoreResult.StorageFailure -> error(result.message)
                    }
                }
                is FileImportReview.Records -> {
                    if (review.blocked) throw TransferBlocked(TransferIssue.INCOMPLETE)
                    if (review.format == ImportFormat.PASSWORD_CSV) {
                        vault.importPasswordRows(review.data.entries, review.replace, review.target, nowEpochMillis())
                    } else {
                        vault.importPortableData(review.data, review.mode, nowEpochMillis(), review.target)
                    }
                    refreshAll()
                    getString(Res.string.import_data_success_normal, review.count)
                }
            }
        }
    }

    fun exportPortableJson() = launchExchange {
        val data = vault.exportPortableData(nowEpochMillis())
        fileGateway.save(
            ExchangeSaveRequest(
                suggestedName = "monica-portable-${nowEpochMillis()}.json",
                bytes = PortableVaultCodec.encode(data),
                mimeType = "application/json",
            ),
        )?.let { "Portable JSON 已保存；文件包含明文敏感数据\n$it" }
    }

    internal fun exportSelected(
        format: TransferFormat, password: String, protection: AndroidBackupFormat?, useKey: Boolean,
        selected: List<VaultSecureItem>, onPages: (List<String>) -> Unit,
    ) = launchExchange {
        val target = vault.importTarget()
        val now = nowEpochMillis()
        val key = if (format == TransferFormat.EXPORT_KDBX && useKey) chooseKeyFile() ?: return@launchExchange null else null
        var output: ExchangeSaveRequest? = null
        try {
            if (vault.importTarget() != target) throw TransferBlocked(TransferIssue.CHANGED)
            val snapshot = if (format == TransferFormat.ZIP_BACKUP || format == TransferFormat.EXPORT_KDBX)
                vault.exportPortableData(now) else null
            if (snapshot == null) {
                val eligible = format.eligibleAuthenticators(secureItems)
                require(selected.isNotEmpty() && eligible.containsAll(selected))
                if (format != TransferFormat.STEAM_MAFILE) require(eligible == selected)
            }
            val pages = withContext(startupProbeContext) {
                val accounts = selected.map { requireNotNull(it.authenticator) }
                output = when (format) {
                    TransferFormat.ZIP_BACKUP -> {
                        val suffix = if (protection == null) "zip" else "enc.zip"
                        ExchangeSaveRequest("monica-$now.$suffix", makeAndroidZip(requireNotNull(snapshot), password, protection), "application/zip")
                    }
                    TransferFormat.EXPORT_KDBX -> ExchangeSaveRequest("monica-$now.kdbx",
                        encodeAndroidKdbx(requireNotNull(snapshot), KdbxCredentials(password.ifEmpty { null }, key)), "application/x-keepass2")
                    TransferFormat.TOTP_CSV -> ExchangeSaveRequest("totp-$now.csv", totpCsv(accounts), "text/csv")
                    TransferFormat.STEAM_MAFILE -> if (selected.size == 1) ExchangeSaveRequest(
                        LocalSteamFileCodec.fileName(selected.single()), LocalSteamFileCodec.encode(selected.single()), "application/json",
                    ) else ExchangeSaveRequest("steam-$now.zip", steamArchive(selected), "application/zip")
                    TransferFormat.GOOGLE_OTP_QR -> return@withContext googleMigrationPages(accounts)
                    else -> error("Invalid export format")
                }
                null
            }
            currentCoroutineContext().ensureActive()
            if (!isUnlocked || vault.importTarget() != target) throw TransferBlocked(TransferIssue.CHANGED)
            if (pages != null) {
                onPages(pages)
                return@launchExchange null
            }
            fileGateway.save(checkNotNull(output))?.let { getString(Res.string.export_data_success) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (blocked: TransferBlocked) {
            throw blocked
        } catch (_: Exception) {
            error(getString(Res.string.export_data_error))
        } finally {
            key?.fill(0)
            output?.bytes?.fill(0)
        }
    }

    fun exportAndroidBackup(password: String, enhanced: Boolean = true) = launchExchange {
        require(password.isNotBlank()) { "请输入备份密码" }
        val data = vault.exportPortableData(nowEpochMillis())
        val zip = com.monicapass.kmp.exchange.encodeAndroidArchive(data)
        val encrypted = try {
            com.monicapass.kmp.exchange.AndroidBackupEncryption.encrypt(zip, password,
                if (enhanced) com.monicapass.kmp.exchange.AndroidBackupFormat.ENHANCED_V2
                else com.monicapass.kmp.exchange.AndroidBackupFormat.COMPATIBLE_V1)
        } finally { zip.fill(0) }
        try {
            fileGateway.save(ExchangeSaveRequest("monica-android-${nowEpochMillis()}.enc.zip", encrypted, "application/zip"))
                ?.let { "Android 兼容加密备份已保存\n$it" }
        } finally { encrypted.fill(0) }
    }

    internal var bitwardenReview by mutableStateOf<BitwardenExportReview?>(null)
        private set
    private var bitwardenExportRequest = 0L

    internal fun cancelBitwardenExport() {
        bitwardenExportRequest++
        bitwardenReview = null
    }

    internal fun previewBitwardenExport() {
        if (exchangeBusy || !isUnlocked || csvReview != null || bitwardenReview != null) return
        val request = ++bitwardenExportRequest
        launchExchange {
            val review = vault.bitwardenExportReview()
            if (request == bitwardenExportRequest && isUnlocked && review.target.generation == vault.sessionGeneration) {
                bitwardenReview = review
            }
            null
        }
    }

    internal fun exportBitwardenJson(review: BitwardenExportReview, includeOtp: Boolean, includeHistory: Boolean, filePassword: String? = null) {
        if (review !== bitwardenReview || exchangeBusy || !isUnlocked || review.target.activePasswords + review.otherItems == 0) return
        cancelBitwardenExport()
        val request = bitwardenExportRequest
        launchExchange {
            var encoded: ByteArray? = null
            try {
                val now = nowEpochMillis()
                val data = vault.reviewedBitwardenLogins(review.target, now, includeOtp, includeHistory)
                withContext(startupProbeContext) {
                    val plain = BitwardenJsonCodec.encode(data)
                    encoded = if (filePassword == null) plain else try {
                        protectBitwardenJson(plain, filePassword)
                    } finally { plain.fill(0) }
                }
                currentCoroutineContext().ensureActive()
                if (request != bitwardenExportRequest || !isUnlocked || review.target.generation != vault.sessionGeneration) {
                    return@launchExchange null
                }
                fileGateway.save(ExchangeSaveRequest("monica-bitwarden-$now.json", checkNotNull(encoded), "application/json"))
                    ?.let { getString(Res.string.export_data_success) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: TransferBlocked) {
                throw failure
            } catch (_: Exception) {
                error(getString(Res.string.export_data_error))
            } finally {
                encoded?.fill(0)
            }
        }
    }

    internal var csvReview by mutableStateOf<com.monicapass.kmp.exchange.CsvExportReview?>(null)
        private set
    private var csvRequest = 0L

    internal fun cancelCsvExport() {
        csvRequest++
        csvReview = null
    }

    internal fun previewCsvExport() {
        if (bitwardenReview != null) return
        val request = ++csvRequest
        launchExchange {
            val review = vault.csvExportReview()
            if (request == csvRequest && isUnlocked && review.target.generation == vault.sessionGeneration) csvReview = review
            null
        }
    }

    internal fun exportPasswordCsv(review: com.monicapass.kmp.exchange.CsvExportReview) {
        if (csvReview !== review || exchangeBusy) return
        cancelCsvExport()
        launchExchange {
            val rows = vault.reviewedCsvEntries(review.target)
            val bytes = PasswordCsvCodec.encode(rows.map(PasswordCsvRecord::fromEntry))
            try {
                fileGateway.save(
                    ExchangeSaveRequest(
                        suggestedName = "monica-passwords-${nowEpochMillis()}.csv",
                        bytes = bytes,
                        mimeType = "text/csv",
                    ),
                )?.let { "密码 CSV 已保存；文件包含明文密码\n$it" }
            } finally { bytes.fill(0) }
        }
    }

    fun exportKeePass(password: String) = launchExchange {
        require(password.isNotBlank()) { "请输入 KDBX 密码" }
        val data = vault.exportPortableData(nowEpochMillis())
        val bytes = encodeKeePassKdbx(data, KdbxCredentials(password = password))
        fileGateway.save(
            ExchangeSaveRequest(
                suggestedName = "monica-${nowEpochMillis()}.kdbx",
                bytes = bytes,
                mimeType = "application/x-keepass2",
            ),
        )?.let { "KeePass KDBX 已保存\n$it" }
    }

    fun importKeePass(password: String, mode: PortableImportMode) = previewFile(mode, decode = { file, target, now ->
        val data = decodeKeePassKdbx(file.bytes, KdbxCredentials(password = password), now, now)
        FileImportReview.Records(file.displayName, target, ImportFormat.KEEPASS, mode, data,
            vault.reviewPortableImport(data, mode, target))
    }) {
        require(password.isNotBlank()) { "请输入 KDBX 密码" }
        fileGateway.openBounded(listOf(KDBX_FILE_TYPE), ExchangeReadLimits.BACKUP)
    }

    fun previewMonicaAndroidMigration(password: String, mode: PortableImportMode) = previewFile(mode, decode = { file, target, now ->
        vault.reviewAndroidFile(file, password, mode, target, now)
    }) {
        fileGateway.openBounded(listOf(MONICA_MIGRATION_FILE_TYPE, CSV_FILE_TYPE), ExchangeReadLimits.MIGRATION)
    }

    fun uploadWebDav(connection: WebDavConnection) = launchExchange {
        require(connection.endpoint.isNotBlank()) { "请输入 WebDAV 地址" }
        uploadRemote("webdav:${connection.endpoint}", remoteTransportFactory.webDav(connection))
    }

    fun downloadWebDav(connection: WebDavConnection, masterPassword: String) = launchExchange {
        require(masterPassword.isNotBlank()) { "请输入保险库主密码" }
        downloadRemote("webdav:${connection.endpoint}", remoteTransportFactory.webDav(connection), masterPassword)
    }

    fun uploadOneDrive(connection: OneDriveConnection) = launchExchange {
        require(connection.accessToken.isNotBlank()) { "请输入 OneDrive 访问令牌" }
        uploadRemote("onedrive", remoteTransportFactory.oneDrive(connection))
    }

    fun downloadOneDrive(connection: OneDriveConnection, masterPassword: String) = launchExchange {
        require(masterPassword.isNotBlank()) { "请输入保险库主密码" }
        downloadRemote("onedrive", remoteTransportFactory.oneDrive(connection), masterPassword)
    }

    // UI-owned jobs are revoked together, including file pickers and import previews.
    private val sessionJobs = mutableSetOf<Job>()

    internal fun launchInSession(block: suspend CoroutineScope.() -> Unit): Job {
        val generation = uiGeneration
        val job = scope.launch(start = CoroutineStart.LAZY) {
            if (generation == uiGeneration) block()
        }
        sessionJobs += job
        job.invokeOnCompletion { sessionJobs -= job }
        job.start()
        return job
    }

    private var accessJob: Job? = null
    private var editorSaveJob: Job? = null
    private val pendingEditorSaves = mutableSetOf<String>()
    var editorSaveBusy by mutableStateOf(false)
        private set
    private var uiGeneration by mutableStateOf(0L)
    val desktopSessionVersion: Long get() = uiGeneration
    var agentReadPolicy by mutableStateOf(com.monicapass.kmp.domain.AgentReadPolicy())
        private set

    internal suspend fun saveAgentReadPolicy(expected: com.monicapass.kmp.domain.AgentReadPolicy,
        next: com.monicapass.kmp.domain.AgentReadPolicy) {
        check(isUnlocked && expected == agentReadPolicy)
        val generation = desktopSessionVersion
        vault.saveAgentReadPolicy(expected, next, vault.sessionGeneration)
        check(isUnlocked && generation == desktopSessionVersion)
        agentReadPolicy = next
    }
    var desktopSessionInvalidation: (() -> Unit)? = null

    private fun lockAfterRestore() {
        // The service now owns the restored vault. Never checkpoint edits from its predecessor into it.
        pendingNoteDrafts.clear()
        lock()
    }

    fun lock() {
        val previousVaultGeneration = vault.sessionGeneration
        uiGeneration += 1
        vault.invalidateSessionAccess()
        revokeSessionResource(clearSensitiveClipboard)
        closeNativeRecord()
        unifiedVaultQuery = ""
        unifiedVaultSource = null
        secondarySourceKeys = emptyMap()
        returnToUnifiedVault = false
        newLocalLoginRequested = false
        requestedPasswordDetailId = null
        requestedSendNoteId = null
        providers.lock()
        biometricRequestVersion++
        biometricAccessJob = null
        biometricEnableJob = null
        revokeSessionResource { desktopSessionInvalidation?.invoke() }
        desktopWorkspace.clear()
        desktopSecurityTool.close()
        val draftsToSave = pendingNoteDrafts.values.toList()
        pendingNoteDrafts.clear()
        accessJob?.cancel()
        accessJob = null
        editorSaveJob?.cancel()
        editorSaveJob = null
        pendingEditorSaves.clear()
        editorSaveBusy = false
        isBusy = false
        sessionJobs.toList().forEach(Job::cancel)
        sessionJobs.clear()
        exchangeBusy = false
        clearDecryptedUiState()
        scope.launch {
            vault.clearRevokedSession(draftsToSave, previousVaultGeneration)
        }
    }

    private fun clearDecryptedUiState() {
        releaseDesktopDrop()
        dismissSecureItemsDeletion()
        isQuickSetupVisible = false
        requestedSettingsPage = null
        settingsDetailVisible = false
        noteDrafts = emptyList()
        commonAccountTemplates = emptyList()
        commonBillingAddress = null
        cancelSteamAuthentication()
        cancelBitwardenSendLogin()
        isUnlocked = false
        entries = emptyList()
        // Derived state can retain prior snapshot results even after reading the empty list.
        visibleEntriesState = deriveVisibleEntries()
        loginNoteHistory = emptyMap()
        categoryRecords = emptyList()
        secureItems = emptyList()
        passkeys = emptyList()
        bitwardenSendPreferences = BitwardenSendPreferences()
        steamOperations = com.monicapass.kmp.steam.SteamOperationJournal()
        cancelProtectedSteamOnline(); steamNativeSource?.close(); steamNativeSource = null; nativeSteamAccounts = emptyList()
        nativeSteamGuard.clear()
        steamEnrollments = emptyList()
        agentReadPolicy = com.monicapass.kmp.domain.AgentReadPolicy()
        steamEnrollmentUnsaved = null
        selectedEntryId = null
        pendingShareInput = null
        pendingQrImport = null
        generatorHistory = emptyList()
        pendingAuthenticatorMigration = null
        authenticatorMigrationBusy = false
        authenticatorMigrationFailure = null
        authenticatorMigrationSaveFailed = false
        authenticatorMigrationReviewChanged = false
        authenticatorMigrationImportedCount = null
        passwordAuthenticatorMigrationCount = null
        steamNetworkBusy = false
        steamNetworkItemId = null
        clearSteamNetworkResults()
        isAddDialogOpen = false
        closeSecondaryEditor()
        destinationSearchQueries.clear()
        operationError = null
        exchangeMessage = null
        exchangeError = null
        cancelFileReview()
        cancelCsvExport()
        cancelBitwardenExport()
        importFeedback = false
        currentDestination = VaultDestination.PASSWORDS
        clearFilters()
    }

    var requestedSettingsPage by mutableStateOf<String?>(null)
        private set
    private val pendingNoteDrafts = mutableMapOf<String, com.monicapass.kmp.domain.VaultNoteDraft>()
    fun cacheNoteDraft(draft: com.monicapass.kmp.domain.VaultNoteDraft) {
        if (isUnlocked) pendingNoteDrafts[draft.key] = draft
    }
    fun clearCachedNoteDraft(key: String) { pendingNoteDrafts.remove(key) }
    private var noteDrafts by mutableStateOf<List<com.monicapass.kmp.domain.VaultNoteDraft>>(emptyList())
    fun noteDraft(key: String): com.monicapass.kmp.domain.VaultNoteDraft? = noteDrafts.firstOrNull { it.key == key }
    fun saveNoteDraft(draft: com.monicapass.kmp.domain.VaultNoteDraft) { launchInSession { saveNoteDraftConfirmed(draft) } }
    suspend fun saveNoteDraftConfirmed(draft: com.monicapass.kmp.domain.VaultNoteDraft): Boolean = runConfirmedSessionOperation {
        val generation = uiGeneration
        vault.saveNoteDraft(draft)
        if (pendingNoteDrafts[draft.key] == draft) pendingNoteDrafts.remove(draft.key)
        val loaded = vault.getNoteDrafts()
        if (generation == uiGeneration && isUnlocked) noteDrafts = loaded
    }
    fun discardNoteDraft(key: String) { pendingNoteDrafts.remove(key); launchInSession { persistOperation { vault.discardNoteDraft(key); refreshAll() } } }
    suspend fun discardNoteDraftConfirmed(key: String): Boolean = runConfirmedSessionOperation {
        val generation = uiGeneration
        val cached = pendingNoteDrafts[key]
        vault.discardNoteDraft(key)
        if (generation == uiGeneration && isUnlocked) {
            if (pendingNoteDrafts[key] == cached) pendingNoteDrafts.remove(key)
            val loaded = vault.getNoteDrafts()
            if (generation == uiGeneration && isUnlocked) noteDrafts = loaded
        }
    }

    var commonAccountTemplates by mutableStateOf<List<com.monicapass.kmp.domain.VaultCommonAccountTemplate>>(emptyList())
        private set
    var commonBillingAddress by mutableStateOf<com.monicapass.kmp.domain.VaultBillingAddressData?>(null)
        private set

    fun openSettingsPage(page: String) { requestedSettingsPage = page; selectDestination(VaultDestination.SETTINGS) }
    fun clearRequestedSettingsPage() { requestedSettingsPage = null }
    fun saveCommonAccountTemplate(template: com.monicapass.kmp.domain.VaultCommonAccountTemplate) {
        launchInSession { persistOperation { vault.saveCommonAccountTemplate(template); refreshAll() } }
    }

    suspend fun saveCommonNameTemplateConfirmed(name: String, localizedNameType: String): Boolean = runConfirmedSessionOperation {
        val expected = vault.sessionGeneration
        vault.saveCommonNameTemplate(name, localizedNameType, expected)
        refreshAll()
    }
    fun deleteCommonAccountTemplate(id: String) {
        launchInSession { persistOperation { vault.deleteCommonAccountTemplate(id); refreshAll() } }
    }
    fun saveCommonBillingAddress(address: com.monicapass.kmp.domain.VaultBillingAddressData?) {
        launchInSession { persistOperation { vault.saveCommonBillingAddress(address); refreshAll() } }
    }

    suspend fun prepareDesktopClose(): Boolean {
        if (editorSaveBusy || exchangeBusy || isBusy || providers.busy) return false
        val drafts = pendingNoteDrafts.values.toList()
        return drafts.all { saveNoteDraftConfirmed(it) }
    }

    var desktopCloseBlocked by mutableStateOf(false)
    private var desktopClosing = false
    fun requestDesktopClose(onReady: () -> Unit) {
        if (desktopClosing) return
        if (editorSaveBusy || exchangeBusy || isBusy || providers.busy) { desktopCloseBlocked = true; return }
        desktopWorkspace.requestLeave {
            desktopClosing = true
            scope.launch {
                try {
                    if (prepareDesktopClose()) { lock(); onReady() }
                    else desktopCloseBlocked = true
                } finally { desktopClosing = false }
            }
        }
    }

    internal val settingsConnectionsOpen: Boolean
        get() = desktopWorkspace.enabled && currentDestination == VaultDestination.SETTINGS &&
            providers.visible && providers.settingsConnections != null

    internal val settingsConnectionsBusy: Boolean
        get() = settingsConnectionsOpen && (providers.busy ||
            (providers.mdbx.visible && providers.mdbx.busy) ||
            (providers.cloud.visible && providers.cloud.busy))

    internal fun closeSettingsConnections(): Boolean {
        if (!settingsConnectionsOpen) return true
        if (settingsConnectionsBusy) return false
        if (providers.mdbx.visible) providers.mdbx.hide()
        providers.hide()
        return !providers.visible
    }

    fun selectDestination(destination: VaultDestination) {
        val route = navigationPolicy.resolveRoute(destination)
        if (route != VaultDestination.SETTINGS && !closeSettingsConnections()) return
        providers.cancelSourceRequest()
        closeNativeRecord()
        returnToUnifiedVault = false
        if (currentDestination != destination) passwordViewGeneration += 1
        closeSecondaryEditor()
        closeSecondaryDetail()
        if (route != VaultDestination.SEND) requestedSendNoteId = null
        currentDestination = route
    }

    var unifiedVaultQuery by mutableStateOf("")
    var unifiedVaultSource by mutableStateOf<String?>(null)
    private var secondarySourceKeys by mutableStateOf<Map<VaultDestination, String>>(emptyMap())
    fun secondarySourceKey(destination: VaultDestination): String? = secondarySourceKeys[destination]
    fun selectSecondarySource(destination: VaultDestination, key: String?) {
        closeNativeRecord()
        secondarySourceKeys = if (key == null) secondarySourceKeys - destination else secondarySourceKeys + (destination to key)
    }
    // The desktop sidebar changes the browsing scope, never the default write destination.
    internal fun selectDesktopDatabase(key: String?, kind: PasswordSourceFilter) {
        val target = when {
            returnToUnifiedVault -> VaultDestination.VAULT_V2
            currentDestination in setOf(VaultDestination.GENERATOR, VaultDestination.SETTINGS, VaultDestination.SEND) -> VaultDestination.VAULT_V2
            else -> currentDestination
        }
        selectDestination(target)
        if (currentDestination != target) return
        select(null)
        selectPasswordDatabase(key, kind)
        unifiedVaultSource = key
        secondarySourceKeys = if (key == null) emptyMap() else listOf(
            VaultDestination.NOTES, VaultDestination.WALLET, VaultDestination.AUTHENTICATOR,
            VaultDestination.PASSKEY, VaultDestination.STEAM,
        ).associateWith { key }
        if (key != null && key != "local" && vaultV2Preferences.categoryId != null) {
            updateVaultV2Preferences(vaultV2Preferences.copy(categoryId = null))
        }
    }

    var returnToUnifiedVault by mutableStateOf(false)
        private set

    internal data class NativeRecord(val sourceKey: String, val itemId: String?)
    private var nativeRecord by mutableStateOf<NativeRecord?>(null)
    private var nativeRequest = 0
    internal val currentNativeRecord: NativeRecord?
        get() = nativeRecord?.takeIf { record ->
            isUnlocked && !providers.visible && when {
                record.itemId == null -> providers.createLoginTarget == record.sourceKey
                record.sourceKey.startsWith("mdbx:") ->
                    "mdbx:${providers.mdbx.connection?.location}" == record.sourceKey &&
                        providers.mdbx.detail?.item?.id == record.itemId
                providers.activeSourceKey != record.sourceKey -> false
                record.sourceKey.startsWith("bitwarden:") -> providers.bitwardenDetail?.id == record.itemId
                else -> providers.keepassDetail?.entry?.id == record.itemId
            }
        }

    internal fun closeNativeRecord() {
        nativeRequest++
        val record = nativeRecord ?: return
        nativeRecord = null
        if (record.itemId == null) providers.consumeCreateLogin()
        if (record.sourceKey.startsWith("mdbx:")) {
            if ("mdbx:${providers.mdbx.connection?.location}" == record.sourceKey) {
                providers.mdbx.closeLoginProject()
                providers.mdbx.closeDetail()
            }
        } else if (providers.activeSourceKey == record.sourceKey) {
            providers.clearDetail()
        }
    }

    private fun beginNativeRecord(): () -> Boolean {
        closeNativeRecord()
        if (returnToUnifiedVault) {
            returnToUnifiedVault = false
            currentDestination = VaultDestination.VAULT_V2
        }
        closeSecondaryDetail()
        selectedEntryId = null
        val request = nativeRequest
        val session = desktopSessionVersion
        return { isUnlocked && !providers.visible && session == desktopSessionVersion && request == nativeRequest }
    }

    internal fun openNativeRecord(source: NativeItemCatalog, row: NativeItemSummary, onFailure: () -> Unit) {
        // Discarding an editor recreates the list. Its composition scope cannot own this read.
        val allowed = beginNativeRecord()
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                source.open(row, inMonica = true, allowed = allowed)
                if (allowed()) nativeRecord = NativeRecord(source.key, row.id)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (allowed()) onFailure()
            }
        }
    }

    internal fun openNativePassword(source: NativeLoginSource, id: String) {
        val allowed = beginNativeRecord()
        providers.openNativeLogin(source, id, fromPasswordList = true, inMonica = true, allowed = allowed) {
            if (allowed()) nativeRecord = NativeRecord(source.sourceKey, id)
        }
    }

    internal fun startNativePassword(tile: ProviderWorkspaceState.SourceTile, folder: String?) {
        val allowed = beginNativeRecord()
        providers.openSourceTile(tile, inMonica = true) {
            if (!allowed()) return@openSourceTile
            val opened = providers.sourceTiles().singleOrNull { it.key == tile.key && it.open } ?: return@openSourceTile
            providers.startLoginIn(opened, folder, inMonica = true)
            if (providers.createLoginTarget == tile.key) nativeRecord = NativeRecord(tile.key, null)
        }
    }

    internal fun selectLinkedNativeRecord(owner: NativeRecord, id: String) {
        if (nativeRecord == owner) nativeRecord = owner.copy(itemId = id)
    }

    internal fun openUnifiedVaultItem(row: UnifiedVaultItem) {
        if (!isUnlocked || editorSaveBusy) return
        when (row.target) {
            UnifiedVaultTarget.PASSWORD -> {
                if (entries.none { it.id == row.id && !it.isDeleted && !it.isArchived }) return
                selectDestination(VaultDestination.PASSWORDS)
                select(row.id)
                requestedPasswordDetailId = row.id
            }
            UnifiedVaultTarget.SECURE -> {
                val item = secureItems.singleOrNull { it.id == row.id && !it.isDeleted && !it.isArchived } ?: return
                selectDestination(when (item.itemType) {
                    VaultSecureItemType.AUTHENTICATOR -> VaultDestination.AUTHENTICATOR
                    VaultSecureItemType.NOTE -> VaultDestination.NOTES
                    else -> VaultDestination.WALLET
                })
                openSecondaryDetail(row.id)
            }
            UnifiedVaultTarget.PASSKEY -> {
                if (passkeys.none { it.id == row.id }) return
                selectDestination(VaultDestination.PASSKEY)
                openPasskeyDetail(row.id)
            }
            UnifiedVaultTarget.NATIVE -> return
        }
        returnToUnifiedVault = true
    }

    fun openSecondaryEditor(itemId: String?) {
        closeNativeRecord()
        closeSecondaryDetail()
        secondaryEditorItemId = itemId
        isSecondaryEditorOpen = true
    }

    fun closeSecondaryEditor() {
        authenticatorScanRequest++
        isSecondaryEditorOpen = false
        secondaryEditorItemId = null
    }

    fun openSecondaryDetail(itemId: String) {
        closeNativeRecord()
        closeSecondaryEditor()
        passkeyDetailItemId = null
        secondaryDetailItemId = itemId
    }

    internal fun openLinkedAuthenticator(id: String) {
        if (!isUnlocked || secureItems.none { it.id == id && it.authenticator != null && !it.isDeleted && !it.isArchived }) return
        selectDestination(VaultDestination.AUTHENTICATOR)
        selectSecondarySource(VaultDestination.AUTHENTICATOR, "local")
        openSecondaryDetail(id)
    }

    internal fun openLinkedPasskey(id: String) {
        if (!isUnlocked || passkeys.none { it.id == id } || VaultDestination.PASSKEY !in navigationPolicy.destinationOptions) return
        selectDestination(VaultDestination.PASSKEY)
        selectSecondarySource(VaultDestination.PASSKEY, "local")
        openPasskeyDetail(id)
    }

    internal fun openLinkedPassword(id: String) {
        if (!isUnlocked || entries.none { it.id == id && !it.isDeleted && !it.isArchived }) return
        selectDestination(VaultDestination.PASSWORDS)
        select(id)
        requestedPasswordDetailId = id
    }

    fun openPasskeyDetail(itemId: String) {
        closeNativeRecord()
        closeSecondaryEditor()
        secondaryDetailItemId = null
        passkeyDetailItemId = itemId
    }

    fun closeSecondaryDetail() {
        secondaryDetailItemId = null
        passkeyDetailItemId = null
    }

    fun select(entryId: String?) {
        closeNativeRecord()
        selectedEntryId = entryId
    }

    var requestedPasswordDetailId by mutableStateOf<String?>(null)
        private set
    var newLocalLoginRequested by mutableStateOf(false)
        private set
    fun requestNewLocalLogin() {
        if (!isUnlocked) return
        selectDestination(VaultDestination.PASSWORDS)
        newLocalLoginRequested = true
    }
    fun consumeNewLocalLogin() { newLocalLoginRequested = false }
    internal fun openLocalSearchResult(result: com.monicapass.kmp.providers.ProviderSearchResult) {
        if (!isUnlocked || editorSaveBusy) return
        val target = when (result.localType) {
            com.monicapass.kmp.providers.LocalSearchType.ENTRY -> UnifiedVaultTarget.PASSWORD
            com.monicapass.kmp.providers.LocalSearchType.SECURE -> UnifiedVaultTarget.SECURE
            com.monicapass.kmp.providers.LocalSearchType.PASSKEY -> UnifiedVaultTarget.PASSKEY
        }
        val row = localUnifiedVaultItems(entries.filter { it.id == result.entryId },
            secureItems.filter { it.id == result.entryId }, passkeys.filter { it.id == result.entryId })
            .singleOrNull { it.target == target } ?: return
        if (target == UnifiedVaultTarget.PASSWORD) clearFilters()
        openUnifiedVaultItem(row)
        returnToUnifiedVault = false
        if (target != UnifiedVaultTarget.PASSWORD) selectSecondarySource(currentDestination, "local")
    }

    fun openLocalSearchResult(entryId: String) {
        if (!isUnlocked || entries.none { it.id == entryId && com.monicapass.kmp.providers.searchableLocalEntry(it) }) return
        selectDestination(VaultDestination.PASSWORDS)
        select(entryId)
        requestedPasswordDetailId = entryId
    }
    internal suspend fun renameDesktopLogin(id: String, stamp: String, title: String, current: () -> Boolean) {
        val entry = entries.single { it.id == id && com.monicapass.kmp.providers.searchableLocalEntry(it) }
        check(com.monicapass.kmp.providers.localSearchRevision(entry) == stamp && current())
        vault.savePasswordProject(listOf(entry.copy(title = title)), setOf(id), nowEpochMillis(),
            expectedEntries = listOf(entry), accessIsCurrent = current)
        val latest = vault.getAll()
        if (current()) entries = latest
    }

    fun consumePasswordDetailRequest() { requestedPasswordDetailId = null }

    fun addEntry(title: String, username: String, password: String, website: String) {
        saveEntry(
            existingId = null,
            title = title,
            username = username,
            password = password,
            website = website,
            notes = "",
            category = "未分类",
        )
    }

    fun addAttachment(entryId: String) {
        launchInSession {
            persistOperation {
                val selected = fileGateway.open(listOf(ATTACHMENT_FILE_TYPE)) ?: return@persistOperation
                require(selected.bytes.size <= MAX_ATTACHMENT_BYTES) { "附件不能超过 32 MB" }
                val attachmentId = vault.createEntryId()
                try {
                    val blob = vault.putAttachmentContent(attachmentId, selected.bytes)
                    val now = nowEpochMillis()
                    val entry = entries.firstOrNull { it.id == entryId } ?: error("密码条目不存在")
                    val attachment = VaultAttachment(
                        id = attachmentId,
                        source = VaultAttachment.SOURCE_LOCAL,
                        fileName = selected.displayName,
                        mimeType = mimeTypeFor(selected.displayName),
                        sizeBytes = blob.plaintextSize,
                        sha256Hex = blob.sha256Hex,
                        wrappedCek = blob.wrappedCek,
                        localPath = blob.encryptedPath,
                        downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED,
                        createdAtEpochMillis = now,
                        updatedAtEpochMillis = now,
                    )
                    try {
                        vault.saveEntry(entry.copy(attachments = entry.attachments + attachment), now)
                    } catch (failure: Throwable) {
                        // The file replacement may have committed before throwing. Preserve the blob.
                        throw failure
                    }
                    refresh(entryId)
                } finally {
                    selected.bytes.fill(0)
                }
            }
        }
    }

    fun addSecureItemImage(itemId: String) {
        launchInSession {
            persistOperation {
                val selected = fileGateway.open(listOf(IMAGE_ATTACHMENT_FILE_TYPE)) ?: return@persistOperation
                require(selected.bytes.size <= MAX_ATTACHMENT_BYTES) { "图片不能超过 32 MB" }
                require(isSupportedImage(selected.displayName)) { "只支持 PNG、JPEG 和 WebP 图片" }
                val attachmentId = vault.createEntryId()
                try {
                    val blob = vault.putAttachmentContent(attachmentId, selected.bytes)
                    val now = nowEpochMillis()
                    val item = secureItems.firstOrNull { it.id == itemId } ?: error("安全项目不存在")
                    val attachment = VaultAttachment(
                        id = attachmentId,
                        source = VaultAttachment.SOURCE_LOCAL,
                        fileName = selected.displayName,
                        mimeType = mimeTypeFor(selected.displayName),
                        sizeBytes = blob.plaintextSize,
                        sha256Hex = blob.sha256Hex,
                        wrappedCek = blob.wrappedCek,
                        localPath = blob.encryptedPath,
                        downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED,
                        createdAtEpochMillis = now,
                        updatedAtEpochMillis = now,
                    )
                    try {
                        vault.saveSecureItem(item.copy(attachments = item.attachments + attachment), now)
                    } catch (failure: Throwable) {
                        // The file replacement may have committed before throwing. Preserve the blob.
                        throw failure
                    }
                    refreshAll()
                } finally {
                    selected.bytes.fill(0)
                }
            }
        }
    }

    internal val photoCaptureAvailable: Boolean get() = photoCaptureGateway.isAvailable

    internal suspend fun preparePhotoImportSelection(ownerId: String, camera: Boolean = false): PhotoImportSelection? {
        if (!isUnlocked) return null
        val generation = uiGeneration
        val expected = vault.sessionGeneration
        val selected = (if (camera) photoCaptureGateway.capture()
            else fileGateway.openBounded(listOf(IMAGE_ATTACHMENT_FILE_TYPE), MAX_ATTACHMENT_BYTES)) ?: return null
        return try {
            if (generation != uiGeneration || !isUnlocked) return null
            val photo = com.monicapass.kmp.platform.preparePhotoImport(selected.bytes)
                ?: error("Invalid image")
            if (generation != uiGeneration || !isUnlocked) return null
            val fileName = selected.displayName.substringAfterLast('/').substringAfterLast('\\')
                .substringBeforeLast('.').filterNot { it.code < 32 }.take(160).ifBlank { "photo" } + ".jpg"
            PhotoImportSelection(ownerId, fileName,
                photo, generation, expected)
        } finally { selected.bytes.fill(0) }
    }

    internal suspend fun confirmPhotoImport(selection: PhotoImportSelection, quality: Int,
        crop: com.monicapass.kmp.domain.VaultCardCropGeometry? = null, role: String? = null): VaultAttachment? {
        if (!isUnlocked || selection.uiGeneration != uiGeneration || selection.vaultGeneration != vault.sessionGeneration ||
            selection.confirming || selection.used) return null
        require(role == null || role == VaultAttachment.PHOTO_FRONT || role == VaultAttachment.PHOTO_BACK)
        selection.confirming = true
        return try {
            val bytes = com.monicapass.kmp.platform.encodeImportedPhoto(selection.photo, quality, crop)
            try {
                if (!isUnlocked || selection.uiGeneration != uiGeneration) return null
                val id = vault.createEntryId()
                val blob = vault.putAttachmentContent(id, bytes, selection.ownerId, selection.vaultGeneration)
                if (!isUnlocked || selection.uiGeneration != uiGeneration) return null
                selection.used = true
                val now = nowEpochMillis()
                VaultAttachment(id, VaultAttachment.SOURCE_LOCAL, selection.fileName, "image/jpeg", blob.plaintextSize,
                    sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath,
                    downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED, createdAtEpochMillis = now,
                    updatedAtEpochMillis = now, walletPhotoRole = role)
            } finally { bytes.fill(0) }
        } finally { selection.confirming = false }
    }

    suspend fun prepareSecureItemAttachmentDraft(itemId: String, imageOnly: Boolean): VaultAttachment? {
        if (!isUnlocked) return null
        val generation = uiGeneration
        val expected = vault.sessionGeneration
        return try {
            val selected = fileGateway.open(listOf(if (imageOnly) IMAGE_ATTACHMENT_FILE_TYPE else ATTACHMENT_FILE_TYPE)) ?: return null
            try {
                if (generation != uiGeneration || !isUnlocked) return null
                require(selected.bytes.size <= MAX_ATTACHMENT_BYTES) { "Attachment exceeds 32 MB" }
                if (imageOnly) require(isSupportedImage(selected.displayName)) { "Unsupported image format" }
                val id = vault.createEntryId()
                val blob = vault.putAttachmentContent(id, selected.bytes, itemId, expected)
                if (generation != uiGeneration || !isUnlocked) {
                    vault.discardSecureItemAttachmentDrafts(itemId)
                    return null
                }
                val now = nowEpochMillis()
                VaultAttachment(id = id, source = VaultAttachment.SOURCE_LOCAL, fileName = selected.displayName,
                    mimeType = mimeTypeFor(selected.displayName), sizeBytes = blob.plaintextSize,
                    sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath,
                    downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED, createdAtEpochMillis = now, updatedAtEpochMillis = now)
            } finally { selected.bytes.fill(0) }
        } catch (failure: CancellationException) { throw failure }
        catch (failure: Exception) {
            if (generation == uiGeneration) operationError = failure.message
            null
        }
    }

    suspend fun preparePasswordAttachmentDraft(draftOwnerId: String): VaultAttachment? =
        prepareSecureItemAttachmentDraft(draftOwnerId, imageOnly = false)

    internal fun createEmbeddedWalletDraftSession(ownerId: String,
        readExisting: suspend (String) -> ByteArray?): EmbeddedWalletDraftSession {
        val generation = uiGeneration
        val expected = vault.sessionGeneration
        val edit = activePasswordContentEdit
        return EmbeddedWalletDraftSession(ownerId, expected, generation, vault, scope,
            current = { isUnlocked && generation == uiGeneration && isAddDialogOpen && !editorSaveBusy &&
                (edit == null || isPasswordContentEditCurrent(edit)) },
            now = nowEpochMillis,
            openFile = { imageOnly -> fileGateway.openBounded(listOf(if (imageOnly) IMAGE_ATTACHMENT_FILE_TYPE else ATTACHMENT_FILE_TYPE), MAX_ATTACHMENT_BYTES) },
            openPhoto = { camera -> preparePhotoImportSelection(ownerId, camera) }, readExisting = readExisting,
            saveFile = { request -> fileGateway.save(request) })
    }

    internal fun createEmbeddedWalletDetailAccess(parent: VaultEntry,
        assets: List<EmbeddedWalletDetailAsset>,
        detailScope: PasswordDetailScope = resolvePasswordDetailScope(parent, entries)): EmbeddedWalletDetailAccess {
        val generation = uiGeneration
        val expected = vault.sessionGeneration
        val view = passwordViewGeneration
        fun current() = isUnlocked && generation == uiGeneration && view == passwordViewGeneration && !isAddDialogOpen &&
            selectedEntryId == detailScope.navigationEntry.id && parent == detailScope.contentOwner && detailScope.matches(entries)
        return EmbeddedWalletDetailAccess(parent, assets, expected, vault,
            current = ::current,
            saveFile = { request ->
                vault.verifyPasswordProjectMembers(detailScope.projectEntries, expected)
                if (current()) fileGateway.save(request)
            }, expectedProjectMembers = detailScope.projectEntries)
    }

    internal fun createPasswordAttachmentDetailAccess(expected: VaultEntry,
        detailScope: PasswordDetailScope = resolvePasswordDetailScope(expected, entries)): SavedAttachmentDetailAccess {
        val ui = uiGeneration
        val session = vault.sessionGeneration
        val view = passwordViewGeneration
        fun current() = isUnlocked && uiGeneration == ui && vault.sessionGeneration == session && view == passwordViewGeneration && !isAddDialogOpen &&
            selectedEntryId == detailScope.navigationEntry.id && expected == detailScope.contentOwner && detailScope.matches(entries)
        return SavedAttachmentDetailAccess(expected.attachments,
            current = ::current,
            readFile = { vault.readPasswordDetailAttachment(expected, it, session, detailScope.projectEntries) },
            saveFile = {
                vault.verifyPasswordProjectMembers(detailScope.projectEntries, session)
                if (current()) fileGateway.save(it)
            })
    }

    internal fun beginPasswordContentEdit(detailScope: PasswordDetailScope): PasswordContentEditSession? {
        if (!isUnlocked || !detailScope.ownerResolved || !detailScope.matches(entries) || selectedEntryId != detailScope.navigationEntry.id) return null
        isAddDialogOpen = true
        return PasswordContentEditSession(detailScope, passwordViewGeneration, uiGeneration, vault.sessionGeneration).also { activePasswordContentEdit = it }
    }

    internal fun isPasswordContentEditCurrent(edit: PasswordContentEditSession): Boolean =
        isUnlocked && isAddDialogOpen && edit.viewGeneration == passwordViewGeneration && edit.uiGeneration == uiGeneration &&
            edit.vaultGeneration == vault.sessionGeneration && selectedEntryId == edit.detailScope.navigationEntry.id && edit.detailScope.matches(entries)

    internal suspend fun preparePasswordContentAttachment(edit: PasswordContentEditSession, draftOwner: String): VaultAttachment? {
        if (!isPasswordContentEditCurrent(edit)) return null
        return try {
            vault.verifyPasswordProjectMembers(edit.detailScope.projectEntries, edit.vaultGeneration)
            val selected = fileGateway.openBounded(listOf(ATTACHMENT_FILE_TYPE), MAX_ATTACHMENT_BYTES) ?: return null
            var attachment: VaultAttachment? = null
            var accepted = false
            try {
                if (!isPasswordContentEditCurrent(edit)) return null
                vault.verifyPasswordProjectMembers(edit.detailScope.projectEntries, edit.vaultGeneration)
                val id = vault.createEntryId()
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    val blob = vault.putAttachmentContent(id, selected.bytes, draftOwner, edit.vaultGeneration)
                    val now = nowEpochMillis()
                    attachment = VaultAttachment(id, VaultAttachment.SOURCE_LOCAL, selected.displayName, mimeTypeFor(selected.displayName), blob.plaintextSize,
                        sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath,
                        downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED, createdAtEpochMillis = now, updatedAtEpochMillis = now)
                }
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (!isPasswordContentEditCurrent(edit)) return null
                vault.verifyPasswordProjectMembers(edit.detailScope.projectEntries, edit.vaultGeneration)
                accepted = true
                attachment
            } finally {
                selected.bytes.fill(0)
                if (!accepted && attachment != null) kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { vault.discardSecureItemAttachmentDrafts(draftOwner) }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            if (isPasswordContentEditCurrent(edit)) operationError = failure.message
            null
        }
    }

    internal suspend fun loadPasswordContentEditorAttachment(edit: PasswordContentEditSession, draftOwner: String, id: String): ByteArray? {
        if (!isPasswordContentEditCurrent(edit)) return null
        vault.verifyPasswordProjectMembers(edit.detailScope.projectEntries, edit.vaultGeneration)
        var bytes: ByteArray? = null
        try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                bytes = loadPasswordDraftAttachmentBytes(draftOwner, id) ?: vault.readPasswordDetailAttachment(
                    edit.detailScope.contentOwner, id, edit.vaultGeneration, edit.detailScope.projectEntries)
            }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (!isPasswordContentEditCurrent(edit)) { bytes?.fill(0); return null }
            return bytes
        } catch (failure: Throwable) { bytes?.fill(0); throw failure }
    }

    internal fun bindPasswordContentNote(detailScope: PasswordDetailScope, noteId: String?) {
        if (!detailScope.ownerResolved || !detailScope.matches(entries) || selectedEntryId != detailScope.navigationEntry.id) return
        val view = passwordViewGeneration
        val generation = vault.sessionGeneration
        fun current() = isUnlocked && !isAddDialogOpen && view == passwordViewGeneration &&
            selectedEntryId == detailScope.navigationEntry.id && detailScope.matches(entries)
        launchInSession { persistOperation {
            vault.bindPasswordContentNote(detailScope.contentOwner, detailScope.projectEntries, noteId, generation, nowEpochMillis(), ::current)
            refresh(detailScope.navigationEntry.id)
        } }
    }

    internal fun createSecureItemAttachmentDetailAccess(expected: VaultSecureItem): SavedAttachmentDetailAccess {
        val ui = uiGeneration
        val session = vault.sessionGeneration
        return SavedAttachmentDetailAccess(expected.attachments,
            current = { isUnlocked && uiGeneration == ui && vault.sessionGeneration == session && !isSecondaryEditorOpen &&
                secondaryDetailItemId == expected.id && secureItems.firstOrNull { it.id == expected.id && !it.isDeleted } == expected },
            readFile = { vault.readSecureItemDetailAttachment(expected, it, session) },
            saveFile = { fileGateway.save(it) })
    }

    internal suspend fun prepareLocalEmbeddedWalletCopy(source: VaultSecureItem, ownerId: String): com.monicapass.kmp.domain.PreparedLocalWalletCopy? {
        if (!isUnlocked || !isAddDialogOpen || editorSaveBusy) return null
        val generation = uiGeneration
        val expected = vault.sessionGeneration
        val edit = activePasswordContentEdit
        if (edit != null) {
            if (!isPasswordContentEditCurrent(edit)) return null
            vault.verifyPasswordProjectMembers(edit.detailScope.projectEntries, expected)
        }
        val prepared = vault.prepareLocalEmbeddedWalletCopy(source, ownerId, expected, nowEpochMillis())
        if (edit != null) {
            try { vault.verifyPasswordProjectMembers(edit.detailScope.projectEntries, expected) }
            catch (failure: Throwable) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { vault.discardLocalEmbeddedWalletCopy(prepared) }
                throw failure
            }
        }
        if (generation != uiGeneration || !isUnlocked || !isAddDialogOpen || editorSaveBusy ||
            (edit != null && !isPasswordContentEditCurrent(edit))) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { vault.discardLocalEmbeddedWalletCopy(prepared) }
            return null
        }
        return prepared
    }

    internal suspend fun discardLocalEmbeddedWalletCopy(copy: com.monicapass.kmp.domain.PreparedLocalWalletCopy) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { vault.discardLocalEmbeddedWalletCopy(copy) }
    }

    suspend fun loadPasswordDraftAttachmentBytes(ownerId: String, attachmentId: String): ByteArray? {
        val generation = uiGeneration
        if (!isUnlocked) return null
        return try {
            val bytes = vault.readPasswordDraftAttachment(ownerId, attachmentId)
            if (generation != uiGeneration || !isUnlocked) { bytes.fill(0); null } else bytes
        } catch (failure: CancellationException) { throw failure }
        catch (_: Exception) { null }
    }

    fun discardPasswordAttachmentDrafts(ownerId: String) = discardSecureItemAttachmentDrafts(ownerId)

    suspend fun loadSecureItemDraftAttachmentBytes(itemId: String, attachmentId: String): ByteArray? {
        val generation = uiGeneration
        if (!isUnlocked) return null
        return try {
            val bytes = vault.readSecureItemDraftAttachment(itemId, attachmentId)
            if (generation != uiGeneration || !isUnlocked) { bytes.fill(0); null } else bytes
        } catch (failure: CancellationException) { throw failure }
        catch (_: Exception) { null }
    }

    fun discardSecureItemAttachmentDrafts(itemId: String) {
        scope.launch { vault.discardSecureItemAttachmentDrafts(itemId) }
    }

    var pendingPasswordEntryDeletion by mutableStateOf<Set<String>?>(null)
        private set
    var pendingSecureItemDeletion by mutableStateOf<Set<String>?>(null)
        private set
    var deletionVerificationBusy by mutableStateOf(false)
        private set
    private var deletionRequestVersion = 0L

    fun requestSecureItemsDeletion(ids: Set<String>) {
        if (!isUnlocked || ids.isEmpty()) return
        deletionRequestVersion += 1
        pendingPasswordEntryDeletion = null
        pendingSecureItemDeletion = ids.toSet()
    }

    fun dismissSecureItemsDeletion() {
        deletionRequestVersion += 1
        pendingPasswordEntryDeletion = null
        pendingSecureItemDeletion = null
        deletionVerificationBusy = false
    }

    fun confirmSecureItemsDeletion(password: String, useBiometric: Boolean = false, biometricReason: String = "") {
        val passwordIds = pendingPasswordEntryDeletion
        val ids = passwordIds ?: pendingSecureItemDeletion ?: return
        if (deletionVerificationBusy || !isUnlocked) return
        val request = deletionRequestVersion
        val expected = vault.sessionGeneration
        deletionVerificationBusy = true
        launchInSession {
            try {
                persistOperation {
                    val verified = if (useBiometric) biometricEnabled && biometricAvailable && biometricAuthenticator.authenticate(biometricReason)
                        else verifyOperationPassword(password)
                    require(verified) { "Authentication failed" }
                    if (request != deletionRequestVersion) return@persistOperation
                    if (passwordIds != null) vault.softDeletePasswordEntriesVerified(ids, expected, nowEpochMillis())
                    else vault.softDeleteSecureItemsVerified(ids, expected, nowEpochMillis())
                    dismissSecureItemsDeletion()
                    closeSecondaryDetail()
                    refreshAll()
                    if (passwordIds != null && selectedEntryId in passwordIds) selectedEntryId = visibleEntries.firstOrNull()?.id
                }
            } finally { if (request == deletionRequestVersion) deletionVerificationBusy = false }
        }
    }

    fun exportSecureItemImage(itemId: String, attachmentId: String) {
        launchInSession {
            persistOperation {
                val attachment = secureItems.firstOrNull { it.id == itemId }
                    ?.attachments?.firstOrNull { it.id == attachmentId }
                    ?: error("图片附件不存在")
                val bytes = vault.readAttachmentContent(attachmentId)
                try {
                    fileGateway.save(ExchangeSaveRequest(attachment.fileName, bytes, attachment.mimeType))
                } finally {
                    bytes.fill(0)
                }
            }
        }
    }

    suspend fun loadAttachmentBytes(entryId: String, attachmentId: String): ByteArray? {
        if (!isUnlocked || entries.none { it.id == entryId && it.attachments.any { file -> file.id == attachmentId } }) return null
        val generation = uiGeneration
        val bytes = vault.readAttachmentContent(attachmentId)
        return if (generation == uiGeneration && isUnlocked) bytes else { bytes.fill(0); null }
    }

    suspend fun loadSecureItemImageBytes(itemId: String, attachmentId: String): ByteArray {
        val attachment = secureItems.firstOrNull { it.id == itemId }
            ?.attachments?.firstOrNull { it.id == attachmentId }
            ?: error("图片附件不存在")
        require(attachment.mimeType in SUPPORTED_IMAGE_MIME_TYPES) { "附件不是受支持的图片" }
        return vault.readAttachmentContent(attachmentId)
    }

    fun deleteSecureItemImage(itemId: String, attachmentId: String) {
        launchInSession {
            persistOperation {
                val item = secureItems.firstOrNull { it.id == itemId } ?: error("安全项目不存在")
                val attachment = item.attachments.firstOrNull { it.id == attachmentId } ?: return@persistOperation
                vault.saveSecureItem(item.copy(attachments = item.attachments.filterNot { it.id == attachmentId }), nowEpochMillis())
                if (attachment.source == VaultAttachment.SOURCE_LOCAL) vault.deleteAttachmentContent(attachmentId)
                refreshAll()
            }
        }
    }

    fun exportAttachment(entryId: String, attachmentId: String) {
        launchInSession {
            persistOperation {
                val attachment = entries.firstOrNull { it.id == entryId }
                    ?.attachments?.firstOrNull { it.id == attachmentId }
                    ?: error("附件不存在")
                val bytes = vault.readAttachmentContent(attachmentId)
                try {
                    fileGateway.save(
                        ExchangeSaveRequest(attachment.fileName, bytes, attachment.mimeType),
                    )
                } finally {
                    bytes.fill(0)
                }
            }
        }
    }

    fun deleteAttachment(entryId: String, attachmentId: String) {
        launchInSession {
            persistOperation {
                val entry = entries.firstOrNull { it.id == entryId } ?: error("密码条目不存在")
                val attachment = entry.attachments.firstOrNull { it.id == attachmentId } ?: return@persistOperation
                val now = nowEpochMillis()
                vault.saveEntry(entry.copy(attachments = entry.attachments.filterNot { it.id == attachmentId }), now)
                if (attachment.source == VaultAttachment.SOURCE_LOCAL) {
                    vault.deleteAttachmentContent(attachmentId)
                }
                refresh(entryId)
            }
        }
    }

    fun saveEntry(
        existingId: String?,
        title: String,
        username: String,
        password: String,
        website: String,
        notes: String,
        category: String,
    ) {
        saveEntry(
            existingId = existingId,
            draft = (entries.firstOrNull { it.id == existingId }?.let(PasswordEntryDraft::fromEntry)
                ?: PasswordEntryDraft()).copy(
                title = title,
                username = username,
                password = password,
                website = website,
                notes = notes,
                category = category,
            ),
        )
    }

    fun saveEntry(existingId: String?, draft: PasswordEntryDraft) =
        savePasswordProject(listOf(existingId to draft))

    /** Independent accounts share a submission, never a project identity or a deletion set. */
    internal fun saveIndependentPasswordCredentials(drafts: List<Pair<String?, PasswordEntryDraft>>, expectedEntries: List<VaultEntry>,
        contentEdit: PasswordContentEditSession? = null) {
        if (!isAddDialogOpen) return
        val ids = drafts.mapNotNull { it.first }
        if (expectedEntries.size > 1 || ids.size > 1 || ids.toSet() != expectedEntries.map { it.id }.toSet() ||
            drafts.any { (id, draft) -> draft.loginType != VaultEntry.LOGIN_TYPE_PASSWORD ||
                (id == null && draft.passwordGroupId != null) } ||
            drafts.mapNotNull { it.second.attachmentDraftOwnerId }.distinct().size != drafts.size) {
            operationError = "账号已不再可编辑，请重新打开"
            return
        }
        savePasswordProject(drafts, expectedEntries = expectedEntries, acceptObservedCommit = true, contentEdit = contentEdit)
    }

    /** A project is one write; an invalid or stale member prevents all members from being changed. */
    internal fun savePasswordProject(drafts: List<Pair<String?, PasswordEntryDraft>>, removedEntryIds: Set<String> = emptySet(), expectedEntries: List<VaultEntry>? = null,
        acceptObservedCommit: Boolean = false, contentEdit: PasswordContentEditSession? = null) {
        if (drafts.isEmpty() || drafts.any { !it.second.canSave } || editorSaveBusy || !isUnlocked) return
        if (contentEdit != null && (!isPasswordContentEditCurrent(contentEdit) || expectedEntries?.sortedBy { it.id } != contentEdit.detailScope.projectEntries)) {
            operationError = "项目已不再可编辑，请重新打开"
            return
        }
        val ids = drafts.mapNotNull { it.first }
        if (ids.distinct().size != ids.size || ids.any { id -> entries.none { it.id == id && !it.isDeleted } }) {
            operationError = "项目已不再可编辑，请重新打开"
            return
        }
        val now = nowEpochMillis()
        val baseline = expectedEntries ?: entries.filter { it.id in ids || it.id in removedEntryIds }
        val updated = drafts.map { (id, draft) ->
            val original = baseline.firstOrNull { it.id == id }
            val mapped = draft.toEntry(original, now, vault::createEntryId)
            if (contentEdit != null && original != null && id != drafts.first().first) original.copy(
                title = mapped.title, category = mapped.category, categoryId = mapped.categoryId, isFavorite = mapped.isFavorite,
                username = if (draft.username == original.username) original.username else mapped.username,
                password = mapped.password,
                authenticatorKey = if (draft.authenticatorKey == original.authenticatorKey) original.authenticatorKey else mapped.authenticatorKey,
                passwordGroupId = mapped.passwordGroupId, customFields = draft.customFields,
            ) else mapped
        }
        launchEditorSave {
            try {
                vault.savePasswordProject(updated, ids.toSet(), now, removedEntryIds, baseline,
                    updated.zip(drafts).mapNotNull { (entry, input) -> input.second.attachmentDraftOwnerId?.let { entry.id to it } }.toMap(),
                    acceptObservedCommit = acceptObservedCommit,
                    expectedProjectMembers = contentEdit?.detailScope?.projectEntries,
                    accessIsCurrent = { contentEdit == null || isPasswordContentEditCurrent(contentEdit) })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (acceptObservedCommit && !vault.isUnlocked) lock()
                throw failure
            }
            // Once the independent batch is confirmed, stale UI callbacks must not submit it again,
            // even if refreshing the displayed list subsequently fails.
            if (acceptObservedCommit) isAddDialogOpen = false
            refresh(contentEdit?.detailScope?.navigationEntry?.id ?: updated.first().id)
            isAddDialogOpen = false
        }
    }

    internal fun applyLocalMutation(mutation: com.monicapass.kmp.domain.LocalVaultMutation) {
        if (!isUnlocked) return
        val now = nowEpochMillis()
        launchInSession { persistOperation { vault.applyLocalMutation(mutation, now); refreshAll() } }
    }

    fun toggleEntriesFavorite(ids: Set<String>) = applyLocalMutation(com.monicapass.kmp.domain.LocalVaultMutation.Favorite(ids, entries.any { it.id in ids && !it.isFavorite }))
    fun moveEntriesToCategory(ids: Set<String>, categoryId: String?) = applyLocalMutation(com.monicapass.kmp.domain.LocalVaultMutation.Move(ids, categoryId))
    fun deleteEntries(ids: Set<String>) {
        if (!isUnlocked || ids.isEmpty()) return
        deletionRequestVersion += 1
        pendingSecureItemDeletion = null
        pendingPasswordEntryDeletion = ids.toSet()
    }
    fun setEntriesArchived(ids: Set<String>, archived: Boolean) = applyLocalMutation(com.monicapass.kmp.domain.LocalVaultMutation.Archive(ids, archived))
    fun stackEntries(ids: Set<String>) = applyLocalMutation(com.monicapass.kmp.domain.LocalVaultMutation.Stack(ids, createItemId()))
    fun unstackEntries(ids: Set<String>) = applyLocalMutation(com.monicapass.kmp.domain.LocalVaultMutation.Stack(ids, null))
    fun setEntriesNeverStack(ids: Set<String>) = applyLocalMutation(com.monicapass.kmp.domain.LocalVaultMutation.Stack(ids, null, neverStack = true))
    fun resetEntryStacking(ids: Set<String>) = applyLocalMutation(com.monicapass.kmp.domain.LocalVaultMutation.Stack(ids, null))
    fun setEntryGroupCover(id: String, groupIds: Set<String> = setOf(id)) = applyLocalMutation(com.monicapass.kmp.domain.LocalVaultMutation.Cover(id, groupIds))
    internal suspend fun reviewAndroidTokens(): TokenReview {
        val target = vault.importTarget()
        val (encoded, records) = vault.retainedTokenSource(target)
        return withContext(kotlinx.coroutines.Dispatchers.Default) { AndroidTokenArchive(encoded, records).review(target) }
    }

    internal fun importAndroidToken(review: TokenReview, row: TokenSummary) {
        if (!isUnlocked || editorSaveBusy || row !in review.rows) return
        launchEditorSave {
            val (encoded, records) = vault.retainedTokenSource(review.target)
            val now = nowEpochMillis()
            val id = vault.createEntryId()
            check(records.none { it.id == id })
            val data = withContext(kotlinx.coroutines.Dispatchers.Default) {
                AndroidTokenArchive(encoded, records).project(row, id, now)
            }
            vault.importPortableData(data, PortableImportMode.MERGE, now, review.target)
            clearFilters()
            refresh(id)
            requestedPasswordDetailId = id
        }
    }

    internal fun changeLoginVersion(entry: VaultEntry, passwordId: String? = null,
        note: com.monicapass.kmp.vault.LoginNoteVersion? = null, deleteNote: Boolean = false) {
        if (editorSaveBusy || !isUnlocked || entry !in entries || entry.isDeleted ||
            entry.resolveOwnership() != VaultPasswordOwnership.MonicaLocal) return
        val generation = vault.sessionGeneration
        val view = passwordViewGeneration
        fun current() = generation == vault.sessionGeneration && isUnlocked && view == passwordViewGeneration && entry in entries
        val changed = if (note != null) {
            if (note !in loginNoteHistory[entry.id].orEmpty()) return
            entry.copy(notes = note.text)
        } else {
            val old = entry.passwordHistory.singleOrNull { it.id == passwordId && it.password.isNotEmpty() } ?: return
            entry.copy(password = old.password)
        }
        launchEditorSave {
            if (!current()) return@launchEditorSave
            if (deleteNote) vault.deleteLoginNoteVersion(entry, checkNotNull(note), generation)
            else vault.savePasswordProject(listOf(changed), setOf(entry.id), nowEpochMillis(),
                expectedEntries = listOf(entry), expectedNoteVersion = note, accessIsCurrent = ::current)
            refresh(entry.id)
        }
    }

    fun clearEntryPasswordHistory(id: String) = applyLocalMutation(com.monicapass.kmp.domain.LocalVaultMutation.History(id, null))
    fun deleteEntryPasswordHistory(entryId: String, historyId: String) = applyLocalMutation(com.monicapass.kmp.domain.LocalVaultMutation.History(entryId, historyId))
    fun bindEntryNote(entryId: String, noteId: String?) = applyLocalMutation(com.monicapass.kmp.domain.LocalVaultMutation.BindNote(entryId, noteId))

    fun updateSecureItemSortOrders(orderedIds: List<String>) {
        launchInSession { persistOperation { vault.updateSecureItemSortOrders(orderedIds, nowEpochMillis()); refreshAll() } }
    }

    val authenticatorReorderGeneration: Long get() = vault.sessionGeneration

    suspend fun applyAuthenticatorSortOrders(orderedIds: List<String>, expectedItems: List<VaultSecureItem>,
        expectedGeneration: Long): Boolean {
        if (!isUnlocked || vault.sessionGeneration != expectedGeneration) return false
        val generation = uiGeneration
        operationError = null
        return try {
            vault.reorderAuthenticators(orderedIds, expectedItems, expectedGeneration, nowEpochMillis())
            if (generation != uiGeneration || !isUnlocked) false else { refreshAll(); true }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            if (generation == uiGeneration && isUnlocked) {
                if (!vault.isUnlocked) lock() else {
                    // Refresh an externally changed source before restoring the local drag preview.
                    try { refreshAll() } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { }
                    if (generation == uiGeneration && isUnlocked) operationError = failure.message ?: "保存保险库失败"
                }
            }
            false
        }
    }

    fun incrementHotpCounter(id: String) {
        launchInSession { persistOperation { vault.incrementHotpCounter(id, nowEpochMillis()); refreshAll() } }
    }

    suspend fun verifyOperationPassword(password: String): Boolean {
        val generation = uiGeneration
        val vaultGeneration = vault.sessionGeneration
        if (!isUnlocked || !vault.isUnlocked) return false
        val verified = vault.verifyMasterPassword(password)
        return verified && generation == uiGeneration && vaultGeneration == vault.sessionGeneration && isUnlocked && vault.isUnlocked
    }

    fun deletePasskeysWithVerification(ids: Set<String>, password: String) {
        if (ids.isEmpty()) return
        val expected = vault.sessionGeneration
        launchInSession { persistOperation {
            require(verifyOperationPassword(password)) { "主密码错误" }
            vault.deletePasskeysVerified(ids, expected)
            refreshAll()
        } }
    }

    fun saveWalletStack(stack: com.monicapass.kmp.domain.VaultWalletStack) {
        val normalized = stack.normalized(secureItems.filterNot { it.isDeleted }.map { it.id }.toSet()) ?: return
        val other = walletStacks.filterNot { it.id == stack.id }.mapNotNull { old -> old.copy(memberIds = old.memberIds - normalized.memberIds.toSet()).normalized(secureItems.map { it.id }.toSet()) }
        walletStacks = other + normalized
        persistUiPreferences()
    }
    fun dissolveWalletStack(id: String) { walletStacks = walletStacks.filterNot { it.id == id }; persistUiPreferences() }
    fun reorderWalletItems(ids: List<String>) { walletItemOrder = ids.distinct(); persistUiPreferences() }
    fun reorderNotes(ids: List<String>) { noteTileOrder = ids.distinct(); persistUiPreferences() }
    fun updateAuthenticatorLayoutMode(mode: String) { authenticatorLayoutMode = if (mode == "TILE") "TILE" else "LIST"; persistUiPreferences() }
    fun updateTotpTimeOffsetSeconds(offset: Int) { totpTimeOffsetSeconds = offset.coerceIn(-86400, 86400); persistUiPreferences() }

    fun toggleFavorite() {
        val current = selectedEntry ?: return
        val now = nowEpochMillis()
        launchInSession {
            persistOperation {
                vault.setFavorite(current.id, !current.isFavorite, now)
                refresh(current.id)
            }
        }
    }

    fun toggleArchived() {
        val current = selectedEntry ?: return
        val now = nowEpochMillis()
        launchInSession {
            persistOperation {
                vault.setArchived(current.id, !current.isArchived, now)
                refresh(current.id)
            }
        }
    }

    fun deleteSelected() {
        val current = selectedEntry ?: return
        val identity = current.localPasswordProjectIdentity()
        deleteEntries(entries.filter { !it.isDeleted && it.localPasswordProjectIdentity() == identity }.mapTo(hashSetOf()) { it.id })
    }

    fun createItemId(): String = vault.createEntryId()

    suspend fun discoverApps(query: String): List<DiscoveredApp> =
        presentationDiscovery.findApps(query)

    suspend fun discoverFavicon(website: String): DiscoveredFavicon? =
        presentationDiscovery.findFavicon(website)

    val appDiscoveryAvailable: Boolean
        get() = presentationDiscovery.isAppDiscoveryAvailable

    val faviconDiscoveryAvailable: Boolean
        get() = presentationDiscovery.isFaviconDiscoveryAvailable

    val scheduledBackupAvailable: Boolean
        get() = scheduledBackupController.isAvailable

    val sshKeyGenerationAvailable: Boolean
        get() = sshKeyGenerator.isAvailable

    suspend fun generateSshKey(request: SshKeyRequest): SshKeyResult = sshKeyGenerator.generate(request)

    fun enableScheduledWebDav(connection: WebDavConnection, intervalHours: Long, wifiOnly: Boolean) =
        launchExchange {
            backupSettingsVersion++
            scheduledBackupController.configureWebDav(connection, intervalHours, wifiOnly)
            scheduledBackupSettings = scheduledBackupController.load()
            "WebDAV 自动加密备份已启用"
        }

    fun enableScheduledOneDrive(connection: OneDriveConnection, intervalHours: Long, wifiOnly: Boolean) =
        launchExchange {
            backupSettingsVersion++
            scheduledBackupController.configureOneDrive(connection, intervalHours, wifiOnly)
            scheduledBackupSettings = scheduledBackupController.load()
            "OneDrive 自动加密备份已启用"
        }

    fun runScheduledBackupNow() = launchExchange {
        scheduledBackupController.runNow()
        "加密备份任务已提交"
    }

    fun disableScheduledBackup() = launchExchange {
        backupSettingsVersion++
        scheduledBackupController.disable()
        scheduledBackupSettings = scheduledBackupController.load()
        "自动加密备份已停用"
    }

    fun saveSecureItem(item: VaultSecureItem, closeEditorAfterSave: Boolean = true,
        updateEditorRoute: Boolean = true, faceOriginal: VaultSecureItem? = null,
        onComplete: ((Boolean) -> Unit)? = null) {
        if (!isUnlocked || "secure:${item.id}" in pendingEditorSaves) { onComplete?.invoke(false); return }
        val now = nowEpochMillis()
        launchEditorSave("secure:${item.id}") {
            var completed = false
            try {
            vault.saveSecureItem(item, now, faceOriginal)
            pendingNoteDrafts.entries.removeAll { it.value.item.id == item.id }
            refreshAll()
            if (closeEditorAfterSave) {
                closeSecondaryEditor()
            } else if (updateEditorRoute && isSecondaryEditorOpen) {
                secondaryEditorItemId = item.id
                isSecondaryEditorOpen = true
            }
            completed = true
            } finally { onComplete?.invoke(completed) }
        }
    }

    fun toggleSecureItemFavorite(id: String) {
        val current = secureItems.firstOrNull { it.id == id } ?: return
        val now = nowEpochMillis()
        launchInSession {
            persistOperation {
                vault.setSecureItemFavorite(id, !current.isFavorite, now)
                refreshAll()
            }
        }
    }

    fun deleteSecureItem(id: String) {
        val now = nowEpochMillis()
        launchInSession {
            persistOperation {
                vault.softDeleteSecureItem(id, now)
                refreshAll()
            }
        }
    }

    internal fun restoreDeletedProject(ids: Set<String>) {
        val generation = vault.sessionGeneration
        launchInSession { persistOperation { vault.restorePasswordGroup(ids, generation, nowEpochMillis()); refreshAll() } }
    }

    fun restoreDeletedEntry(id: String) {
        val now = nowEpochMillis()
        launchInSession {
            persistOperation {
                vault.restore(id, now)
                refreshAll()
            }
        }
    }

    fun permanentlyDeleteEntry(id: String) {
        launchInSession {
            persistOperation {
                vault.permanentlyDelete(id)
                refreshAll()
            }
        }
    }

    fun restoreDeletedSecureItem(id: String) {
        val now = nowEpochMillis()
        launchInSession {
            persistOperation {
                vault.restoreSecureItem(id, now)
                refreshAll()
            }
        }
    }

    fun permanentlyDeleteSecureItem(id: String) {
        launchInSession {
            persistOperation {
                vault.permanentlyDeleteSecureItem(id)
                refreshAll()
            }
        }
    }

    fun emptyTrash() {
        val entryIds = entries.filter(VaultEntry::isDeleted).map(VaultEntry::id)
        val secureItemIds = secureItems.filter(VaultSecureItem::isDeleted).map(VaultSecureItem::id)
        if (entryIds.isEmpty() && secureItemIds.isEmpty()) return
        launchInSession {
            persistOperation {
                entryIds.forEach { vault.permanentlyDelete(it) }
                secureItemIds.forEach { vault.permanentlyDeleteSecureItem(it) }
                refreshAll()
            }
        }
    }

    fun deleteSecureItems(ids: Set<String>) {
        if (ids.isEmpty()) return
        val now = nowEpochMillis()
        launchInSession {
            persistOperation {
                ids.forEach { vault.softDeleteSecureItem(it, now) }
                refreshAll()
            }
        }
    }

    fun toggleSecureItemsFavorite(ids: Set<String>) {
        if (ids.isEmpty()) return
        val now = nowEpochMillis()
        val selected = secureItems.filter { it.id in ids }
        val shouldFavorite = selected.any { !it.isFavorite }
        launchInSession {
            persistOperation {
                vault.setSecureItemsFavorite(ids, shouldFavorite, now)
                refreshAll()
            }
        }
    }

    fun moveSecureItemsToCategory(ids: Set<String>, categoryId: String?) {
        if (ids.isEmpty()) return
        val now = nowEpochMillis()
        launchInSession {
            persistOperation {
                vault.setSecureItemsCategory(ids, categoryId, now)
                refreshAll()
            }
        }
    }

    fun saveCategory(name: String) {
        val trimmed = name.trim()
        if (trimmed.isBlank()) return
        val existing = categoryRecords.firstOrNull { it.name.equals(trimmed, ignoreCase = true) }
        val category = existing ?: VaultCategory(
            id = createItemId(),
            name = trimmed,
            sortOrder = categoryRecords.size,
        )
        launchInSession {
            persistOperation {
                vault.upsertCategory(category)
                refreshAll()
            }
        }
    }

    fun createPasswordCategory(expected: List<VaultCategory>, name: String, onSaved: () -> Unit) {
        val generation = vault.sessionGeneration
        launchInSession { persistOperation {
            vault.createCategoryFromMenu(expected, name, generation)
            refreshAll()
            refreshLocalFolderFilters()
            onSaved()
        } }
    }

    fun changePasswordCategory(expected: List<VaultCategory>, id: String, path: String?, onSaved: () -> Unit) {
        val generation = vault.sessionGeneration
        launchInSession {
            persistOperation {
                vault.changeCategoryTree(expected, id, path, generation)
                refreshAll()
                refreshLocalFolderFilters()
                onSaved()
            }
        }
    }

    private fun refreshLocalFolderFilters() {
        val selected = passwordFolderFilter
        if (selected?.sourceKey == "local") {
            passwordFolderFilter = categoryRecords.singleOrNull { it.id == selected.id }?.let { folder ->
                val descendants = categoryRecords.filter { it.id == folder.id || it.name.startsWith(folder.name + "/") }
                PasswordFolderFilter("local", folder.id, folder.name, descendants.mapTo(hashSetOf()) { it.id })
            }
        }
        val categoryId = vaultV2Preferences.categoryId
        if (categoryId != null && categoryRecords.none { it.id == categoryId }) {
            updateVaultV2Preferences(vaultV2Preferences.copy(categoryId = null))
        }
    }

    fun deleteCategory(id: String) {
        launchInSession {
            persistOperation {
                vault.deleteCategory(id)
                refreshAll()
            }
        }
    }

    fun savePasskey(passkey: VaultPasskey) {
        val now = nowEpochMillis()
        launchInSession {
            persistOperation {
                vault.savePasskey(passkey, now)
                refreshAll()
            }
        }
    }

    fun togglePasskeyFavorite(id: String) = togglePasskeysFavorite(setOf(id))

    fun togglePasskeysFavorite(ids: Set<String>) {
        if (ids.isEmpty()) return
        val selected = passkeys.filter { it.id in ids }
        val shouldFavorite = selected.any { !it.isFavorite }
        if (selected.size != ids.size) return
        launchInSession {
            persistOperation {
                vault.setPasskeysFavorite(ids, shouldFavorite)
                refreshAll()
            }
        }
    }

    fun deletePasskey(id: String) {
        launchInSession {
            persistOperation {
                vault.permanentlyDeletePasskey(id)
                refreshAll()
            }
        }
    }

    fun movePasskeysToCategory(ids: Set<String>, categoryId: String?) {
        if (ids.isEmpty()) return
        val now = nowEpochMillis()
        launchInSession {
            persistOperation {
                vault.setPasskeysCategory(ids, categoryId, now)
                refreshAll()
            }
        }
    }

    fun updateThemeMode(mode: VaultThemeMode) {
        themeMode = mode
        persistUiPreferences()
    }

    fun updateLanguage(value: VaultLanguage) {
        language = value
        persistUiPreferences()
    }

    fun updateColorScheme(scheme: VaultColorScheme) {
        colorScheme = scheme
        persistUiPreferences()
    }

    fun updatePaletteTuning(tuning: PaletteTuning) {
        if (tuning == tuningFor(colorScheme)) return
        paletteAdjustments = if (tuning == PaletteTuning.Default) {
            paletteAdjustments - colorScheme.name
        } else {
            paletteAdjustments + (colorScheme.name to tuning)
        }
        persistUiPreferences()
    }

    fun updateCustomColorSeeds(seeds: CustomColorSeeds) {
        customColorSeeds = seeds.normalized()
        colorScheme = VaultColorScheme.CUSTOM
        persistUiPreferences()
    }

    fun updateScreenshotProtectionEnabled(enabled: Boolean) {
        screenshotProtectionEnabled = enabled
        persistUiPreferences()
    }

    fun updateNoteGridMode(gridMode: Boolean) {
        noteGridMode = gridMode
        persistUiPreferences()
    }

    fun updateAutoLockSeconds(seconds: Int) {
        autoLockSeconds = seconds.coerceIn(5, 3600)
        persistUiPreferences()
    }

    fun updateClipboardClearSeconds(seconds: Int) {
        clipboardClearSeconds = if (seconds <= 0) 0 else seconds.coerceIn(5, 600)
        persistUiPreferences()
    }

    fun setDestinationVisible(destination: VaultDestination, visible: Boolean) {
        if (destination == VaultDestination.SETTINGS) return
        val updated = if (visible) {
            (visibleDestinations.filterNot { it == VaultDestination.SETTINGS } + destination).distinct()
        } else {
            visibleDestinations.filterNot { it == destination }
        }
        if (updated.none { it != VaultDestination.SETTINGS }) return
        launchInSession { applyNavigationSettings(navigationDestinationOrder, updated) }
    }

    fun moveDestination(destination: VaultDestination, offset: Int) {
        if (destination == VaultDestination.SETTINGS) return
        val items = visibleDestinations.filterNot { it == VaultDestination.SETTINGS }.toMutableList()
        val from = items.indexOf(destination)
        if (from < 0) return
        val to = (from + offset).coerceIn(0, items.lastIndex)
        if (from == to) return
        items.add(to, items.removeAt(from))
        val fullOrder = navigationDestinationOrder.toMutableList()
        val moved = items.iterator()
        fullOrder.indices.forEach { index -> if (fullOrder[index] in items) fullOrder[index] = moved.next() }
        launchInSession { applyNavigationSettings(fullOrder, items) }
    }

    suspend fun copyGeneratedValue(mode: String, value: String, copy: suspend (String) -> Unit) {
        if (!isUnlocked || value.isBlank()) return
        val generation = uiGeneration
        val vaultGeneration = vault.sessionGeneration
        copy(value)
        if (!isUnlocked || !vault.isUnlocked || generation != uiGeneration || vaultGeneration != vault.sessionGeneration) return
        recordGeneratedValue(mode, value)
    }

    fun recordDisplayedGeneratedValue(mode: String, value: String) {
        if (mode !in setOf("PASSWORD", "WORD_PASSWORD", "PASSPHRASE", "PIN")) return
        recordGeneratedValue(mode, value)
    }

    private fun recordGeneratedValue(mode: String, value: String) {
        if (!isUnlocked || value.isBlank() || generatorHistory.any { it.mode == mode && it.value == value }) return
        val record = GeneratedHistoryRecord(
            id = vault.createEntryId(),
            mode = mode,
            value = value,
            createdAtEpochMillis = nowEpochMillis(),
        )
        generatorHistory = (listOf(record) + generatorHistory).take(50)
        persistUiPreferences()
    }

    fun generateSimilarPassword(policy: PasswordGeneratorPolicy, weight: Int): String = vault.generateSimilarPassword(policy, weight)

    fun generateWordPassword(policy: com.monicapass.kmp.domain.WordPasswordPolicy): String = vault.generateWordPassword(policy)

    fun deleteGeneratedHistory(id: String) {
        generatorHistory = generatorHistory.filterNot { it.id == id }
        persistUiPreferences()
    }

    suspend fun saveGeneratedPasswordDraft(draft: PasswordEntryDraft): Boolean = runConfirmedSessionOperation {
        require(draft.canSave)
        val now = nowEpochMillis()
        val entry = draft.toEntry(null, now, vault::createEntryId)
        vault.savePasswordProject(listOf(entry), emptySet(), now, expectedEntries = emptyList(),
            attachmentDraftOwners = draft.attachmentDraftOwnerId?.let { mapOf(entry.id to it) }.orEmpty())
        refreshAll()
    }

    suspend fun importPasswordContentText(environmentFile: Boolean): String? {
        if (!isUnlocked) return null
        val generation = uiGeneration
        val type = if (environmentFile) ExchangeFileType(".env", listOf("env", "txt"), listOf("*/*"))
            else ExchangeFileType("Key file", listOf("asc", "gpg", "pem", "key", "pub", "txt"), listOf("*/*"))
        val limit = if (environmentFile) 256 * 1024 else 1024 * 1024
        val file = fileGateway.openBounded(listOf(type), limit) ?: return null
        return try {
            require(file.bytes.size <= limit)
            if (environmentFile) require(file.bytes.none { it == 0.toByte() })
            if (generation != uiGeneration || !isUnlocked) null else file.bytes.decodeToString(throwOnInvalidSequence = true)
        } finally { file.bytes.fill(0) }
    }

    suspend fun exportPasswordContentText(name: String, text: String) {
        if (!isUnlocked) return
        val bytes = text.encodeToByteArray()
        try { fileGateway.save(ExchangeSaveRequest(name, bytes, "text/plain")) } finally { bytes.fill(0) }
    }

    fun clearGeneratedHistory() {
        generatorHistory = emptyList()
        persistUiPreferences()
    }

    fun updateGeneratorPreferences(preferences: GeneratorUiPreferences) {
        generatorPreferences = preferences
        persistUiPreferences()
    }

    fun updateVaultV2Preferences(preferences: VaultV2UiPreferences) {
        vaultV2Preferences = preferences
        persistUiPreferences()
    }

    fun updateUiCustomizationPreferences(preferences: UiCustomizationPreferences) {
        uiCustomizationPreferences = preferences.normalized()
        if (visibleEntries.none { it.id == selectedEntryId }) {
            selectedEntryId = visibleEntries.firstOrNull()?.id
        }
        persistUiPreferences()
    }

    fun clearFilters(keepDatabase: Boolean = false) {
        if (!keepDatabase) {
            selectedPasswordSourceKey = null
            selectedPasswordSource = PasswordSourceFilter.ALL
        }
        passwordFolderFilter = null
        passwordExtraFilters = emptySet()
        selectedTags = emptySet()
        passwordCredentialTypes = emptySet()
        favoriteOnly = false
        notesOnly = false
        authenticatorOnly = false
        attachmentsOnly = false
        selectedCategory = null
    }

    fun generatePassword(policy: PasswordGeneratorPolicy = PasswordGeneratorPolicy()): String =
        vault.generatePassword(policy)

    fun generateToken(length: Int, alphabet: String = "0123456789"): String =
        vault.generateToken(length, alphabet)

    fun generatePassphrase(
        wordCount: Int,
        separator: String = "-",
        capitalize: Boolean = false,
        includeNumber: Boolean = false,
        customWord: String? = null,
        customWords: List<String> = emptyList(),
    ): String = vault.generatePassphrase(wordCount, separator, capitalize, includeNumber, customWord, customWords)

    private fun launchAccessOperation(block: suspend () -> Unit) {
        if (isBusy) return
        isBusy = true
        accessError = null
        val generation = uiGeneration
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                block()
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Throwable) {
                if (generation == uiGeneration) accessError = failure.message ?: "保险库操作失败"
            } finally {
                if (generation == uiGeneration && accessJob === currentCoroutineContext()[Job]) {
                    isBusy = false
                    accessJob = null
                }
            }
        }
        accessJob = job
        job.start()
    }

    private suspend fun loadUnlockedEntries() {
        val generation = uiGeneration
        providers.hydrate()
        val loadedEntries = vault.getAll()
        val loadedLoginNotes = vault.loginNoteHistory()
        val loadedCategories = vault.getCategories()
        val loadedItems = vault.getSecureItems()
        val loadedPasskeys = vault.getPasskeys()
        val loadedDrafts = vault.getNoteDrafts()
        val loadedTemplates = vault.getCommonAccountTemplates()
        val loadedBillingAddress = vault.getCommonBillingAddress()
        val loadedRecovery = vault.recoveryMetadata()
        val preferences = vault.getUiPreferences()
        if (generation != uiGeneration || !vault.isUnlocked) return
        entries = loadedEntries
        loginNoteHistory = loadedLoginNotes
        categoryRecords = loadedCategories
        secureItems = loadedItems
        passkeys = loadedPasskeys
        noteDrafts = loadedDrafts
        commonAccountTemplates = loadedTemplates
        commonBillingAddress = loadedBillingAddress
        recoveryQuestions = loadedRecovery.questions
        hasRecoveryKey = loadedRecovery.hasKey
        applyUiPreferences(preferences)
        selectedEntryId = visibleEntries.firstOrNull()?.id
        isUnlocked = true
        isQuickSetupVisible = !quickSetupCompleted
        accessError = null
    }

    private suspend fun refresh(preferredSelection: String?) {
        refreshAll()
        selectedEntryId = preferredSelection?.takeIf { preferred ->
            entries.any { it.id == preferred }
        } ?: visibleEntries.firstOrNull()?.id
    }

    internal fun browserLoginSaved(generation: Long) {
        if (!isUnlocked || vault.sessionGeneration != generation) return
        launchInSession {
            persistOperation {
                val latest = vault.getAll()
                if (isUnlocked && vault.sessionGeneration == generation) entries = latest
            }
        }
    }

    private suspend fun refreshAll() {
        val generation = uiGeneration
        providers.hydrate()
        val loadedEntries = vault.getAll()
        val loadedLoginNotes = vault.loginNoteHistory()
        val loadedCategories = vault.getCategories()
        val loadedItems = vault.getSecureItems()
        val loadedPasskeys = vault.getPasskeys()
        val loadedDrafts = vault.getNoteDrafts()
        val loadedTemplates = vault.getCommonAccountTemplates()
        val loadedBillingAddress = vault.getCommonBillingAddress()
        val loadedSteamEnrollments = vault.getUiPreferences().steamEnrollments
        if (generation != uiGeneration || !vault.isUnlocked) return
        entries = loadedEntries
        loginNoteHistory = loadedLoginNotes
        categoryRecords = loadedCategories
        secureItems = loadedItems
        passkeys = loadedPasskeys
        noteDrafts = loadedDrafts
        commonAccountTemplates = loadedTemplates
        commonBillingAddress = loadedBillingAddress
        steamEnrollments = loadedSteamEnrollments
    }

    private fun applyUiPreferences(preferences: VaultUiPreferences) {
        quickSetupCompleted = preferences.quickSetupCompleted
        walletStackLoopEnabled = preferences.walletStackLoopEnabled
        val savedAppearance = preferences.toAppearance()
        oledPureBlackEnabled = savedAppearance.oledPureBlackEnabled
        interfaceScalePercent = preferences.interfaceScalePercent.coerceIn(80, 120)
        reduceAnimations = preferences.reduceAnimations
        themeMode = savedAppearance.themeMode
        language = VaultLanguage.fromPreference(preferences.language)
        colorScheme = savedAppearance.colorScheme
        customColorSeeds = savedAppearance.customColorSeeds
        paletteAdjustments = preferences.paletteAdjustments.mapValues { PaletteTuning.decode(it.value) }
        screenshotProtectionEnabled = preferences.screenshotProtectionEnabled
        val migratedAutoLockSeconds = if (preferences.defaultsVersion < 1 && preferences.autoLockSeconds == 30) {
            300
        } else {
            preferences.autoLockSeconds
        }
        val migratedClipboardSeconds = if (preferences.defaultsVersion < 1 && preferences.clipboardClearSeconds == 30) {
            0
        } else {
            preferences.clipboardClearSeconds
        }
        autoLockSeconds = migratedAutoLockSeconds.coerceIn(5, 3600)
        clipboardClearSeconds = if (migratedClipboardSeconds <= 0) {
            0
        } else {
            migratedClipboardSeconds.coerceIn(5, 600)
        }
        val restored = preferences.destinationOrder.mapNotNull { name ->
            runCatching { VaultDestination.valueOf(name) }.getOrNull()
        }.filterNot { it == VaultDestination.SETTINGS }.distinct()
        visibleDestinations = navigationPolicy.restoreDestinations(restored, preferences.defaultsVersion)
        val fullOrder = preferences.navigationDestinationOrder.mapNotNull { name -> runCatching { VaultDestination.valueOf(name) }.getOrNull() }
        navigationDestinationOrder = navigationPolicy.restoreDestinationOrder(fullOrder.ifEmpty { restored }, preferences.defaultsVersion)
        autoHideBottomNavWhenSingleTab = preferences.autoHideBottomNavWhenSingleTab
        walletStacks = preferences.walletStacks
        noteTileOrder = preferences.noteTileOrder
        walletItemOrder = preferences.walletItemOrder
        authenticatorLayoutMode = preferences.authenticatorLayoutMode
        totpTimeOffsetSeconds = preferences.totpTimeOffsetSeconds.coerceIn(-86400, 86400)
        noteGridMode = preferences.noteGridMode
        generatorHistory = preferences.generatorHistory.take(50)
        generatorPreferences = preferences.generator
        vaultV2Preferences = preferences.vaultV2
        // Enable the newly completed shortcut rows once for existing installations.
        // Version 5 keeps subsequent explicit hide choices across restarts.
        uiCustomizationPreferences = (if (preferences.defaultsVersion < 5) preferences.customization.copy(
            passwordListQuickFiltersEnabled = true, passwordListCategoryQuickFiltersEnabled = true,
        ) else preferences.customization).normalized()
        bitwardenSendPreferences = preferences.bitwardenSend
        steamOperations = preferences.steamOperations
        steamEnrollments = preferences.steamEnrollments
        agentReadPolicy = preferences.agentReadPolicy
    }

    private fun buildUiPreferences(): VaultUiPreferences = VaultUiPreferences(
        defaultsVersion = 5,
        quickSetupCompleted = quickSetupCompleted,
        themeMode = themeMode.name,
        language = language.preferenceValue,
        colorScheme = colorScheme.name,
        customColorSeeds = customColorSeeds.normalized(),
        paletteAdjustments = paletteAdjustments.mapValues { it.value.encode() },
        walletStackLoopEnabled = walletStackLoopEnabled,
        oledPureBlackEnabled = oledPureBlackEnabled,
        interfaceScalePercent = interfaceScalePercent,
        reduceAnimations = reduceAnimations,
        screenshotProtectionEnabled = screenshotProtectionEnabled,
        autoLockSeconds = autoLockSeconds,
        clipboardClearSeconds = clipboardClearSeconds,
        destinationOrder = visibleDestinations.map(VaultDestination::name),
        navigationDestinationOrder = navigationDestinationOrder.map(VaultDestination::name),
        autoHideBottomNavWhenSingleTab = autoHideBottomNavWhenSingleTab,
        walletStacks = walletStacks,
        noteTileOrder = noteTileOrder,
        walletItemOrder = walletItemOrder,
        authenticatorLayoutMode = authenticatorLayoutMode,
        totpTimeOffsetSeconds = totpTimeOffsetSeconds,
        noteGridMode = noteGridMode,
        generatorHistory = generatorHistory,
        generator = generatorPreferences,
        vaultV2 = vaultV2Preferences,
        customization = uiCustomizationPreferences.normalized(),
        bitwardenSend = bitwardenSendPreferences,
    )

    private fun persistUiPreferences() {
        if (!isUnlocked) return
        launchInSession {
            persistOperation {
                vault.saveUiPreferences(buildUiPreferences())
            }
        }
    }

    private suspend fun persistOperation(block: suspend () -> Unit) {
        val generation = uiGeneration
        operationError = null
        try {
            block()
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Throwable) {
            if (generation == uiGeneration) operationError = failure.message ?: "保存保险库失败"
        }
    }

    /** Reserve the editor write before launching, so repeated Save events cannot create duplicates. */
    private fun launchEditorSave(operationKey: String = "password", block: suspend () -> Unit) {
        if (!isUnlocked || !pendingEditorSaves.add(operationKey)) return
        editorSaveBusy = true
        val generation = uiGeneration
        editorSaveJob = launchInSession {
            try {
                persistOperation(block)
            } finally {
                if (generation == uiGeneration) {
                    pendingEditorSaves.remove(operationKey)
                    editorSaveBusy = pendingEditorSaves.isNotEmpty()
                }
            }
        }
    }

    private fun launchExchange(onCompletion: () -> Unit = {}, importing: Boolean = false, block: suspend () -> String?) {
        if (exchangeBusy) { onCompletion(); return }
        exchangeBusy = true
        clearExchangeResult()
        importFeedback = importing
        val generation = uiGeneration
        val operation = launchInSession {
            try {
                val result = block()
                if (generation == uiGeneration) exchangeMessage = result
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: com.monicapass.kmp.providers.ProviderConnectionPendingWriteException) {
                val message = getString(Res.string.transfer_restore_pending)
                if (generation == uiGeneration) exchangeError = message
            } catch (failure: Throwable) {
                val message = if (failure is TransferBlocked) getString(when (failure.issue) {
                    TransferIssue.INCOMPLETE -> Res.string.transfer_incomplete
                    TransferIssue.BINDING -> Res.string.transfer_binding
                    TransferIssue.ATTACHMENTS -> Res.string.transfer_attachments
                    TransferIssue.ENCRYPTED -> Res.string.transfer_encrypted
                    TransferIssue.CHANGED -> Res.string.transfer_changed
                }) else failure.message ?: "数据交换失败"
                if (generation == uiGeneration) exchangeError = message
            } finally {
                if (generation == uiGeneration) exchangeBusy = false
            }
        }
        operation.invokeOnCompletion { onCompletion() }
    }

    private val remoteEtags = mutableMapOf<String, String?>()

    private suspend fun uploadRemote(
        key: String,
        transport: com.monicapass.kmp.sync.RemoteObjectTransport,
    ): String {
        val bytes = vault.exportEncryptedBackup()
        val knownEtag = remoteEtags[key]
        val condition = if (remoteEtags.containsKey(key)) {
            knownEtag?.let(RemoteWriteCondition::EtagMatches) ?: RemoteWriteCondition.MustNotExist
        } else {
            when (val existing = transport.read(REMOTE_BACKUP_PATH)) {
                RemoteReadResult.Missing -> RemoteWriteCondition.MustNotExist
                is RemoteReadResult.Found -> error("远端已经存在备份，请先下载并确认内容")
                is RemoteReadResult.NotModified -> error("远端状态无效")
            }
        }
        return when (val result = transport.write(REMOTE_BACKUP_PATH, bytes, condition)) {
            is RemoteWriteResult.Written -> {
                remoteEtags[key] = result.metadata.etag
                "加密备份已上传"
            }
            is RemoteWriteResult.Conflict -> error("远端备份已被其他设备修改，请先下载")
        }
    }

    private suspend fun downloadRemote(
        key: String,
        transport: com.monicapass.kmp.sync.RemoteObjectTransport,
        masterPassword: String,
    ): String {
        val target = vault.importTarget(forRestore = true)
        return when (val result = transport.read(REMOTE_BACKUP_PATH, remoteEtags[key])) {
            RemoteReadResult.Missing -> error("远端备份不存在")
            is RemoteReadResult.NotModified -> "远端备份没有变化"
            is RemoteReadResult.Found -> try {
                when (val restore = vault.restoreEncryptedBackup(result.value.bytes, masterPassword, target = target)) {
                    VaultRestoreResult.Success -> {
                        pendingNoteDrafts.clear()
                        remoteEtags[key] = result.value.metadata.etag
                        loadUnlockedEntries()
                        "远端备份已下载并恢复"
                    }
                    VaultRestoreResult.InvalidCredentials -> error("保险库主密码错误")
                    is VaultRestoreResult.Corrupted -> error("远端备份损坏：${restore.message}")
                    is VaultRestoreResult.StorageFailure -> error(restore.message)
                }
            } finally {
                result.value.bytes.fill(0)
            }
        }
    }

    private companion object {
        // Some document providers classify .mkv as video. The authenticated vault codec,
        // not the provider's MIME guess, decides whether a selected backup is valid.
        val BACKUP_FILE_TYPE = ExchangeFileType("Monica 加密备份", listOf("mkv"), listOf("*/*"))
        val JSON_FILE_TYPE = ExchangeFileType("JSON", listOf("json"), listOf("application/json"))
        val CSV_FILE_TYPE = ExchangeFileType("CSV", listOf("csv"), listOf("text/csv", "text/comma-separated-values"))
        val MONICA_MIGRATION_FILE_TYPE = ExchangeFileType(
            "Monica Android 迁移包",
            listOf("monica", "migrate", "csv", "zip", "enc.zip"),
            listOf("application/octet-stream", "application/zip", "text/csv", "text/comma-separated-values"),
        )
        val KDBX_FILE_TYPE = ExchangeFileType("KeePass KDBX", listOf("kdbx"), listOf("application/x-keepass2", "application/octet-stream"))
        val ATTACHMENT_FILE_TYPE = ExchangeFileType("所有文件", listOf("*"), listOf("*/*"))
        val IMAGE_ATTACHMENT_FILE_TYPE = ExchangeFileType(
            "图片 (PNG/JPEG/WebP)",
            listOf("png", "jpg", "jpeg", "webp"),
            listOf("image/png", "image/jpeg", "image/webp"),
        )
        val SUPPORTED_IMAGE_MIME_TYPES = setOf("image/png", "image/jpeg", "image/webp")
        val REMOTE_BACKUP_PATH = RemoteObjectPath("monica/backup.mkv")
        const val BIOMETRIC_MASTER_ALIAS = "monica.biometric.master.v1"
        const val MAX_ATTACHMENT_BYTES = 32 * 1024 * 1024
        const val CURRENT_VERSION = com.monicapass.kmp.KmpBuildInfo.VERSION_NAME
    }
}

private fun mimeTypeFor(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
    "txt" -> "text/plain"
    "json" -> "application/json"
    "csv" -> "text/csv"
    "pdf" -> "application/pdf"
    "png" -> "image/png"
    "jpg", "jpeg" -> "image/jpeg"
    "webp" -> "image/webp"
    else -> "application/octet-stream"
}

private fun isSupportedImage(fileName: String): Boolean =
    fileName.substringAfterLast('.', "").lowercase() in setOf("png", "jpg", "jpeg", "webp")

fun filterSecureItems(items: List<VaultSecureItem>, query: String): List<VaultSecureItem> {
    return items.asSequence()
        .filter { !it.isDeleted }
        .filter { item ->
            walletSearchMatches(item, query) ||
                item.note?.content?.contains(query.trim(), ignoreCase = true) == true ||
                item.authenticator?.issuer?.contains(query.trim(), ignoreCase = true) == true ||
                item.authenticator?.accountName?.contains(query.trim(), ignoreCase = true) == true ||
                item.note?.tags?.any { it.contains(query.trim(), ignoreCase = true) } == true
        }
        .sortedWith(compareByDescending<VaultSecureItem> { it.isFavorite }.thenBy { it.title.lowercase() })
        .toList()
}

fun filterPasskeys(items: List<VaultPasskey>, query: String): List<VaultPasskey> {
    val normalized = query.trim().lowercase()
    return items.asSequence()
        .filter { item ->
            normalized.isEmpty() ||
                item.rpId.lowercase().contains(normalized) ||
                item.rpName.lowercase().contains(normalized) ||
                item.userName.lowercase().contains(normalized) ||
                item.userDisplayName.lowercase().contains(normalized) ||
                item.notes.lowercase().contains(normalized)
        }
        .sortedBy { it.displayTitle().lowercase() }
        .toList()
}
