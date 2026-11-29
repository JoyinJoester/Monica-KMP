package com.monicapass.kmp.providers

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry

/** Transport envelope only. Native restore validates the DB, manifest and all
 * current/history/snapshot blob references before this becomes a working vault. */
object NativeMdbxPackage {
    const val MAX_BYTES = 512L * 1024 * 1024
    private const val MAX_FILES = 10_000
    fun pack(database: Path, destination: Path) {
        val root = database.parent
        val manifest = root.resolve(database.fileName.toString() + ".backup.json")
        val blobs = root.resolve(database.fileName.toString() + ".blobs")
        require(database.fileName.toString() == "vault.mdbx" && Files.isRegularFile(manifest, NOFOLLOW_LINKS))
        val files = mutableListOf(database, manifest)
        if (Files.exists(blobs, NOFOLLOW_LINKS)) Files.walk(blobs).use { stream ->
            stream.forEach { path ->
                require(!Files.isSymbolicLink(path))
                if (Files.isRegularFile(path, NOFOLLOW_LINKS)) { files.add(path); require(files.size <= MAX_FILES) }
            }
        }
        require(files.sumOf(Files::size) <= MAX_BYTES)
        ZipOutputStream(Files.newOutputStream(destination, CREATE_NEW)).use { zip ->
            for (file in files) {
                require(Files.isRegularFile(file, NOFOLLOW_LINKS))
                zip.putNextEntry(ZipEntry(root.relativize(file).toString().replace('\\', '/')))
                Files.newInputStream(file, NOFOLLOW_LINKS).use { it.copyTo(zip, 64 * 1024) }
                zip.closeEntry()
            }
        }
    }
    fun unpack(input: java.io.InputStream, destination: Path): Path {
        Files.createDirectory(destination)
        val names = mutableSetOf<String>(); var total = 0L
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                require(!entry.isDirectory && names.add(name) && names.size <= MAX_FILES)
                require(name == "vault.mdbx" || name == "vault.mdbx.backup.json" ||
                    name.startsWith("vault.mdbx.blobs/") && name.substringAfter('/').split('/').all { it.matches(Regex("[a-zA-Z0-9._-]+")) && it != "." && it != ".." })
                val file = destination.resolve(name).normalize(); require(file.startsWith(destination))
                Files.createDirectories(file.parent)
                Files.newOutputStream(file, CREATE_NEW).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = zip.read(buffer); if (n < 0) break
                        total += n; require(total <= MAX_BYTES)
                        output.write(buffer, 0, n)
                    }
                }
                zip.closeEntry()
            }
        }
        require("vault.mdbx" in names && "vault.mdbx.backup.json" in names)
        return destination.resolve("vault.mdbx")
    }
}
