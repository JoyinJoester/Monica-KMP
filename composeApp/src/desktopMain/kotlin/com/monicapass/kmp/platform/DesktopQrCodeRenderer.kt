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
