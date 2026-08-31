package com.monicapass.kmp.presentation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.domain.PasswordGeneratorPolicy
import com.monicapass.kmp.domain.PasswordSecurityReport
import com.monicapass.kmp.domain.analyzePasswordSecurity
import com.monicapass.kmp.domain.QrImportPreview
import com.monicapass.kmp.domain.parseQrImport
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
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.domain.VaultV2UiPreferences
import com.monicapass.kmp.domain.VaultUiPreferences
import com.monicapass.kmp.domain.VaultPasswordOwnership
import com.monicapass.kmp.domain.walletSearchMatches
import com.monicapass.kmp.vault.SecureVaultService
import com.monicapass.kmp.vault.VaultCreateResult
import com.monicapass.kmp.vault.VaultOpenResult
import com.monicapass.kmp.exchange.ExchangeFileGateway
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.exchange.BitwardenJsonCodec
import com.monicapass.kmp.exchange.ExchangeFileType
import com.monicapass.kmp.exchange.ExchangeSaveRequest
import com.monicapass.kmp.exchange.KdbxCredentials
import com.monicapass.kmp.exchange.PasswordCsvCodec
import com.monicapass.kmp.exchange.PasswordCsvRecord
import com.monicapass.kmp.exchange.PortableImportMode
import com.monicapass.kmp.exchange.PortableVaultCodec
import com.monicapass.kmp.exchange.PortableVaultData
import com.monicapass.kmp.exchange.MonicaAndroidMigrationResult
import com.monicapass.kmp.exchange.MonicaMigrationPreview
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
import com.monicapass.kmp.platform.UpdateRelease
import com.monicapass.kmp.platform.UnavailableUpdateDelivery
import com.monicapass.kmp.send.BitwardenFileSendDraft
import com.monicapass.kmp.send.BitwardenSendConnection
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class VaultDestination {
    VAULT_V2,
    PASSWORDS,
    AUTHENTICATOR,
    PASSKEY,
    NOTES,
    SEND,
    WALLET,
    GENERATOR,
    STEAM,
    SETTINGS,
}

enum class VaultThemeMode { SYSTEM, LIGHT, DARK }

enum class SteamAuthenticationIssue { ACCOUNT_MISMATCH, TIMEOUT }

enum class VaultLanguage(
    val preferenceValue: String,
    val languageCode: String,
    val regionCode: String,
) {
    SYSTEM("SYSTEM", "", ""),
    ENGLISH("en", "en", "US"),
    CHINESE("zh", "zh", "CN"),
    VIETNAMESE("vi", "vi", "VN"),
    JAPANESE("ja", "ja", "JP"),
    RUSSIAN("ru", "ru", "RU"),
    ;

    companion object {
        fun fromPreference(value: String): VaultLanguage = entries.firstOrNull {
            it.preferenceValue.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true)
        } ?: SYSTEM
    }
}

enum class PasswordSourceFilter { ALL, LOCAL, KEEPASS, BITWARDEN, MDBX }

enum class VaultColorScheme {
    DEFAULT,
    OCEAN_BLUE,
    SUNSET_ORANGE,
    FOREST_GREEN,
    TECH_PURPLE,
    BLACK_MAMBA,
    GREY_STYLE,
    WATER_LILIES,
    IMPRESSION_SUNRISE,
    JAPANESE_BRIDGE,
    HAYSTACKS,
    ROUEN_CATHEDRAL,
    PARLIAMENT_FOG,
    CATPPUCCIN_LATTE,
    CATPPUCCIN_FRAPPE,
    CATPPUCCIN_MACCHIATO,
    CATPPUCCIN_MOCHA,
    CUSTOM,
}

private val DEFAULT_DESTINATIONS = listOf(
    VaultDestination.VAULT_V2,
    VaultDestination.PASSWORDS,
    VaultDestination.AUTHENTICATOR,
    VaultDestination.WALLET,
    VaultDestination.PASSKEY,
    VaultDestination.NOTES,
    VaultDestination.SEND,
    VaultDestination.STEAM,
    VaultDestination.SETTINGS,
)

