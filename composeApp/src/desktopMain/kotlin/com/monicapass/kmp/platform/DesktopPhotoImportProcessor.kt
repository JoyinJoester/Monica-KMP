package com.monicapass.kmp.platform

import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.ceil
import kotlin.math.roundToInt

internal actual fun decodePhotoImport(bytes: ByteArray): PreparedPhoto? = decodeDesktopPhoto(bytes, retainPixels = true)

internal actual fun decodePhotoPreview(bytes: ByteArray): ImageBitmap? = decodeDesktopPhoto(bytes, retainPixels = false)?.preview

private fun decodeDesktopPhoto(bytes: ByteArray, retainPixels: Boolean): PreparedPhoto? =
    ImageIO.createImageInputStream(bytes.inputStream()).use { input ->
        val readers = ImageIO.getImageReaders(input)
        if (!readers.hasNext()) return decodeSkiaPhoto(bytes, retainPixels)
        val reader = readers.next()
        try {
            reader.input = input
            val width = reader.getWidth(0); val height = reader.getHeight(0)
            validatePhotoDimensions(width, height)
            val sample = ceil(maxOf(width, height).toDouble() / (PHOTO_MAX_DIMENSION * 2)).toInt().coerceAtLeast(1)
            var warning = false
            reader.addIIOReadWarningListener { _, _ -> warning = true }
            val decoded = reader.read(0, reader.defaultReadParam.apply { setSourceSubsampling(sample, sample, 0, 0) })
            if (warning) { decoded.flush(); error("Incomplete or invalid image") }
            val scale = minOf(1.0, PHOTO_MAX_DIMENSION.toDouble() / maxOf(decoded.width, decoded.height))
            val normalized = BufferedImage((decoded.width * scale).roundToInt().coerceAtLeast(1),
                (decoded.height * scale).roundToInt().coerceAtLeast(1), BufferedImage.TYPE_INT_ARGB)
            normalized.createGraphics().let { graphics -> try {
                graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                graphics.drawImage(decoded, 0, 0, normalized.width, normalized.height, null)
            } finally { graphics.dispose(); decoded.flush() } }
            val pixels = if (retainPixels) normalized.getRGB(0, 0, normalized.width, normalized.height, null, 0, normalized.width)
                else IntArray(0)
            val preview = normalized.toComposeImageBitmap()
            normalized.flush()
            PreparedPhoto(preview, pixels, preview.width, preview.height, bytes.size.toLong())
        } finally { reader.dispose() }
    }

/** ImageIO does not ship a WebP reader; Skia can sample WebP after inspecting its header. */
private fun decodeSkiaPhoto(bytes: ByteArray, retainPixels: Boolean): PreparedPhoto? {
    val data = org.jetbrains.skia.Data.makeFromBytes(bytes)
    try {
        val codec = try { org.jetbrains.skia.Codec.makeFromData(data) } catch (_: Exception) { return null }
        codec.use {
            validatePhotoDimensions(codec.width, codec.height)
            val scale = minOf(1.0, PHOTO_MAX_DIMENSION.toDouble() / maxOf(codec.width, codec.height))
            val width = (codec.width * scale).roundToInt().coerceAtLeast(1)
            val height = (codec.height * scale).roundToInt().coerceAtLeast(1)
            org.jetbrains.skia.Bitmap().use { bitmap ->
                check(bitmap.allocPixels(org.jetbrains.skia.ImageInfo.makeN32Premul(width, height)))
                // Skiko validates native status and throws on incomplete input or unsupported scaling.
                codec.readPixels(bitmap)
                val pixels = IntArray(width * height)
                bitmap.asComposeImageBitmap().readPixels(pixels)
                val buffered = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
                try {
                    buffered.setRGB(0, 0, width, height, pixels, 0, width)
                    return PreparedPhoto(buffered.toComposeImageBitmap(), pixels, width, height, bytes.size.toLong())
                } finally { buffered.flush(); if (!retainPixels) pixels.fill(0) }
            }
        }
    } finally { data.close() }
}

internal actual fun encodePhotoJpeg(pixels: IntArray, width: Int, height: Int, quality: Int): ByteArray {
    val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    val opaque = IntArray(pixels.size) { i ->
        val p = pixels[i]; val a = p ushr 24
        fun channel(shift: Int) = (((p ushr shift) and 255) * a + 255 * (255 - a)) / 255
        (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }
    image.setRGB(0, 0, width, height, opaque, 0, width); opaque.fill(0)
    val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
    return try { ByteArrayOutputStream().use { output ->
        ImageIO.createImageOutputStream(output).use { stream ->
            writer.output = stream
            val params = writer.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = quality / 100f }
            writer.write(null, javax.imageio.IIOImage(image, null, null), params)
        }
        output.toByteArray().also { require(it.size <= PHOTO_MAX_BYTES) }
    } } finally { writer.dispose(); image.flush() }
}
