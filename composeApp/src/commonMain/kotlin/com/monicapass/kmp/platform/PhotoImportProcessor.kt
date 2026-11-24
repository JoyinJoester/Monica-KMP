package com.monicapass.kmp.platform

import androidx.compose.ui.graphics.ImageBitmap
import com.monicapass.kmp.domain.VaultCardCropGeometry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal const val PHOTO_MAX_BYTES = 32 * 1024 * 1024
internal const val PHOTO_MAX_DIMENSION = 2048
internal const val PHOTO_MAX_SOURCE_PIXELS = 64_000_000L

/** A bounded decoded image, owned only by the current import UI. */
internal class PreparedPhoto(val preview: ImageBitmap, internal val pixels: IntArray,
    val width: Int, val height: Int, val originalSizeBytes: Long)

internal suspend fun preparePhotoImport(bytes: ByteArray): PreparedPhoto? = withContext(Dispatchers.Default) {
    require(bytes.isNotEmpty() && bytes.size <= PHOTO_MAX_BYTES)
    if (!hasCompletePhotoContainer(bytes)) return@withContext null
    decodePhotoImport(bytes)
}

/** Notes display the bounded image without retaining pixels used only for cropping/encoding. */
internal suspend fun prepareNoteImagePreview(bytes: ByteArray): ImageBitmap? = withContext(Dispatchers.Default) {
    require(bytes.isNotEmpty() && bytes.size <= PHOTO_MAX_BYTES)
    if (!hasCompletePhotoContainer(bytes)) return@withContext null
    decodePhotoPreview(bytes)
}

/** Platform decoders may return partially filled pixels for truncated inputs. */
internal fun hasCompletePhotoContainer(bytes: ByteArray): Boolean {
    fun u(i: Int) = bytes[i].toInt() and 255
    fun word(offset: Int, little: Boolean): Long = (0..3).fold(0L) { value, i ->
        value or (u(offset + i).toLong() shl (if (little) i * 8 else (3 - i) * 8))
    }
    fun tag(offset: Int, value: String) = offset + value.length <= bytes.size && value.indices.all { u(offset + it) == value[it].code }
    if (bytes.size >= 4 && u(0) == 255 && u(1) == 216) return u(bytes.lastIndex - 1) == 255 && u(bytes.lastIndex) == 217
    if (bytes.size >= 20 && u(0) == 137 && tag(1, "PNG\r\n\u001a\n")) {
        var offset = 8
        while (offset <= bytes.size - 12) {
            val length = word(offset, false)
            if (length > bytes.size.toLong() - offset - 12) return false
            if (tag(offset + 4, "IEND")) return length == 0L && offset + 12 == bytes.size
            offset += length.toInt() + 12
        }
        return false
    }
    if (bytes.size >= 20 && tag(0, "RIFF") && tag(8, "WEBP")) {
        val end = word(4, true) + 8
        if (end != bytes.size.toLong()) return false
        var offset = 12
        var image = false
        while (offset <= bytes.size - 8) {
            val length = word(offset + 4, true)
            val padded = length + (length and 1L)
            if (padded > bytes.size.toLong() - offset - 8) return false
            if (tag(offset, "VP8 ") || tag(offset, "VP8L") || tag(offset, "ANMF")) image = true
            offset += padded.toInt() + 8
        }
        return image && offset == bytes.size
    }
    return false
}

internal expect fun decodePhotoImport(bytes: ByteArray): PreparedPhoto?
internal expect fun decodePhotoPreview(bytes: ByteArray): ImageBitmap?
internal expect fun encodePhotoJpeg(pixels: IntArray, width: Int, height: Int, quality: Int): ByteArray

internal fun validatePhotoDimensions(width: Int, height: Int) {
    require(width in 1..32768 && height in 1..32768 && width.toLong() * height <= PHOTO_MAX_SOURCE_PIXELS) {
        "Image dimensions are too large"
    }
}

internal suspend fun encodeImportedPhoto(photo: PreparedPhoto, quality: Int, crop: VaultCardCropGeometry? = null): ByteArray {
    var encoded: ByteArray? = null
    try {
        return withContext(Dispatchers.Default) {
            require(quality in 40..100 && quality % 5 == 0)
            (if (crop == null) encodePhotoJpeg(photo.pixels, photo.width, photo.height, quality)
            else {
                val (pixels, width, height) = cropPhotoPixels(photo, crop)
                try { encodePhotoJpeg(pixels, width, height, quality) } finally { pixels.fill(0) }
            }).also { encoded = it }
        }
    } catch (failure: Throwable) {
        // withContext can discard a completed result when its caller is cancelled.
        encoded?.fill(0)
        throw failure
    }
}

/** Inverse mapping matches drawWalletCrop: rotation, then screen-axis mirrors, then crop. */
internal fun cropPhotoPixels(photo: PreparedPhoto, crop: VaultCardCropGeometry): Triple<IntArray, Int, Int> {
    val (rw, rh) = crop.sourceSize(photo.width, photo.height)
    require(listOf(crop.left, crop.top, crop.width, crop.height).all(Float::isFinite))
    require(crop.width > 0 && crop.height > 0 && crop.left >= 0 && crop.top >= 0 &&
        crop.left + crop.width <= rw + .01f && crop.top + crop.height <= rh + .01f)
    val width = crop.width.roundToInt().coerceIn(1, PHOTO_MAX_DIMENSION)
    val height = crop.height.roundToInt().coerceIn(1, PHOTO_MAX_DIMENSION)
    val pixels = IntArray(width * height)
    for (y in 0 until height) for (x in 0 until width) {
        var rx = (crop.left + (x + .5f) * crop.width / width).toInt().coerceIn(0, rw - 1)
        var ry = (crop.top + (y + .5f) * crop.height / height).toInt().coerceIn(0, rh - 1)
        if (crop.flipHorizontal) rx = rw - 1 - rx
        if (crop.flipVertical) ry = rh - 1 - ry
        val (sx, sy) = when (crop.quarterTurns.mod(4)) {
            1 -> ry to photo.height - 1 - rx
            2 -> photo.width - 1 - rx to photo.height - 1 - ry
            3 -> photo.width - 1 - ry to rx
            else -> rx to ry
        }
        pixels[y * width + x] = photo.pixels[sy * photo.width + sx]
    }
    return Triple(pixels, width, height)
}
