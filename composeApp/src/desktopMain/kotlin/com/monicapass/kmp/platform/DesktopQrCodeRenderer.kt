package com.monicapass.kmp.platform

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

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
    val image = BufferedImage(size, size, BufferedImage.TYPE_INT_RGB)
    for (y in 0 until size) {
        for (x in 0 until size) {
            image.setRGB(x, y, if (matrix[x, y]) 0x000000 else 0xFFFFFF)
        }
    }
    return ByteArrayOutputStream().use { output ->
        check(ImageIO.write(image, "png", output)) { "PNG encoder is unavailable" }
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
    val image = BufferedImage(matrix.width, matrix.height, BufferedImage.TYPE_INT_RGB)
    for (y in 0 until matrix.height) for (x in 0 until matrix.width) image.setRGB(x, y, if (matrix[x, y]) 0x000000 else 0xFFFFFF)
    return ByteArrayOutputStream().use { output ->
        check(ImageIO.write(image, "png", output))
        output.toByteArray()
    }
}

actual fun decodeBarcodeImage(bytes: ByteArray): ScannedBarcode? = ImageIO.createImageInputStream(bytes.inputStream()).use { input ->
    val readers = ImageIO.getImageReaders(input)
    if (!readers.hasNext()) return null
    val reader = readers.next()
    try {
        reader.input = input
        require(reader.getWidth(0).toLong() * reader.getHeight(0).toLong() <= 32_000_000L) { "Image dimensions are too large" }
        val image = reader.read(0)
        val pixels = image.getRGB(0, 0, image.width, image.height, null, 0, image.width)
        decodeBarcodeSource(com.google.zxing.RGBLuminanceSource(image.width, image.height, pixels))
    } finally { reader.dispose() }
}
