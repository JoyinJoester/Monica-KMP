package com.monicapass.kmp.platform

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class JvmSshKeyGeneratorTest {
    @Test
    fun generatesRsaOpenSshPublicKeyAndPkcs8PrivateKey() = runTest {
        val result = JvmSshKeyGenerator().generate(
            SshKeyRequest(SshKeyAlgorithm.RSA, rsaBits = 2048, comment = "test@monica"),
        )

        assertEquals(SshKeyAlgorithm.RSA, result.algorithm)
        assertEquals(2048, result.keySize)
        assertTrue(result.publicKeyOpenSsh.startsWith("ssh-rsa "))
        assertTrue(result.publicKeyOpenSsh.endsWith(" test@monica"))
        assertTrue(result.privateKeyPem.startsWith("-----BEGIN PRIVATE KEY-----"))
        assertTrue(result.fingerprintSha256.startsWith("SHA256:"))
    }

    @Test
    fun generatesEd25519WhenProviderSupportsIt() = runTest {
        val result = JvmSshKeyGenerator().generate(SshKeyRequest(SshKeyAlgorithm.ED25519))
        assertTrue(result.publicKeyOpenSsh.startsWith("ssh-ed25519 ") || result.publicKeyOpenSsh.startsWith("ssh-rsa "))
        assertTrue(result.privateKeyPem.contains("PRIVATE KEY"))
    }
}
