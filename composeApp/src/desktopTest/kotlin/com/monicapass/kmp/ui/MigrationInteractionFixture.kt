package com.monicapass.kmp.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.vault.JvmFileAttachmentBlobStorage
import com.monicapass.kmp.vault.JvmFileVaultStorage
import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.SecureVaultService
import java.io.File
import java.nio.file.Files
import java.util.Locale
import kotlinx.coroutines.Dispatchers

/** Real encrypted file storage and production crypto; only synthetic data enters this directory. */
internal class MigrationInteractionFixture : AutoCloseable {
    val directory: File = Files.createTempDirectory("monica-kmp-migration-ui-").toFile()
    val vaultFile = File(directory, "vault.mkv")
    val service = newService()
    private val previousLocale = Locale.getDefault()

    init { Locale.setDefault(Locale.US) }

    fun newService() = SecureVaultService(
        storage = JvmFileVaultStorage(vaultFile),
        crypto = JvmVaultCrypto(),
        attachmentStorage = JvmFileAttachmentBlobStorage(File(directory, "attachments")),
        workerContext = Dispatchers.IO.limitedParallelism(1),
    )

    @Composable
    fun rememberState(): VaultAppState {
        val scope = rememberCoroutineScope()
        val state = remember { VaultAppState(service, scope, System::currentTimeMillis) }
        LaunchedEffect(state) { state.initialize() }
        return state
    }

    override fun close() {
        service.close()
        Locale.setDefault(previousLocale)
        check(directory.name.startsWith("monica-kmp-migration-ui-"))
        directory.deleteRecursively()
    }
}
