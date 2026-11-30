package com.monicapass.kmp.recovery

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.monicapass.kmp.platform.*
import java.security.ProviderException
import java.util.UUID
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.async
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.*

@RunWith(AndroidJUnit4::class)
class AndroidBackupKeyFailureDeviceTest {
    /** Dedicated test APK/UID only. Do not replace an enrollment used by a normal install. */
    @Test fun realMissingAndroidKeyFailsTheWorkerAndKeepsItsOriginalEnvelope() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val ctx = inst.targetContext
        org.junit.Assume.assumeTrue(ctx.packageName == "com.monicapass.kmp.storecheck" &&
            InstrumentationRegistry.getArguments().getString("storeFixture") == "true")
        val keys = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "monica.scheduled.backup.config.v1"
        val prefs = ctx.getSharedPreferences("monica_scheduled_backup_v1", Context.MODE_PRIVATE)
        check(prefs.all.isEmpty() && !keys.containsAlias(alias))
        val store = AndroidScheduledBackupConfigStore(ctx)
        try {
            store.save(StoredScheduledBackup(true,"WEBDAV",endpoint="https://backup.invalid",username="fixture",password="fixture"))
            val original=prefs.all.toMap(); assertTrue(keys.containsAlias(alias))
            keys.deleteEntry(alias); assertEquals(BackupConfigRead.Unreadable,store.read())
            val manager=androidx.work.WorkManager.getInstance(ctx)
            val request=androidx.work.OneTimeWorkRequest.Builder(EncryptedBackupWorker::class.java).build()
            manager.enqueue(request).result.get(10,java.util.concurrent.TimeUnit.SECONDS)
            val deadline=android.os.SystemClock.elapsedRealtime()+30_000L
            var status=manager.getWorkInfoById(request.id).get()
            while (status != null && !status.state.isFinished && android.os.SystemClock.elapsedRealtime()<deadline) {
                Thread.sleep(100); status=manager.getWorkInfoById(request.id).get()
            }
            assertEquals(androidx.work.WorkInfo.State.FAILED,status?.state)
            assertEquals("unreadable",status?.outputData?.getString("config_error"))
            assertFalse(keys.containsAlias(alias)); assertEquals(original,prefs.all)
        } finally { store.clear(); if (keys.containsAlias(alias)) keys.deleteEntry(alias) }
    }

    @Test fun keyLossAndTemporaryProviderFailureKeepEncryptedSettingsAndNeverGenerateAReplacement() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "scheduled-backup-test-" + UUID.randomUUID()
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        var existing: SecretKey? = null
        var unavailable = false
        var creations = 0
        val store = AndroidScheduledBackupConfigStore(prefs, {
            if (unavailable) throw ProviderException("simulated provider unavailable")
            existing
        }, {
            creations++
            KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { existing=it }
        })
        val fixture = StoredScheduledBackup(true,"WEBDAV",endpoint="https://backup.example.invalid",username="fixture",password="fixture-pass")
        try {
            assertEquals(BackupConfigRead.Missing,store.read()); assertEquals(0,creations)
            store.save(fixture); val original=prefs.all.toMap(); val correct=existing
            assertEquals(fixture,(store.read() as BackupConfigRead.Ready).config)
            unavailable=true; assertEquals(BackupConfigRead.Unavailable,store.read())
            unavailable=false; existing=null; assertEquals(BackupConfigRead.Unreadable,store.read()); assertFails { store.save(fixture) }
            existing=KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            assertEquals(BackupConfigRead.Unreadable,store.read())
            assertEquals(1,creations); assertEquals(original,prefs.all)
            existing=correct; assertEquals(fixture,(store.read() as BackupConfigRead.Ready).config)
            val gate = java.util.concurrent.CountDownLatch(1)
            val reads = java.util.concurrent.atomic.AtomicInteger()
            val stuck = AndroidScheduledBackupConfigStore(prefs, {
                reads.incrementAndGet()
                check(gate.await(15,java.util.concurrent.TimeUnit.SECONDS))
                correct
            }, { error("read must never create a key") })
            try {
                kotlinx.coroutines.runBlocking {
                    val results = List(2) { async { stuck.readBounded() } }
                    results.forEach { assertEquals(BackupConfigRead.Unavailable,it.await()) }
                }
                assertEquals(1,reads.get()); assertEquals(original,prefs.all)
            } finally { gate.countDown() }
        } finally { context.deleteSharedPreferences(name) }
    }
}
