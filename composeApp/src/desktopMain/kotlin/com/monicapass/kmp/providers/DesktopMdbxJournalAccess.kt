package com.monicapass.kmp.providers
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.vault.SecureVaultService
import java.nio.file.Path
class DesktopMdbxJournalAccess(vault: SecureVaultService,
    installationRoot: Path = desktopAppDirectory(override = null).toPath(),
    secrets: SecureSecretStore = desktopSecureSecretStore(installationRoot.toFile())) :
    NativeMdbxJournalAccess(vault, installationRoot, secrets)
