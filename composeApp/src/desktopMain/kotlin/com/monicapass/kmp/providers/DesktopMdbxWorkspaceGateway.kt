package com.monicapass.kmp.providers

import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.exchange.ExchangeFileType
import com.monicapass.kmp.mdbx.*
import com.monicapass.kmp.providers.mdbx.*
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.UUID
import kotlinx.coroutines.*
import uniffi.mdbx_ffi.MdbxWriteCommand

class DesktopMdbxWorkspaceGateway(private val files: DesktopExchangeFileGateway, private val access: DesktopMdbxJournalAccess) : MdbxWorkspaceGateway {
    override val available get() = com.monicapass.kmp.mdbx.MdbxNativeRuntime.isAvailable
    override val remoteSyncAvailable get() = available
    override suspend fun saveDownloadedBootstrap(name: String, bytes: ByteArray): SavedMdbxConnection? {
        val selected = files.chooseFile(true, name, listOf(ExchangeFileType("MDBX", listOf("mdbx")))) ?: return null
        return withContext(Dispatchers.IO) {
            val path = selected.toPath().toAbsolutePath().normalize(); require(path.parent.toRealPath() == path.parent)
            Files.newOutputStream(path, java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE).use { it.write(bytes) }
            SavedMdbxConnection(path.toString(), path.fileName.toString())
        }
    }
    override suspend fun choose(create: Boolean): SavedMdbxConnection? {
        val selected = files.chooseFile(create, if (create) "vault.mdbx" else null,
            listOf(ExchangeFileType("MDBX", if (create) listOf("mdbx") else listOf("mdbx", "zip")))) ?: return null
        if (!create && selected.name.endsWith(".zip", true)) {
            val target = files.chooseFile(true, "restored.mdbx", listOf(ExchangeFileType("MDBX", listOf("mdbx")))) ?: return null
            val destination = if (target.name.endsWith(".mdbx", true)) target else java.io.File(target.parentFile, target.name + ".mdbx")
            return stageCompleteImport(selected.toPath(), destination.toPath())
        }
        val file = if (create && !selected.name.endsWith(".mdbx", true)) java.io.File(selected.parentFile, selected.name + ".mdbx") else selected
        return SavedMdbxConnection(file.absolutePath, file.name)
    }
    override suspend fun chooseKey(): ByteArray? {
        val file = files.chooseFile(false, null, listOf(ExchangeFileType("Key file", listOf("key", "keyx", "bin")))) ?: return null
        return withContext(Dispatchers.IO) {
            val path = file.toPath()
            require(Files.isRegularFile(path, NOFOLLOW_LINKS))
            Files.newInputStream(path, NOFOLLOW_LINKS).use { input ->
                input.readNBytes(1024 * 1024 + 1).also { require(it.size in 1..1024 * 1024 && input.read() == -1) }
            }
        }
    }
    override suspend fun chooseAttachment(): MdbxUpload? {
        val picked = files.openBounded(emptyList(), MdbxAttachmentLimits.MAX_BYTES.toInt()) ?: return null
        return MdbxUpload(picked.displayName, mdbxSelectedMimeType(picked.bytes, picked.mimeType, picked.displayName), picked.bytes)
    }
    internal suspend fun stageCompleteImport(archive: Path, destination: Path): SavedMdbxConnection = withContext(Dispatchers.IO) {
        val target = destination.toAbsolutePath().normalize()
        require(Files.isRegularFile(archive, NOFOLLOW_LINKS) && !Files.exists(target, NOFOLLOW_LINKS))
        val staging = importDirectory(target)
        // CREATE_NEW semantics reserve this destination's recovery association.
        // Failed imports remain available for diagnosis/retry, never overwritten.
        Files.createDirectory(staging)
        Files.newInputStream(archive, NOFOLLOW_LINKS).use { NativeMdbxPackage.unpack(it, staging.resolve("package")) }
        SavedMdbxConnection(target.toString(), target.fileName.toString())
    }
    private fun importDirectory(path: Path) = path.resolveSibling(path.fileName.toString() + ".monica-import")

    override suspend fun inspect(value: SavedMdbxConnection): MdbxFormatReview = withContext(Dispatchers.IO) {
        val path = Path.of(value.location).toAbsolutePath().normalize()
        val imported = Files.notExists(path, NOFOLLOW_LINKS) && Files.exists(importDirectory(path), NOFOLLOW_LINKS)
        val review = inspectDesktopMdbx(if (imported) importDirectory(path).resolve("package/vault.mdbx") else path)
        if (imported && review.needsUpgrade) MdbxFormatReview(MdbxFileKind.UNSUPPORTED) else review
    }

    override suspend fun upgradeCopy(value: SavedMdbxConnection, review: MdbxFormatReview, password: String, key: ByteArray?): SavedMdbxConnection {
        if (!review.needsUpgrade || value.remoteSync?.bootstrapDigest != null) throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
        val device = access.identityForOpening() ?: throw MdbxWorkspaceException(MdbxProblem.RECOVERY)
        return withContext(Dispatchers.IO) { upgradeDesktopMdbx(value, review, device, password, key) }
    }

    override fun session(location: String): MdbxWorkspaceSession {
        val path = Path.of(location).toAbsolutePath().normalize()
        return object : NativeMdbxWorkspaceSession(path, access, ::exportPackage) {
            override val allowSealedUpgrade = false
            override fun recoverySource(): Path {
                if (Files.notExists(path, NOFOLLOW_LINKS) && Files.exists(importDirectory(path), NOFOLLOW_LINKS))
                    throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
                return path
            }
            override suspend fun open(password: String, key: ByteArray?, create: Boolean, glitter: Boolean): MdbxRevision {
                val staging = importDirectory(path)
                if (create) check(!Files.exists(staging, NOFOLLOW_LINKS)) { "A complete import is pending for this destination" }
                else if (!Files.exists(path, NOFOLLOW_LINKS) && Files.exists(staging, NOFOLLOW_LINKS)) {
                    val incoming = staging.resolve("package/vault.mdbx")
                    val identity = access.identityForOpening() ?: throw MdbxWorkspaceException(MdbxProblem.RECOVERY)
                    val source = NativeMdbxSession(incoming, identity, journalFactory = access.journalFactory(), allowSealedUpgrade = false)
                    try { source.copyComplete(source.open(password, key), path, true) } finally { source.close() }
                }
                return super.open(password, key, create, glitter)
            }
        }
    }
    private suspend fun exportPackage(archive: Path): String? {
        val destination = files.chooseFile(true, "Monica-vault.mdbx.zip", listOf(ExchangeFileType("Complete MDBX backup", listOf("zip"))))
        return if (destination == null) null else withContext(Dispatchers.IO) {
            // New export only; never overwrite a selected existing vault or backup.
            Files.copy(archive, destination.toPath())
            java.nio.channels.FileChannel.open(destination.toPath(), java.nio.file.StandardOpenOption.WRITE).use { it.force(true) }
            destination.absolutePath
        }
    }
}
