package com.monicapass.kmp.platform

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import java.util.UUID

class AndroidSensitiveClipboard(
    private val clipboard: ClipboardManager,
    private val handler: Handler = Handler(Looper.getMainLooper()),
) : SensitiveClipboard {
    private val lock = Any()
    private var ownedToken: String? = null

    override suspend fun copySensitive(text: String, expiresAfterMillis: Long) {
        publish(text, expiresAfterMillis) { true }
    }

    override suspend fun copySensitiveIfCurrent(text: String, expiresAfterMillis: Long, current: () -> Boolean): Boolean =
        publish(text, expiresAfterMillis, current)

    private fun publish(text: String, expiresAfterMillis: Long, current: () -> Boolean): Boolean {
        val token = UUID.randomUUID().toString()
        val clip = ClipData.newPlainText("Monica Pass", text)
        clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
            putString(TOKEN_EXTRA, token)
        }
        synchronized(lock) {
            if (!current()) return false
            clipboard.setPrimaryClip(clip)
            ownedToken = token
        }
        if (expiresAfterMillis > 0L) {
            handler.postDelayed({ clearIfToken(token) }, expiresAfterMillis)
        }
        return true
    }

    override fun clearOwned() {
        val token = synchronized(lock) { ownedToken } ?: return
        clearIfToken(token)
    }

    override fun close() {
        clearOwned()
        synchronized(lock) { ownedToken = null }
    }

    private fun clearIfToken(token: String) {
        val current = synchronized(lock) { ownedToken }
        if (current != token) return
        val description = clipboard.primaryClipDescription
        val currentToken = description?.extras?.getString(TOKEN_EXTRA)
        if (currentToken != token) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            clipboard.clearPrimaryClip()
        } else {
            clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
        }
        synchronized(lock) {
            if (ownedToken == token) ownedToken = null
        }
    }

    private companion object {
        const val TOKEN_EXTRA = "com.monicapass.kmp.clipboard.TOKEN"
    }
}
