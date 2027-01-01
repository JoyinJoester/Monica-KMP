package com.monicapass.kmp.providers.keepass

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.*
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.UUID

/** Local encrypted files only. Backups stay alongside the database in .monica-recovery.
 * The final replace is atomic or refused, with snapshot/content/identity checks before and after.
 * A stable adjacent lock coordinates cooperating writers without locking Windows' replace target.
 * External rename races report uncertainty where observable.
 */
class JvmLocalKeePassSource(path: String, writable: Boolean = true,
    private val extensions: List<(KeePassEvent) -> Unit> = emptyList(),
) : KeePassSource, KeePassAutomation {
    @Volatile override var backup: KeePassBackup? = null

    override suspend fun trigger(event: KeePassEvent, revision: String, guard: () -> Unit) = withContext(Dispatchers.IO) {
        guard()
        for (extension in extensions) {
            ensureActive()
            guard()
            extension(event)
        }
        val config = backup ?: if (event == KeePassEvent.MANUAL) failure(KeePassFailureCode.INVALID_OPERATION) else return@withContext
        if (event == KeePassEvent.OPENED && !config.onOpen || event == KeePassEvent.BEFORE_WRITE && !config.beforeWrite) return@withContext
        val directory = java.nio.file.Paths.get(config.directory).normalize()
        if (!directory.isAbsolute) failure(KeePassFailureCode.INVALID_OPERATION)
        val expected = revision.substringAfterLast(':')
        try {
            checkPath(directory)
            val folderKey = attributes(directory).fileKey()
            validate(revision)
            val temporary = Files.createTempFile(directory, ".monica-", ".tmp")
            try {
                FileChannel.open(temporary, WRITE, NOFOLLOW_LINKS).use { output ->
                    if (streamHash(target, output) != expected) failure(KeePassFailureCode.CONFLICT)
                    output.force(true)
                }
                if (streamHash(temporary) != expected) failure(KeePassFailureCode.RECOVERY_FAILED)
                checkPath(directory)
                if (attributes(directory).fileKey() != folderKey) failure(KeePassFailureCode.RECOVERY_FAILED)
                val name = "Monica-" + System.currentTimeMillis() + "-" + UUID.randomUUID() + ".kdbx"
                ensureActive()
                guard()
                Files.move(temporary, directory.resolve(name))
            } finally { Files.deleteIfExists(temporary) }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: KeePassProviderException) {
            if (failure.code == KeePassFailureCode.CONFLICT) throw failure
            throw KeePassProviderException(KeePassFailureCode.RECOVERY_FAILED)
        } catch (_: Exception) {
            failure(KeePassFailureCode.RECOVERY_FAILED)
        }
        Unit
    }

    private val allowWrites = writable
    private val target = java.nio.file.Paths.get(path).toAbsolutePath().normalize()
    private val parent = target.parent ?: failure(KeePassFailureCode.INVALID_OPERATION)
    private val writerLock = parent.resolve(".monica-kdbx-${hash(target.fileName.toString().toByteArray()).take(24)}.lock")
    override val writable: Boolean get() = allowWrites && (!Files.exists(target, NOFOLLOW_LINKS) || Files.isWritable(target))

    override suspend fun read(): KeePassSourceSnapshot = withContext(Dispatchers.IO) {
        ensureActive()
        translateIO {
            checkPath(target)
            val before = attributes(target)
            if (before.size() > MAX_NATIVE_BYTES) failure(KeePassFailureCode.RESOURCE_LIMIT)
            val bytes = ByteArray(before.size().toInt())
            Files.newInputStream(target, NOFOLLOW_LINKS).use { input ->
                var offset = 0
                while (offset < bytes.size) {
                    val count = input.read(bytes, offset, bytes.size - offset)
                    if (count <= 0) failure(KeePassFailureCode.CONFLICT)
                    offset += count
                }
                if (input.read() != -1) failure(KeePassFailureCode.CONFLICT)
            }
            val after = attributes(target)
            if (before.fileKey() != after.fileKey() || before.size() != after.size() || before.lastModifiedTime() != after.lastModifiedTime()) failure(KeePassFailureCode.CONFLICT)
            KeePassSourceSnapshot(bytes, revision(after, bytes))
        }
    }
    override suspend fun write(expectedRevision: String, previousBytes: ByteArray, newBytes: ByteArray, ensureActive: () -> Unit): String {
        if (!writable) failure(KeePassFailureCode.READ_ONLY)
        if (hash(previousBytes) != expectedRevision.substringAfterLast(':')) failure(KeePassFailureCode.CONFLICT)
        return writeRevision(expectedRevision, newBytes, ensureActive)
    }

    internal suspend fun writeRevision(expectedRevision: String, newBytes: ByteArray, ensureActive: () -> Unit): String = withContext(Dispatchers.IO) {
        if (!writable) failure(KeePassFailureCode.READ_ONLY)
        requireSize(newBytes)
        var replaced = false
        var temp: Path? = null
        try {
            checkPath(target)
            if (!Files.isWritable(target)) failure(KeePassFailureCode.READ_ONLY)
            val parentKey = attributes(parent).fileKey()
            FileChannel.open(writerLock, CREATE, READ, WRITE, NOFOLLOW_LINKS).use { coordination ->
                coordination.lock().use {
                    checkPath(writerLock)
                    val originalAttributes = verifyOriginal(expectedRevision, parentKey)
                    createRecovery(expectedRevision.substringAfterLast(':'))
                    if (backup?.beforeWrite == true || extensions.isNotEmpty()) {
                        trigger(KeePassEvent.BEFORE_WRITE, expectedRevision, ensureActive)
                    }
                    temp = Files.createTempFile(parent, ".monica-kdbx-", ".tmp")
                    writeForced(temp!!, newBytes)
                    ensureActive()
                    checkPath(target)
                    verifyOriginal(expectedRevision, parentKey)
                    ensureActive()
                    // All original read handles are closed before Windows' atomic replace.
                    // Recheck the exact inode and revision after the cancellation/session callback.
                    val finalAttributes = verifyOriginal(expectedRevision, parentKey)
                    if (finalAttributes.fileKey() != originalAttributes.fileKey()) failure(KeePassFailureCode.CONFLICT)
                    currentCoroutineContext().ensureActive()
                    ensureActive()
                    checkPath(target)
                    val immediate = attributes(target)
                    if (immediate.fileKey() != finalAttributes.fileKey() || immediate.size() != finalAttributes.size() || immediate.lastModifiedTime() != finalAttributes.lastModifiedTime()) failure(KeePassFailureCode.CONFLICT)
                    Files.move(temp!!, target, ATOMIC_MOVE, REPLACE_EXISTING)
                    replaced = true
                    temp = null
                    checkPath(target)
                    if (attributes(parent).fileKey() != parentKey || !matches(target, newBytes)) failure(KeePassFailureCode.WRITE_UNCERTAIN)
                    revision(attributes(target), newBytes)
                }
            }
        } catch (e: KeePassProviderException) { if (replaced) failure(KeePassFailureCode.WRITE_UNCERTAIN); throw e }
        catch (e: kotlinx.coroutines.CancellationException) { if (replaced) failure(KeePassFailureCode.WRITE_UNCERTAIN); throw e }
        catch (_: java.nio.channels.OverlappingFileLockException) { failure(KeePassFailureCode.CONFLICT) }
        catch (_: Exception) { failure(if (replaced) KeePassFailureCode.WRITE_UNCERTAIN else KeePassFailureCode.IO_ERROR) }
        finally { temp?.let { runCatching { Files.deleteIfExists(it) } } }
    }
    override suspend fun create(newBytes: ByteArray, ensureActive: () -> Unit): String = withContext(Dispatchers.IO) {
        if (!writable) failure(KeePassFailureCode.READ_ONLY)
        requireSize(newBytes)
        var created = false
        try {
            checkPath(parent)
            if (Files.exists(target, NOFOLLOW_LINKS)) failure(KeePassFailureCode.CONFLICT)
            ensureActive()
            FileChannel.open(target, CREATE_NEW, WRITE, NOFOLLOW_LINKS).use { channel ->
                created = true
                var buffer = ByteBuffer.wrap(newBytes)
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
            if (!matches(target, newBytes)) failure(KeePassFailureCode.WRITE_UNCERTAIN)
            revision(attributes(target), newBytes)
        } catch (e: KeePassProviderException) { throw e }
        catch (_: java.nio.file.FileAlreadyExistsException) { failure(KeePassFailureCode.CONFLICT) }
        catch (e: kotlinx.coroutines.CancellationException) { if (created) failure(KeePassFailureCode.WRITE_UNCERTAIN); throw e }
        catch (_: Exception) { failure(if (created) KeePassFailureCode.WRITE_UNCERTAIN else KeePassFailureCode.IO_ERROR) }
    }
    private fun createRecovery(expectedHash: String) {
        val directory = parent.resolve(".monica-recovery")
        try {
            if (!Files.exists(directory, NOFOLLOW_LINKS)) Files.createDirectory(directory)
            checkPath(directory)
            val backup = directory.resolve("${UUID.randomUUID()}.kdbx")
            FileChannel.open(backup, CREATE_NEW, WRITE, NOFOLLOW_LINKS).use { channel ->
                if (streamHash(target, channel) != expectedHash) failure(KeePassFailureCode.RECOVERY_FAILED)
                channel.force(true)
            }
            if (streamHash(backup) != expectedHash) failure(KeePassFailureCode.RECOVERY_FAILED)
        } catch (_: Exception) { failure(KeePassFailureCode.RECOVERY_FAILED) }
    }
    private fun writeForced(path: Path, bytes: ByteArray) {
        FileChannel.open(path, WRITE, TRUNCATE_EXISTING, NOFOLLOW_LINKS).use { channel ->
            val buffer = ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) channel.write(buffer)
            channel.force(true)
        }
    }
    internal fun sameFile(other: JvmLocalKeePassSource) = translateIO { Files.isSameFile(target, other.target) }

    internal fun validate(expectedRevision: String) = translateIO {
        verifyOriginal(expectedRevision, attributes(parent).fileKey())
        Unit
    }

    private fun matches(path: Path, expected: ByteArray): Boolean {
        val buffer = ByteArray(minOf(64 * 1024, expected.size))
        Files.newInputStream(path, NOFOLLOW_LINKS).use { input ->
            var offset = 0
            while (offset < expected.size) {
                val count = input.read(buffer, 0, minOf(buffer.size, expected.size - offset))
                if (count <= 0 || ByteBuffer.wrap(buffer, 0, count) != ByteBuffer.wrap(expected, offset, count)) return false
                offset += count
            }
            return input.read() == -1
        }
    }

    private fun streamHash(path: Path, copy: FileChannel? = null): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteBuffer.allocate(64 * 1024)
        var total = 0L
        FileChannel.open(path, READ, NOFOLLOW_LINKS).use { input ->
            while (true) {
                buffer.clear()
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > MAX_NATIVE_BYTES) failure(KeePassFailureCode.CONFLICT)
                digest.update(buffer.array(), 0, count)
                buffer.flip()
                if (copy != null) while (buffer.hasRemaining()) copy.write(buffer)
            }
        }
        return digest.digest().toHexString()
    }

    private fun verifyOriginal(expectedRevision: String, parentKey: Any?): BasicFileAttributes {
        checkPath(target)
        val before = attributes(target)
        if (before.size() > MAX_NATIVE_BYTES) failure(KeePassFailureCode.CONFLICT)
        val digest = streamHash(target)
        val after = attributes(target)
        if (attributes(parent).fileKey() != parentKey || before.fileKey() != after.fileKey() ||
            before.size() != after.size() || before.lastModifiedTime() != after.lastModifiedTime() ||
            revision(after, digest) != expectedRevision) failure(KeePassFailureCode.CONFLICT)
        return after
    }
    private fun requireSize(bytes: ByteArray) { if (bytes.size !in 12..MAX_NATIVE_BYTES) failure(KeePassFailureCode.RESOURCE_LIMIT) }
    private fun attributes(path: Path) = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
    private fun checkPath(path: Path) {
        var current: Path? = path
        while (current != null) {
            val attributes = attributes(current)
            if (attributes.isSymbolicLink || attributes.isOther) failure(KeePassFailureCode.INVALID_OPERATION)
            current = current.parent
        }
    }
    private fun revision(attributes: BasicFileAttributes, bytes: ByteArray) = revision(attributes, hash(bytes))
    private fun revision(attributes: BasicFileAttributes, digest: String): String {
        return "${attributes.fileKey()}:${attributes.size()}:${attributes.lastModifiedTime().toMillis()}:${digest}"
    }
    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()
    private inline fun <T> translateIO(block: () -> T): T = try { block() } catch (e: KeePassProviderException) { throw e }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: java.nio.file.NoSuchFileException) { failure(KeePassFailureCode.NOT_FOUND) }
        catch (_: Exception) { failure(KeePassFailureCode.IO_ERROR) }
}
