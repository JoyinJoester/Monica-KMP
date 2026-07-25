package com.monicapass.kmp.domain

data class PasskeyDiagnostics(
    val total: Int,
    val completeMetadata: Int,
    val platformKeyReferences: Int,
    val boundPasswords: Int,
    val orphanedBindings: Int,
    val backedUp: Int,
    val referencesOnly: Int,
)

fun analyzePasskeys(passkeys: List<VaultPasskey>, entries: List<VaultEntry>): PasskeyDiagnostics {
    val entryIds = entries.filterNot { it.isDeleted }.mapTo(mutableSetOf(), VaultEntry::id)
    return PasskeyDiagnostics(
        total = passkeys.size,
        completeMetadata = passkeys.count { passkey ->
            passkey.credentialId.isNotBlank() && passkey.rpId.isNotBlank() &&
                passkey.publicKey.isNotBlank() && passkey.userId.isNotBlank()
        },
        platformKeyReferences = passkeys.count { it.privateKeyReference.isNotBlank() },
        boundPasswords = passkeys.count { it.boundPasswordId != null && it.boundPasswordId in entryIds },
        orphanedBindings = passkeys.count { it.boundPasswordId != null && it.boundPasswordId !in entryIds },
        backedUp = passkeys.count(VaultPasskey::isBackedUp),
        referencesOnly = passkeys.count { it.passkeyMode.equals("REFERENCE", ignoreCase = true) },
    )
}
