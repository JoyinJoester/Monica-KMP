package com.monicapass.kmp.mdbx

internal data class MdbxNativePlatform(val resourceId: String, val libraryName: String) {
    companion object {
        fun detect(osName: String = System.getProperty("os.name"), architecture: String = System.getProperty("os.arch")): MdbxNativePlatform? {
            val arch = when (architecture.lowercase()) {
                "amd64", "x86_64" -> "x86_64"
                "arm64", "aarch64" -> "aarch64"
                else -> return null
            }
            return when {
                osName.startsWith("Windows") && arch == "x86_64" -> MdbxNativePlatform("windows-$arch", "mdbx_ffi.dll")
                osName == "Linux" -> MdbxNativePlatform("linux-$arch", "libmdbx_ffi.so")
                osName == "Mac OS X" || osName == "Darwin" -> MdbxNativePlatform("macos-$arch", "libmdbx_ffi.dylib")
                else -> null
            }
        }
    }
}
