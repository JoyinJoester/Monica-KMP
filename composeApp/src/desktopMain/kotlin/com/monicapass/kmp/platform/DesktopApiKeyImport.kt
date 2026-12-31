package com.monicapass.kmp.platform

import com.monicapass.kmp.ui.password.ApiKeyTarget
import com.sun.jna.Native
import com.sun.jna.Platform
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import java.awt.Desktop
import java.net.URI
import java.nio.file.Path

private interface ProtocolAssociation : StdCallLibrary {
    fun AssocQueryStringW(flags: Int, kind: Int, scheme: WString, verb: WString, result: CharArray, size: IntByReference): Int
}

private val associations by lazy { Native.load("Shlwapi", ProtocolAssociation::class.java) }
private const val ASSOCF_IS_PROTOCOL = 0x1000
private const val ASSOCSTR_EXECUTABLE = 2

internal fun associatedApiClient(scheme: String): String? {
    val result = CharArray(32768)
    val status = associations.AssocQueryStringW(ASSOCF_IS_PROTOCOL, ASSOCSTR_EXECUTABLE,
        WString(scheme), WString("open"), result, IntByReference(result.size))
    if (status != 0) return null
    // Windows may register an 8.3 alias for the program.
    return Path.of(Native.toString(result)).toRealPath().fileName.toString()
}

internal fun launchApiKeyImport(uri: URI): Boolean {
    val target = ApiKeyTarget.entries.singleOrNull { uri.toASCIIString().startsWith(it.prefix + "?") } ?: return false
    if (Platform.isWindows()) {
        val expected = if (target == ApiKeyTarget.CC_SWITCH) "cc-switch.exe" else "magpie.exe"
        if (!expected.equals(associatedApiClient(uri.scheme), ignoreCase = true)) return false
    }
    Desktop.getDesktop().browse(uri)
    return true
}
