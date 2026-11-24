package com.monicapass.kmp.mdbx

import kotlin.test.*

class MdbxNativePlatformTest {
    @Test fun linuxLibrariesMatchTheProcessArchitecture() {
        assertEquals(MdbxNativePlatform("linux-x86_64", "libmdbx_ffi.so"), MdbxNativePlatform.detect("Linux", "amd64"))
        assertEquals(MdbxNativePlatform("linux-aarch64", "libmdbx_ffi.so"), MdbxNativePlatform.detect("Linux", "arm64"))
        assertNull(MdbxNativePlatform.detect("Linux", "i386"))
        assertNull(MdbxNativePlatform.detect("Unknown", "amd64"))
    }
    @Test fun windowsRetainsItsVerifiedDllLayout() {
        assertEquals(MdbxNativePlatform("windows-x86_64", "mdbx_ffi.dll"), MdbxNativePlatform.detect("Windows 11", "amd64"))
        assertNull(MdbxNativePlatform.detect("Windows 11", "aarch64"))
    }
}
