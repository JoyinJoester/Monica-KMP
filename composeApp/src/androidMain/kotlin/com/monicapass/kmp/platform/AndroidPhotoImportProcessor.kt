package com.monicapass.kmp.platform

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.math.roundToInt

internal actual fun decodePhotoImport(bytes: ByteArray): PreparedPhoto? = decodeAndroidPhoto(bytes, retainPixels = true)

internal actual fun decodePhotoPreview(bytes: ByteArray): ImageBitmap? = decodeAndroidPhoto(bytes, retainPixels = false)?.preview

private fun decodeAndroidPhoto(bytes: ByteArray, retainPixels: Boolean): PreparedPhoto? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    validatePhotoDimensions(bounds.outWidth, bounds.outHeight)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > PHOTO_MAX_DIMENSION * 2) sample *= 2
    val decoded = if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            validatePhotoDimensions(info.size.width, info.size.height)
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val ratio = minOf(1f, PHOTO_MAX_DIMENSION.toFloat() / maxOf(info.size.width, info.size.height))
            decoder.setTargetSize((info.size.width * ratio).roundToInt().coerceAtLeast(1),
                (info.size.height * ratio).roundToInt().coerceAtLeast(1))
            decoder.setOnPartialImageListener { false }
        }
    } else BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
        BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }) ?: return null
    val scale = minOf(1f, PHOTO_MAX_DIMENSION.toFloat() / maxOf(decoded.width, decoded.height))
    val bitmap = if (scale < 1f) Bitmap.createScaledBitmap(decoded,
        (decoded.width * scale).roundToInt().coerceAtLeast(1), (decoded.height * scale).roundToInt().coerceAtLeast(1), true)
        .also { if (it !== decoded) decoded.recycle() } else decoded
    val pixels = if (retainPixels) IntArray(bitmap.width * bitmap.height) else IntArray(0)
    if (retainPixels) bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    return PreparedPhoto(bitmap.asImageBitmap(), pixels, bitmap.width, bitmap.height, bytes.size.toLong())
}

internal actual fun encodePhotoJpeg(pixels: IntArray, width: Int, height: Int, quality: Int): ByteArray {
    // JPEG has no alpha; use the same white background on both platforms.
    val opaque = IntArray(pixels.size) { i ->
        val p = pixels[i]; val a = p ushr 24
        fun channel(shift: Int) = (((p ushr shift) and 255) * a + 255 * (255 - a)) / 255
        (255 shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }
    val bitmap = Bitmap.createBitmap(opaque, width, height, Bitmap.Config.ARGB_8888)
    opaque.fill(0)
    return try { ByteArrayOutputStream().use { output ->
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output))
        output.toByteArray().also { require(it.size <= PHOTO_MAX_BYTES) }
    } } finally { bitmap.recycle() }
}
