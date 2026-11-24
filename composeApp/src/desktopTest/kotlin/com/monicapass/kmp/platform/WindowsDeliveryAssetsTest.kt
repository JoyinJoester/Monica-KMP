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
    fun `v2 scripts install and revoke only owned host registrations`() {
        org.junit.Assume.assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val directory = java.nio.file.Files.createTempDirectory("monica-native-assets-").toFile()
        try {
            java.io.File(directory, "install.ps1").writeText(resource("native-messaging/install-windows.ps1"))
            java.io.File(directory, "uninstall.ps1").writeText(resource("native-messaging/uninstall-windows.ps1"))
            val contract = java.io.File(directory, "contract.ps1").apply { writeText(resource("verification/native-registration-lifecycle.ps1")) }
            val launcher = java.io.File(directory, "distribution/app/resources/native-messaging/MonicaBrowserNative.exe")
            check(launcher.parentFile.mkdirs()); launcher.writeBytes(byteArrayOf())
            val output = java.io.File(directory, "output.txt")
            val powershell = java.io.File(System.getenv("SystemRoot"), "System32/WindowsPowerShell/v1.0/powershell.exe")
            val process = ProcessBuilder(powershell.path, "-NoProfile", "-NonInteractive", "-File", contract.path, "-Root", directory.path)
                .redirectErrorStream(true).redirectOutput(output).start()
            try {
                val finished = process.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)
                if (!finished) process.destroyForcibly().waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
                val log = output.readText()
                assertTrue(finished, "Isolated installation contract timed out: $log")
                assertEquals(0, process.exitValue(), log)
                val facts = Json.parseToJsonElement(log.lineSequence().last { it.startsWith("{") }).jsonObject
                assertEquals("2", facts.getValue("created").jsonPrimitive.content)
                assertEquals("2", facts.getValue("removed").jsonPrimitive.content)
                for (flag in listOf("noStartupWrites", "changedRegistrationPreserved", "changedManifestPreserved")) {
                    assertEquals("true", facts.getValue(flag).jsonPrimitive.content, log)
                }
            } finally { if (process.isAlive) { process.destroyForcibly(); process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS) } }
        } finally {
            check(directory.canonicalFile.parentFile == java.io.File(System.getProperty("java.io.tmpdir")).canonicalFile &&
                directory.name.startsWith("monica-native-assets-"))
            check(directory.deleteRecursively())
        }
    }

    private fun resource(name: String): String {
        val stream = javaClass.classLoader.getResourceAsStream(name)
        assertNotNull(stream, "Missing packaged resource $name")
        return stream.bufferedReader().use { it.readText() }
    }
}
