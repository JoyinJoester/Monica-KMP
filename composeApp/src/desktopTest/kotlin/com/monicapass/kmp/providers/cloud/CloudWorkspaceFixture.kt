package com.monicapass.kmp.providers.cloud

import app.keemobile.kotpass.cryptography.EncryptedValue
import app.keemobile.kotpass.database.*
import app.keemobile.kotpass.database.header.KdfParameters
import app.keemobile.kotpass.models.Meta
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.JvmBackupPayloadStore
import com.monicapass.kmp.providers.providerSha256
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayOutputStream
import java.nio.file.Files

internal class CloudWorkspaceFixture {
    val storage = MemoryVaultStorage()
    val vault = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000), workerContext = Dispatchers.IO)
    val directory = Files.createTempDirectory("monica-cloud-workspace-owned-").toFile()
    val payloads = JvmBackupPayloadStore(directory.resolve("pending"), 1)
    val account = SavedCloudAccount(CloudProvider.ONEDRIVE, "synthetic-client", "stable", "synthetic@example.invalid", "Synthetic", CloudOAuthTokens("synthetic-access", "synthetic-refresh", 5000, emptySet()))
    val root = CloudFileMetadata(CloudFileKey(account.identity, "drive", "root"), "Root", CloudFileKind.FOLDER, null, "\"root1\"", "1", null)
    val folder = root.copy(key = root.key.copy(itemId = "folder"), name = "Folder")
    val file = root.copy(key = root.key.copy(itemId = "database"), name = "Synthetic.kdbx", kind = CloudFileKind.FILE)
    var rows = mutableListOf(folder, file)
    var authCalls = 0; var createCalls = 0; var readCalls = 0; var configured = true
    var authRelease: CompletableDeferred<Unit>? = null
    var readRelease: CompletableDeferred<Unit>? = null
    var createRelease: CompletableDeferred<Unit>? = null
    var createError: Exception? = null
    var bytes = byteArrayOf(1)
    val gateway = object : CloudGateway {
        override val available = true
        override fun configured(provider: CloudProvider) = this@CloudWorkspaceFixture.configured
        override suspend fun signIn(provider: CloudProvider, expected: SavedCloudAccount?): SavedCloudAccount {
            authCalls++; authRelease?.let { withContext(NonCancellable) { it.await() } }; return account
        }
        override fun drive(account: SavedCloudAccount): CloudDrive = drive
    }
    val drive = object : CloudDrive {
        override val accountIdentity get() = account.identity
        override suspend fun root() = root
        override suspend fun list(folder: CloudFileKey) = if (folder == root.key) rows.toList() else emptyList()
        override suspend fun stat(key: CloudFileKey) = rows.single { it.key == key }.let { if (it.kind == CloudFileKind.FILE) it.copy(sizeBytes = bytes.size.toLong()) else it }
        override suspend fun read(key: CloudFileKey): CloudFileRead { readCalls++; readRelease?.let { withContext(NonCancellable) { it.await() } }; val copy = bytes.copyOf(); return CloudFileRead(stat(key), copy, providerSha256(copy)) }
        override suspend fun createFolder(parent: CloudFileKey, name: String): CloudFileMetadata {
            createCalls++
            createRelease?.let { withContext(NonCancellable) { it.await() } }
            createError?.let { throw it }
            val created = folder.copy(key = folder.key.copy(itemId = "created-$createCalls"), name = name)
            rows.add(created); return created
        }
    }
    suspend fun prepare(saved: Boolean = true) { vault.create("synthetic-master"); if (saved) vault.saveCloudAccount(account, null, vault.sessionGeneration) }
    fun state(scope: CoroutineScope) = CloudWorkspaceState(vault, scope, gateway, UnavailableExchangeFileGateway, payloads, { 1000 })
    fun parent(scope: CoroutineScope) = ProviderWorkspaceState(vault, scope, UnavailableExchangeFileGateway, backupPayloads = payloads, backupClock = { 1000 }, cloudGateway = gateway)
    fun prepareNative(key: ByteArray? = null, password: String = "synthetic-native-master") {
        val base = KeePassDatabase.Ver4x.create("NativeRoot", Meta(name = "Synthetic"), if (key == null) Credentials.from(EncryptedValue.fromString(password)) else Credentials.from(EncryptedValue.fromString(password), key.copyOf()))
        val db = base.copy(header = base.header.copy(kdfParameters = KdfParameters.Aes(6000UL, ByteArray(32) { 7 }.toByteString())))
        bytes = ByteArrayOutputStream().also { db.encode(it) }.toByteArray()
    }
    suspend fun close() {
        authRelease?.complete(Unit); createRelease?.complete(Unit); readRelease?.complete(Unit); vault.close(); bytes.fill(0)
        val target = directory.toPath().toAbsolutePath().normalize()
        check(target.parent == java.nio.file.Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize())
        check(target.fileName.toString().startsWith("monica-cloud-workspace-owned-")); directory.deleteRecursively()
    }
}
