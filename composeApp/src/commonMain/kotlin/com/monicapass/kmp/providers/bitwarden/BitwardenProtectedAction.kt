package com.monicapass.kmp.providers.bitwarden

/** Each action obtains its own transient password proof; a revealed view carries no write grant. */
sealed class BitwardenProtectedAction {
    final override fun toString() = "BitwardenProtectedAction(<redacted>)"
    class Save(val draft: BitwardenVaultCipherDraft) : BitwardenProtectedAction()
    object Trash : BitwardenProtectedAction()
    object Restore : BitwardenProtectedAction()
    class Download(val attachmentId: String) : BitwardenProtectedAction()
    /** One current Guard window, no attachment/secret/session or future read grant. */
    object SteamGuard : BitwardenProtectedAction()
    /** Separate, bounded read authorization for one online authenticator. */
    object SteamOnlineSource : BitwardenProtectedAction()
    class Upload(val fileName: String, val bytes: ByteArray, val journal: BitwardenAttachmentJournal) : BitwardenProtectedAction()
    class DeleteAttachment(val attachmentId: String) : BitwardenProtectedAction()
    class RecoverAttachment(val operationId: String, val journal: BitwardenAttachmentJournal) : BitwardenProtectedAction()
    class ReplaceSteamSession(val attachmentId: String, val expectedMaFile: String,
        val authenticated: com.monicapass.kmp.steam.SteamAuthenticatedSession,
        val journal: BitwardenSteamReplacementJournal) : BitwardenProtectedAction()
    class RecoverSteamReplacement(val operationId: String, val journal: BitwardenSteamReplacementJournal,
        val removeOriginal: Boolean = false) : BitwardenProtectedAction()
    class RestoreSteamReplacement(val historyId: String, val history: BitwardenSteamReplacementHistory,
        val journal: BitwardenSteamReplacementJournal) : BitwardenProtectedAction()
}

sealed interface BitwardenProtectedResult {
    data class View(val view: BitwardenVaultView) : BitwardenProtectedResult
    class SteamReplacement(val outcome: BitwardenSteamReplacementOutcome) : BitwardenProtectedResult {
        override fun toString() = "BitwardenProtectedResult(<redacted>)"
    }
    class Bytes(val bytes: ByteArray) : BitwardenProtectedResult { override fun toString() = "BitwardenProtectedResult(<redacted>)" }
    class SteamGuard(val guard: BitwardenProtectedSteamGuard) : BitwardenProtectedResult {
        override fun toString() = "BitwardenProtectedResult(<redacted>)"
    }
    class SteamOnlineSource(val lease: BitwardenProtectedSteamLease) : BitwardenProtectedResult {
        override fun toString() = "BitwardenProtectedResult(<redacted>)"
    }
}

/** Process-only display values; passwords and authenticator material never cross this boundary. */
class BitwardenProtectedSteamGuard(val title: String, val accountName: String, val steamId: String,
    val code: String, val window: Long) {
    override fun toString() = "BitwardenProtectedSteamGuard(<redacted>)"
}
