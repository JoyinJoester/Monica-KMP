package com.monicapass.kmp.mdbx

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import kotlin.test.*

/** Only synthetic identity records; test encryption never handles real vault data. */
internal object JournalFixtureCipher : NativeMdbxJournalCipher {
    private val key = SecretKeySpec(ByteArray(32) { (it + 31).toByte() }, "AES")
    override suspend fun seal(scope: String, plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key); cipher.updateAAD(scope.toByteArray())
        return cipher.iv + cipher.doFinal(plaintext)
    }
    override suspend fun open(scope: String, ciphertext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, ciphertext.copyOfRange(0, 12)))
        cipher.updateAAD(scope.toByteArray()); return cipher.doFinal(ciphertext, 12, ciphertext.size - 12)
    }
}

class NativeMdbxJournalTest {
    @Test fun cachedReadsRequireIdenticalCiphertextAndAnActiveLease() = runBlocking<Unit> {
        val root = Files.createTempDirectory("mdbx-journal-cache-")
        val record = fixtureRecord()
        var opens = 0
        val cipher = object : NativeMdbxJournalCipher by JournalFixtureCipher {
            override suspend fun open(scope: String, ciphertext: ByteArray): ByteArray {
                opens++
                return JournalFixtureCipher.open(scope, ciphertext)
            }
        }
        val journal = NativeMdbxJournal(root, cipher)
        journal.exclusive {
            prepare(record)
            val first = records().single()
            assertFails { (first.subjects as MutableList).clear() }
            assertFails { (first.frontier as MutableMap).clear() }
            assertEquals(record, records().single())
            assertEquals(1, opens)
            transition(record, record.copy(status = NativeMdbxOperationStatus.NOT_APPLIED))
            assertEquals(NativeMdbxOperationStatus.NOT_APPLIED, records().single().status)
            assertEquals(2, opens)
        }
        journal.exclusive {
            records()
            assertEquals(3, opens)
            val path = root.resolve("${record.id}.record")
            val time = Files.getLastModifiedTime(path)
            val bytes = Files.readAllBytes(path)
            bytes[0] = (bytes[0].toInt() xor 1).toByte()
            Files.write(path, bytes)
            Files.setLastModifiedTime(path, time)
            assertFails { records() }
            assertEquals(4, opens)
        }
    }

    @Test fun longInstallationPathCanPublishAndReplaceJournalRecords() = runBlocking<Unit> {
        val parent = Files.createTempDirectory("mdbx-long-journal-")
        val root = parent.resolve("a".repeat(120)).resolve("b".repeat(120)).resolve("operations")
        val record = fixtureRecord()
        NativeMdbxJournal(root, JournalFixtureCipher).exclusive {
            prepare(record)
            transition(record, record.copy(status = NativeMdbxOperationStatus.EXECUTING))
        }
        NativeMdbxJournal(root, JournalFixtureCipher).exclusive {
            assertEquals(NativeMdbxOperationStatus.EXECUTING, records().single().status)
        }
    }

    @Test fun duplicateAndHardlinkAttemptDoNotReleaseOwnerProcessLock() = runBlocking {
        val root = Files.createTempDirectory("mdbx-journal-lock-")
        val journal = NativeMdbxJournal(root, JournalFixtureCipher)
        var expired: NativeMdbxJournal.Access? = null
        journal.exclusive {
            expired = this
            assertFails { NativeMdbxJournal(root, JournalFixtureCipher).exclusive { error("second owner") } }
            val alias = Files.createDirectory(root.resolve("alias"))
            Files.createLink(alias.resolve("journal.lock"), root.resolve("journal.lock"))
            assertFails { NativeMdbxJournal(alias, JournalFixtureCipher).exclusive { error("alias owner") } }
            assertEquals("BUSY", probe("attempt", root).second.trim())
        }
        assertFails { expired!!.records() }
        assertEquals("ACQUIRED", probe("attempt", root).second.trim())
    }

    @Test fun processDeathRetainsEachDurableStateAndAcknowledgedCleanupResumes() = runBlocking {
        for (state in NativeMdbxOperationStatus.entries) {
            val root = Files.createTempDirectory("mdbx-journal-${state.name.lowercase()}-")
            val (exit, _) = probe("halt-${state.name}", root)
            assertEquals(23, exit)
            val journal = NativeMdbxJournal(root, JournalFixtureCipher)
            journal.exclusive {
                val record = records().single()
                assertEquals(state, record.status)
                assertFails { acknowledge(record.id, "b".repeat(64), record.commitId) }
                if (state == NativeMdbxOperationStatus.ACKED) {
                    // Models a death before removal of this operation's own temp marker.
                    Files.write(root.resolve("${record.id}.next"), byteArrayOf(1))
                    cleanupAcknowledged(record.id)
                    assertTrue(records().isEmpty())
                    assertFalse(Files.exists(root.resolve("${record.id}.next")))
                } else if (state in NativeMdbxJournal.unresolved) {
                    assertFails { prepare(fixtureRecord()) }
                }
            }
        }
    }

