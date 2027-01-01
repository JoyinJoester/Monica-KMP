package com.monicapass.kmp.platform

import android.content.Context
import com.monicapass.kmp.vault.JvmFileVaultStorage
import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.SecureVaultService
import com.monicapass.kmp.vault.JvmFileAttachmentBlobStorage
import java.io.File
import kotlinx.coroutines.Dispatchers

object AndroidVaultRuntime {
    @Volatile
    private var instance: SecureVaultService? = null

    fun get(context: Context): SecureVaultService = instance ?: synchronized(this) {
        com.monicapass.kmp.nearby.AndroidNearbyRuntime.initialize(context.applicationContext)
        instance ?: SecureVaultService(
            storage = JvmFileVaultStorage(File(context.applicationContext.filesDir, "monica-vault.mkv")),
            crypto = JvmVaultCrypto(),
            attachmentStorage = JvmFileAttachmentBlobStorage(
                File(context.applicationContext.filesDir, "attachments"),
            ),
            workerContext = Dispatchers.IO.limitedParallelism(1),
        ).also { instance = it }
    }
}
