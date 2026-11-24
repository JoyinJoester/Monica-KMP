package com.monicapass.kmp.exchange

import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Cancellation joins an in-flight blocking write before the caller may erase its source. */
internal suspend fun writeExchangeBytes(bytes: ByteArray, open: () -> OutputStream) {
    withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        open().use { output ->
            output.write(bytes)
            output.flush()
        }
    }
}
