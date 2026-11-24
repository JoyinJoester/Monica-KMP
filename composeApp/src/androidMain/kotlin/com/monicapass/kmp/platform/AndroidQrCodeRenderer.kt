package com.monicapass.kmp.platform

import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.ByteArrayOutputStream

actual fun renderQrCodePng(payload: String, size: Int): ByteArray {
    require(payload.isNotBlank()) { "QR payload cannot be blank" }
    require(size in 128..2048) { "QR size must be between 128 and 2048" }
    val matrix = QRCodeWriter().encode(
        payload,
        BarcodeFormat.QR_CODE,
        size,
        size,
        mapOf(
            EncodeHintType.MARGIN to 2,
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        ),
    )
    val pixels = IntArray(size * size)
    for (y in 0 until size) {
        for (x in 0 until size) pixels[y * size + x] = if (matrix[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    }
    val bitmap = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    return ByteArrayOutputStream().use { output ->
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "PNG encoder is unavailable" }
        bitmap.recycle()
        output.toByteArray()
    }
}

actual fun renderBarcodePng(rawValue: String, format: String, size: Int): ByteArray {

    require(rawValue.isNotBlank())
    require(size in 128..2048)
    val barcodeFormat = BarcodeFormat.valueOf(format)
    require(barcodeFormat in setOf(BarcodeFormat.QR_CODE, BarcodeFormat.PDF_417, BarcodeFormat.AZTEC, BarcodeFormat.DATA_MATRIX, BarcodeFormat.CODE_128))
    val height = if (barcodeFormat == BarcodeFormat.PDF_417 || barcodeFormat == BarcodeFormat.CODE_128) size / 3 else size
    val hints = mutableMapOf<EncodeHintType, Any>(EncodeHintType.MARGIN to if (barcodeFormat == BarcodeFormat.CODE_128) 20 else 4)
    if (barcodeFormat == BarcodeFormat.QR_CODE) {
        hints[EncodeHintType.ERROR_CORRECTION] = ErrorCorrectionLevel.M
        hints[EncodeHintType.CHARACTER_SET] = "UTF-8"
    }
    val matrix = if (barcodeFormat == BarcodeFormat.DATA_MATRIX) {
        // The Data Matrix writer ignores MARGIN. Keep the original four-module quiet zone
        // and integer module scale instead of stretching the encoded symbol.
        val symbol = com.google.zxing.MultiFormatWriter().encode(rawValue, barcodeFormat, 0, 0, hints)
        val scale = minOf(size / (symbol.width + 8), height / (symbol.height + 8))
        require(scale >= 1) { "Barcode does not fit the requested size" }
        com.google.zxing.common.BitMatrix((symbol.width + 8) * scale, (symbol.height + 8) * scale).apply {
            for (y in 0 until symbol.height) for (x in 0 until symbol.width) {
                if (symbol[x, y]) setRegion((x + 4) * scale, (y + 4) * scale, scale, scale)
            }
        }
    } else com.google.zxing.MultiFormatWriter().encode(rawValue, barcodeFormat, size, height, hints)
    val pixels = IntArray(matrix.width * matrix.height) { index ->
        if (matrix[index % matrix.width, index / matrix.width]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    }
    val bitmap = Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
    return try { ByteArrayOutputStream().use { output ->
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
        output.toByteArray()
    } } finally { bitmap.recycle() }
}

actual fun decodeBarcodeImage(bytes: ByteArray): ScannedBarcode? {
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    require(bounds.outWidth.toLong() * bounds.outHeight.toLong() <= 32_000_000L) { "Image dimensions are too large" }
    val bitmap = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    return try {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val source = com.google.zxing.RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
        decodeBarcodeSource(source)
    } finally { bitmap.recycle() }
}
