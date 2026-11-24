package com.monicapass.kmp.send

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.Date
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

class BitwardenSenderTransportTest {
    @Test fun perRequestBoundRejectsContentLengthAndChunkedStreamingAndAcceptsExactLimit() = runBlocking {
        Fixture().use { fixture ->
            val server = fixture.server()
            val transport = JvmBitwardenHttpTransport(client = fixture.client.newBuilder().protocols(listOf(okhttp3.Protocol.HTTP_1_1)).build())
            for (chunked in listOf(false, true)) {
                val response = MockResponse()
                server.enqueue(if (chunked) response.setChunkedBody("123456789", 2) else response.setBody("123456789"))
                assertTrue(runCatching { transport.execute(BitwardenHttpRequest("GET", server.url("/small").toString(), maxResponseBytes = 8)) }.isFailure)
            }
            server.enqueue(MockResponse().setChunkedBody("12345678", 2))
            val result = transport.execute(BitwardenHttpRequest("GET", server.url("/exact").toString(), maxResponseBytes = 8))
            assertEquals(8, result.body.size); result.body.fill(0)
        }
    }
    @Test fun mutationsNeverReplayRetryAfterZeroAndRedirectsNeverReceiveCredentials() = runBlocking {
        Fixture().use { fixture ->
            for (method in listOf("POST", "PUT", "DELETE")) {
                val server = fixture.server()
                server.enqueue(MockResponse().setResponseCode(503).addHeader("Retry-After", "0"))
                server.enqueue(MockResponse().setResponseCode(200))
                val result = fixture.transport().execute(BitwardenHttpRequest(method, server.url("/send").toString(), mapOf("Authorization" to "Bearer synthetic")))
                assertEquals(503, result.statusCode)
                assertEquals(1, server.requestCount)
            }
            val server = fixture.server(); val target = fixture.server()
            server.enqueue(MockResponse().setResponseCode(307).addHeader("Location", target.url("/never")))
            val response = fixture.transport().execute(BitwardenHttpRequest("POST", server.url("/send").toString(), mapOf("Authorization" to "Bearer synthetic")))
            assertEquals(307, response.statusCode); assertEquals(0, target.requestCount)
        }
    }

    @Test fun cancellationClosesLiveResponseAndOversizeFails() = runBlocking {
        Fixture().use { fixture ->
            val server = fixture.server()
            server.enqueue(MockResponse().setBody("too long"))
            assertTrue(runCatching { fixture.transport(2).execute(BitwardenHttpRequest("GET", server.url("/bounded").toString())) }.isFailure)
            server.takeRequest(2, TimeUnit.SECONDS)
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val pending = async { fixture.transport().execute(BitwardenHttpRequest("POST", server.url("/pending").toString())) }
            val sent = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { server.takeRequest(3, TimeUnit.SECONDS) }
            assertNotNull(sent)
            kotlinx.coroutines.withTimeout(2_000) { pending.cancel(); pending.join() }
            assertTrue(pending.isCancelled)
            assertEquals(2, server.requestCount)
        }
    }
    private class Fixture : AutoCloseable {
        private val servers = mutableListOf<MockWebServer>()
        private val password = "synthetic-test-key".toCharArray()
        private val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        private val name = X500Name("CN=localhost")
        private val certificate: X509Certificate = JcaX509CertificateConverter().getCertificate(
            JcaX509v3CertificateBuilder(name, BigInteger.ONE, Date(System.currentTimeMillis() - 60_000),
                Date(System.currentTimeMillis() + 3_600_000), name, pair.public).apply {
                addExtension(Extension.subjectAlternativeName, false, GeneralNames(arrayOf(
                    GeneralName(GeneralName.dNSName, "localhost"), GeneralName(GeneralName.iPAddress, "127.0.0.1"))))
            }.build(JcaContentSignerBuilder("SHA256withRSA").build(pair.private)))
        private val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).run {
            init(KeyStore.getInstance("JKS").apply { load(null); setCertificateEntry("test", certificate) })
            trustManagers.filterIsInstance<X509TrustManager>().single()
        }
        val client = okhttp3.OkHttpClient.Builder().sslSocketFactory(
            SSLContext.getInstance("TLS").apply { init(emptyArray(), arrayOf(trust), null) }.socketFactory, trust).build()
        fun transport(limit: Int = 1024 * 1024) = JvmBitwardenHttpTransport(maxResponseBytes = limit, client = client)
        fun server(): MockWebServer {
            val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
                init(KeyStore.getInstance("JKS").apply { load(null); setKeyEntry("test", pair.private, password, arrayOf(certificate)) }, password)
            }
            val tls = SSLContext.getInstance("TLS").apply { init(keys.keyManagers, arrayOf(trust), null) }
            return MockWebServer().also { it.useHttps(tls.socketFactory, false); it.start(); servers += it }
        }
        override fun close() { client.dispatcher.executorService.shutdown(); client.connectionPool.evictAll(); servers.forEach { it.shutdown() }; password.fill('\u0000') }
    }
}
