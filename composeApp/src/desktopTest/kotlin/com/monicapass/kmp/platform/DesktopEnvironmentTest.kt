package com.monicapass.kmp.platform

import java.io.File
import kotlin.test.*

class DesktopEnvironmentTest {
    @Test fun windowsDirectoryKeepsItsExistingLocation() {
        assertEquals(File("C:/data/Monica Pass"), desktopAppDirectory(DesktopOperatingSystem.WINDOWS,
            File("C:/users/test"), { if (it == "APPDATA") "C:/data" else null }, null))
    }
    @Test fun linuxUsesAbsoluteXdgDataHomeAndIgnoresRelativeValues() {
        val data = File("synthetic-data").absoluteFile
        assertEquals(File(data, "Monica Pass"), desktopAppDirectory(DesktopOperatingSystem.LINUX, File("/home/test"), { data.path }, null))
        assertEquals(File("/home/test/.local/share/Monica Pass"), desktopAppDirectory(DesktopOperatingSystem.LINUX, File("/home/test"), { "relative" }, null))
    }
    @Test fun explicitTestDirectoryAndSecretScopesRemainIsolated() {
        assertEquals(File("/isolated"), desktopAppDirectory(DesktopOperatingSystem.LINUX, File("/home/test"), { null }, "/isolated"))
        val one = desktopSecretAccount(File("first"), "alias")
        assertEquals(one, desktopSecretAccount(File("first"), "alias"))
        assertNotEquals(one, desktopSecretAccount(File("second"), "alias"))
        assertNotEquals(one, desktopSecretAccount(File("first"), "other"))
        assertTrue(one.matches(Regex("[a-f0-9]{64}")))
        assertFailsWith<IllegalArgumentException> { desktopSecretAccount(File("first"), "") }
    }
}
