package com.monicapass.kmp.platform

import java.io.File
import java.security.MessageDigest

internal enum class DesktopOperatingSystem { WINDOWS, LINUX, MACOS, OTHER }

internal fun desktopOperatingSystem(name: String = System.getProperty("os.name")): DesktopOperatingSystem = when {
    name.startsWith("Windows") -> DesktopOperatingSystem.WINDOWS
    name == "Linux" -> DesktopOperatingSystem.LINUX
    name == "Mac OS X" || name == "Darwin" -> DesktopOperatingSystem.MACOS
    else -> DesktopOperatingSystem.OTHER
}

internal fun desktopAppDirectory(
    os: DesktopOperatingSystem = desktopOperatingSystem(),
    home: File = File(System.getProperty("user.home")),
    environment: (String) -> String? = System::getenv,
    override: String? = System.getProperty("monica.kmp.dataDir"),
): File {
    override?.takeIf(String::isNotBlank)?.let { return File(it) }
    return when (os) {
        DesktopOperatingSystem.WINDOWS -> File(environment("APPDATA")?.takeIf(String::isNotBlank)?.let(::File)
            ?: File(home, ".monica-kmp"), "Monica Pass")
        DesktopOperatingSystem.LINUX -> File(environment("XDG_DATA_HOME")?.takeIf(String::isNotBlank)?.let(::File)
            ?.takeIf(File::isAbsolute) ?: File(home, ".local/share"), "Monica Pass")
        DesktopOperatingSystem.MACOS -> File(home, "Library/Application Support/Monica Pass")
        DesktopOperatingSystem.OTHER -> File(home, ".monica-kmp/Monica Pass")
    }
}

internal fun desktopSecretAccount(directory: File, alias: String): String {
    require(alias.isNotBlank() && alias.length <= 4096) { "Invalid secret alias" }
    return MessageDigest.getInstance("SHA-256").digest((directory.canonicalPath + "\u0000" + alias).encodeToByteArray())
        .joinToString("") { "%02x".format(it) }
}

internal fun desktopSecureSecretStore(directory: File = desktopAppDirectory()): SecureSecretStore = when (desktopOperatingSystem()) {
    DesktopOperatingSystem.WINDOWS -> WindowsDpapiSecretStore(File(directory, "secrets"))
    DesktopOperatingSystem.LINUX -> LinuxSecretServiceStore(directory)
    DesktopOperatingSystem.MACOS -> MacKeychainSecretStore(directory)
    DesktopOperatingSystem.OTHER -> UnavailableSecureSecretStore
}
