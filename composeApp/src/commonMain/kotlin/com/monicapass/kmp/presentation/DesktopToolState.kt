package com.monicapass.kmp.presentation

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** A single read-only tool per authenticated session; no records, secrets or drafts retained. */
class DesktopToolState {
    private var session by mutableStateOf<Long?>(null)
    private var nativeClose: (() -> Unit)? = null
    fun open(version: Long) { session = version }
    fun isOpenFor(unlocked: Boolean, version: Long): Boolean = unlocked && session == version
    fun attachNative(close: () -> Unit): () -> Unit {
        nativeClose = close
        return { if (nativeClose === close) nativeClose = null }
    }
    fun close() {
        session = null
        nativeClose?.invoke()
        nativeClose = null
    }
}
