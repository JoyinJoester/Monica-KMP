package com.monicapass.kmp.providers

import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.exchange.ExchangeFileType
import com.monicapass.kmp.providers.keepass.JvmLocalKeePassSource

class DesktopLocalKeePassGateway(private val files: DesktopExchangeFileGateway) : LocalKeePassGateway {
    override suspend fun chooseBackupDirectory() = files.chooseFolder()?.absolutePath
    override val available = true
    override val autoTypeAvailable get() = com.sun.jna.Platform.isWindows()
    override suspend fun choose(create: Boolean): LocalKeePassSelection? {
        val file = files.chooseFile(create, if (create) "vault.kdbx" else null,
            listOf(ExchangeFileType("KeePass", listOf("kdbx")))) ?: return null
        val selected = if (create && !file.name.endsWith(".kdbx", true)) java.io.File(file.parentFile, file.name + ".kdbx") else file
        return LocalKeePassSelection(selected.name, selected.absolutePath, source(selected.absolutePath))
    }
    override fun source(location: String) = JvmLocalKeePassSource(location)
}
