package com.monicapass.kmp.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DesktopLaunchRequestTest {
    @Test
    fun `startup and protocol arguments are classified`() {
        assertEquals(DesktopLaunchRequest.Startup, DesktopLaunchRequest.parse(arrayOf("--startup")))
        assertEquals(
            DesktopLaunchRequest.OpenProtocol("monica-kmp://settings"),
            DesktopLaunchRequest.parse(arrayOf("monica-kmp://settings")),
        )
        assertEquals(DesktopLaunchRequest.Normal, DesktopLaunchRequest.parse(emptyArray()))
    }

    @Test
    fun `unsafe protocol arguments fail closed`() {
        assertFailsWith<IllegalArgumentException> {
            DesktopLaunchRequest.parse(arrayOf("monica-kmp://evil"))
        }
        assertFailsWith<IllegalArgumentException> {
            DesktopLaunchRequest.parse(arrayOf("monica-kmp://user@settings"))
        }
        assertFailsWith<IllegalArgumentException> {
            DesktopLaunchRequest.parse(arrayOf("monica-kmp://settings#secret"))
        }
    }
}
