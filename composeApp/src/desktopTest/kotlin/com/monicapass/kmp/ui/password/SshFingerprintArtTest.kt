package com.monicapass.kmp.ui.password

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SshFingerprintArtTest {
    @Test fun matchesOpenSshAndSuppressesStaleOrInvalidFingerprints() {
        // RFC 8032 test 1 public key, checked with ssh-keygen -lv.
        val publicKey = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAINdamAGCsQq31Uv+08lkBzoO4XLz2qYjJa8CGmj3B1Ea fixture"
        val fingerprint = "SHA256:bbXpuKG6zhzdmnxq256TlqzFBzRl2f6OOg722cYNbU8"
        val rows = listOf(
            "            oo", "           o. .", "          o ..", "         o o o.",
            "        S + o  o", "       . + +  . E", "      . ..Ooo. B.", "     o o.BBB.o+ +", "     .*+OB=o=+.",
        )
        assertEquals(rows.joinToString("\n") { it.padEnd(17) }, sshFingerprintArt(publicKey, fingerprint))
        assertNull(sshFingerprintArt(publicKey, fingerprint.dropLast(1)))
        assertNull(sshFingerprintArt(publicKey.replace("ssh-ed25519", "ssh-rsa"), fingerprint))
        assertNull(sshFingerprintArt("ssh-ed25519 ???", fingerprint))
    }
}
