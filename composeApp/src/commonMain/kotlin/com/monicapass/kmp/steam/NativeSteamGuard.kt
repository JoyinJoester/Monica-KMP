package com.monicapass.kmp.steam

import androidx.compose.runtime.*
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.SensitiveClipboard
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Read-only display data. Never contains a shared secret, maFile, session or editable item. */
class NativeSteamGuardView(val id: String, val title: String, val accountName: String,
    val steamId: String, val deviceId: String, val code: String, val nextCode: String) {
    override fun toString() = "NativeSteamGuardView(<redacted>)"
}

internal class NativeSteamGuard(
    private val accounts: () -> List<NativeSteamAccount>,
    private val reject: (Throwable) -> Unit,
    private val offset: () -> Int,
    private val nextWhenExpiring: () -> Boolean,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()
    private var epoch = 0L
    private var source: NativeSteamSource? = null
    private var window by mutableStateOf<Long?>(null)
    private var checkedAccounts = emptyList<NativeSteamAccount>()
    private var views by mutableStateOf<List<NativeSteamGuardView>>(emptyList())
    private var revealed by mutableStateOf<Set<String>>(emptySet())
    var failed by mutableStateOf(false)
        private set

    private fun seconds() = clock() / 1000L + offset()
    private fun current(captured: List<NativeSteamAccount>, token: Long): Boolean {
        val live = accounts()
        return token == epoch && captured.isNotEmpty() && captured.first().owner.current &&
            live.size == captured.size && live.indices.all { live[it] === captured[it] }
    }
    fun clear() {
        epoch++; source = null; window = null; checkedAccounts = emptyList()
        views = emptyList(); revealed = emptySet(); failed = false
    }
    fun visible(nowSeconds: Long): List<NativeSteamGuardView> =
        if (window == nowSeconds / 30 && current(checkedAccounts, epoch) && source === checkedAccounts.first().owner) views else emptyList()
    fun isRevealed(id: String) = id in revealed
    private fun otp(account: NativeSteamAccount) = VaultAuthenticatorData(secret = "", otpType = VaultOtpType.STEAM,
        steamSharedSecretBase64 = account.payload.sharedSecretBase64)
    private fun view(account: NativeSteamAccount, seconds: Long) = NativeSteamGuardView(account.id, account.online.title,
        account.payload.accountName, account.payload.steamId.takeIf { account.session.hasRealSteamId }.orEmpty(),
        account.payload.deviceId, generateVaultOtp(otp(account), seconds), generateVaultOtp(otp(account), seconds + 30))

    private suspend fun checked(block: suspend (List<NativeSteamAccount>, Long) -> Boolean): Boolean {
        val captured = accounts().toList(); val token = epoch
        if (!current(captured, token)) return false
        return try {
            withTimeout(5000) { mutex.withLock {
                currentCoroutineContext().ensureActive()
                if (!current(captured, token)) false else block(captured, token)
            } }
        } catch (timeout: TimeoutCancellationException) {
            if (current(captured, token)) { clear(); failed = true; reject(IllegalArgumentException("Source check timed out")) }
            false
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) {
            if (current(captured, token)) { clear(); failed = true; reject(failure) }
            false
        }
    }

    suspend fun refresh(): Boolean = checked { captured, token ->
        if (source === captured.first().owner && window == seconds() / 30 && checkedAccounts == captured) return@checked true
        window = null; views = emptyList()
        captured.first().owner.validateCurrent()
        currentCoroutineContext().ensureActive()
        if (!current(captured, token)) return@checked false
        val now = seconds()
        val next = captured.map { view(it, now) }
        if (!current(captured, token) || now / 30 != seconds() / 30) return@checked false
        if (source !== captured.first().owner) revealed = emptySet()
        source = captured.first().owner; checkedAccounts = captured; views = next; window = now / 30; failed = false
        true
    }

    suspend fun validate(id: String): Boolean = checkAccount(id, false)
    suspend fun reveal(id: String): Boolean = checkAccount(id, true)
    /** Opening a detail preserves the hide-by-default preference. */
    private suspend fun checkAccount(id: String, reveal: Boolean): Boolean = checked { captured, token ->
        val account = captured.singleOrNull { it.id == id } ?: return@checked false
        account.owner.validate(account)
        currentCoroutineContext().ensureActive()
        if (!current(captured, token)) return@checked false
        if (reveal) revealed = revealed + id
        true
    }

    suspend fun copy(id: String, clipboard: SensitiveClipboard): Boolean = checked { captured, token ->
        val account = captured.singleOrNull { it.id == id } ?: return@checked false
        account.owner.validate(account)
        currentCoroutineContext().ensureActive()
        if (!current(captured, token)) return@checked false
        val now = seconds()
        val data = otp(account)
        val useNext = nextWhenExpiring()
        val code = vaultOtpCodeForCopy(data, now, useNext)
        if (code.isEmpty()) return@checked false
        val publicationJob = currentCoroutineContext()[Job]
        clipboard.copySensitiveIfCurrent(code) {
            publicationJob?.isActive == true && current(captured, token) && vaultOtpCodeForCopy(data, seconds(), useNext) == code
        }
    }
}
