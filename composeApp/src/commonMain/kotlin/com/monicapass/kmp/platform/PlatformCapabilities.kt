package com.monicapass.kmp.platform

import com.monicapass.kmp.sync.OneDriveConnection
import com.monicapass.kmp.sync.WebDavConnection
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.ensureActive

interface AppLifecycleLock {
    fun attach(onBackground: () -> Unit)
    fun detach()
    fun updateGracePeriodMillis(gracePeriodMillis: Long)
}

internal inline fun revokeSessionResource(revoke: () -> Unit) {
    try {
        revoke()
    } catch (_: Exception) {
        // A failed platform cleanup must not prevent revocation of the remaining resources.
    }
}

interface SensitiveClipboard {
    suspend fun copySensitive(text: String, expiresAfterMillis: Long = DEFAULT_CLIPBOARD_EXPIRY_MILLIS)
    /** Implementations must check current immediately before publication, with no suspension between. */
    suspend fun copySensitiveIfCurrent(text: String, expiresAfterMillis: Long = DEFAULT_CLIPBOARD_EXPIRY_MILLIS,
        current: () -> Boolean): Boolean = false
    /** A provider's mandatory expiry still applies when the user turns off automatic clearing. */
    suspend fun copySensitiveUntil(text: String, maximumMillis: Long, current: () -> Boolean): Boolean =
        maximumMillis > 0 && copySensitiveIfCurrent(text, minOf(DEFAULT_CLIPBOARD_EXPIRY_MILLIS, maximumMillis), current)
    fun clearOwned()
    fun close()
}

object NoOpSensitiveClipboard : SensitiveClipboard {
    override suspend fun copySensitive(text: String, expiresAfterMillis: Long) = Unit
    override fun clearOwned() = Unit
    override fun close() = Unit
}

const val DEFAULT_CLIPBOARD_EXPIRY_MILLIS = 30_000L

class ConfiguredSensitiveClipboard(
    private val delegate: SensitiveClipboard,
    private val sessionCurrent: (() -> Boolean)? = null,
    private val defaultExpiryMillis: () -> Long,
) : SensitiveClipboard {
    private fun expiry(millis: Long) = if (millis == DEFAULT_CLIPBOARD_EXPIRY_MILLIS) defaultExpiryMillis() else millis

    override suspend fun copySensitiveIfCurrent(text: String, expiresAfterMillis: Long, current: () -> Boolean): Boolean =
        delegate.copySensitiveIfCurrent(text, expiry(expiresAfterMillis)) { sessionCurrent?.invoke() != false && current() }

    override suspend fun copySensitive(text: String, expiresAfterMillis: Long) {
        if (sessionCurrent == null) {
            delegate.copySensitive(text, expiry(expiresAfterMillis))
        } else {
            delegate.copySensitiveIfCurrent(text, expiry(expiresAfterMillis), sessionCurrent)
        }
    }

    override suspend fun copySensitiveUntil(text: String, maximumMillis: Long, current: () -> Boolean): Boolean {
        if (maximumMillis <= 0) return false
        val preferred = defaultExpiryMillis().takeIf { it > 0 } ?: maximumMillis
        return delegate.copySensitiveIfCurrent(text, minOf(preferred, maximumMillis)) { sessionCurrent?.invoke() != false && current() }
    }
    override fun clearOwned() = delegate.clearOwned()
    override fun close() = delegate.close()
}

interface QrScanner {
    val isAvailable: Boolean
    suspend fun scan(): String?
    suspend fun scanBarcode(): ScannedBarcode? = scan()?.let { ScannedBarcode(it, "QR_CODE") }
    suspend fun scanRtcCode(): String? = scan()
    suspend fun scanBoardingPass(): ScannedBarcode? = scanBarcode()?.takeIf { it.isSupportedBoardingPass() }
}

data class ScannedBarcode(val rawValue: String, val format: String)

object UnavailableQrScanner : QrScanner {
    override val isAvailable: Boolean = false
    override suspend fun scan(): String? = null
}

data class DiscoveredApp(
    val packageName: String,
    val label: String,
)

data class DiscoveredFavicon(
    val host: String,
    val iconUrl: String,
)

interface PresentationDiscovery {
    val isAppDiscoveryAvailable: Boolean
    val isFaviconDiscoveryAvailable: Boolean
    suspend fun findApps(query: String, limit: Int = 50): List<DiscoveredApp>
    suspend fun findFavicon(website: String): DiscoveredFavicon?
}

object UnavailablePresentationDiscovery : PresentationDiscovery {
    override val isAppDiscoveryAvailable: Boolean = false
    override val isFaviconDiscoveryAvailable: Boolean = false
    override suspend fun findApps(query: String, limit: Int): List<DiscoveredApp> = emptyList()
    override suspend fun findFavicon(website: String): DiscoveredFavicon? = null
}

