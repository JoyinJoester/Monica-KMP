package com.monicapass.kmp.platform

import com.monicapass.kmp.domain.VaultBoardingPassBarcode
import kotlin.test.*

class BoardingPassBarcodeRendererTest {
    @Test fun everyOriginalSymbologyRoundTripsTheExactFixedWidthPayload() {
        val payload = payload() + "\r\n"
        for (format in listOf("PDF_417", "AZTEC", "QR_CODE", "DATA_MATRIX")) {
            val bytes = assertNotNull(renderBoardingPassBarcodePng(VaultBoardingPassBarcode(payload, format), 1200, 900), format)
            val decoded = assertNotNull(decodeBarcodeImage(bytes), format)
            assertEquals(payload, decoded.rawValue, format)
            assertEquals(format, decoded.format, "Never substitute another symbology")
            bytes.fill(0)
        }
    }

    @Test fun integerModulesAndExplicitQuietZoneSurviveAllViewportShapes() {
        for (format in listOf("PDF_417", "AZTEC", "QR_CODE", "DATA_MATRIX")) {
            for ((width, height) in listOf(480 to 240, 360 to 800, 1000 to 420)) {
                val raster = assertNotNull(renderBoardingPassBarcodeRaster(VaultBoardingPassBarcode(payload(), format), width, height, true), "$format $width x $height")
                assertTrue(raster.width <= width && raster.height <= height)
                assertTrue(raster.moduleScale >= 1)
                val scale = raster.moduleScale
                val quiet = 4 * scale
                assertEquals(0, raster.width % scale)
                assertEquals(0, raster.height % scale)
                for (y in 0 until raster.height) for (x in 0 until raster.width) {
                    if (x < quiet || y < quiet || x >= raster.width - quiet || y >= raster.height - quiet)
                        assertEquals(-1, raster.pixels[y * raster.width + x], "The entire quiet zone must remain white")
                    val module = (y / scale * scale) * raster.width + x / scale * scale
                    assertEquals(raster.pixels[module], raster.pixels[y * raster.width + x], "Module must use an exact integer scale")
                }
                raster.pixels.fill(0)
            }
        }
    }

    @Test fun expandedPortraitRotatesWidePdf417AndLandscapeKeepsItHorizontal() {
        val code = VaultBoardingPassBarcode(payload(), "PDF_417")
        val portrait = assertNotNull(renderBoardingPassBarcodeRaster(code, 320, 900, false))
        val expanded = assertNotNull(renderBoardingPassBarcodeRaster(code, 320, 900, true))
        val landscape = assertNotNull(renderBoardingPassBarcodeRaster(code, 900, 320, true))
        assertFalse(portrait.rotated)
        assertTrue(expanded.rotated)
        assertFalse(landscape.rotated)
        assertTrue(expanded.moduleScale > portrait.moduleScale)
        val png = assertNotNull(renderBoardingPassBarcodePng(code, 320, 900, true))
        val decoded = assertNotNull(decodeBarcodeImage(png))
        assertEquals(code.rawValue, decoded.rawValue)
        assertEquals(code.format, decoded.format)
    }

    @Test fun unsupportedInvalidOversizedAndUnfittableCodesNeverFallBack() {
        val raw = payload()
        listOf(VaultBoardingPassBarcode(raw, "CODE_128"), VaultBoardingPassBarcode(raw, "UNKNOWN"),
            VaultBoardingPassBarcode(raw + "旅", "QR_CODE"), VaultBoardingPassBarcode(raw + "A".repeat(8193), "PDF_417"),
            VaultBoardingPassBarcode("ordinary text", "QR_CODE")).forEach { assertNull(renderBoardingPassBarcodePng(it, 1200, 900)) }
        val code = VaultBoardingPassBarcode(raw, "QR_CODE")
        assertNull(renderBoardingPassBarcodePng(code, 1, 1))
        assertNull(renderBoardingPassBarcodePng(code, 0, 500))
        assertNull(renderBoardingPassBarcodePng(code, Int.MAX_VALUE, Int.MAX_VALUE))
    }

    private fun payload() = "M1" + "DESMARAIS/LUC".padEnd(20) + "E" +
        "ABC123".padEnd(7) + "YUL" + "FRA" + "AC".padEnd(3) + "00834" + "326" + "J" + "001A" + "00025" + "1" + "00"
}
