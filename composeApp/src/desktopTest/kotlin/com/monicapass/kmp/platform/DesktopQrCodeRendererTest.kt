package com.monicapass.kmp.platform

import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertNotNull

class DesktopQrCodeRendererTest {
    @Test
    fun detailCodesRoundTripUnicodeQrAndPrintableCode128() {
        listOf("QR_CODE" to "合成凭据🔑 café", "CODE_128" to "P4ssword-FIELD-123").forEach { (format, value) ->
            val bytes = renderBarcodePng(value, format, 768)
            try {
                val decoded = assertNotNull(decodeBarcodeImage(bytes))
                assertEquals(value, decoded.rawValue)
                assertEquals(format, decoded.format)
            } finally { bytes.fill(0) }
        }
    }

    @Test
    fun rendersSquarePng() {
        val bytes = renderQrCodePng("otpauth://totp/Example:user?secret=JBSWY3DPEHPK3PXP", 256)
        val image = ImageIO.read(ByteArrayInputStream(bytes))

        assertTrue(bytes.size > 1_000)
        assertEquals(256, image.width)
        assertEquals(256, image.height)
    }
}
