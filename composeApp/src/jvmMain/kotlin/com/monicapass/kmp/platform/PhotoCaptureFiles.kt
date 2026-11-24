package com.monicapass.kmp.platform

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.UUID

/** Only this feature's UUID-named regular files are eligible for orphan cleanup. */
internal class PhotoCaptureFiles(cacheDirectory: File) {
    private val directory = File(cacheDirectory, "photo-captures").absoluteFile

    fun create(): File = synchronized(leases) {
        check(!Files.isSymbolicLink(directory.toPath()))
        check(directory.isDirectory || directory.mkdirs())
        val file = File(directory, "capture-${UUID.randomUUID()}.jpg")
        check(file.createNewFile())
        leases += file.absolutePath
        file
    }

    fun restored(name: String?): File? = name?.takeIf { NAME.matches(it) }?.let { File(directory, it) }

    fun release(file: File) = synchronized(leases) {
        if (file.parentFile?.absolutePath != directory.absolutePath || !NAME.matches(file.name)) return@synchronized
        try {
            if (owned(file)) Files.deleteIfExists(file.toPath())
        } finally { leases -= file.absolutePath }
    }

    fun discardOrphan(file: File) = synchronized(leases) {
        if (owned(file) && file.absolutePath !in leases) Files.deleteIfExists(file.toPath())
    }

    fun removeOrphans() = synchronized(leases) {
        if (!Files.isSymbolicLink(directory.toPath())) directory.listFiles()?.forEach { file ->
            runCatching { discardOrphan(file) }
        }
    }

    private fun owned(file: File): Boolean = file.parentFile?.absolutePath == directory.absolutePath &&
        NAME.matches(file.name) && !Files.isSymbolicLink(directory.toPath()) &&
        Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)

    private companion object {
        val NAME = Regex("capture-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.jpg")
        val leases = mutableSetOf<String>()
    }
}
