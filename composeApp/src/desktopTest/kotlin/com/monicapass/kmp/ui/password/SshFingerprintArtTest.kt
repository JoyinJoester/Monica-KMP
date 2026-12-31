package com.monicapass.kmp.ui.password

import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.test.*
import androidx.compose.material3.Surface
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.capturePageDesign
import kotlin.test.assertTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalTestApi::class)
class SshFingerprintArtTest {
    @Test fun narrowFingerprintStacksBelowTheCompleteValue() = runDesktopComposeUiTest(width = 320, height = 440) {
        val fingerprint = "SHA256:bbXpuKG6zhzdmnxq256TlqzFBzRl2f6OOg722cYNbU8"
        val key = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAINdamAGCsQq31Uv+08lkBzoO4XLz2qYjJa8CGmj3B1Ea fixture"
        setContent {
            MonicaResourceProvider(VaultLanguage.ENGLISH) {
                MonicaTheme(VaultThemeMode.LIGHT) {
                    Surface { CredentialFields(listOf("fingerprintSha256")) { if (it == "publicKeyOpenSsh") key else fingerprint } }
                }
            }
        }
        val value = onNodeWithText(fingerprint).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val grid = onNodeWithTag("ssh_fingerprint_art").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(grid.top >= value.bottom && grid.bottom < 440f)
        onRoot().capturePageDesign("ssh-narrow")
    }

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