class VaultAppState(
    private val vault: SecureVaultService,
    private val scope: CoroutineScope,
    private val nowEpochMillis: () -> Long,
    private val fileGateway: ExchangeFileGateway = UnavailableExchangeFileGateway,
    private val remoteTransportFactory: RemoteTransportFactory = UnavailableRemoteTransportFactory,
    private val biometricAuthenticator: BiometricAuthenticator = UnavailableBiometricAuthenticator,
    private val secureSecretStore: SecureSecretStore = UnavailableSecureSecretStore,
    private val qrScanner: QrScanner = UnavailableQrScanner,
    private val presentationDiscovery: PresentationDiscovery = UnavailablePresentationDiscovery,
    private val scheduledBackupController: ScheduledBackupController = UnavailableScheduledBackupController,
    private val sshKeyGenerator: SshKeyGenerator = UnavailableSshKeyGenerator,
    val browserBridgeCapability: BrowserBridgeCapability = BrowserBridgeCapability(),
    private val steamCommunityService: SteamCommunityService = UnavailableSteamCommunityService,
    private val steamAuthenticationService: SteamAuthenticationService = UnavailableSteamAuthenticationService,
    private val bitwardenSendService: BitwardenSendService = UnavailableBitwardenSendService,
    private val updateDelivery: UpdateDelivery = UnavailableUpdateDelivery,
) {
    var isInitialized by mutableStateOf(false)
        private set
    var vaultExists by mutableStateOf(false)
        private set
    var isUnlocked by mutableStateOf(false)
        private set
    var isBusy by mutableStateOf(false)
        private set
    var autoLockSeconds by mutableStateOf(300)
        private set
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
    var migrationPreview by mutableStateOf<MonicaMigrationPreview?>(null)
        private set
    private var pendingMigration: Pair<MonicaAndroidMigrationResult, PortableImportMode>? = null
    var biometricAvailable by mutableStateOf(false)
        private set
    var biometricEnabled by mutableStateOf(false)
        private set
    var pendingShareInput by mutableStateOf<ShareInput?>(null)
        private set
    var qrScanAvailable by mutableStateOf(false)
        private set
    var pendingQrImport by mutableStateOf<QrImportPreview?>(null)
        private set
    var scheduledBackupSettings by mutableStateOf(ScheduledBackupSettings())
        private set
    var entries by mutableStateOf<List<VaultEntry>>(emptyList())
        private set
    var categoryRecords by mutableStateOf<List<VaultCategory>>(emptyList())
        private set
    var secureItems by mutableStateOf<List<VaultSecureItem>>(emptyList())
        private set
    var passkeys by mutableStateOf<List<VaultPasskey>>(emptyList())
        private set
    var selectedEntryId by mutableStateOf<String?>(null)
        private set
    var searchQuery by mutableStateOf("")
    var isAddDialogOpen by mutableStateOf(false)
    var isSecondaryEditorOpen by mutableStateOf(false)
        private set
    var secondaryEditorItemId by mutableStateOf<String?>(null)
        private set
    var secondaryDetailItemId by mutableStateOf<String?>(null)
        private set
    var passkeyDetailItemId by mutableStateOf<String?>(null)
        private set
    var currentDestination by mutableStateOf(VaultDestination.VAULT_V2)
        private set
    var favoriteOnly by mutableStateOf(false)
    var notesOnly by mutableStateOf(false)
    var authenticatorOnly by mutableStateOf(false)
    var attachmentsOnly by mutableStateOf(false)
    var selectedPasswordSource by mutableStateOf(PasswordSourceFilter.ALL)
    var selectedCategory by mutableStateOf<String?>(null)
    var themeMode by mutableStateOf(VaultThemeMode.SYSTEM)
        private set
    var language by mutableStateOf(VaultLanguage.SYSTEM)
        private set
    var colorScheme by mutableStateOf(VaultColorScheme.DEFAULT)
        private set
    var customColorSeeds by mutableStateOf(CustomColorSeeds())
        private set
    var screenshotProtectionEnabled by mutableStateOf(false)
        private set
    var visibleDestinations by mutableStateOf(DEFAULT_DESTINATIONS)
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
    val bitwardenSendAvailable: Boolean
        get() = bitwardenSendService !== UnavailableBitwardenSendService
    var bitwardenSendPreferences by mutableStateOf(BitwardenSendPreferences())
        private set
    val bitwardenSendConnection: BitwardenSendConnection?
        get() = bitwardenSendPreferences.connection?.takeIf(BitwardenSendConnection::isConfigured)
    val bitwardenSends: List<BitwardenSendItem>
        get() = bitwardenSendPreferences.cachedItems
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
    enum class UpdateCheckStatus { IDLE, CHECKING, AVAILABLE, UP_TO_DATE, FAILED }
    var updateCheckStatus by mutableStateOf(UpdateCheckStatus.IDLE)
        private set
    var updateRelease by mutableStateOf<UpdateRelease?>(null)
        private set
    var updateCheckError by mutableStateOf<String?>(null)
        private set
    val updateDeliveryAvailable: Boolean
        get() = updateDelivery.isAvailable
    val navigationDestinationOptions: List<VaultDestination>
        get() = DEFAULT_DESTINATIONS

    val selectedEntry: VaultEntry?
        get() = entries.firstOrNull { it.id == selectedEntryId }

    val visibleEntries: List<VaultEntry>
        get() = filterVaultEntries(
            entries = entries,
            query = searchQuery,
            favoriteOnly = favoriteOnly,
            notesOnly = notesOnly,
            authenticatorOnly = authenticatorOnly,
            attachmentsOnly = attachmentsOnly,
            category = selectedCategory,
            sourceFilter = selectedPasswordSource,
            smartDeduplicationEnabled = uiCustomizationPreferences.smartDeduplicationEnabled,
        )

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

    fun initialize() {
        scope.launch {
            try {
                vaultExists = vault.hasVault()
                biometricAvailable = biometricAuthenticator.isAvailable
                biometricEnabled = secureSecretStore.contains(BIOMETRIC_MASTER_ALIAS)
                qrScanAvailable = qrScanner.isAvailable
                scheduledBackupSettings = scheduledBackupController.load()
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Throwable) {
                accessError = failure.message ?: "无法读取保险库"
                vaultExists = false
            } finally {
                isInitialized = true
            }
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

    fun unlockWithBiometric() {
        if (!biometricAvailable || isBusy) return
        launchAccessOperation {
            if (!biometricAuthenticator.authenticate("验证身份以解锁保险库")) {
                accessError = "生物识别验证未通过"
                return@launchAccessOperation
            }
            val passwordBytes = secureSecretStore.get(BIOMETRIC_MASTER_ALIAS)
                ?: run {
                    biometricEnabled = false
                    accessError = "生物识别凭据不存在，请使用主密码"
                    return@launchAccessOperation
                }
            try {
                when (vault.unlock(passwordBytes.decodeToString())) {
                    VaultOpenResult.Success -> loadUnlockedEntries()
                    else -> {
                        secureSecretStore.delete(BIOMETRIC_MASTER_ALIAS)
                        biometricEnabled = false
                        accessError = "生物识别凭据已失效，请使用主密码"
                    }
                }
            } finally {
                passwordBytes.fill(0)
            }
        }
    }

    fun enableBiometric(masterPassword: String) {
        if (!biometricAvailable) {
            exchangeError = "当前设备不支持生物识别"
            return
        }
        launchExchange {
            require(vault.isUnlocked) { "请先解锁保险库" }
            require(vault.verifyMasterPassword(masterPassword)) { "主密码错误" }
            require(biometricAuthenticator.authenticate("确认启用 Monica Pass 生物识别解锁")) {
                "生物识别验证未通过"
            }
            val passwordBytes = masterPassword.encodeToByteArray()
            try {
                secureSecretStore.put(BIOMETRIC_MASTER_ALIAS, passwordBytes)
            } finally {
                passwordBytes.fill(0)
            }
            biometricEnabled = true
            "生物识别解锁已启用"
        }
    }

    fun disableBiometric() = launchExchange {
        secureSecretStore.delete(BIOMETRIC_MASTER_ALIAS)
        biometricEnabled = false
        "生物识别解锁已关闭"
    }

    fun receiveShareInput(input: ShareInput) {
        pendingShareInput = input
    }

    fun dismissShareInput() {
        pendingShareInput = null
    }

    fun scanQrCode() {
        scope.launch {
            persistOperation {
                require(qrScanner.isAvailable) { "当前设备没有可用相机" }
                val payload = qrScanner.scan() ?: return@persistOperation
                pendingQrImport = parseQrImport(payload, vault::createEntryId, nowEpochMillis())
            }
        }
    }

    fun scanAuthenticatorForEditor(onResult: (VaultSecureItem) -> Unit) {
        scope.launch {
            persistOperation {
                require(qrScanner.isAvailable) { "当前设备没有可用相机" }
                val payload = qrScanner.scan() ?: return@persistOperation
                val preview = parseQrImport(payload, vault::createEntryId, nowEpochMillis())
                require(preview is QrImportPreview.Authenticator) { "二维码不是受支持的验证器" }
                onResult(preview.item)
            }
        }
    }

    fun previewQrPayload(payload: String) {
        runCatching {
            parseQrImport(payload, vault::createEntryId, nowEpochMillis())
        }.onSuccess { preview ->
            pendingQrImport = preview
            operationError = null
        }.onFailure { failure ->
            operationError = failure.message ?: "无法解析二维码内容"
        }
    }

    fun exportAuthenticatorQr(itemId: String) = launchExchange {
        val item = secureItems.firstOrNull { it.id == itemId && !it.isDeleted }
            ?: error("验证器不存在")
        val data = item.authenticator ?: error("验证器数据无效")
        val fileName = item.title.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
            .ifBlank { "authenticator" }
        val path = fileGateway.save(
            ExchangeSaveRequest(
                suggestedName = "$fileName-qr.png",
                bytes = renderQrCodePng(buildOtpAuthUri(data)),
                mimeType = "image/png",
            ),
        ) ?: return@launchExchange null
        "二维码已导出到 $path"
    }

    fun importSteamMaFile() = launchExchange {
        val source = fileGateway.open(
            listOf(
                ExchangeFileType(
                    label = "Steam maFile",
                    extensions = listOf("maFile", "json"),
                    mimeTypes = listOf("application/json", "text/plain"),
                ),
            ),
        ) ?: return@launchExchange null
        val payload = SteamMaFileParser.parse(source.bytes, source.displayName)
        val now = nowEpochMillis()
        val title = payload.displayName.ifBlank { payload.accountName.ifBlank { payload.steamId.ifBlank { "Steam" } } }
        val item = VaultSecureItem(
            id = vault.createEntryId(),
            itemType = VaultSecureItemType.AUTHENTICATOR,
            title = title,
                authenticator = VaultAuthenticatorData(
                secret = "steam://${payload.sharedSecretBase64}",
                issuer = "Steam",
                accountName = payload.accountName.ifBlank { payload.steamId },
                period = 30,
                digits = 5,
                otpType = VaultOtpType.STEAM,
                link = "https://store.steampowered.com",
                associatedApp = "com.valvesoftware.android.steam.community",
                    steamFingerprint = payload.fingerprint,
                    steamId = payload.steamId,
                    steamDeviceId = payload.deviceId,
                steamSerialNumber = payload.serialNumber,
                steamSharedSecretBase64 = payload.sharedSecretBase64,
                steamRevocationCode = payload.revocationCode,
                steamIdentitySecret = payload.identitySecret,
                    steamTokenGid = payload.tokenGid,
                    steamAccessToken = payload.accessToken,
                    steamRefreshToken = payload.refreshToken,
                    steamLoginSecure = payload.steamLoginSecure,
                    steamSessionId = payload.sessionId,
                    steamRawJson = payload.rawJson,
                ),
        )
        vault.saveSecureItem(item, now)
        refreshAll()
        "已导入 Steam Guard：$title"
    }

    fun steamSession(itemId: String): SteamSession? {
        val data = secureItems.firstOrNull { it.id == itemId }?.authenticator
            ?.takeIf { it.otpType == VaultOtpType.STEAM }
            ?: return null
        return SteamSession(
            steamId = data.steamId,
            deviceId = data.steamDeviceId,
            identitySecret = data.steamIdentitySecret,
            accessToken = data.steamAccessToken,
            steamLoginSecure = data.steamLoginSecure,
            sessionId = data.steamSessionId,
        ).takeIf { it.steamId.isNotBlank() || it.accessToken.isNotBlank() || it.steamLoginSecure.isNotBlank() }
    }

    fun beginSteamCredentialLogin(itemId: String, accountName: String, password: String) {
        if (!steamAuthenticationAvailable || steamAuthBusy) return
        prepareSteamAuthentication(itemId)
        launchSteamAuthentication { requestToken ->
            handleSteamCredentialResult(
                requestToken,
                steamAuthenticationService.beginCredentialLogin(accountName, password),
            )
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
        if (!steamAuthenticationAvailable || steamAuthBusy) return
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
        steamCredentialChallenge = null
        steamQrChallenge = null
    }

    private fun prepareSteamAuthentication(itemId: String) {
        cancelSteamAuthentication()
        require(secureItems.any { item ->
            item.id == itemId && item.authenticator?.otpType == VaultOtpType.STEAM
        }) { "Steam authenticator is unavailable" }
        steamAuthTargetItemId = itemId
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
        steamCredentialChallenge = null
        steamQrChallenge = null
    }

    private fun launchSteamAuthentication(block: suspend (Long) -> Unit) {
        steamAuthJob?.cancel()
        val requestToken = ++steamAuthRequestToken
        steamAuthBusy = true
        steamAuthError = null
        steamAuthMessage = null
        steamAuthIssue = null
        steamAuthJob = scope.launch {
            try {
                block(requestToken)
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Throwable) {
                if (isCurrentSteamAuthentication(requestToken)) {
                    steamAuthError = failure.message ?: "Steam authentication failed"
                }
            } finally {
                if (requestToken == steamAuthRequestToken) {
                    steamAuthBusy = false
                    steamAuthJob = null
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
        val itemId = steamAuthTargetItemId ?: return
        val item = secureItems.firstOrNull { it.id == itemId }
            ?: error("Steam authenticator is unavailable")
        val data = item.authenticator?.takeIf { it.otpType == VaultOtpType.STEAM }
            ?: error("Steam authenticator is unavailable")
        if (data.steamId.isNotBlank() && data.steamId != authenticated.steamId) {
            steamAuthIssue = SteamAuthenticationIssue.ACCOUNT_MISMATCH
            steamCredentialChallenge = null
            steamQrChallenge = null
            error("This Steam login belongs to a different account")
        }
        val updated = item.copy(
            authenticator = data.copy(
                accountName = data.accountName.ifBlank { authenticated.accountName },
                steamId = authenticated.steamId,
                steamAccessToken = authenticated.accessToken,
                steamRefreshToken = authenticated.refreshToken,
                steamLoginSecure = authenticated.steamLoginSecure,
            ).normalized(),
        )
        vault.saveSecureItem(updated, nowEpochMillis())
        refreshAll()
        if (!isCurrentSteamAuthentication(requestToken)) return
        steamNetworkItemId = itemId
        steamCredentialChallenge = null
        steamQrChallenge = null
        steamAuthError = null
        steamAuthIssue = null
        steamAuthMessage = "Steam session saved"
    }

    private fun isCurrentSteamAuthentication(requestToken: Long): Boolean =
        requestToken == steamAuthRequestToken && isUnlocked

    fun beginBitwardenSendLogin(
        vaultUrl: String,
        email: String,
        password: String,
        captchaResponse: String? = null,
    ) {
        if (!bitwardenSendAvailable || bitwardenSendBusy) return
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
            val result = bitwardenSendService.sync(connection)
            if (!isCurrentBitwardenSendRequest(requestToken)) return@launchBitwardenSend
            updateBitwardenSendPreferences(
                bitwardenSendPreferences.copy(
                    connection = result.connection,
                    cachedItems = result.items,
                    lastSyncAtEpochMillis = nowEpochMillis(),
                ),
            )
            bitwardenSendMessage = "Bitwarden Send synchronized"
        }
    }

    fun createBitwardenTextSend(draft: BitwardenTextSendDraft) {
        val connection = bitwardenSendConnection ?: return
        if (!draft.canCreate || bitwardenSendBusy) return
        launchBitwardenSend { requestToken ->
            val result = bitwardenSendService.createTextSend(connection, draft, nowEpochMillis())
            if (!isCurrentBitwardenSendRequest(requestToken)) return@launchBitwardenSend
            updateBitwardenSendPreferences(
                bitwardenSendPreferences.copy(
                    connection = result.connection,
                    cachedItems = listOf(result.item) + bitwardenSendPreferences.cachedItems.filterNot { it.id == result.item.id },
                    lastSyncAtEpochMillis = nowEpochMillis(),
                ),
            )
            bitwardenSendMessage = "Bitwarden Send created"
        }
    }

    suspend fun chooseBitwardenSendFile() =
        fileGateway.openBounded(listOf(ATTACHMENT_FILE_TYPE), BitwardenFileSendDraft.MAX_FILE_BYTES)

    fun createBitwardenFileSend(draft: BitwardenFileSendDraft) {
        val connection = bitwardenSendConnection
        if (connection == null || !connection.premium || !draft.canCreate || bitwardenSendBusy) {
            draft.fileBytes.fill(0)
            return
        }
        launchBitwardenSend { requestToken ->
            try {
                val result = bitwardenSendService.createFileSend(connection, draft, nowEpochMillis())
                if (!isCurrentBitwardenSendRequest(requestToken)) return@launchBitwardenSend
                updateBitwardenSendPreferences(
                    bitwardenSendPreferences.copy(
                        connection = result.connection,
                        cachedItems = listOf(result.item) +
                            bitwardenSendPreferences.cachedItems.filterNot { it.id == result.item.id },
                        lastSyncAtEpochMillis = nowEpochMillis(),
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
        if (bitwardenSendBusy) return
        launchBitwardenSend { requestToken ->
            val updatedConnection = bitwardenSendService.deleteSend(connection, sendId)
            if (!isCurrentBitwardenSendRequest(requestToken)) return@launchBitwardenSend
            updateBitwardenSendPreferences(
                bitwardenSendPreferences.copy(
                    connection = updatedConnection,
                    cachedItems = bitwardenSendPreferences.cachedItems.filterNot { it.id == sendId },
                ),
            )
            bitwardenSendMessage = "Bitwarden Send deleted"
        }
    }

    fun disconnectBitwardenSend() {
        cancelBitwardenSendLogin()
        bitwardenSendPreferences = BitwardenSendPreferences()
        persistUiPreferences()
    }

    fun cancelBitwardenSendLogin() {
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
        scope.launch {
            updateDelivery.checkLatestRelease(CURRENT_VERSION)
                .onSuccess { release ->
                    updateRelease = release
                    updateCheckStatus = if (release.isUpdateAvailable) {
                        UpdateCheckStatus.AVAILABLE
                    } else {
                        UpdateCheckStatus.UP_TO_DATE
                    }
                }
                .onFailure { failure ->
                    updateCheckError = failure.message ?: "Update check failed"
                    updateCheckStatus = UpdateCheckStatus.FAILED
                }
        }
    }

    private fun launchBitwardenSend(block: suspend (Long) -> Unit) {
        val requestToken = ++bitwardenSendRequestToken
        bitwardenSendBusy = true
        bitwardenSendError = null
        bitwardenSendMessage = null
        bitwardenSendCaptchaMessage = null
        bitwardenSendCaptchaSiteKey = null
        bitwardenSendJob = scope.launch {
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
                val synced = bitwardenSendService.sync(result.connection)
                if (!isCurrentBitwardenSendRequest(requestToken)) return
                updateBitwardenSendPreferences(
                    BitwardenSendPreferences(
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
        bitwardenSendPreferences = preferences
        vault.saveUiPreferences(buildUiPreferences())
    }

    private fun isCurrentBitwardenSendRequest(requestToken: Long): Boolean =
        requestToken == bitwardenSendRequestToken && isUnlocked

    fun selectSteamNetworkItem(itemId: String?) {
        steamNetworkItemId = itemId
        clearSteamNetworkResults()
    }

    fun clearSteamNetworkResults() {
        steamNetworkRequestToken++
        steamNetworkBusy = false
        steamNetworkError = null
        steamNetworkMessage = null
        steamConfirmations = emptyList()
        steamInventoryOverview = null
        steamInventoryPage = null
        steamMarketPrice = null
        steamMarketHistory = emptyList()
        steamMarketListings = null
        steamMarketSellResult = null
    }

    fun refreshSteamConfirmations(itemId: String) = launchSteamNetwork { requestToken ->
        val session = requireNotNull(steamSession(itemId)) { "Steam 项目缺少会话字段" }
        val result = steamCommunityService.fetchConfirmations(session, nowEpochMillis() / 1_000L)
        if (!isCurrentSteamRequest(requestToken)) return@launchSteamNetwork
        steamNetworkItemId = itemId
        steamConfirmations = result
        steamNetworkMessage = "已刷新 ${steamConfirmations.size} 条确认请求"
    }

    fun respondSteamConfirmation(itemId: String, confirmation: SteamConfirmation, accept: Boolean) = launchSteamNetwork { requestToken ->
        val session = requireNotNull(steamSession(itemId)) { "Steam 项目缺少会话字段" }
        val success = steamCommunityService.respondConfirmation(
            session = session,
            confirmation = confirmation,
            accept = accept,
            nowSeconds = nowEpochMillis() / 1_000L,
        )
        if (!isCurrentSteamRequest(requestToken)) return@launchSteamNetwork
        require(success) { "Steam 未接受此确认操作" }
        steamConfirmations = steamConfirmations.filterNot { it.id == confirmation.id }
        steamNetworkMessage = if (accept) "确认请求已允许" else "确认请求已拒绝"
    }

    fun refreshSteamInventory(itemId: String) = launchSteamNetwork { requestToken ->
        val session = requireNotNull(steamSession(itemId)) { "Steam 项目缺少社区会话" }
        val result = steamCommunityService.fetchInventoryOverview(session)
        if (!isCurrentSteamRequest(requestToken)) return@launchSteamNetwork
        steamNetworkItemId = itemId
        steamInventoryOverview = result
        steamInventoryPage = null
        steamNetworkMessage = "已刷新库存概览"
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
        steamInventoryPage = result
        steamNetworkMessage = "已加载库存物品"
    }

    fun loadSteamMarketPrice(appId: Int, marketHashName: String) = launchSteamNetwork { requestToken ->
        val result = steamCommunityService.fetchMarketPrice(appId, marketHashName)
        if (!isCurrentSteamRequest(requestToken)) return@launchSteamNetwork
        steamMarketPrice = result
        steamNetworkMessage = if (steamMarketPrice == null) "没有可用的市场报价" else "已加载市场报价"
    }

    fun refreshSteamMarket(itemId: String) = launchSteamNetwork { requestToken ->
        val session = requireNotNull(steamSession(itemId)) { "Steam 项目缺少社区会话" }
        val result = steamCommunityService.fetchMyListings(session)
        if (!isCurrentSteamRequest(requestToken)) return@launchSteamNetwork
        steamNetworkItemId = itemId
        steamMarketListings = result
        steamMarketHistory = emptyList()
        steamNetworkMessage = "已刷新我的市场挂单"
    }

    fun loadSteamMarketHistory(itemId: String, appId: Int, marketHashName: String) = launchSteamNetwork { requestToken ->
        val session = requireNotNull(steamSession(itemId)) { "Steam 项目缺少社区会话" }
        val result = steamCommunityService.fetchMarketHistory(session, appId, marketHashName)
        if (!isCurrentSteamRequest(requestToken)) return@launchSteamNetwork
        steamNetworkItemId = itemId
        steamMarketHistory = result
        steamNetworkMessage = "已加载市场历史"
    }

    fun sellSteamInventoryItem(itemId: String, item: SteamInventoryItem, priceReceive: Int) = launchSteamNetwork { requestToken ->
        val session = requireNotNull(steamSession(itemId)) { "Steam 项目缺少社区会话" }
        val result = steamCommunityService.sellInventoryItem(session, item, priceReceive)
        if (!isCurrentSteamRequest(requestToken)) return@launchSteamNetwork
        steamMarketSellResult = result
        steamNetworkMessage = when {
            result.success && result.requiresConfirmation -> "出售请求已提交，等待 Steam 手机确认"
            result.success -> "出售请求已提交"
            else -> result.message ?: "Steam 未接受出售请求"
        }
    }

    fun cancelSteamMarketListing(itemId: String, listing: SteamMarketListing) = launchSteamNetwork { requestToken ->
        val session = requireNotNull(steamSession(itemId)) { "Steam 项目缺少社区会话" }
        val success = steamCommunityService.cancelMarketListing(session, listing)
        if (!isCurrentSteamRequest(requestToken)) return@launchSteamNetwork
        require(success) { "Steam 未接受撤单请求；可能需要手机确认或挂单已变化" }
        steamMarketListings?.let { current ->
            steamMarketListings = current.copy(
                items = current.items.filterNot { it.listingId == listing.listingId },
                totalActive = (current.totalActive - 1).coerceAtLeast(0),
            )
        }
        steamNetworkMessage = "挂单已撤销"
    }

    private fun launchSteamNetwork(block: suspend (Long) -> Unit) {
        if (steamNetworkBusy) return
        val requestToken = ++steamNetworkRequestToken
        steamNetworkBusy = true
        steamNetworkError = null
        steamNetworkMessage = null
        scope.launch {
            try {
                block(requestToken)
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Throwable) {
                if (requestToken == steamNetworkRequestToken && isUnlocked) {
                    steamNetworkError = failure.message ?: "Steam 网络操作失败"
                }
            } finally {
                if (requestToken == steamNetworkRequestToken) steamNetworkBusy = false
            }
        }
    }

    private fun isCurrentSteamRequest(requestToken: Long): Boolean =
        requestToken == steamNetworkRequestToken && isUnlocked

    fun dismissQrImport() {
        pendingQrImport = null
    }

    fun confirmQrImport() {
        val preview = pendingQrImport ?: return
        pendingQrImport = null
        scope.launch {
            persistOperation {
                when (preview) {
                    is QrImportPreview.Authenticator -> vault.saveSecureItem(preview.item, nowEpochMillis())
                    is QrImportPreview.Password -> vault.saveEntry(preview.entry, nowEpochMillis())
                }
                refreshAll()
            }
        }
    }

    fun importPendingShare() {
        val input = pendingShareInput ?: return
        pendingShareInput = null
        pendingQrImport = null
        launchExchange {
            require(vault.isUnlocked) { "请先解锁保险库" }
            val bytes = input.bytes ?: input.text?.encodeToByteArray()
                ?: error("分享内容为空")
            val name = input.fileName.orEmpty().lowercase()
            val data = when {
                name.endsWith(".csv") || input.mimeType.contains("csv", true) -> PortableVaultData(
                    exportedAtEpochMillis = nowEpochMillis(),
                    entries = PasswordCsvCodec.decode(bytes).map { it.toVaultEntry(vault.createEntryId()) },
                )
                else -> runCatching { PortableVaultCodec.decode(bytes) }.getOrElse {
                    BitwardenJsonCodec.decode(bytes, nowEpochMillis(), nowEpochMillis()).data.copy(passkeys = emptyList())
                }
            }
            vault.importPortableData(data, PortableImportMode.MERGE, nowEpochMillis())
            refreshAll()
            "分享内容已导入 ${data.entries.size + data.secureItems.size} 项"
        }
    }

    fun clearAccessError() {
        accessError = null
    }

    fun clearOperationError() {
        operationError = null
    }

    fun clearExchangeResult() {
        exchangeMessage = null
        exchangeError = null
    }

    fun exportEncryptedBackup() = launchExchange {
        val bytes = vault.exportEncryptedBackup()
        fileGateway.save(
            ExchangeSaveRequest(
                suggestedName = "monica-backup-${nowEpochMillis()}.mkv",
                bytes = bytes,
                mimeType = "application/octet-stream",
            ),
        )?.let { "加密备份已保存" }
    }

    fun restoreEncryptedBackup(masterPassword: String) = launchExchange {
        require(masterPassword.isNotBlank()) { "请输入备份主密码" }
        val selected = fileGateway.open(listOf(BACKUP_FILE_TYPE)) ?: return@launchExchange null
        when (val result = vault.restoreEncryptedBackup(selected.bytes, masterPassword)) {
            VaultRestoreResult.Success -> {
                loadUnlockedEntries()
                "备份已恢复"
            }
            VaultRestoreResult.InvalidCredentials -> error("备份主密码错误")
            is VaultRestoreResult.Corrupted -> error("备份文件损坏：${result.message}")
            is VaultRestoreResult.StorageFailure -> error(result.message)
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
        )?.let { "Portable JSON 已保存；文件包含明文敏感数据" }
    }

    fun importPortableJson(mode: PortableImportMode) = launchExchange {
        val selected = fileGateway.open(listOf(JSON_FILE_TYPE)) ?: return@launchExchange null
        val data = PortableVaultCodec.decode(selected.bytes)
        vault.importPortableData(data, mode, nowEpochMillis())
        refreshAll()
        "已导入 ${data.entries.size + data.secureItems.size + data.passkeys.size} 项"
    }

    fun exportPasswordCsv() = launchExchange {
        val data = vault.exportPortableData(nowEpochMillis())
        val bytes = PasswordCsvCodec.encode(data.entries.map(PasswordCsvRecord::fromEntry))
        fileGateway.save(
            ExchangeSaveRequest(
                suggestedName = "monica-passwords-${nowEpochMillis()}.csv",
                bytes = bytes,
                mimeType = "text/csv",
            ),
        )?.let { "密码 CSV 已保存；文件包含明文密码" }
    }

    fun importPasswordCsv(mode: PortableImportMode) = launchExchange {
        val selected = fileGateway.open(listOf(CSV_FILE_TYPE)) ?: return@launchExchange null
        val records = PasswordCsvCodec.decode(selected.bytes)
        val data = PortableVaultData(
            exportedAtEpochMillis = nowEpochMillis(),
            entries = records.map { it.toVaultEntry(vault.createEntryId()) },
        )
        vault.importPortableData(data, mode, nowEpochMillis())
        refreshAll()
        "已导入 ${records.size} 个密码"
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
        )?.let { "KeePass KDBX 已保存" }
    }

    fun importKeePass(password: String, mode: PortableImportMode) = launchExchange {
        require(password.isNotBlank()) { "请输入 KDBX 密码" }
        val selected = fileGateway.open(listOf(KDBX_FILE_TYPE)) ?: return@launchExchange null
        val data = decodeKeePassKdbx(
            encoded = selected.bytes,
            credentials = KdbxCredentials(password = password),
            databaseId = nowEpochMillis(),
            importedAtEpochMillis = nowEpochMillis(),
        )
        vault.importPortableData(data, mode, nowEpochMillis())
        refreshAll()
        "已导入 ${data.entries.size + data.secureItems.size + data.passkeys.size} 项"
    }

    fun importBitwarden(mode: PortableImportMode) = launchExchange {
        val selected = fileGateway.open(listOf(JSON_FILE_TYPE)) ?: return@launchExchange null
        val result = BitwardenJsonCodec.decode(selected.bytes, nowEpochMillis(), nowEpochMillis())
        val safeData = result.data.copy(passkeys = emptyList())
        vault.importPortableData(safeData, mode, nowEpochMillis())
        refreshAll()
        val count = safeData.entries.size + safeData.secureItems.size
        if (result.passkeyMaterials.isEmpty()) {
            "已导入 $count 项"
        } else {
            "已导入 $count 项，${result.passkeyMaterials.size} 个 Passkey 等待平台密钥导入"
        }
    }

    fun previewMonicaAndroidMigration(password: String, mode: PortableImportMode) = launchExchange {
        val selected = fileGateway.open(listOf(MONICA_MIGRATION_FILE_TYPE, CSV_FILE_TYPE))
            ?: return@launchExchange null
        val result = vault.decodeMonicaAndroidMigration(
            encoded = selected.bytes,
            password = password,
            importedAtEpochMillis = nowEpochMillis(),
        )
        pendingMigration = result to mode
        migrationPreview = result.preview
        null
    }

    fun cancelMonicaAndroidMigration() {
        pendingMigration = null
        migrationPreview = null
    }

    fun confirmMonicaAndroidMigration() = launchExchange {
        val pending = pendingMigration ?: return@launchExchange null
        vault.importPortableData(pending.first.data, pending.second, nowEpochMillis())
        pendingMigration = null
        migrationPreview = null
        refreshAll()
        "已导入 ${pending.first.preview.importCount} 项；跳过 ${pending.first.preview.skippedItems.size} 项"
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

    fun lock() {
        if (!isUnlocked && !vault.isUnlocked) return
        clearDecryptedUiState()
        scope.launch {
            vault.lock()
        }
    }

    private fun clearDecryptedUiState() {
        cancelSteamAuthentication()
        cancelBitwardenSendLogin()
        isUnlocked = false
        entries = emptyList()
        categoryRecords = emptyList()
        secureItems = emptyList()
        passkeys = emptyList()
        bitwardenSendPreferences = BitwardenSendPreferences()
        selectedEntryId = null
        pendingShareInput = null
        steamNetworkBusy = false
        steamNetworkItemId = null
        clearSteamNetworkResults()
        isAddDialogOpen = false
        closeSecondaryEditor()
        searchQuery = ""
        operationError = null
        exchangeMessage = null
        exchangeError = null
        pendingMigration = null
        migrationPreview = null
        currentDestination = VaultDestination.PASSWORDS
        clearFilters()
    }

    fun selectDestination(destination: VaultDestination) {
        closeSecondaryEditor()
        closeSecondaryDetail()
        currentDestination = destination
    }

    fun openSecondaryEditor(itemId: String?) {
        closeSecondaryDetail()
        secondaryEditorItemId = itemId
        isSecondaryEditorOpen = true
    }

    fun closeSecondaryEditor() {
        isSecondaryEditorOpen = false
        secondaryEditorItemId = null
    }

    fun openSecondaryDetail(itemId: String) {
        closeSecondaryEditor()
        passkeyDetailItemId = null
        secondaryDetailItemId = itemId
    }

    fun openPasskeyDetail(itemId: String) {
        closeSecondaryEditor()
        secondaryDetailItemId = null
        passkeyDetailItemId = itemId
    }

    fun closeSecondaryDetail() {
        secondaryDetailItemId = null
        passkeyDetailItemId = null
    }

    fun select(entryId: String?) {
        selectedEntryId = entryId
    }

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
        scope.launch {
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
                        vault.deleteAttachmentContent(attachmentId)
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
        scope.launch {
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
                        vault.deleteAttachmentContent(attachmentId)
                        throw failure
                    }
                    refreshAll()
                } finally {
                    selected.bytes.fill(0)
                }
            }
        }
    }

    fun exportSecureItemImage(itemId: String, attachmentId: String) {
        scope.launch {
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

    suspend fun loadSecureItemImageBytes(itemId: String, attachmentId: String): ByteArray {
        val attachment = secureItems.firstOrNull { it.id == itemId }
            ?.attachments?.firstOrNull { it.id == attachmentId }
            ?: error("图片附件不存在")
        require(attachment.mimeType in SUPPORTED_IMAGE_MIME_TYPES) { "附件不是受支持的图片" }
        return vault.readAttachmentContent(attachmentId)
    }

    fun deleteSecureItemImage(itemId: String, attachmentId: String) {
        scope.launch {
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
        scope.launch {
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
        scope.launch {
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
            draft = PasswordEntryDraft(
                title = title,
                username = username,
                password = password,
                website = website,
                notes = notes,
                category = category,
            ),
        )
    }

    fun saveEntry(existingId: String?, draft: PasswordEntryDraft) {
        if (!draft.canSave) return
        val existing = existingId?.let { id -> entries.firstOrNull { it.id == id } }
        val now = nowEpochMillis()
        val entry = existing?.copy(
            title = draft.title.trim(),
            username = draft.username.trim(),
            password = draft.password,
            website = draft.website.trim(),
            websites = draft.websites.map(String::trim).filter(String::isNotBlank).distinct(),
            notes = draft.notes.trim(),
            category = draft.category.trim().ifBlank { "未分类" },
            loginType = draft.loginType,
            ssoProvider = draft.ssoProvider.trim(),
            appPackageName = draft.appPackageName.trim(),
            appName = draft.appName.trim(),
            email = draft.email.trim(),
            phone = draft.phone.trim(),
            addressLine = draft.addressLine.trim(),
            city = draft.city.trim(),
            state = draft.state.trim(),
            zipCode = draft.zipCode.trim(),
            country = draft.country.trim(),
            creditCardNumber = draft.creditCardNumber.trim(),
            creditCardHolder = draft.creditCardHolder.trim(),
            creditCardExpiry = draft.creditCardExpiry.trim(),
            creditCardCVV = draft.creditCardCVV.trim(),
            authenticatorKey = draft.authenticatorKey.trim(),
            wifiMetadata = draft.wifiMetadata.trim(),
            barcodePayload = draft.barcodePayload.trim(),
            sshKeyData = draft.sshKeyData.trim(),
            customIconType = draft.customIconType,
            customIconValue = draft.customIconValue,
            customIconUpdatedAt = if (draft.customIconValue != existing.customIconValue) now else existing.customIconUpdatedAt,
            customFields = draft.customFields,
        ) ?: VaultEntry(
            id = vault.createEntryId(),
            title = draft.title.trim(),
            username = draft.username.trim(),
            password = draft.password,
            website = draft.website.trim(),
            websites = draft.websites.map(String::trim).filter(String::isNotBlank).distinct(),
            notes = draft.notes.trim(),
            category = draft.category.trim().ifBlank { "未分类" },
            loginType = draft.loginType,
            ssoProvider = draft.ssoProvider.trim(),
            appPackageName = draft.appPackageName.trim(),
            appName = draft.appName.trim(),
            email = draft.email.trim(),
            phone = draft.phone.trim(),
            addressLine = draft.addressLine.trim(),
            city = draft.city.trim(),
            state = draft.state.trim(),
            zipCode = draft.zipCode.trim(),
            country = draft.country.trim(),
            creditCardNumber = draft.creditCardNumber.trim(),
            creditCardHolder = draft.creditCardHolder.trim(),
            creditCardExpiry = draft.creditCardExpiry.trim(),
            creditCardCVV = draft.creditCardCVV.trim(),
            authenticatorKey = draft.authenticatorKey.trim(),
            wifiMetadata = draft.wifiMetadata.trim(),
            barcodePayload = draft.barcodePayload.trim(),
            sshKeyData = draft.sshKeyData.trim(),
            customIconType = draft.customIconType,
            customIconValue = draft.customIconValue,
            customIconUpdatedAt = if (draft.customIconValue != null) now else 0,
            customFields = draft.customFields,
            createdAtEpochMillis = now,
            updatedAtEpochMillis = now,
        )
        scope.launch {
            persistOperation {
                vault.saveEntry(entry, changedAtEpochMillis = now)
                refresh(entry.id)
                isAddDialogOpen = false
            }
        }
    }

    fun toggleFavorite() {
        val current = selectedEntry ?: return
        val now = nowEpochMillis()
        scope.launch {
            persistOperation {
                vault.setFavorite(current.id, !current.isFavorite, now)
                refresh(current.id)
            }
        }
    }

    fun toggleArchived() {
        val current = selectedEntry ?: return
        val now = nowEpochMillis()
        scope.launch {
            persistOperation {
                vault.setArchived(current.id, !current.isArchived, now)
                refresh(current.id)
            }
        }
    }

    fun deleteSelected() {
        val current = selectedEntry ?: return
        val now = nowEpochMillis()
        scope.launch {
            persistOperation {
                vault.softDelete(current.id, now)
                refresh(null)
            }
        }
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
            scheduledBackupController.configureWebDav(connection, intervalHours, wifiOnly)
            scheduledBackupSettings = scheduledBackupController.load()
            "WebDAV 自动加密备份已启用"
        }

    fun enableScheduledOneDrive(connection: OneDriveConnection, intervalHours: Long, wifiOnly: Boolean) =
        launchExchange {
            scheduledBackupController.configureOneDrive(connection, intervalHours, wifiOnly)
            scheduledBackupSettings = scheduledBackupController.load()
            "OneDrive 自动加密备份已启用"
        }

    fun runScheduledBackupNow() = launchExchange {
        scheduledBackupController.runNow()
        "加密备份任务已提交"
    }

    fun disableScheduledBackup() = launchExchange {
        scheduledBackupController.disable()
        scheduledBackupSettings = scheduledBackupController.load()
        "自动加密备份已停用"
    }

    fun saveSecureItem(item: VaultSecureItem, closeEditorAfterSave: Boolean = true) {
        val now = nowEpochMillis()
        scope.launch {
            persistOperation {
                vault.saveSecureItem(item, now)
                refreshAll()
                if (closeEditorAfterSave) {
                    closeSecondaryEditor()
                } else if (isSecondaryEditorOpen) {
                    secondaryEditorItemId = item.id
                    isSecondaryEditorOpen = true
                }
            }
        }
    }

    fun toggleSecureItemFavorite(id: String) {
        val current = secureItems.firstOrNull { it.id == id } ?: return
        val now = nowEpochMillis()
        scope.launch {
            persistOperation {
                vault.setSecureItemFavorite(id, !current.isFavorite, now)
                refreshAll()
            }
        }
    }

    fun deleteSecureItem(id: String) {
        val now = nowEpochMillis()
        scope.launch {
            persistOperation {
                vault.softDeleteSecureItem(id, now)
                refreshAll()
            }
        }
    }

    fun restoreDeletedEntry(id: String) {
        val now = nowEpochMillis()
        scope.launch {
            persistOperation {
                vault.restore(id, now)
                refreshAll()
            }
        }
    }

    fun permanentlyDeleteEntry(id: String) {
        scope.launch {
            persistOperation {
                vault.permanentlyDelete(id)
                refreshAll()
            }
        }
    }

    fun restoreDeletedSecureItem(id: String) {
        val now = nowEpochMillis()
        scope.launch {
            persistOperation {
                vault.restoreSecureItem(id, now)
                refreshAll()
            }
        }
    }

    fun permanentlyDeleteSecureItem(id: String) {
        scope.launch {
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
        scope.launch {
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
        scope.launch {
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
        scope.launch {
            persistOperation {
                ids.forEach { id -> vault.setSecureItemFavorite(id, shouldFavorite, now) }
                refreshAll()
            }
        }
    }

    fun moveSecureItemsToCategory(ids: Set<String>, categoryId: String?) {
        if (ids.isEmpty()) return
        val now = nowEpochMillis()
        scope.launch {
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
        scope.launch {
            persistOperation {
                vault.upsertCategory(category)
                refreshAll()
            }
        }
    }

    fun deleteCategory(id: String) {
        scope.launch {
            persistOperation {
                vault.deleteCategory(id)
                refreshAll()
            }
        }
    }

    fun savePasskey(passkey: VaultPasskey) {
        val now = nowEpochMillis()
        scope.launch {
            persistOperation {
                vault.savePasskey(passkey, now)
                refreshAll()
            }
        }
    }

    fun togglePasskeyFavorite(id: String) {
        val current = passkeys.firstOrNull { it.id == id } ?: return
        savePasskey(current.copy(isFavorite = !current.isFavorite))
    }

    fun togglePasskeysFavorite(ids: Set<String>) {
        if (ids.isEmpty()) return
        val selected = passkeys.filter { it.id in ids }
        val shouldFavorite = selected.any { !it.isFavorite }
        selected.forEach { savePasskey(it.copy(isFavorite = shouldFavorite)) }
    }

    fun deletePasskey(id: String) {
        scope.launch {
            persistOperation {
                vault.permanentlyDeletePasskey(id)
                refreshAll()
            }
        }
    }

    fun movePasskeysToCategory(ids: Set<String>, categoryId: String?) {
        if (ids.isEmpty()) return
        val now = nowEpochMillis()
        scope.launch {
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
        visibleDestinations = (updated + VaultDestination.SETTINGS).distinct()
        if (currentDestination !in visibleDestinations) currentDestination = visibleDestinations.first()
        persistUiPreferences()
    }

    fun moveDestination(destination: VaultDestination, offset: Int) {
        if (destination == VaultDestination.SETTINGS) return
        val items = visibleDestinations.filterNot { it == VaultDestination.SETTINGS }.toMutableList()
        val from = items.indexOf(destination)
        if (from < 0) return
        val to = (from + offset).coerceIn(0, items.lastIndex)
        if (from == to) return
        items.add(to, items.removeAt(from))
        visibleDestinations = items + VaultDestination.SETTINGS
        persistUiPreferences()
    }

    fun recordGeneratedValue(mode: String, value: String) {
        if (value.isBlank()) return
        val record = GeneratedHistoryRecord(
            id = "${nowEpochMillis()}-${value.hashCode()}",
            mode = mode,
            value = value,
            createdAtEpochMillis = nowEpochMillis(),
        )
        generatorHistory = (listOf(record) + generatorHistory.filterNot { it.value == value }).take(50)
        persistUiPreferences()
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
        if (selectedEntryId !in visibleEntries.map(VaultEntry::id)) {
            selectedEntryId = visibleEntries.firstOrNull()?.id
        }
        persistUiPreferences()
    }

    fun clearFilters() {
        favoriteOnly = false
        notesOnly = false
        authenticatorOnly = false
        attachmentsOnly = false
        selectedPasswordSource = PasswordSourceFilter.ALL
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
        scope.launch {
            try {
                block()
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Throwable) {
                accessError = failure.message ?: "保险库操作失败"
            } finally {
                isBusy = false
            }
        }
    }

    private suspend fun loadUnlockedEntries() {
        entries = vault.getAll()
        categoryRecords = vault.getCategories()
        secureItems = vault.getSecureItems()
        passkeys = vault.getPasskeys()
        applyUiPreferences(vault.getUiPreferences())
        selectedEntryId = visibleEntries.firstOrNull()?.id
        isUnlocked = true
        accessError = null
    }

    private suspend fun refresh(preferredSelection: String?) {
        refreshAll()
        selectedEntryId = preferredSelection?.takeIf { preferred ->
            entries.any { it.id == preferred }
        } ?: visibleEntries.firstOrNull()?.id
    }

    private suspend fun refreshAll() {
        entries = vault.getAll()
        categoryRecords = vault.getCategories()
        secureItems = vault.getSecureItems()
        passkeys = vault.getPasskeys()
    }

    private fun applyUiPreferences(preferences: VaultUiPreferences) {
        themeMode = runCatching { VaultThemeMode.valueOf(preferences.themeMode) }
            .getOrDefault(VaultThemeMode.SYSTEM)
        language = VaultLanguage.fromPreference(preferences.language)
        colorScheme = runCatching { VaultColorScheme.valueOf(preferences.colorScheme) }
            .getOrDefault(VaultColorScheme.DEFAULT)
        customColorSeeds = preferences.customColorSeeds.normalized()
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
        visibleDestinations = (restored.ifEmpty { DEFAULT_DESTINATIONS.filterNot { it == VaultDestination.SETTINGS } } +
            VaultDestination.SETTINGS).distinct()
        noteGridMode = preferences.noteGridMode
        generatorHistory = preferences.generatorHistory.take(50)
        generatorPreferences = preferences.generator
        vaultV2Preferences = preferences.vaultV2
        uiCustomizationPreferences = preferences.customization.normalized()
        bitwardenSendPreferences = preferences.bitwardenSend
    }

    private fun buildUiPreferences(): VaultUiPreferences = VaultUiPreferences(
        defaultsVersion = 2,
        themeMode = themeMode.name,
        language = language.preferenceValue,
        colorScheme = colorScheme.name,
        customColorSeeds = customColorSeeds.normalized(),
        screenshotProtectionEnabled = screenshotProtectionEnabled,
        autoLockSeconds = autoLockSeconds,
        clipboardClearSeconds = clipboardClearSeconds,
        destinationOrder = visibleDestinations.map(VaultDestination::name),
        noteGridMode = noteGridMode,
        generatorHistory = generatorHistory,
        generator = generatorPreferences,
        vaultV2 = vaultV2Preferences,
        customization = uiCustomizationPreferences.normalized(),
        bitwardenSend = bitwardenSendPreferences,
    )

    private fun persistUiPreferences() {
        if (!isUnlocked) return
        scope.launch {
            persistOperation {
                vault.saveUiPreferences(buildUiPreferences())
            }
        }
    }

    private suspend fun persistOperation(block: suspend () -> Unit) {
        operationError = null
        try {
            block()
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Throwable) {
            operationError = failure.message ?: "保存保险库失败"
        }
    }

    private fun launchExchange(block: suspend () -> String?) {
        if (exchangeBusy) return
        exchangeBusy = true
        clearExchangeResult()
        scope.launch {
            try {
                exchangeMessage = block()
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Throwable) {
                exchangeError = failure.message ?: "数据交换失败"
            } finally {
                exchangeBusy = false
            }
        }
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
        return when (val result = transport.read(REMOTE_BACKUP_PATH, remoteEtags[key])) {
            RemoteReadResult.Missing -> error("远端备份不存在")
            is RemoteReadResult.NotModified -> "远端备份没有变化"
            is RemoteReadResult.Found -> when (val restore = vault.restoreEncryptedBackup(result.value.bytes, masterPassword)) {
                VaultRestoreResult.Success -> {
                    remoteEtags[key] = result.value.metadata.etag
                    loadUnlockedEntries()
                    "远端备份已下载并恢复"
                }
                VaultRestoreResult.InvalidCredentials -> error("保险库主密码错误")
                is VaultRestoreResult.Corrupted -> error("远端备份损坏：${restore.message}")
                is VaultRestoreResult.StorageFailure -> error(restore.message)
            }
        }
    }

    private companion object {
        val BACKUP_FILE_TYPE = ExchangeFileType("Monica 加密备份", listOf("mkv"), listOf("application/octet-stream"))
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
        const val CURRENT_VERSION = "1.0.0"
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

fun filterVaultEntries(
    entries: List<VaultEntry>,
    query: String,
    favoriteOnly: Boolean = false,
    notesOnly: Boolean = false,
    authenticatorOnly: Boolean = false,
    attachmentsOnly: Boolean = false,
    category: String? = null,
    sourceFilter: PasswordSourceFilter = PasswordSourceFilter.ALL,
    smartDeduplicationEnabled: Boolean = false,
): List<VaultEntry> {
    val normalized = query.trim().lowercase()
    val filtered = entries
        .asSequence()
        .filter { entry ->
            normalized.isEmpty() ||
                entry.title.lowercase().contains(normalized) ||
                entry.username.lowercase().contains(normalized) ||
                entry.allWebsites.any { it.lowercase().contains(normalized) } ||
                entry.email.lowercase().contains(normalized) ||
                entry.appName.lowercase().contains(normalized) ||
                entry.category.lowercase().contains(normalized) ||
                entry.customFields.any { field ->
                    !field.isProtected && when (field.title) {
                        VaultCustomField.USERNAME_ALIAS_FIELD_TITLE -> field.value.lowercase().contains(normalized)
                        VaultCustomField.USERNAME_ALIAS_META_FIELD_TITLE,
                        VaultCustomField.MANUAL_STACK_GROUP_FIELD_TITLE,
                        VaultCustomField.NO_STACK_FIELD_TITLE -> false
                        else -> field.title.lowercase().contains(normalized) ||
                            field.value.lowercase().contains(normalized)
                    }
                }
        }
        .filter { !favoriteOnly || it.isFavorite }
        .filter { !notesOnly || it.notes.isNotBlank() }
        .filter { !authenticatorOnly || it.hasAuthenticator }
        .filter { !attachmentsOnly || it.attachments.any { attachment -> !attachment.isDeleted } }
        .filter { category == null || it.category == category }
        .filter { it.matchesSourceFilter(sourceFilter) }
        .filter { !it.isDeleted && !it.isArchived }
        .toList()

    val isUnfilteredAllView = normalized.isEmpty() &&
        !favoriteOnly && !notesOnly && !authenticatorOnly && !attachmentsOnly &&
        category == null && sourceFilter == PasswordSourceFilter.ALL
    val displayEntries = when {
        !isUnfilteredAllView -> filtered
        smartDeduplicationEnabled -> smartDedupeVaultEntries(filtered)
        else -> dedupeExactVaultEntries(filtered)
    }
    return displayEntries
        .asSequence()
        .sortedWith(compareByDescending<VaultEntry> { it.isFavorite }.thenBy { it.title.lowercase() })
        .toList()
}

fun smartDedupeVaultEntries(entries: List<VaultEntry>): List<VaultEntry> {
    if (entries.size <= 1) return entries
    val indexById = entries.mapIndexed { index, entry -> entry.id to index }.toMap()
    val result = entries
        .groupBy(::buildSmartDedupeKey)
        .values
        .flatMap { accountEntries ->
            if (accountEntries.size <= 1) {
                accountEntries
            } else {
                accountEntries.groupBy(VaultEntry::password).values.mapNotNull(::pickBestVaultEntry)
            }
        }
    return result.sortedBy { indexById[it.id] ?: Int.MAX_VALUE }
}

private fun dedupeExactVaultEntries(entries: List<VaultEntry>): List<VaultEntry> {
    if (entries.size <= 1) return entries
    val indexById = entries.mapIndexed { index, entry -> entry.id to index }.toMap()
    return entries
        .groupBy(::buildExactDisplayKey)
        .values
        .mapNotNull(::pickBestVaultEntry)
        .sortedBy { indexById[it.id] ?: Int.MAX_VALUE }
}

private fun VaultEntry.matchesSourceFilter(filter: PasswordSourceFilter): Boolean = when (filter) {
    PasswordSourceFilter.ALL -> true
    PasswordSourceFilter.LOCAL -> resolveOwnership() is VaultPasswordOwnership.MonicaLocal
    PasswordSourceFilter.KEEPASS -> when (val ownership = resolveOwnership()) {
        is VaultPasswordOwnership.KeePass -> true
        is VaultPasswordOwnership.Conflict -> ownership.hasKeePass
        else -> false
    }
    PasswordSourceFilter.BITWARDEN -> when (val ownership = resolveOwnership()) {
        is VaultPasswordOwnership.Bitwarden -> true
        is VaultPasswordOwnership.Conflict -> ownership.hasBitwarden
        else -> false
    }
    PasswordSourceFilter.MDBX -> when (val ownership = resolveOwnership()) {
        is VaultPasswordOwnership.Mdbx -> true
        is VaultPasswordOwnership.Conflict -> ownership.hasMdbx
        else -> false
    }
}

private fun buildSmartDedupeKey(entry: VaultEntry): String = listOf(
    normalizeComparableText(entry.title),
    normalizeComparableText(entry.username),
    normalizeWebsiteForDedupe(entry.website),
).joinToString("|")

private fun buildExactDisplayKey(entry: VaultEntry): String = listOf(
    exactSourceKey(entry),
    normalizeComparableText(entry.title),
    normalizeComparableText(entry.username),
    normalizeWebsiteForDedupe(entry.website),
    entry.password,
).joinToString("|")

private fun exactSourceKey(entry: VaultEntry): String = when (val ownership = entry.resolveOwnership()) {
    is VaultPasswordOwnership.KeePass ->
        "kp:${ownership.databaseId}:${entry.keepassEntryUuid.orEmpty()}:${entry.keepassGroupPath.orEmpty()}"
    is VaultPasswordOwnership.Bitwarden ->
        "bw:${ownership.vaultId}:${entry.bitwardenCipherId.orEmpty()}:${entry.bitwardenFolderId.orEmpty()}"
    is VaultPasswordOwnership.Mdbx -> "mdbx:${ownership.databaseId}"
    is VaultPasswordOwnership.Conflict ->
        "conflict:${entry.keepassDatabaseId}:${entry.bitwardenVaultId}:${entry.mdbxDatabaseId}:" +
            "${entry.keepassEntryUuid.orEmpty()}:${entry.bitwardenCipherId.orEmpty()}"
    VaultPasswordOwnership.MonicaLocal -> "local:${entry.categoryId.orEmpty()}"
}

private fun pickBestVaultEntry(candidates: List<VaultEntry>): VaultEntry? = candidates.maxWithOrNull(
    compareBy<VaultEntry> { it.notes.trim().length }
        .thenBy { normalizeWebsiteForDedupe(it.website).length }
        .thenBy { normalizeComparableText(it.username).length }
        .thenBy { if (it.isFavorite) 1 else 0 }
        .thenBy(::ownershipPreference)
        .thenBy(VaultEntry::updatedAtEpochMillis),
)

private fun ownershipPreference(entry: VaultEntry): Int = when (entry.resolveOwnership()) {
    is VaultPasswordOwnership.Conflict -> 2
    is VaultPasswordOwnership.KeePass,
    is VaultPasswordOwnership.Mdbx,
    is VaultPasswordOwnership.Bitwarden -> 1
    VaultPasswordOwnership.MonicaLocal -> 0
}

private fun normalizeComparableText(value: String): String = value.trim().lowercase()

private fun normalizeWebsiteForDedupe(value: String): String {
    val raw = value.trim().lowercase()
    if (raw.isEmpty()) return ""
    val withoutFragment = raw.substringBefore('#').substringBefore('?')
    val scheme = withoutFragment.substringBefore("://", missingDelimiterValue = "")
    val withoutScheme = if (scheme.isNotEmpty()) withoutFragment.substringAfter("://") else withoutFragment
    val authority = withoutScheme.substringBefore('/').substringAfterLast('@')
    val path = withoutScheme.substringAfter('/', missingDelimiterValue = "").trimEnd('/')
    val withoutWww = authority.removePrefix("www.")
    val host = when {
        withoutWww.endsWith(":80") && (scheme.isEmpty() || scheme == "http") -> withoutWww.removeSuffix(":80")
        withoutWww.endsWith(":443") && (scheme.isEmpty() || scheme == "https") -> withoutWww.removeSuffix(":443")
        else -> withoutWww
    }
    return if (path.isBlank()) host else "$host/$path"
}
