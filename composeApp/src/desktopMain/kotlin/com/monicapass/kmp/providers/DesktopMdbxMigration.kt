package com.monicapass.kmp.providers

import com.monicapass.kmp.mdbx.MdbxNativeRuntime
import com.monicapass.kmp.mdbx.NativeMdbxJournal
import com.monicapass.kmp.mdbx.NativeMdbxSession
import com.monicapass.kmp.providers.mdbx.*
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import uniffi.mdbx_ffi.*

private class Source(val file: Path, val identity: Any) {
    val modified = Files.getLastModifiedTime(file, NOFOLLOW_LINKS)
    val size = Files.size(file)
    val wal = file.resolveSibling("${file.fileName}-wal").let {
        if (Files.notExists(it, NOFOLLOW_LINKS)) null
        else Triple(NativeMdbxSession.checkedFileIdentity(it), Files.size(it), Files.getLastModifiedTime(it, NOFOLLOW_LINKS))
    }
}

internal fun inspectDesktopMdbx(path: Path): MdbxFormatReview {
    MdbxNativeRuntime.ensureLoaded()
    val identity = NativeMdbxSession.checkedFileIdentity(path)
    val unsupported = MdbxFormatReview(MdbxFileKind.UNSUPPORTED)
    val info = try { inspectVaultMigration(path.toString()) } catch (_: MdbxFfiException) { return unsupported }
    if (!info.initialized || info.unknownCriticalExtensions) return unsupported
    val kind = when (info.formatVersion) {
        "MDBX-3" -> if (!info.requiresUpgrade && info.schemaVersion == 17u) MdbxFileKind.CURRENT else return unsupported
        "MDBX-2" -> if (info.schemaVersion in setOf(16u, 17u) && kmpAllowsOpen(path.toString(), true, true))
            MdbxFileKind.SEALED_V2 else MdbxFileKind.UNSEALED_V2
        "MDBX-1" -> MdbxFileKind.LEGACY_V1
        else -> return unsupported
    }
    return MdbxFormatReview(kind, info.schemaVersion, Source(path, identity))
}

private fun requireReviewed(path: Path, review: MdbxFormatReview) {
    val current = inspectDesktopMdbx(path)
    val before = review.sourceToken as? Source ?: throw MdbxWorkspaceException(MdbxProblem.CHANGED)
    val after = current.sourceToken as? Source ?: throw MdbxWorkspaceException(MdbxProblem.CHANGED)
    if (current.kind != review.kind || current.schema != review.schema || before.file != after.file ||
        before.identity != after.identity || before.size != after.size || before.modified != after.modified || before.wal != after.wal)
        throw MdbxWorkspaceException(MdbxProblem.CHANGED)
}

// SQLite online backup includes the WAL. External ciphertext lives beside the database.
private suspend fun copyBlobs(source: Path, stage: Path) {
    val root = source.resolveSibling("${source.fileName}.blobs")
    if (Files.notExists(root, NOFOLLOW_LINKS)) return
    val destination = stage.resolveSibling("${stage.fileName}.blobs")
    val hash = Regex("[0-9a-f]{64}")
    var remaining = NativeMdbxPackage.MAX_BYTES - Files.size(stage)
    var count = 0
    Files.walk(root, 3).use { paths ->
        for (path in paths.iterator()) {
            currentCoroutineContext().ensureActive()
            val relative = root.relativize(path)
            val target = destination.resolve(relative)
            val name = path.fileName.toString()
            if (Files.isDirectory(path, NOFOLLOW_LINKS)) {
                require(path == root || relative.nameCount <= 2 && name.matches(Regex("[0-9a-f]{2}")))
                Files.createDirectory(target)
                continue
            }
            require(++count <= 10_000 && hash.matches(name) && relative == Path.of(name.take(2), name.substring(2, 4), name))
            NativeMdbxSession.checkedFileIdentity(path)
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            Files.newInputStream(path, NOFOLLOW_LINKS).use { input ->
                Files.newOutputStream(target, CREATE_NEW).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val length = input.read(buffer)
                        if (length < 0) break
                        remaining -= length
                        require(remaining >= 0)
                        digest.update(buffer, 0, length)
                        output.write(buffer, 0, length)
                    }
                }
            }
            require(digest.digest().joinToString("") { "%02x".format(it) } == name)
        }
    }
}

internal suspend fun upgradeDesktopMdbx(value: SavedMdbxConnection, review: MdbxFormatReview, device: String,
    password: String, key: ByteArray?): SavedMdbxConnection {
    val source = Path.of(value.location).toAbsolutePath().normalize()
    requireReviewed(source, review)
    require(Files.size(source) in 1..NativeMdbxPackage.MAX_BYTES)
    val directory = Files.createTempDirectory(source.parent, "monica-upgrade-")
    val stage = directory.resolve("migration.mdbx")
    val destination = directory.resolve(source.fileName.toString().substringBeforeLast('.') + "-MDBX-3.mdbx")
    val copied = createPortableBackup(source.toString(), stage.toString())
    val identity = NativeMdbxSession.checkedFileIdentity(stage)
    val staged = inspectDesktopMdbx(stage)
    if (staged.kind != review.kind || staged.schema != review.schema || copied.fileSizeBytes > NativeMdbxPackage.MAX_BYTES.toULong())
        throw MdbxWorkspaceException(MdbxProblem.CHANGED)
    value.sourceIdentity?.let {
        val original = (review.sourceToken as Source).identity
        val expected = NativeMdbxJournal.digest((copied.vaultId + "\u0000" + original).encodeToByteArray())
        if (expected != it) throw MdbxWorkspaceException(MdbxProblem.CHANGED)
    }
    copyBlobs(source, stage)
    requireReviewed(source, review)
    currentCoroutineContext().ensureActive()
    check(NativeMdbxSession.checkedFileIdentity(stage) == identity)
    val vault = when {
        key == null -> openVault(stage.toString(), password, device)
        password.isEmpty() -> openVaultWithSecurityKey(stage.toString(), key, device)
        else -> openVaultWithPasswordSecurityKeyAndDeviceContext(stage.toString(), password, key, device,
            MdbxDeviceContext(MdbxDeviceAssurance.STANDARD, false, false, false))
    }
    try {
        currentCoroutineContext().ensureActive()
        check(vault.info().vaultId == copied.vaultId)
        // Native complete backup verifies references including history and snapshots.
        val complete = vault.createBackup(destination.toString())
        check(complete.vaultId == copied.vaultId && complete.formatVersion == "MDBX-3" && complete.schemaVersion == 17u)
    } finally { vault.close() }
    requireReviewed(source, review)
    currentCoroutineContext().ensureActive()
    return SavedMdbxConnection(destination.toString(), destination.fileName.toString())
}
