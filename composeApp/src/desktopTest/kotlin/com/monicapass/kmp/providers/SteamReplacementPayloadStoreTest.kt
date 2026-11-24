package com.monicapass.kmp.providers

import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.util.UUID
import kotlin.test.*

class SteamReplacementPayloadStoreTest {
    @Test fun retainedSteamCopiesHaveIndependentBoundedBudgetWhileGenericBudgetStaysFour() = runBlocking {
        val root = Files.createTempDirectory("monica-steam-payload-budget-").toFile()
        try {
            val store = JvmBackupPayloadStore(root)
            val legacy = List(4) { UUID.randomUUID().toString() }
            legacy.forEachIndexed { i, id -> store.create(id, byteArrayOf(i.toByte())) }
            assertFailsWith<IllegalArgumentException> { store.create(UUID.randomUUID().toString(), byteArrayOf(4)) }
            val steam = store.steamReplacement
            assertSame(steam, steam.steamReplacement)
            val retained = List(64) { UUID.randomUUID().toString() }
            retained.forEachIndexed { i, id -> steam.create(id, byteArrayOf(i.toByte(), 42)) }
            assertFailsWith<IllegalArgumentException> { steam.create(UUID.randomUUID().toString(), byteArrayOf(65)) }
            retained.forEachIndexed { i, id -> assertContentEquals(byteArrayOf(i.toByte(), 42), steam.read(id)) }
            legacy.forEachIndexed { i, id -> assertContentEquals(byteArrayOf(i.toByte()), store.read(id)) }
            assertEquals(4, root.listFiles()!!.count { it.isFile })
            assertEquals(64, java.io.File(root, "steam-replacements").listFiles()!!.size)
        } finally { check(root.canonicalFile.parentFile == java.io.File(System.getProperty("java.io.tmpdir")).canonicalFile); check(root.deleteRecursively()) }
    }

    @Test fun legacyRecoveryIsReadInPlaceWithoutShadowingMovingOrDeletingItsBytes() = runBlocking {
        val root = Files.createTempDirectory("monica-steam-payload-legacy-").toFile()
        try {
            val store = JvmBackupPayloadStore(root); val id = UUID.randomUUID().toString()
            val bytes = ByteArray(97) { it.toByte() }; store.create(id, bytes)
            assertContentEquals(bytes, store.steamReplacement.read(id))
            assertFailsWith<IllegalStateException> { store.steamReplacement.create(id, byteArrayOf(9)) }
            store.steamReplacement.remove(id)
            assertContentEquals(bytes, store.read(id)); assertContentEquals(bytes, store.steamReplacement.read(id))
            assertEquals(1, root.listFiles()!!.count { it.isFile })
            assertEquals(0, java.io.File(root, "steam-replacements").listFiles()!!.size)
        } finally { check(root.canonicalFile.parentFile == java.io.File(System.getProperty("java.io.tmpdir")).canonicalFile); check(root.deleteRecursively()) }
    }
}
