package com.monicapass.kmp.platform

import kotlin.test.*

class WalletBarcodeRoundTripTest {
    @Test fun allWalletBarcodeFormatsPreserveRawPayload() {
        for (format in listOf("QR_CODE", "PDF_417", "AZTEC", "DATA_MATRIX", "CODE_128")) {
            val raw = "MONICA-LOCAL-20261108-12345"
            val image = renderBarcodePng(raw, format, 768)
            val decoded = assertNotNull(decodeBarcodeImage(image), format)
            assertEquals(raw, decoded.rawValue, format)
            assertEquals(format, decoded.format, format)
        }
    }

    @Test fun dataMatrixBoardingPassPreservesFixedWidthPayloadAndQuietZone() {
        val raw = "M1DESMARAIS/LUC       EABC123 YULFRAAC 0834 326J001A0025 100"
        val png = renderBarcodePng(raw, "DATA_MATRIX", 512)
        val decoded = assertNotNull(decodeBarcodeImage(png))
        assertEquals(raw, decoded.rawValue)
        assertEquals("DATA_MATRIX", decoded.format)
        val image = javax.imageio.ImageIO.read(png.inputStream())
        assertTrue(image.width <= 512 && image.height <= 512)
        for (x in 0 until image.width) {
            assertEquals(0xFFFFFF, image.getRGB(x, 0) and 0xFFFFFF)
            assertEquals(0xFFFFFF, image.getRGB(x, image.height - 1) and 0xFFFFFF)
        }
        for (y in 0 until image.height) {
            assertEquals(0xFFFFFF, image.getRGB(0, y) and 0xFFFFFF)
            assertEquals(0xFFFFFF, image.getRGB(image.width - 1, y) and 0xFFFFFF)
        }
    }
}