    @Test fun corruptRecordBlocksOnlyItsSourceAndLeaseCannotEscapeCoroutine() = runBlocking {
        val root = Files.createTempDirectory("mdbx-journal-corrupt-")
        val journal = NativeMdbxJournal(root, JournalFixtureCipher)
        val record = fixtureRecord()
        journal.exclusive {
            prepare(record)
            assertEquals(record, records().single())
            val access = this
            val detached = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try { assertTrue(detached.async { runCatching { access.records() }.isFailure }.await()) }
            finally { detached.cancel() }
        }
        val recordFile = root.resolve("${record.id}.record")
        Files.write(recordFile, byteArrayOf(1, 2))
        journal.exclusive { assertFails { records() }; assertFails { prepare(fixtureRecord()) } }
        assertContentEquals(byteArrayOf(1, 2), Files.readAllBytes(recordFile))
        NativeMdbxJournal(Files.createTempDirectory("mdbx-journal-unaffected-"), JournalFixtureCipher).exclusive {
            prepare(fixtureRecord()); assertEquals(1, records().size)
        }
    }

    private fun probe(mode: String, root: Path): Pair<Int, String> {
        val java = File(System.getProperty("java.home"), "bin/${if (System.getProperty("os.name").startsWith("Windows")) "java.exe" else "java"}")
        val types = listOf(JournalProcessProbe::class.java, NativeMdbxJournal::class.java, Unit::class.java,
            CoroutineScope::class.java, Json::class.java, kotlinx.serialization.Serializable::class.java,
            com.sun.jna.Native::class.java, com.sun.jna.platform.win32.Kernel32::class.java)
        val cp = types.map { File(it.protectionDomain.codeSource.location.toURI()).absolutePath }.distinct().joinToString(File.pathSeparator)
        val process = ProcessBuilder(java.path, "--enable-native-access=ALL-UNNAMED", "-cp", cp, JournalProcessProbe::class.java.name, mode, root.toString()).redirectErrorStream(true).start()
        try {
            check(process.waitFor(20, TimeUnit.SECONDS))
            return process.exitValue() to process.inputStream.bufferedReader().readText()
        } finally { if (process.isAlive) process.destroyForcibly() }
    }
}

internal fun fixtureRecord(): NativeMdbxOperationRecord {
    val branch = UUID.randomUUID().toString()
    return NativeMdbxOperationRecord(UUID.randomUUID().toString(), UUID.randomUUID().toString(), "synthetic-source",
        branch, mapOf(branch to UUID.randomUUID().toString()), "a".repeat(64), "write", listOf(UUID.randomUUID().toString()),
        "synthetic-recovery-location", "synthetic-process")
}

object JournalProcessProbe {
    @JvmStatic fun main(args: Array<String>) = runBlocking {
        val journal = NativeMdbxJournal(Path.of(args[1]), JournalFixtureCipher)
        if (args[0] == "attempt") {
            val acquired = runCatching { journal.exclusive { } }.isSuccess
            println(if (acquired) "ACQUIRED" else "BUSY")
        } else journal.exclusive {
            val desired = NativeMdbxOperationStatus.valueOf(args[0].removePrefix("halt-"))
            var current = fixtureRecord(); prepare(current)
            suspend fun next(status: NativeMdbxOperationStatus, commit: String? = null) {
                val updated = current.copy(status = status, commitId = commit)
                transition(current, updated); current = updated
            }
            when (desired) {
                NativeMdbxOperationStatus.PREPARED -> Unit
                NativeMdbxOperationStatus.NOT_APPLIED -> next(desired)
                else -> {
                    next(NativeMdbxOperationStatus.EXECUTING)
                    if (desired == NativeMdbxOperationStatus.UNKNOWN) next(desired)
                    if (desired in setOf(NativeMdbxOperationStatus.COMMITTED, NativeMdbxOperationStatus.ACKED)) {
                        next(NativeMdbxOperationStatus.COMMITTED, UUID.randomUUID().toString())
                        if (desired == NativeMdbxOperationStatus.ACKED) next(desired, current.commitId)
                    }
                }
            }
            Runtime.getRuntime().halt(23)
        }
    }
}
