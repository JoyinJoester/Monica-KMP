package com.monicapass.kmp.platform

import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DesktopQrCodeRendererTest {
    @Test
    fun rendersSquarePng() {
        val bytes = renderQrCodePng("otpauth://totp/Example:user?secret=JBSWY3DPEHPK3PXP", 256)
        val image = ImageIO.read(ByteArrayInputStream(bytes))

        assertTrue(bytes.size > 1_000)
        assertEquals(256, image.width)
        assertEquals(256, image.height)
    }
}