enum class SshKeyAlgorithm { ED25519, RSA }

data class SshKeyRequest(
    val algorithm: SshKeyAlgorithm = SshKeyAlgorithm.ED25519,
    val rsaBits: Int = 3072,
    val comment: String = "monica-kmp",
)

data class SshKeyResult(
    val algorithm: SshKeyAlgorithm,
    val keySize: Int,
    val publicKeyOpenSsh: String,
    val privateKeyPem: String,
    val fingerprintSha256: String,
)

interface SshKeyGenerator {
    val isAvailable: Boolean
    suspend fun generate(request: SshKeyRequest): SshKeyResult
}

object UnavailableSshKeyGenerator : SshKeyGenerator {
    override val isAvailable: Boolean = false
    override suspend fun generate(request: SshKeyRequest): SshKeyResult = error("SSH key generation is unavailable")
}

enum class ScheduledBackupProvider { WEBDAV, ONEDRIVE }

data class ScheduledBackupSettings(
    val enabled: Boolean = false,
    val provider: ScheduledBackupProvider? = null,
    val intervalHours: Long = 24,
    val wifiOnly: Boolean = false,
)

interface ScheduledBackupController {
    val isAvailable: Boolean
    suspend fun load(): ScheduledBackupSettings
    suspend fun configureWebDav(connection: WebDavConnection, intervalHours: Long, wifiOnly: Boolean)
    suspend fun configureOneDrive(connection: OneDriveConnection, intervalHours: Long, wifiOnly: Boolean)
    suspend fun runNow()
    suspend fun disable()
}

object UnavailableScheduledBackupController : ScheduledBackupController {
    override val isAvailable: Boolean = false
    override suspend fun load(): ScheduledBackupSettings = ScheduledBackupSettings()
    override suspend fun configureWebDav(connection: WebDavConnection, intervalHours: Long, wifiOnly: Boolean) = Unit
    override suspend fun configureOneDrive(connection: OneDriveConnection, intervalHours: Long, wifiOnly: Boolean) = Unit
    override suspend fun runNow() = Unit
    override suspend fun disable() = Unit
}

enum class LockedBackupAction { SKIP, RETRY }

fun lockedBackupAction(periodic: Boolean, runAttemptCount: Int, maxRetries: Int = 3): LockedBackupAction {
    require(runAttemptCount >= 0 && maxRetries >= 0)
    return if (periodic || runAttemptCount >= maxRetries) LockedBackupAction.SKIP else LockedBackupAction.RETRY
}

object NoOpAppLifecycleLock : AppLifecycleLock {
    override fun attach(onBackground: () -> Unit) = Unit
    override fun detach() = Unit
    override fun updateGracePeriodMillis(gracePeriodMillis: Long) = Unit
}

enum class BiometricAuthenticationKind { BIOMETRIC, WINDOWS_HELLO }

interface BiometricAuthenticator {
    val isAvailable: Boolean
    val kind: BiometricAuthenticationKind get() = BiometricAuthenticationKind.BIOMETRIC
    suspend fun checkAvailability(): Boolean = isAvailable
    suspend fun authenticate(reason: String): Boolean
}

interface SecureSecretStore {
    suspend fun put(alias: String, secret: ByteArray)
    suspend fun get(alias: String): ByteArray?
    suspend fun contains(alias: String): Boolean
    suspend fun delete(alias: String)
    /** Keep byte ownership through cancellation; callers never receive an unwiped late buffer. */
    suspend fun <T> withSecret(alias: String, action: suspend (ByteArray?) -> T): T {
        val secret = get(alias)
        try {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            return action(secret)
        } finally { secret?.fill(0) }
    }
}

object UnavailableBiometricAuthenticator : BiometricAuthenticator {
    override val isAvailable: Boolean = false
    override suspend fun authenticate(reason: String): Boolean = false
}

object UnavailableSecureSecretStore : SecureSecretStore {
    override suspend fun put(alias: String, secret: ByteArray) = error("Secure secret storage is unavailable")
    override suspend fun get(alias: String): ByteArray? = null
    override suspend fun contains(alias: String): Boolean = false
    override suspend fun delete(alias: String) = Unit
}

data class ShareInput(
    val mimeType: String,
    val text: String? = null,
    val fileName: String? = null,
    val bytes: ByteArray? = null,
)

interface ShareInputHandler {
    suspend fun ingest(input: ShareInput): Result<Unit>
}

class ShareInbox {
    private val mutableInputs = MutableSharedFlow<ShareInput>(replay = 1, extraBufferCapacity = 3)
    val inputs: SharedFlow<ShareInput> = mutableInputs

    suspend fun submit(input: ShareInput) {
        mutableInputs.emit(input)
    }
}
