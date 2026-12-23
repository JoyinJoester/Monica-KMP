package com.monicapass.kmp.mdbx

import java.nio.file.Path

// NIO handles long paths itself, but direct Win32 calls require extended-length syntax.
internal fun Path.windowsApiPath(): String {
    val absolute = toAbsolutePath().normalize().toString()
    return when {
        absolute.startsWith("\\\\?\\") -> absolute
        absolute.startsWith("\\\\") -> "\\\\?\\UNC\\" + absolute.drop(2)
        else -> "\\\\?\\$absolute"
    }
}
