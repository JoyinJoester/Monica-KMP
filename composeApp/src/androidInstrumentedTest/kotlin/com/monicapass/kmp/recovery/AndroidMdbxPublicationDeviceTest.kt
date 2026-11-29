package com.monicapass.kmp.mdbx

import android.os.FileObserver
import android.os.Process
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.Test
import org.junit.runner.RunWith
import uniffi.mdbx_ffi.*
import kotlin.test.*

/** Exercises the installed native publisher after its initial absent checks. */
@RunWith(AndroidJUnit4::class)
class AndroidMdbxPublicationDeviceTest {
    @Test fun nativePublicationRefusesTargetsCreatedAfterPreflight() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val args = InstrumentationRegistry.getArguments()
        require(context.packageName == "com.monicapass.kmp.recoverytest")
        require(args.getString("recoveryFixture") == "true")
        require(args.getString("fixtureUserId") == (Process.myUid() / 100_000).toString())
        MdbxNativeRuntime.initialize(context)
        MdbxNativeRuntime.ensureLoaded()
        val root = MdbxNativeRuntime.privateFilesDirectory(context)
            .resolve("native-acceptance-20261129/publication-${UUID.randomUUID()}")
        Files.createDirectories(root)
        val password = "Synthetic-MDBX-20261129!"
        val project = UUID.randomUUID().toString()
        val entry = UUID.randomUUID().toString()
        val attachment = UUID.randomUUID().toString()
        val content = ByteArray(2 * 1024 * 1024) { (it % 241).toByte() }
        val source = root.resolve("source.mdbx")
        try {
            createVault(source.toString(), password, "synthetic-publication").use { vault ->
                vault.executeWriteOperation(UUID.randomUUID().toString(), "fixture", listOf(
                    MdbxWriteCommand.CreateProject(project, "Synthetic"),
                    MdbxWriteCommand.CreateEntry(entry, project, "login", "Retained", "{}"),
                ))
                vault.createAttachmentWithExternalContent(UUID.randomUUID().toString(),
                    MdbxAttachmentCreateRequest(attachment, project, entry, "synthetic.bin", null),
                    content, defaultAttachmentContentLimits())
                for (suffix in listOf("", ".backup.json")) {
                    val directory = root.resolve(if (suffix.isEmpty()) "database-conflict" else "manifest-conflict")
                    Files.createDirectory(directory)
                    val destination = directory.resolve("backup.mdbx")
                    val sentinel = directory.resolve("backup.mdbx$suffix")
                    val bytes = "existing-$suffix-preserved".toByteArray()
                    val injected = AtomicBoolean(false)
                    val failure = AtomicReference<Throwable?>(null)
                    // Native creates its private tempdir only AFTER checking all
                    // destinations absent, before copying/verifying the ciphertext.
                    val observer = object : FileObserver(directory.toString(), FileObserver.CREATE) {
                        override fun onEvent(event: Int, path: String?) {
                            if (event and FileObserver.CREATE == 0 || path?.startsWith(".tmp") != true) return
                            if (!File(directory.toFile(), path).isDirectory) return
                            try {
                                Files.write(sentinel, bytes, CREATE_NEW)
                                injected.set(true)
                            } catch (error: Throwable) { failure.set(error) }
                        }
                    }
                    observer.startWatching()
                    try {
                        assertFails { vault.createBackup(destination.toString()) }
                        assertNull(failure.get(), "Conflict injection must succeed")
                        assertTrue(injected.get(), "Must reach native staging after absent preflight")
                        assertContentEquals(bytes, Files.readAllBytes(sentinel))
                        if (suffix.isNotEmpty()) assertFalse(Files.exists(destination))
                        else assertFalse(Files.exists(directory.resolve("backup.mdbx.backup.json")))
                        assertFalse(Files.exists(directory.resolve("backup.mdbx.blobs")))
                        assertEquals("Retained", vault.getObjectSummary(entry)?.title)
                        assertContentEquals(content, vault.readAttachmentContent(attachment, content.size.toULong()))
                    } finally { observer.stopWatching() }
                }
            }
            openVault(source.toString(), password, "synthetic-cold-reader").use { vault ->
                assertEquals("Retained", vault.getObjectSummary(entry)?.title)
                assertContentEquals(content, vault.readAttachmentContent(attachment, content.size.toULong()))
            }
            instrumentation.sendStatus(0, android.os.Bundle().apply {
                putString("stream", "NATIVE_PUBLICATION_CONFLICT afterPreflight=true databaseAndManifest=true sourceColdRead=true\n")
            })
        } finally { content.fill(0) }
    }
}
