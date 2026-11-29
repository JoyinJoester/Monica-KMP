package com.monicapass.kmp.passkey.hardware

import com.monicapass.kmp.passkey.PasskeyWebAuthn
import com.sun.jna.Native
import com.sun.jna.Platform
import kotlin.test.*
import org.junit.Test

class WindowsPhysicalPasskeyTest {
    @Test fun nativeLayoutsMatchWindowsX64Abi() {
        if (Native.POINTER_SIZE != 8) return
        assertEquals(32, RpInfo().size())
        assertEquals(40, UserInfo().size())
        assertEquals(24, ClientData().size())
        assertEquals(24, CoseParam().size())
        assertEquals(16, CountPointer().size())
        assertEquals(24, NativeCredential().size())
        assertEquals(96, MakeOptions().size())
        assertEquals(80, GetOptions().size())
        assertEquals(96, NativeAttestation().size())
        assertEquals(128, NativeAttestationV4().size())
        assertEquals(72, NativeAssertion().size())
        assertEquals(2, MakeOptions().attachment)
        assertEquals(2, GetOptions().attachment)
    }

    @Test fun authenticatorProofRejectsWrongSiteMissingTouchUvAndInvalidBackupFlags() {
        val valid = PasskeyWebAuthn.createAssertionAuthenticatorData("example.com", userVerified = true)
        assertTrue(WindowsPhysicalPasskey.proof(valid, "example.com", true).userVerified)
        assertFails { WindowsPhysicalPasskey.proof(valid, "other.example", true) }
        assertFails { WindowsPhysicalPasskey.proof(valid.copyOf().apply { this[32] = 4 }, "example.com", true) }
        assertFails { WindowsPhysicalPasskey.proof(valid.copyOf().apply { this[32] = 1 }, "example.com", true) }
        assertFails { WindowsPhysicalPasskey.proof(valid.copyOf().apply { this[32] = 0x15 }, "example.com", true) }
    }

    @Test fun installedWindowsApiAndReadOnlyHidEnumerationLoadWithoutCeremony() {
        if (!Platform.isWindows()) return
        assertTrue(WindowsPhysicalPasskey.available)
        // Enumerates only FIDO HID collections. No key is opened for writing and no PIN request is sent.
        val devices = WindowsHidTransport.devices()
        assertTrue(devices.all { it.input >= 8 && it.output >= 8 })
        println("Windows WebAuthn API available; FIDO HID device count=${devices.size}")
    }
}
