package com.monicapass.kmp.platform

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class WindowsDeliveryAssetsTest {
    @Test
    fun `native host manifest templates pin explicit browser identities`() {
        val chromium = resource("native-messaging/com.monicapass.kmp.json.template")
        val firefox = resource("native-messaging/com.monicapass.kmp.firefox.json.template")
        val chromiumJson = Json.parseToJsonElement(chromium).jsonObject
        val firefoxJson = Json.parseToJsonElement(firefox).jsonObject

        assertEquals("com.monicapass.kmp", chromiumJson.getValue("name").jsonPrimitive.content)
        assertEquals(
            listOf("chrome-extension://dhocecodmplfgimajabbfokjbpdglnik/"),
            chromiumJson.getValue("allowed_origins").jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(
            listOf("monica-kmp@monicapass.com"),
            firefoxJson.getValue("allowed_extensions").jsonArray.map { it.jsonPrimitive.content },
        )
        assertFalse(chromium.contains("*"))
        assertFalse(firefox.contains("*"))
    }

    @Test
    fun `Windows registration and unregistration scripts are reversible`() {
        val install = resource("native-messaging/install-windows.ps1")
        val uninstall = resource("native-messaging/uninstall-windows.ps1")

        listOf(
            "Google\\Chrome\\NativeMessagingHosts",
            "Microsoft\\Edge\\NativeMessagingHosts",
            "Mozilla\\NativeMessagingHosts",
            "Software\\Classes\\monica-kmp",
            "CurrentVersion\\Run",
        ).forEach { key ->
            assertTrue(install.contains(key), "install script is missing $key")
        }
        assertTrue(install.contains("Monica KMP.exe"))
        assertTrue(install.contains("--startup"))
        assertTrue(uninstall.contains("Remove-Item"))
        assertTrue(uninstall.contains("Remove-ItemProperty"))
        assertFalse(install.contains("HKLM:"))
        assertFalse(uninstall.contains("HKLM:"))
    }

    private fun resource(name: String): String {
        val stream = javaClass.classLoader.getResourceAsStream(name)
        assertNotNull(stream, "Missing packaged resource $name")
        return stream.bufferedReader().use { it.readText() }
    }
}
