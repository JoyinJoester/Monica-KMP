package com.monicapass.kmp.providers.bitwarden

import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.backup.BackupPayloadStore
import com.monicapass.kmp.vault.SecureVaultService

/** The independent recovery file precedes the main-vault marker; it never contains that marker. */
internal class BitwardenAccountSecurityVaultJournal(
    private val vault: SecureVaultService,
    private val payloads: BackupPayloadStore,
    private val key: String,
    private val checkCurrent: () -> Unit,
    private val connections: () -> ProviderConnections,
    private val persist: suspend (ProviderConnections) -> Unit,
) : BitwardenAccountSecurityJournal {
    override val available get() = payloads.available
    override suspend fun stage(record: BitwardenAccountSecurityRecord): BitwardenAccountSecurityRecord {
        checkCurrent()
        val original = connections()
        check(key !in original.pendingWrites && key !in original.pendingBitwardenAccountSecurity)
        val account = original.bitwarden.single { "bitwarden:${it.account.providerIdentity()}" == key }.account
        val send = vault.getUiPreferences().bitwardenSend
        check(send.pendingOperation == null || (send.providerAccountIdentity != account.providerIdentity() &&
            send.connection?.let(account::matchesSendServer) != true)) { "Review the pending Send submission first" }
        check(account.securityOperationId == null && !account.serverDeleted && account.passwordVerification == record.oldVerification)
        val generation = vault.sessionGeneration
        val backup = vault.exportEncryptedBackup()
        try {
            vault.verifyEncryptedBackupForCurrentSession(backup, generation)
            val sha = providerSha256(backup)
            payloads.create(record.id, backup)
            val readback = payloads.read(record.id)
            try {
                check(providerSha256(readback) == sha)
                vault.verifyEncryptedBackupForCurrentSession(readback, generation)
            } finally { readback.fill(0) }
            checkCurrent(); check(connections() == original)
            val staged = record.copy(recoverySha256 = sha)
            persist(original.copy(
                bitwarden = original.bitwarden.map { if (it.account.providerIdentity() == account.providerIdentity()) it.copy(account = account.copy(securityOperationId = staged.id, requiresReauthentication = true)) else it },
                pendingWrites = original.pendingWrites + key,
                pendingBitwardenAccountSecurity = original.pendingBitwardenAccountSecurity + (key to staged),
            ))
            return staged
        } finally { backup.fill(0) }
    }
    override suspend fun save(record: BitwardenAccountSecurityRecord) {
        checkCurrent()
        val original = connections()
        val before = original.pendingBitwardenAccountSecurity[key] ?: error("Account recovery record missing")
        check(before.copy(phase = record.phase) == record)
        val allowed = when (before.phase) {
            BitwardenAccountSecurityPhase.PREPARED -> setOf(BitwardenAccountSecurityPhase.SENDING, BitwardenAccountSecurityPhase.UNCERTAIN, BitwardenAccountSecurityPhase.RECOVERED)
            BitwardenAccountSecurityPhase.SENDING -> setOf(BitwardenAccountSecurityPhase.CONFIRMED, BitwardenAccountSecurityPhase.UNCERTAIN, BitwardenAccountSecurityPhase.RECOVERED)
            BitwardenAccountSecurityPhase.CONFIRMED, BitwardenAccountSecurityPhase.UNCERTAIN -> setOf(BitwardenAccountSecurityPhase.RECOVERED)
            BitwardenAccountSecurityPhase.RECOVERED -> setOf(BitwardenAccountSecurityPhase.RECOVERED)
        }
        check(record.phase in allowed)
        persist(original.copy(
            bitwarden = original.bitwarden.map { if ("bitwarden:${it.account.providerIdentity()}" == key) {
                check(it.account.securityOperationId == record.id)
                it.copy(account = it.account.copy(serverDeleted = it.account.serverDeleted || record.kind == BitwardenAccountSecurityKind.DELETE && record.phase == BitwardenAccountSecurityPhase.CONFIRMED))
            } else it },
            pendingBitwardenAccountSecurity = original.pendingBitwardenAccountSecurity + (key to record),
        ))
    }
    override suspend fun load(id: String): BitwardenAccountSecurityRecord {
        checkCurrent()
        return (connections().pendingBitwardenAccountSecurity[key] ?: error("Account recovery record missing")).also { check(it.id == id) }
    }
}
