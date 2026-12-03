package com.monicapass.kmp.platform

import com.sun.jna.Platform
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import kotlinx.serialization.json.*
import java.io.File
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal data class CliDiscoveryHints(val paths: List<String> = emptyList(), val targets: List<File> = emptyList())

/** System.getenv()'s Map is case-sensitive even on Windows, unlike getenv(name). */
internal fun Map<String, String>.cliEnvironment(name: String, windows: Boolean = Platform.isWindows()): String? =
    if (windows) entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value else get(name)

internal fun cliSearchDirectories(environment: Map<String, String>, hints: CliDiscoveryHints,
    windows: Boolean = Platform.isWindows()): List<File> {
    val candidates = linkedMapOf<String, File>()
    fun add(raw: String) {
        val expanded = if (windows) Regex("%([^%]+)%").replace(raw.trim().trim('"')) {
            environment.cliEnvironment(it.groupValues[1], true) ?: it.value
        } else raw.trim()
        val file = File(expanded)
        if (!file.isAbsolute || candidates.size >= 512) return
        val normalized = file.toPath().normalize().toFile()
        candidates.putIfAbsent(if (windows) normalized.path.lowercase(java.util.Locale.ROOT) else normalized.path, normalized)
    }
    environment.cliEnvironment("LOCALAPPDATA", windows)?.let { add(File(it, "Programs/MonicaCLI").path) }
    val separator = if (windows) ';' else ':'
    (hints.paths + listOfNotNull(environment.cliEnvironment("PATH", windows))).forEach { path ->
        path.split(separator).filter { it.isNotBlank() }.forEach(::add)
    }
    environment.cliEnvironment("HOME", windows)?.let { add(File(it, ".local/bin").path) }
    val names = listOf("monica-pass", "monica", "monicapass", "monica-browser-host").map { it + if (windows) ".exe" else "" }
    hints.targets.filter { target -> names.any { it.equals(target.name, ignoreCase = windows) } }
        .forEach { target -> target.parentFile?.let { add(it.path) } }
    return candidates.values.toList()
}

/** Refresh OS installation hints on every search; an already-running desktop may have an old PATH. */
internal fun systemCliDiscoveryHints(environment: Map<String, String>,
    userEnvironmentKey: String = "Environment",
    machineEnvironmentKey: String = "SYSTEM\\CurrentControlSet\\Control\\Session Manager\\Environment",
): CliDiscoveryHints {
    if (!Platform.isWindows()) return CliDiscoveryHints()
    fun path(root: WinReg.HKEY, key: String) = runCatching {
        if (Advapi32Util.registryValueExists(root, key, "Path")) Advapi32Util.registryGetStringValue(root, key, "Path") else null
    }.getOrNull()
    val links = listOfNotNull(environment.cliEnvironment("APPDATA"), environment.cliEnvironment("PROGRAMDATA"))
        .map { File(it, "Microsoft/Windows/Start Menu/Programs/Monica CLI.lnk") }
    return CliDiscoveryHints(
        paths = listOfNotNull(path(WinReg.HKEY_CURRENT_USER, userEnvironmentKey), path(WinReg.HKEY_LOCAL_MACHINE, machineEnvironmentKey)),
        targets = readCliShortcutTargets(links, environment),
    )
}

/** Read the installer's existing shortcuts without saving them or launching their targets. */
internal fun readCliShortcutTargets(shortcuts: List<File>, environment: Map<String, String>): List<File> {
    val links = shortcuts.take(8).filter { file -> runCatching {
        DesktopCliInstallation.safe(file)
        file.isFile && file.length() <= 65536
    }.getOrDefault(false) }
    if (links.isEmpty()) return emptyList()
    return runCatching {
        val script = """
            ${'$'}ErrorActionPreference='Stop'
            [Console]::OutputEncoding=[System.Text.UTF8Encoding]::new(${'$'}false)
            ${'$'}shell=New-Object -ComObject WScript.Shell
            ${'$'}targets=@(foreach (${'$'}path in (${'$'}env:MONICA_DISCOVERY_LINKS | ConvertFrom-Json)) {
                try { ${'$'}shell.CreateShortcut(${'$'}path).TargetPath } catch { }
            })
            ConvertTo-Json -InputObject ${'$'}targets -Compress
        """.trimIndent()
        val powershell = File(environment.cliEnvironment("SystemRoot") ?: "C:/Windows", "System32/WindowsPowerShell/v1.0/powershell.exe")
        val process = ProcessBuilder(powershell.path, "-NoLogo", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-Command", script)
            .redirectError(ProcessBuilder.Redirect.DISCARD).apply {
                environment()["MONICA_DISCOVERY_LINKS"] = JsonArray(links.map { JsonPrimitive(it.path) }).toString()
            }.start()
        val reader = FutureTask { process.inputStream.use { it.readNBytes(65537) } }
        thread(isDaemon = true, name = "monica-cli-discovery") { reader.run() }
        try {
            process.outputStream.close()
            val bytes = reader.get(5, TimeUnit.SECONDS)
            check(bytes.size <= 65536 && process.waitFor(1, TimeUnit.SECONDS) && process.exitValue() == 0)
            Json.parseToJsonElement(bytes.decodeToString().trim()).jsonArray.mapNotNull {
                it.jsonPrimitive.contentOrNull?.takeIf(String::isNotBlank)?.let(::File)
            }
        } finally {
            if (process.isAlive) process.destroyForcibly()
            reader.cancel(true)
        }
    }.getOrDefault(emptyList())
}
