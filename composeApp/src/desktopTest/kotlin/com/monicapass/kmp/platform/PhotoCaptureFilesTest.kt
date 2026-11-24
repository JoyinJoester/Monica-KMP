package com.monicapass.kmp.platform

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhotoCaptureFilesTest {
    @Test fun orphanCleanupKeepsAnotherLiveCaptureAndUnrecognizedFiles() {
        val root = Files.createTempDirectory("monica-photo-capture-").toFile()
        try {
            val activeStore = PhotoCaptureFiles(root)
            val active = activeStore.create().apply { writeText("active synthetic") }
            val unknown = File(active.parentFile, "unrelated.jpg").apply { writeText("keep") }
            val orphan = File(active.parentFile, "capture-00000000-0000-0000-0000-000000000001.jpg").apply { writeText("orphan synthetic") }
            val restoredStore = PhotoCaptureFiles(root)
            restoredStore.removeOrphans()
            assertTrue(active.isFile)
            assertTrue(unknown.isFile)
            assertFalse(orphan.exists())
            activeStore.release(active)
            assertFalse(active.exists())
        } finally { root.deleteRecursively() }
    }

    @Test fun restoredNamesCannotEscapeCaptureDirectoryOrRemoveUnknownFiles() {
        val root = Files.createTempDirectory("monica-photo-restore-").toFile()
        try {
            val store = PhotoCaptureFiles(root)
            val sibling = File(root, "capture-00000000-0000-0000-0000-000000000002.jpg").apply { writeText("keep") }
            assertNull(store.restored("../${sibling.name}"))
            assertNull(store.restored(sibling.absolutePath))
            assertNull(store.restored("capture-not-a-uuid.jpg"))
            store.discardOrphan(sibling)
            assertTrue(sibling.exists())
        } finally { root.deleteRecursively() }
    }
}
