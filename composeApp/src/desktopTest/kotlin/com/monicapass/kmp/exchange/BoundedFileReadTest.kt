package com.monicapass.kmp.exchange

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BoundedFileReadTest {
    @Test
    fun emptyAndExactLimitFilesAreAccepted() = runTest {
        assertContentEquals(byteArrayOf(), ByteArrayInputStream(byteArrayOf()).readExchangeBytes(8))
        val bytes = ByteArray(8) { it.toByte() }
        assertContentEquals(bytes, ByteArrayInputStream(bytes).readExchangeBytes(8))
    }

    @Test
    fun oversizedUnknownLengthStreamConsumesOnlyOneProbeByte() = runTest {
        var consumed = 0
        val stream = object : InputStream() {
            override fun read(): Int { consumed++; return 42 }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                consumed += length
                buffer.fill(42, offset, offset + length)
                return length
            }
            override fun available(): Int = 0
        }
        val failure = assertFailsWith<ExchangeFileTooLargeException> { stream.readExchangeBytes(16) }
        assertEquals(16, failure.maxBytes)
        assertEquals(17, consumed)
    }

    @Test
    fun zeroLengthBulkReadsCannotCauseAnInfiniteLoop() = runTest {
        val source = ByteArrayInputStream(byteArrayOf(1, 2, 3))
        val stream = object : InputStream() {
            override fun read(): Int = source.read()
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int = 0
        }
        assertContentEquals(byteArrayOf(1, 2, 3), stream.readExchangeBytes(3))
    }

    @Test
    fun cancellationDuringAReadStopsBeforeTheNextChunk() = runTest {
        val readJob = Job()
        var reads = 0
        val stream = object : InputStream() {
            override fun read(): Int = error("Bulk read expected")
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                reads++
                readJob.cancel()
                buffer[offset] = 1
                return 1
            }
        }
        assertFailsWith<CancellationException> {
            withContext(readJob) { stream.readExchangeBytes(32) }
        }
        assertEquals(1, reads)
    }

    @Test
    fun rejectedDiskInputIsNeverModified() = runTest {
        val path = Files.createTempFile("monica-bounded-read", ".json")
        val original = ByteArray(33) { it.toByte() }
        try {
            Files.write(path, original)
            assertFailsWith<ExchangeFileTooLargeException> { path.toFile().readExchangeBytes(32) }
            assertContentEquals(original, Files.readAllBytes(path))
        } finally {
            Files.deleteIfExists(path)
        }
    }

    @Test
    fun selectedExtensionAndExplicitLimitCannotWidenTheRequestedFormat() {
        val json = listOf(ExchangeFileType("JSON", listOf("json")))
        assertEquals(ExchangeReadLimits.JSON, ExchangeReadLimits.forSelection(json, "renamed.mkv"))
        assertEquals(8, ExchangeReadLimits.forSelection(json, "data.json", requestedLimit = 8))
        assertEquals(ExchangeReadLimits.JSON, ExchangeReadLimits.forSelection(json, "data.json", requestedLimit = ExchangeReadLimits.BACKUP))
        val migration = listOf(ExchangeFileType("Migration", listOf("monica", "csv", "zip")))
        assertEquals(ExchangeReadLimits.MIGRATION_CSV, ExchangeReadLimits.forSelection(migration, "legacy.csv"))
        assertTrue(ExchangeReadLimits.forShare("application/octet-stream", "backup.mkv") <= ExchangeReadLimits.JSON)
    }
}
