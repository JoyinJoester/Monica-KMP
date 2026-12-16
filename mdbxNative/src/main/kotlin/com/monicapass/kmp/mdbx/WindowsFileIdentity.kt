package com.monicapass.kmp.mdbx

import com.sun.jna.Memory
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinBase
import com.sun.jna.platform.win32.WinDef.DWORD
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

/** Windows NIO may return null fileKey; the volume + 128-bit file ID survives metadata updates. */
internal fun windowsFileIdentity(path: Path, requireSingleLink: Boolean = false): String {
    val api = Kernel32.INSTANCE
    // FILE_READ_ATTRIBUTES; share read/write/delete; OPEN_EXISTING; OPEN_REPARSE_POINT.
    val handle = api.CreateFile(path.windowsApiPath(), 0x80, 0x7, null, 3, 0x00200000, null)
    if (handle == WinBase.INVALID_HANDLE_VALUE) throw NativeMdbxException(NativeMdbxFailure.INVALID_PATH)
    try {
        if (requireSingleLink) Memory(24).use { info ->
            // FILE_STANDARD_INFO: allocation/end offsets followed by NumberOfLinks.
            if (!api.GetFileInformationByHandleEx(handle, 1, info, DWORD(24)) || info.getInt(16) != 1)
                throw NativeMdbxException(NativeMdbxFailure.INVALID_PATH)
        }
        Memory(24).use { identity ->
            // FILE_INFO_BY_HANDLE_CLASS.FileIdInfo: ULONGLONG volume + FILE_ID_128.
            if (!api.GetFileInformationByHandleEx(handle, 18, identity, DWORD(24)))
                throw NativeMdbxException(NativeMdbxFailure.INVALID_PATH)
            return identity.getByteArray(0, 24).joinToString("") { "%02x".format(it) }
        }
    } finally { api.CloseHandle(handle) }
}
