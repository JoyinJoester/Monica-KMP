package com.monicapass.kmp

import android.os.Bundle
import android.content.Intent
import android.view.WindowManager
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.monicapass.kmp.exchange.AndroidExchangeFileGateway
import com.monicapass.kmp.exchange.ExchangeReadLimits
import com.monicapass.kmp.exchange.ExchangeFileTooLargeException
import com.monicapass.kmp.exchange.readExchangeBytes
import com.monicapass.kmp.exchange.localizedExchangeReadError
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.platform.AndroidAppLifecycleLock
import com.monicapass.kmp.platform.AndroidBiometricAuthenticator
import com.monicapass.kmp.platform.AndroidKeystoreSecretStore
import com.monicapass.kmp.platform.AndroidVaultRuntime
import com.monicapass.kmp.platform.ShareInbox
import com.monicapass.kmp.platform.ShareInput
import com.monicapass.kmp.platform.AndroidSensitiveClipboard
import com.monicapass.kmp.platform.AndroidQrScanner
import com.monicapass.kmp.platform.AndroidPhotoCaptureGateway
import com.monicapass.kmp.platform.AndroidExternalAttachmentGateway
import com.monicapass.kmp.platform.AndroidPresentationDiscovery
import com.monicapass.kmp.platform.JvmSshKeyGenerator
import com.monicapass.kmp.platform.setPlatformScreenCaptureProtection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.widget.Toast
import androidx.lifecycle.lifecycleScope

class MainActivity : FragmentActivity() {
    private var appResumed by androidx.compose.runtime.mutableStateOf(false)
    private val shareInbox = ShareInbox()
    private var shareReadJob: Job? = null
    private var workspaceState: com.monicapass.kmp.presentation.VaultAppState? = null
    private var workspaceSuspended = false
    private lateinit var exchangeGateway: AndroidExchangeFileGateway
    internal lateinit var mdbxGateway: com.monicapass.kmp.providers.AndroidMdbxWorkspaceGateway
    private lateinit var keepassGateway: com.monicapass.kmp.providers.AndroidLocalKeePassGateway
    private lateinit var folderBackupGateway: com.monicapass.kmp.providers.backup.AndroidFolderBackupGateway

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        folderBackupGateway = com.monicapass.kmp.providers.backup.AndroidFolderBackupGateway(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val fileGateway = AndroidExchangeFileGateway(this)
        exchangeGateway = fileGateway
        keepassGateway = com.monicapass.kmp.providers.AndroidLocalKeePassGateway(this)
        mdbxGateway = com.monicapass.kmp.providers.AndroidMdbxWorkspaceGateway(this, fileGateway, AndroidVaultRuntime.get(this))
        val lifecycleLock = AndroidAppLifecycleLock(this)
        val biometricAuthenticator = AndroidBiometricAuthenticator(this)
        val secureSecretStore = AndroidKeystoreSecretStore(this)
        val sensitiveClipboard = AndroidSensitiveClipboard(
            getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager,
        )
        val qrScanner = AndroidQrScanner(this, fileGateway)
        val photoCaptureGateway = AndroidPhotoCaptureGateway(this)
        val externalAttachmentGateway = AndroidExternalAttachmentGateway(this)
        val presentationDiscovery = AndroidPresentationDiscovery(this)
        setContent {
            val vaultService = remember {
                AndroidVaultRuntime.get(this)
            }
            App(
                vaultService,
                fileGateway,
                UnavailableRemoteTransportFactory,
                appResumed = appResumed,
                retainMdbxSelectionOnPause = true,
                nowEpochMillis = System::currentTimeMillis,
                lifecycleLock = lifecycleLock,
                biometricAuthenticator = biometricAuthenticator,
                secureSecretStore = secureSecretStore,
                shareInbox = shareInbox,
                sensitiveClipboard = sensitiveClipboard,
                qrScanner = qrScanner,
                photoCaptureGateway = photoCaptureGateway,
                externalAttachmentGateway = externalAttachmentGateway,
                presentationDiscovery = presentationDiscovery,
                sshKeyGenerator = remember { JvmSshKeyGenerator() },
                screenCaptureProtection = { enabled -> setPlatformScreenCaptureProtection(window, enabled) },
                localKeePassGateway = keepassGateway,
                folderBackupGateway = folderBackupGateway,
                mdbxGateway = mdbxGateway,
                backupPayloadStore = remember { com.monicapass.kmp.providers.JvmBackupPayloadStore(java.io.File(filesDir, "pending-providers")) },
                bitwardenVaultService = remember { com.monicapass.kmp.providers.bitwarden.JvmBitwardenVaultService() },
                updateDelivery = remember { com.monicapass.kmp.platform.JvmUpdateDelivery.forAndroid() },
                onStateReady = { workspaceState = it },
            )
        }
        handleShareIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        appResumed = true
        if (workspaceSuspended) {
            workspaceSuspended = false
            val candidate = workspaceState
            candidate?.providers?.resumeAfterBackground()
            lifecycleScope.launch {
                if (candidate != null && candidate === workspaceState && candidate.isUnlocked && appResumed) candidate.providers.hydrate()
            }
        }
    }

    override fun onPause() {
        appResumed = false
        if (::exchangeGateway.isInitialized && ::keepassGateway.isInitialized &&
            (exchangeGateway.hasActiveSelection || keepassGateway.hasActiveSelection || mdbxGateway.hasActiveSelection)) workspaceState?.providers?.clearProtectedDetail()
        else workspaceState?.providers?.cancelProtectedOperation()
        super.onPause()
    }

    override fun onStop() {
        // Preserve the owned SAF result lease; Home/other apps revoke provider plaintext and work.
        if (::exchangeGateway.isInitialized && ::keepassGateway.isInitialized &&
            !exchangeGateway.hasActiveSelection && !keepassGateway.hasActiveSelection && !mdbxGateway.hasActiveSelection && !folderBackupGateway.hasActiveSelection) {
            workspaceState?.providers?.suspendForBackground()
            workspaceSuspended = true
        }
        super.onStop()
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND && intent?.action != Intent.ACTION_PROCESS_TEXT) return
        shareReadJob?.cancel()
        shareReadJob = lifecycleScope.launch(Dispatchers.IO) {
            var bytes: ByteArray? = null
            var submitted = false
            try {
                val mime = intent.type ?: "text/plain"
                val stream = intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
                val limit = ExchangeReadLimits.forShare(mime, stream?.lastPathSegment)
                bytes = stream?.let { uri ->
                    require(uri.scheme == "content") { "Shared file must use a content URI" }
                    contentResolver.openInputStream(uri)?.use { it.readExchangeBytes(limit) }
                        ?: error("Shared content is unavailable")
                }
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                    ?: intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
                if (text != null) {
                    // Binder text is already in memory; cap both characters and its encoded bytes.
                    if (text.length > limit) throw ExchangeFileTooLargeException(limit)
                    val encodedText = text.encodeToByteArray()
                    try {
                        if (encodedText.size > limit) throw ExchangeFileTooLargeException(limit)
                    } finally {
                        encodedText.fill(0)
                    }
                }
                ensureActive()
                if (bytes != null || !text.isNullOrBlank()) {
                    shareInbox.submit(
                        ShareInput(
                            mimeType = mime,
                            text = text,
                            fileName = stream?.lastPathSegment,
                            bytes = bytes,
                        ),
                    )
                    submitted = true
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val message = localizedExchangeReadError(failure)
                withContext(Dispatchers.Main.immediate) {
                    Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                }
            } finally {
                if (!submitted) bytes?.fill(0)
            }
        }
    }
}
