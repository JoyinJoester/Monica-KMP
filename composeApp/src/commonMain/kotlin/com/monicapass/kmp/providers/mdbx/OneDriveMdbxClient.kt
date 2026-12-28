package com.monicapass.kmp.providers.mdbx

import com.monicapass.kmp.providers.cloud.*
import com.monicapass.kmp.providers.webdav.*

/** Only immutable creates and verified reads are exposed to the MDBX coordinator. */
internal class OneDriveMdbxClient(private val drive: CloudDrive) : WebDavClient {
    private suspend fun <T> translate(action: suspend () -> T): T = try {
        action()
    } catch (failure: CloudFileException) {
        val kind = when (failure.failure) {
            CloudFileFailure.NOT_FOUND -> WebDavErrorKind.NOT_FOUND
            CloudFileFailure.AUTHENTICATION, CloudFileFailure.IDENTITY -> WebDavErrorKind.AUTH_REQUIRED
            CloudFileFailure.CONFLICT -> WebDavErrorKind.CONFLICT
            CloudFileFailure.RESOURCE_LIMIT -> WebDavErrorKind.TOO_LARGE
            CloudFileFailure.NETWORK -> WebDavErrorKind.NETWORK
            CloudFileFailure.WRITE_UNCERTAIN -> throw MdbxSyncException(MdbxSyncStatus.UNCONFIRMED)
            else -> WebDavErrorKind.INVALID_RESPONSE
        }
        throw WebDavException(kind, "OneDrive MDBX")
    }

    private suspend fun children(parent: CloudFileMetadata): List<CloudFileMetadata> {
        require(parent.key.accountIdentity == drive.accountIdentity && parent.kind == CloudFileKind.FOLDER)
        val rows = drive.list(parent.key)
        require(rows.all { it.key.accountIdentity == drive.accountIdentity && it.key.driveId == parent.key.driveId })
        require(rows.distinctBy { it.name.lowercase() }.size == rows.size)
        return rows
    }

    private suspend fun resolve(path: WebDavPath): CloudFileMetadata {
        var current = drive.root()
        if (path == WebDavPath.Root) return current
        for (name in path.value.split('/')) {
            current = children(current).singleOrNull { it.name == name }
                ?: throw CloudFileException(CloudFileFailure.NOT_FOUND)
        }
        return current
    }

    override suspend fun list(directory: WebDavPath) = translate {
        children(resolve(directory)).map { row ->
            WebDavEntry(directory.child(row.name), row.name, row.kind == CloudFileKind.FOLDER, row.sizeBytes, row.etag)
        }
    }

    override suspend fun read(file: WebDavPath, maxBytes: Int) = translate {
        val row = resolve(file)
        if (row.kind != CloudFileKind.FILE) throw CloudFileException(CloudFileFailure.CONFLICT)
        if (row.sizeBytes == null || row.sizeBytes !in 0L..maxBytes.toLong()) throw CloudFileException(CloudFileFailure.RESOURCE_LIMIT)
        val read = drive.read(row.key)
        if (read.metadata != row || read.bytes.size.toLong() != row.sizeBytes) {
            read.bytes.fill(0)
            throw CloudFileException(CloudFileFailure.CONFLICT)
        }
        WebDavRead(read.bytes, WebDavRevision(row.etag, read.sha256, read.bytes.size.toLong()))
    }

    override suspend fun createDirectory(directory: WebDavPath) = translate {
        drive.createFolder(resolve(directory.parent).key, directory.name)
        Unit
    }

    override suspend fun create(file: WebDavPath, bytes: ByteArray) = translate {
        val created = drive.createImmutable(resolve(file.parent).key, file.name, bytes)
        WebDavWriteResult.Written(WebDavRevision(created.etag,
            com.monicapass.kmp.providers.providerSha256(bytes), bytes.size.toLong()))
    }

    override suspend fun replace(file: WebDavPath, bytes: ByteArray, expected: WebDavRevision) = WebDavWriteResult.Conflict
    override suspend fun remove(file: WebDavPath, expected: WebDavRevision) = WebDavWriteResult.Conflict
    override suspend fun move(source: WebDavPath, destination: WebDavPath, expected: WebDavRevision) = WebDavWriteResult.Conflict
}
