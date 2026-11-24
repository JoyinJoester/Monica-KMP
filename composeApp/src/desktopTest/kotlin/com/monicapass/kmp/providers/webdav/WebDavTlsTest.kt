package com.monicapass.kmp.providers.webdav

import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.io.ByteArrayInputStream
import java.net.InetSocketAddress
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Date
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlinx.coroutines.runBlocking
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.DERBitString
import org.bouncycastle.asn1.DERNull
import org.bouncycastle.asn1.DERSequence
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.asn1.x509.Time
import org.bouncycastle.asn1.x509.V3TBSCertificateGenerator
import org.junit.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class WebDavTlsTest {
    @Test fun defaultTrustRejectsSelfSignedCertificateBeforeCredentialsReachServer() = runBlocking {
        SyntheticTlsDav().use { dav ->
            val client = createWebDavClient(WebDavAccount(dav.endpoint, "synthetic-user", "synthetic-password"))
            val failure = assertFailsWith<UntrustedWebDavCertificate> { client.read(WebDavPath("file.kdbx")) }
            assertEquals("127.0.0.1", failure.host)
            assertEquals(dav.fingerprint, failure.fingerprintSha256)
            assertEquals(0, dav.authorizations.size)
        }
    }

    @Test fun explicitExactLeafTrustAllowsAccountHostMismatchWithoutGlobalTrustChange() = runBlocking {
        SyntheticTlsDav().use { dav ->
            // Synthetic cert CN deliberately differs from 127.0.0.1, matching Android's explicit-host trust option.
            val trusted = createWebDavClient(WebDavAccount(dav.endpoint, "synthetic-user", "synthetic-password",
                trustedCertificateSha256 = dav.fingerprint.uppercase().chunked(2).joinToString(":")))
            assertContentEquals(byteArrayOf(0, 1, 2), trusted.read(WebDavPath("file.kdbx")).bytes)
            assertEquals(1, dav.authorizations.size)
            assertTrue(dav.authorizations.single()?.startsWith("Basic ") == true)
            val untrusted = createWebDavClient(WebDavAccount(dav.endpoint, "different-user", "different-password"))
            assertFailsWith<UntrustedWebDavCertificate> { untrusted.read(WebDavPath("file.kdbx")) }
            assertEquals(1, dav.authorizations.size)
        }
    }

    @Test fun changedCertificateRequiresNewExplicitTrustAndNeverSendsCredentials() = runBlocking {
        SyntheticTlsDav().use { dav ->
            val client = createWebDavClient(WebDavAccount(dav.endpoint, "synthetic-user", "synthetic-password",
                trustedCertificateSha256 = "0".repeat(64)))
            val failure = assertFailsWith<UntrustedWebDavCertificate> { client.read(WebDavPath("file.kdbx")) }
            assertEquals(dav.fingerprint, failure.fingerprintSha256)
            assertEquals(0, dav.authorizations.size)
        }
    }

    @Test fun explicitTrustCannotAcceptExpiredCertificate() = runBlocking {
        SyntheticTlsDav(expired = true).use { dav ->
            val client = createWebDavClient(WebDavAccount(dav.endpoint, "synthetic-user", "synthetic-password",
                trustedCertificateSha256 = dav.fingerprint))
            assertFailsWith<WebDavException> { client.read(WebDavPath("file.kdbx")) }
            assertEquals(0, dav.authorizations.size)
        }
    }

    @Test fun malformedCertificateFingerprintIsRejectedAtConfigurationTime() {
        listOf("sha256/abc", "0".repeat(63), "g".repeat(64)).forEach { pin ->
            assertFailsWith<IllegalArgumentException> {
                createWebDavClient(WebDavAccount("https://localhost/dav/", "", "", trustedCertificateSha256 = pin))
            }
        }
    }
}

/** Runtime-generated certificates contain only synthetic names and keys; no global security provider changes. */
private class SyntheticTlsDav(expired: Boolean = false) : AutoCloseable {
    private val executor = Executors.newCachedThreadPool { task -> Thread(task, "monica-webdav-tls-test").apply { isDaemon = true } }
    private val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val certificate = certificate(expired)
    val fingerprint = MessageDigest.getInstance("SHA-256").digest(certificate.encoded).joinToString("") { "%02x".format(it) }
    val authorizations = CopyOnWriteArrayList<String?>()
    private val server = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        this.executor = this@SyntheticTlsDav.executor
        httpsConfigurator = HttpsConfigurator(sslContext())
        createContext("/dav/") { exchange -> exchange.use {
            authorizations += it.requestHeaders.getFirst("Authorization")
            it.responseHeaders.set("ETag", "\"synthetic\"")
            it.sendResponseHeaders(200, 3)
            it.responseBody.write(byteArrayOf(0, 1, 2))
        } }
        start()
    }
    val endpoint = "https://127.0.0.1:${server.address.port}/dav/"

    private fun sslContext(): SSLContext {
        val password = "synthetic-tls-test".toCharArray()
        val keys = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, password)
            setKeyEntry("synthetic", pair.private, password, arrayOf(certificate))
        }
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, password) }
        password.fill('\u0000')
        return SSLContext.getInstance("TLS").apply { init(managers.keyManagers, null, null) }
    }

    private fun certificate(expired: Boolean): X509Certificate {
        val algorithm = AlgorithmIdentifier(PKCSObjectIdentifiers.sha256WithRSAEncryption, DERNull.INSTANCE)
        val now = System.currentTimeMillis()
        val subject = X500Name("CN=synthetic-wrong-host.invalid")
        val tbs = V3TBSCertificateGenerator().apply {
            setSerialNumber(ASN1Integer(1L))
            setSignature(algorithm)
            setIssuer(subject)
            setSubject(subject)
            setStartDate(Time(Date(now - 172_800_000L)))
            setEndDate(Time(Date(now + if (expired) -86_400_000L else 86_400_000L)))
            setSubjectPublicKeyInfo(SubjectPublicKeyInfo.getInstance(pair.public.encoded))
        }.generateTBSCertificate()
        val signature = Signature.getInstance("SHA256withRSA").apply { initSign(pair.private); update(tbs.encoded) }.sign()
        val der = DERSequence(arrayOf(tbs, algorithm, DERBitString(signature))).encoded
        return CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der)) as X509Certificate
    }

    override fun close() { server.stop(0); executor.shutdownNow(); executor.awaitTermination(5, TimeUnit.SECONDS) }
}
