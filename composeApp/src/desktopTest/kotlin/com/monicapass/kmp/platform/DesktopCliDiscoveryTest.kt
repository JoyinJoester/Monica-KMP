package com.monicapass.kmp.platform

import com.sun.jna.Platform
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import java.io.File
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class DesktopCliDiscoveryTest {
    @Test fun windowsNamesQuotesExpansionAndDuplicatesMatchTheActualEnvironmentContract() {
        val root = Files.createTempDirectory("cli-discovery-path-").toFile()
        try {
            val old = root.resolve("旧 CLI")
            val env = mapOf("Path" to "\"%USERPROFILE%/旧 CLI\";${old.path};relative;;",
                "UserProfile" to root.path, "LocalAppData" to root.path)
            val directories = cliSearchDirectories(env, CliDiscoveryHints(targets = listOf(old.resolve("monica-pass.exe"))), true)
            assertEquals(1, directories.count { it == old })
            assertTrue(directories.contains(root.resolve("Programs/MonicaCLI")))
            assertTrue(directories.all { it.isAbsolute })
            assertEquals(env["Path"], env.cliEnvironment("PATH", true))
            assertNull(env.cliEnvironment("PATH", false), "Unix environment names remain case-sensitive")
        } finally { root.deleteRecursively() }
    }

    @Test fun autoDiscoveryFindsPortableDataIgnoresKmpAndDoesNotExecuteCandidates() = runBlocking {
        val root = Files.createTempDirectory("cli-discovery-install-").toFile()
        try {
            val old = root.resolve("old").apply { mkdir() }
            val suffix = if (Platform.isWindows()) ".exe" else ""
            old.resolve("monica-pass$suffix").writeText("Never execute this discovery candidate")
            old.resolve("monica-pass.portable").writeBytes(byteArrayOf())
            val config = old.resolve("data/gateway.json").apply { parentFile.mkdir(); writeText("private fixture; discovery must not parse me") }
            val original = config.readBytes()
            var extra = CliDiscoveryHints()
            val manager = DesktopCliInstallation(root, root.resolve("runtime"), { true },
                mapOf((if (Platform.isWindows()) "Path" else "PATH") to old.path),
                discoveryHints = { extra })
            val found = manager.discover().single()
            assertEquals(old, found.directory)
            assertEquals(config, found.config)
            assertContentEquals(original, config.readBytes())
            extra = CliDiscoveryHints(paths = listOf(old.path), targets = listOf(old.resolve("monica-pass$suffix")))
            assertEquals(1, manager.discover().size)
            old.resolve("monica-kmp-install.json").writeText("{}")
            assertTrue(manager.discover().isEmpty())
            old.resolve("monica-kmp-install.json").delete()
            old.resolve("monica-pass.portable").writeText("invalid marker")
            assertTrue(manager.discover().isEmpty())
        } finally { root.deleteRecursively() }
    }

    @Test fun refreshReadsUpdatedWindowsRegistryRatherThanTheStartupPath() = runBlocking {
        if (!Platform.isWindows()) return@runBlocking
        val root = Files.createTempDirectory("cli-discovery-registry-").toFile()
        val key = "Software\\MonicaKmpTests\\Discovery-${UUID.randomUUID()}"
        try {
            val old = root.resolve("old").apply { mkdir() }
            old.resolve("monica-pass.exe").writeText("fixture")
            old.resolve("monica-pass.portable").writeBytes(byteArrayOf())
            Advapi32Util.registryCreateKey(WinReg.HKEY_CURRENT_USER, key)
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, key, "Path", "")
            val manager = DesktopCliInstallation(root, root.resolve("runtime"), { true }, emptyMap(),
                discoveryHints = { systemCliDiscoveryHints(emptyMap(), key, key) })
            assertTrue(manager.discover().isEmpty())
            Advapi32Util.registrySetExpandableStringValue(WinReg.HKEY_CURRENT_USER, key, "Path", old.path)
            assertEquals(old, manager.discover().single().directory)
            assertEquals(old.path, Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, key, "Path"))
        } finally {
            if (Advapi32Util.registryKeyExists(WinReg.HKEY_CURRENT_USER, key)) Advapi32Util.registryDeleteKey(WinReg.HKEY_CURRENT_USER, key)
            root.deleteRecursively()
        }
    }

    @Test fun customInstallerShortcutIsReadWithoutChangingOrLaunchingIt() = runBlocking {
        if (!Platform.isWindows()) return@runBlocking
        val root = Files.createTempDirectory("cli-discovery-shortcut-").toFile()
        try {
            val old = root.resolve("自定义 CLI").apply { mkdir() }
            old.resolve("monica-pass.exe").writeText("not executable")
            old.resolve("monica-pass.portable").writeBytes(byteArrayOf())
            val link = root.resolve("Microsoft/Windows/Start Menu/Programs/Monica CLI.lnk").apply { parentFile.mkdirs() }
            val ps = File(System.getenv("SystemRoot"), "System32/WindowsPowerShell/v1.0/powershell.exe")
            val script = "\$s=New-Object -ComObject WScript.Shell; \$l=\$s.CreateShortcut(\$env:CLI_TEST_LINK); \$l.TargetPath=\$env:CLI_TEST_TARGET; \$l.Save()"
            val process = ProcessBuilder(ps.path,"-NoProfile","-NonInteractive","-WindowStyle","Hidden","-Command",script).apply {
                environment()["CLI_TEST_LINK"] = link.path
                environment()["CLI_TEST_TARGET"] = old.resolve("monica-pass.exe").path
            }.start()
            try { assertTrue(process.waitFor(10, TimeUnit.SECONDS)); assertEquals(0, process.exitValue()) }
            finally { if (process.isAlive) process.destroyForcibly() }
            val before = link.readBytes()
            val env = mapOf("AppData" to root.path)
            val manager = DesktopCliInstallation(root, root.resolve("runtime"), { true }, env,
                discoveryHints = { systemCliDiscoveryHints(env, "Software\\MonicaKmpTests\\Missing", "Software\\MonicaKmpTests\\Missing") })
            assertEquals(old, manager.discover().single().directory)
            assertContentEquals(before, link.readBytes())
            assertEquals("not executable", old.resolve("monica-pass.exe").readText())
        } finally { root.deleteRecursively() }
    }
}
