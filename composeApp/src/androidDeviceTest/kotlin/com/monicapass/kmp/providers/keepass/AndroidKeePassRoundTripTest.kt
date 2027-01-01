package com.monicapass.kmp.providers.keepass

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.monicapass.kmp.exchange.KdbxCredentials
import com.monicapass.kmp.mdbx.MdbxNativeRuntime
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidKeePassRoundTripTest {
    @Test fun nativeWriterReopensProtectedFieldsAndMultiBlockAttachment() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = Files.createTempDirectory(MdbxNativeRuntime.privateFilesDirectory(context), "kdbx-fixture-")
        val source = JvmLocalKeePassSource(directory.resolve("synthetic.kdbx").toString())
        val session = JvmNativeKeePassSession(source)
        val credentials = KdbxCredentials("Synthetic-KDBX-test")
        try {
            val initial = session.create("Test", credentials)
            val fields = listOf(NativeKeePassField("Title", "Fixture", false),
                NativeKeePassField("Password", "synthetic-value", true))
            val bytes = kotlin.random.Random(42).nextBytes(1024 * 1024 + 47)
            session.createEntryWithAttachment(initial.rootGroupId, NativeKeePassEntryPatch(fields),
                "sample.bin", bytes, initial.revision)
            session.lock()
            val reopened = session.open(credentials)
            assertTrue(reopened.writable)
            val id = reopened.entries.single().id
            val password = session.entry(id).fields.single { it.name == "Password" }
            assertTrue(password.protected)
            assertEquals("synthetic-value", password.value)
            assertContentEquals(bytes, session.readAttachment(id, "sample.bin"))
        } finally {
            session.lock()
            Files.walk(directory).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
        }
    }
}
