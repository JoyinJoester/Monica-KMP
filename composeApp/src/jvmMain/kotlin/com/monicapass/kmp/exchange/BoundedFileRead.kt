package com.monicapass.kmp.exchange

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Reads at most maxBytes + one probe byte; callers retain ownership of the stream. */
internal suspend fun InputStream.readExchangeBytes(maxBytes: Int): ByteArray {
    require(maxBytes in 1..ExchangeReadLimits.BACKUP) { "Invalid file read limit" }
    val context = currentCoroutineContext()
    val output = ClearingByteBuffer(minOf(maxBytes, 64 * 1024))
    val buffer = ByteArray(minOf(maxBytes, DEFAULT_BUFFER_SIZE))
    var total = 0
    try {
        while (true) {
            context.ensureActive()
            val remaining = maxBytes - total
            val count = read(buffer, 0, minOf(buffer.size, remaining + 1))
            if (count < 0) break
            if (count == 0) {
                // Misbehaving providers must not create an endless zero-read loop.
                context.ensureActive()
                val next = read()
                if (next < 0) break
                if (remaining == 0) throw ExchangeFileTooLargeException(maxBytes)
                output.write(next)
                total += 1
            } else {
                if (count > remaining) throw ExchangeFileTooLargeException(maxBytes)
                output.write(buffer, 0, count)
                total += count
            }
        }
        context.ensureActive()
        return output.toByteArray()
    } finally {
        buffer.fill(0)
        output.clear()
    }
}

internal suspend fun File.readExchangeBytes(maxBytes: Int): ByteArray {
    currentCoroutineContext().ensureActive()
    if (length() > maxBytes.toLong()) throw ExchangeFileTooLargeException(maxBytes)
    return inputStream().use { it.readExchangeBytes(maxBytes) }
}

private class ClearingByteBuffer(size: Int) : ByteArrayOutputStream(size) {
    fun clear() {
        buf.fill(0)
        reset()
    }
}
