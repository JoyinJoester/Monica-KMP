package com.monicapass.kmp

import android.os.Bundle
import android.content.Intent
import android.view.WindowManager
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.remember
import com.monicapass.kmp.exchange.AndroidExchangeFileGateway
import com.monicapass.kmp.sync.JvmRemoteTransportFactory
import com.monicapass.kmp.platform.AndroidAppLifecycleLock
import com.monicapass.kmp.platform.AndroidBiometricAuthenticator
import com.monicapass.kmp.platform.AndroidKeystoreSecretStore
import com.monicapass.kmp.platform.AndroidVaultRuntime
import com.monicapass.kmp.platform.ShareInbox
import com.monicapass.kmp.platform.ShareInput
import com.monicapass.kmp.platform.AndroidSensitiveClipboard
import com.monicapass.kmp.platform.AndroidQrScanner
import com.monicapass.kmp.platform.AndroidPresentationDiscovery
import com.monicapass.kmp.platform.AndroidScheduledBackupController
import com.monicapass.kmp.platform.JvmSshKeyGenerator
import com.monicapass.kmp.steam.JvmSteamCommunityService
import com.monicapass.kmp.steam.JvmSteamAuthenticationService
import com.monicapass.kmp.send.JvmBitwardenSendService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope

class MainActivity : FragmentActivity() {
    private val shareInbox = ShareInbox()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val fileGateway = AndroidExchangeFileGateway(this)
        val remoteTransportFactory = JvmRemoteTransportFactory()
        val lifecycleLock = AndroidAppLifecycleLock(this)
        val biometricAuthenticator = AndroidBiometricAuthenticator(this)
        val secureSecretStore = AndroidKeystoreSecretStore(this)
        val sensitiveClipboard = AndroidSensitiveClipboard(
            getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager,
        )
        val qrScanner = AndroidQrScanner(this)
        val presentationDiscovery = AndroidPresentationDiscovery(this)
        val scheduledBackupController = AndroidScheduledBackupController(this)
        setContent {
            val vaultService = remember {
                AndroidVaultRuntime.get(this)
            }
            App(
                vaultService,
                fileGateway,
                remoteTransportFactory,
                nowEpochMillis = System::currentTimeMillis,
                lifecycleLock = lifecycleLock,
                biometricAuthenticator = biometricAuthenticator,
                secureSecretStore = secureSecretStore,
                shareInbox = shareInbox,
                sensitiveClipboard = sensitiveClipboard,
                qrScanner = qrScanner,
                presentationDiscovery = presentationDiscovery,
                scheduledBackupController = scheduledBackupController,
                sshKeyGenerator = remember { JvmSshKeyGenerator() },
                steamCommunityService = remember { JvmSteamCommunityService() },
                steamAuthenticationService = remember { JvmSteamAuthenticationService() },
                bitwardenSendService = remember { JvmBitwardenSendService() },
            )
        }
        handleShareIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND && intent?.action != Intent.ACTION_PROCESS_TEXT) return
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
                val mime = intent.type ?: "text/plain"
                val stream = intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
                val bytes = stream?.let { uri -> contentResolver.openInputStream(uri)?.use { it.readBytes() } }
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                    ?: intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
                if (bytes != null || !text.isNullOrBlank()) {
                    shareInbox.submit(
                        ShareInput(
                            mimeType = mime,
                            text = text,
                            fileName = stream?.lastPathSegment,
                            bytes = bytes,
                        ),
                    )
                }
            }
        }
    }
}
