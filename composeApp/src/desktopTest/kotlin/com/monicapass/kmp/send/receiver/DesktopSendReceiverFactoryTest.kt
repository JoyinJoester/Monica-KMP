package com.monicapass.kmp.send.receiver

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test
import com.monicapass.kmp.send.receiver.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class DesktopSendReceiverFactoryTest {
    @Test fun nativeSaveAdapterPublishesOnlyAuthenticatedFileAndRespectsPickerRevocation() = runBlocking {
        for (scenario in listOf("success", "damaged", "revoked", "cancelled", "existing")) {
            val root = Files.createTempDirectory("monica-send-desktop-").toFile()
            try {
                val output = File(root, "received.bin")
                if (scenario == "existing") output.writeText("original")
                val staging = File(root, "staging")
                val original = "synthetic file bytes \u0000 preserved".toByteArray()
                val fake = Fake().apply {
                    fileBytes = frame(original).also { if (scenario == "damaged") it[20] = (it[20].toInt() xor 1).toByte() }
                    response = fileResponse(fileBytes!!.size)
                }
                var current = true
                var chooserCalls = 0
                val owner = javax.swing.JPanel()
                val gateway = com.monicapass.kmp.exchange.DesktopExchangeFileGateway(owner) {
                    object : javax.swing.JFileChooser() {
                        override fun showSaveDialog(parent: java.awt.Component?): Int {
                            assertSame(owner, parent); chooserCalls++
                            selectedFile = output
                            if (scenario == "revoked") current = false
                            return if (scenario == "cancelled") CANCEL_OPTION else APPROVE_OPTION
                        }
                    }
                }
                val factory = DesktopSendReceiverFactory(gateway, staging) { fake }
                val link = "https://send.bitwarden.com/#$ID/$KEY"
                val review = factory.inspect(link)
                assertEquals(0, fake.accessCount)
                val handle = factory.create(link, review.api, review.identity, true) { check(current) }
                try {
                    handle.open(); assertTrue(handle.state.value is BitwardenSendReceiverState.FileReady)
                    val saved = runCatching { handle.saveFile() }.getOrDefault(false)
                    assertEquals(scenario == "success", saved)
                    if (scenario == "success") assertArrayEquals(original, output.readBytes())
                    else if (scenario == "existing") assertEquals("original", output.readText())
                    else assertFalse(output.exists())
                    assertEquals(1, chooserCalls)
                    assertEquals(1, fake.accessCount)
                    assertEquals(if (scenario in listOf("success", "damaged")) 1 else 0, fake.fileCount)
                    assertTrue(staging.listFiles().orEmpty().isEmpty())
                    assertTrue(root.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
                } finally { handle.close() }
                assertTrue(fake.closed)
                assertSame(BitwardenSendReceiverState.Closed, handle.state.value)
            } finally { root.deleteRecursively() }
        }
    }
    private open class Fake : BitwardenSendReceiverTransport {
        val tokens = ArrayDeque<BitwardenSendReceiverTokenReply>()
        val credentials = mutableListOf<Map<String, String>>()
        var accessCount = 0
        var fileCount = 0
        var closed = false
        var accessFailure: Exception? = null
        var fileBytes: ByteArray? = null
        var response = BitwardenSendReceiverAccess(ID, 0, encrypted("title".toByteArray()), encrypted("received text".toByteArray()),
            true, null, null, null, null, null)
        override suspend fun token(target: BitwardenSendReceiverTarget, accessId: String, credential: BitwardenSendReceiverCredential): BitwardenSendReceiverTokenReply {
            assertEquals(ID, accessId)
            credentials += credential.fields.toMap()
            return if (tokens.isEmpty()) granted() else tokens.removeFirst()
        }
        override suspend fun access(target: BitwardenSendReceiverTarget, token: String): BitwardenSendReceiverAccess {
            accessCount++; accessFailure?.let { throw it }; return response
        }
        override suspend fun authorizeFile(target: BitwardenSendReceiverTarget, token: String, fileId: String): BitwardenSendReceiverDownload {
            fileCount++; return BitwardenSendReceiverDownload(fileId, "https://storage.example/file?capability=synthetic".toHttpUrl())
        }
        override suspend fun download(target: BitwardenSendReceiverDownload, expectedBytes: Long?, sink: OutputStream,
                                      requireCurrent: () -> Unit, progress: (Long, Long?) -> Unit) {
            requireCurrent(); sink.write(fileBytes!!); requireCurrent(); progress(fileBytes!!.size.toLong(), expectedBytes)
        }
        override fun close() { closed = true }
    }

    companion object {
        const val ID = "AAAAAAAAAAAAAAAAAAAAAA"
        const val KEY = "Pgui0FK85cNhBGWHAlBHBw"
        // Independent HKDF known vector: raw URL key -> salt bitwarden-send, info send.
        private val derived = Base64.getDecoder().decode("gJXa6PSjhQutc1fmNfQPA+eHRH7M/ngkEwgBf0tXMJYCK/en4/7RmwVhzvWUfIFcauXrTvEWvZwwG+JPK2I0gA==")
        private val fixtureIv = ByteArray(16) { it.toByte() }
        private fun granted() = BitwardenSendReceiverTokenReply.Granted("synthetic-send-token", 120)
        private fun fileResponse(size: Int) = BitwardenSendReceiverAccess(ID, 1, encrypted("file title".toByteArray()), null,
            false, "file-id", encrypted("received.txt".toByteArray()), size.toLong(), null, null)
        private fun failure(block: () -> Unit): BitwardenSendReceiverFailure? =
            (runCatching(block).exceptionOrNull() as? BitwardenSendReceiverException)?.code
        private fun frame(bytes: ByteArray, padding: Boolean = true): ByteArray {
            val cipher = Cipher.getInstance(if (padding) "AES/CBC/PKCS5Padding" else "AES/CBC/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, SecretKeySpec(derived.copyOfRange(0, 32), "AES"), IvParameterSpec(fixtureIv))
            }.doFinal(bytes)
            val mac = Mac.getInstance("HmacSHA256").run {
                init(SecretKeySpec(derived.copyOfRange(32, 64), "HmacSHA256")); update(fixtureIv); doFinal(cipher)
            }
            return byteArrayOf(2) + fixtureIv + mac + cipher
        }
        private fun encrypted(bytes: ByteArray): String {
            val frame = frame(bytes)
            val b64 = Base64.getEncoder()
            return "2.${b64.encodeToString(frame.copyOfRange(1, 17))}|${b64.encodeToString(frame.copyOfRange(49, frame.size))}|${b64.encodeToString(frame.copyOfRange(17, 49))}"
        }
    }
}
