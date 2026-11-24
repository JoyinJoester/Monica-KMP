package com.monicapass.kmp.browser

import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream

/** The Chromium native format, with a smaller application bound in both directions. */
internal object BrowserNativeFrames {
    const val MAX_BYTES = 262_144
    fun read(input: InputStream, maximum: Int = MAX_BYTES): ByteArray? {
        require(maximum in 1..MAX_BYTES)
        val first = input.read()
        if (first < 0) return null
        val header = ByteArray(4)
        header[0] = first.toByte()
        readFully(input, header, 1)
        val size = (header[0].toInt() and 255) or ((header[1].toInt() and 255) shl 8) or
            ((header[2].toInt() and 255) shl 16) or ((header[3].toInt() and 255) shl 24)
        require(size in 1..maximum) { "Invalid native frame size" }
        val bytes = ByteArray(size)
        try { readFully(input, bytes, 0); return bytes }
        catch (failure: Exception) { bytes.fill(0); throw failure }
    }
    fun write(output: OutputStream, bytes: ByteArray) {
        require(bytes.size in 1..MAX_BYTES) { "Invalid native frame size" }
        val size = bytes.size
        output.write(byteArrayOf(size.toByte(), (size ushr 8).toByte(), (size ushr 16).toByte(), (size ushr 24).toByte()))
        output.write(bytes)
        output.flush()
    }
    private fun readFully(input: InputStream, bytes: ByteArray, start: Int) {
        var position = start
        while (position < bytes.size) {
            val count = input.read(bytes, position, bytes.size - position)
            if (count < 0) throw EOFException("Truncated native frame")
            if (count == 0) {
                val value = input.read()
                if (value < 0) throw EOFException("Truncated native frame")
                bytes[position++] = value.toByte()
            } else position += count
        }
    }
}
