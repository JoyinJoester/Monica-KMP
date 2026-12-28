package com.monicapass.kmp.providers.cloud

import app.keemobile.kotpass.cryptography.EncryptedValue
import app.keemobile.kotpass.database.*
import app.keemobile.kotpass.database.header.KdfParameters
import app.keemobile.kotpass.models.*
import com.monicapass.kmp.exchange.KdbxCredentials
import com.monicapass.kmp.providers.keepass.*
import kotlinx.coroutines.*
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.*
import okio.Buffer
import okio.ByteString.Companion.toByteString
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.test.*

class DesktopCloudDriveTest {
    private fun account(provider: CloudProvider) = SavedCloudAccount(provider, "synthetic-client", "synthetic-id", "synthetic@example.invalid", "Synthetic",
        CloudOAuthTokens("synthetic-bearer", "synthetic-refresh", 5000, emptySet()))
    private fun drive(server: MockWebServer, provider: CloudProvider = CloudProvider.ONEDRIVE,
        validate: suspend () -> Unit = {}, allow: (HttpUrl) -> Boolean = { false }): DesktopCloudDrive {
        val account = account(provider)
        return DesktopCloudDrive(provider, account.identity, { CloudAccessGrant(account, validate) },
            CloudDriveEndpoints(server.url("/graph/"), server.url("/google/")), allow)
    }
    private fun key(provider: CloudProvider = CloudProvider.ONEDRIVE, id: String = "file") =
        CloudFileKey(account(provider).identity, if (provider == CloudProvider.ONEDRIVE) "drive" else "google-my-drive", id)
    private fun one(id: String = "file", name: String = "Vault.kdbx", folder: Boolean = false, size: Int = 3, etag: String = "v1", extra: String = "") =
        """{"id":"$id","name":"$name","size":$size,"eTag":"\"$etag\"","parentReference":{"driveId":"drive","id":"root"},"${if (folder) "folder" else "file"}":{}$extra}"""
    private fun google(id: String = "file", name: String = "Vault.kdbx", folder: Boolean = false, size: Int = 3, version: Int = 1, extra: String = "") =
        """{"id":"$id","name":"$name","size":"$size","version":"$version","mimeType":"${if (folder) "application/vnd.google-apps.folder" else "application/octet-stream"}","parents":["root"]$extra}"""
    private fun response(body: String) = MockResponse().setBody(body)
    private suspend fun failure(code: CloudFileFailure, action: suspend () -> Unit) {
        assertEquals(code, assertFailsWith<CloudFileException> { action() }.failure)
    }

    @Test fun mdbxObjectIsCreateOnlyAndConflictsDoNotRetry(): Unit = runBlocking {
        MockWebServer().use { server ->
            val client = com.monicapass.kmp.providers.mdbx.OneDriveMdbxClient(drive(server))
            val path = com.monicapass.kmp.providers.webdav.WebDavPath("bundle.mdbx")
            val root = one("root", "My files", true)
            val file = one(name = path.name)
            server.enqueue(response(root))
            server.enqueue(response(root))
            server.enqueue(response(file).setResponseCode(201))
            client.create(path, "abc".encodeToByteArray())
            repeat(2) { server.takeRequest() }
            val put = server.takeRequest()
            assertEquals("PUT", put.method)
            assertEquals("*", put.getHeader("If-None-Match"))
            assertEquals("fail", put.requestUrl!!.queryParameter("@microsoft.graph.conflictBehavior"))
            assertEquals("/graph/drives/drive/items/root:/bundle.mdbx:/content", put.requestUrl!!.encodedPath)
            assertEquals("abc", put.body.readUtf8())
            listOf(root, root, """{"value":[$file]}""", file, "abc", file).forEach { server.enqueue(response(it)) }
            assertEquals("abc", client.read(path, 3).bytes.decodeToString())
            server.enqueue(response(root))
            server.enqueue(MockResponse().setResponseCode(409))
            failure(CloudFileFailure.CONFLICT) { drive(server).createImmutable(key(id = "root"), path.name, byteArrayOf(1)) }
            assertEquals(11, server.requestCount)
        }
    }

    @Test fun bothProviderRootsUseFullDriveAndStableAuthenticatedIdentity(): Unit = runBlocking {
        for (provider in CloudProvider.entries) MockWebServer().use { server ->
            server.enqueue(response(if (provider == CloudProvider.ONEDRIVE) one("root", "My files", true) else google("root", "My Drive", true)))
            val root = drive(server, provider).root()
            assertEquals(key(provider, "root"), root.key); assertEquals(CloudFileKind.FOLDER, root.kind)
            val sent = server.takeRequest()
            assertEquals(if (provider == CloudProvider.ONEDRIVE) "/graph/me/drive/root" else "/google/files/root", sent.requestUrl!!.encodedPath)
            assertEquals("Bearer synthetic-bearer", sent.getHeader("Authorization")); assertFalse(sent.path!!.contains("approot"))
            assertFalse(root.toString().contains("synthetic")); assertFalse(root.key.toString().contains("synthetic"))
        }
    }

    @Test fun oneDrivePagesPreserveSameNameIdsAndRejectShortcutsWithoutFollowingThem(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(response(one("root", "Root", true)))
            server.enqueue(response("""{"value":[${one("a", "Same.kdbx")},${one("folder", "Folder", true)}],"@odata.nextLink":"${server.url("/graph/drives/drive/items/root/children?cursor=2")}" }"""))
            server.enqueue(response("""{"value":[${one("b", "Same.kdbx")},${one("shortcut", "Link", extra = ",\"remoteItem\":{\"id\":\"external\"}")}]}"""))
            val list = drive(server).list(key(id = "root"))
            assertEquals(4, list.size); assertEquals("folder", list.first().key.itemId)
            assertEquals(setOf("a", "b"), list.filter { it.name == "Same.kdbx" }.map { it.key.itemId }.toSet())
            assertEquals(CloudFileKind.UNSUPPORTED, list.single { it.key.itemId == "shortcut" }.kind)
            assertEquals(3, server.requestCount)
            repeat(3) { assertEquals("Bearer synthetic-bearer", server.takeRequest().getHeader("Authorization")) }
        }
    }

    @Test fun googlePaginationEncodesOpaqueCursorAndParentQueryWithoutNameResolution(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(response(google("root", "Root", true)))
            server.enqueue(response("""{"files":[${google("a")}],"nextPageToken":"opaque&+?="}"""))
            server.enqueue(response("""{"files":[${google("b")}]}"""))
            val list = drive(server, CloudProvider.GOOGLE_DRIVE).list(key(CloudProvider.GOOGLE_DRIVE, "root"))
            assertEquals(setOf("a", "b"), list.map { it.key.itemId }.toSet())
            server.takeRequest(); val first = server.takeRequest(); val second = server.takeRequest()
            assertEquals("'root' in parents and trashed = false", first.requestUrl!!.queryParameter("q"))
            assertEquals("opaque&+?=", second.requestUrl!!.queryParameter("pageToken"))
            assertNull(second.requestUrl!!.queryParameter("name"))
        }
    }

    @Test fun foreignPaginationOriginCredentialsPathAndRepeatedCursorAreRejected(): Unit = runBlocking {
        val foreign = listOf("https://attacker.invalid/graph/drives/drive/items/root/children", "http://name:secret@localhost/graph/drives/drive/items/root/children", "path")
        for (link in foreign) MockWebServer().use { server ->
            server.enqueue(response(one("root", "Root", true)))
            val actual = if (link == "path") server.url("/graph/me").toString() else link
            server.enqueue(response("""{"value":[],"@odata.nextLink":"$actual"}"""))
            failure(CloudFileFailure.PROTOCOL) { drive(server).list(key(id = "root")) }
            assertEquals(2, server.requestCount)
        }
        MockWebServer().use { server ->
            server.enqueue(response(google("root", "Root", true)))
            repeat(2) { server.enqueue(response("""{"files":[],"nextPageToken":"same"}""")) }
            failure(CloudFileFailure.RESOURCE_LIMIT) { drive(server, CloudProvider.GOOGLE_DRIVE).list(key(CloudProvider.GOOGLE_DRIVE, "root")) }
            assertEquals(3, server.requestCount)
        }
    }

    @Test fun duplicateIdsWrongDriveWrongParentAndIncompleteSearchNeverPublishPartialLists(): Unit = runBlocking {
        for (body in listOf("""{"value":[${one("same")},${one("same")}]}""",
            """{"value":[${one().replace("\"driveId\":\"drive\"", "\"driveId\":\"other\"")}]}""",
            """{"value":[${one().replace("\"id\":\"root\"", "\"id\":\"other\"")}]}""")) MockWebServer().use { server ->
            server.enqueue(response(one("root", "Root", true))); server.enqueue(response(body))
            assertFailsWith<CloudFileException> { drive(server).list(key(id = "root")) }
            assertEquals(2, server.requestCount)
        }
        MockWebServer().use { server ->
            server.enqueue(response(google("root", "Root", true))); server.enqueue(response("""{"files":[],"incompleteSearch":true}"""))
            failure(CloudFileFailure.PROTOCOL) { drive(server, CloudProvider.GOOGLE_DRIVE).list(key(CloudProvider.GOOGLE_DRIVE, "root")) }
        }
    }

    @Test fun accountMismatchAndInvalidIdsCannotSendAnyRequest(): Unit = runBlocking {
        MockWebServer().use { server ->
            val drive = drive(server)
            failure(CloudFileFailure.IDENTITY) { drive.stat(key().copy(accountIdentity = "other")) }
            for (id in listOf("../file", "..", "x?access=secret", "x' in parents", "x\\file", "")) assertFailsWith<IllegalArgumentException> { key(id = id) }
            assertEquals(0, server.requestCount)
        }
    }

    @Test fun oneDriveDownloadCapabilityReceivesNoBearerAndNoRedirectIsFollowedFromIt(): Unit = runBlocking {
        MockWebServer().use { server -> MockWebServer().use { download ->
            server.enqueue(response(one())); server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", download.url("/capability?secret=synthetic")))
            download.enqueue(MockResponse().setBody(Buffer().write(byteArrayOf(1, 2, 3)))); server.enqueue(response(one()))
            val drive = drive(server, allow = { it.host == download.hostName && it.port == download.port })
            val read = drive.read(key())
            assertContentEquals(byteArrayOf(1, 2, 3), read.bytes); assertEquals(64, read.sha256.length)
            assertNull(download.takeRequest().getHeader("Authorization")); assertFalse(read.toString().contains("secret"))
            read.bytes.fill(0)
            server.enqueue(response(one())); server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", download.url("/capability")))
            download.enqueue(MockResponse().setResponseCode(302).setHeader("Location", server.url("/steal")))
            failure(CloudFileFailure.NETWORK) { drive.read(key()) }
            assertEquals(5, server.requestCount); assertEquals(2, download.requestCount)
        } }
    }

    @Test fun untrustedAndCredentialBearingDownloadLocationsAreRejectedBeforeTokenlessFetch(): Unit = runBlocking {
        for (url in listOf("https://attacker.invalid/file", "http://files.1drv.com/file", "https://user:secret@files.1drv.com/file", "https://files.1drv.com/file#fragment", "https://files.1drv.com.attacker.invalid/file")) MockWebServer().use { server ->
            server.enqueue(response(one())); server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", url))
            failure(CloudFileFailure.PROTOCOL) { drive(server).read(key()) }
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun changedRevisionWrongSizeWrongChecksumAndUnsupportedGoogleDocumentsAreRejected(): Unit = runBlocking {
        for (after in listOf(one(etag = "v2"), one(size = 4))) MockWebServer().use { server ->
            server.enqueue(response(one())); server.enqueue(MockResponse().setBody(Buffer().write(byteArrayOf(1, 2, 3)))); server.enqueue(response(after))
            failure(CloudFileFailure.CONFLICT) { drive(server).read(key()) }
        }
        MockWebServer().use { server ->
            val wrong = google(extra = ",\"md5Checksum\":\"00000000000000000000000000000000\"")
            server.enqueue(response(wrong)); server.enqueue(response("abc")); server.enqueue(response(wrong))
            failure(CloudFileFailure.CONFLICT) { drive(server, CloudProvider.GOOGLE_DRIVE).read(key(CloudProvider.GOOGLE_DRIVE)) }
            server.enqueue(response(google().replace("application/octet-stream", "application/vnd.google-apps.shortcut")))
            failure(CloudFileFailure.UNSUPPORTED) { drive(server, CloudProvider.GOOGLE_DRIVE).read(key(CloudProvider.GOOGLE_DRIVE)) }
            assertEquals(4, server.requestCount)
        }
    }

    @Test fun boundedResponsesOversizedFilesAndTypedErrorsDoNotLeakBodiesOrRetry(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(response(one(size = CloudDrive.MAX_FILE_BYTES + 1)))
            failure(CloudFileFailure.RESOURCE_LIMIT) { drive(server).read(key()) }
            server.enqueue(response(one()).setHeader("Content-Length", 2 * 1024 * 1024 + 1))
            failure(CloudFileFailure.RESOURCE_LIMIT) { drive(server).stat(key()) }
            server.enqueue(MockResponse().setResponseCode(401).setBody("synthetic bearer secret"))
            val error = assertFailsWith<CloudFileException> { drive(server).root() }
            assertEquals(CloudFileFailure.AUTHENTICATION, error.failure); assertFalse(error.toString().contains("secret"))
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", server.url("/steal")))
            failure(CloudFileFailure.NETWORK) { drive(server).root() }
            assertEquals(4, server.requestCount)
        }
    }

    @Test fun createFolderUsesFailPolicyOrReturnedGoogleIdAndUnknownWriteNeverRetries(): Unit = runBlocking {
        for (provider in CloudProvider.entries) MockWebServer().use { server ->
            val metadata = if (provider == CloudProvider.ONEDRIVE) one("root", "Root", true) else google("root", "Root", true)
            server.enqueue(response(metadata)); server.enqueue(response(if (provider == CloudProvider.ONEDRIVE) one("new", "New folder", true) else google("new", "New folder", true)))
            val result = drive(server, provider).createFolder(key(provider, "root"), "New folder")
            assertEquals("new", result.key.itemId)
            server.takeRequest(); val sent = server.takeRequest()
            assertEquals("POST", sent.method)
            val body = sent.body.readUtf8()
            assertTrue(body.contains(if (provider == CloudProvider.ONEDRIVE) "\"@microsoft.graph.conflictBehavior\":\"fail\"" else "\"parents\":[\"root\"]"))
            server.enqueue(response(metadata)); server.enqueue(MockResponse().setResponseCode(503).setBody("synthetic provider secret"))
            failure(CloudFileFailure.WRITE_UNCERTAIN) { drive(server, provider).createFolder(key(provider, "root"), "New folder") }
            assertEquals(4, server.requestCount)
        }
    }

    @Test fun cancelledOrRevokedReadCannotPublishLateDataOrContinuePaging(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(response(one()).setBodyDelay(1, TimeUnit.SECONDS))
            val pending = async { drive(server).stat(key()) }
            withContext(Dispatchers.IO) { server.takeRequest() }
            pending.cancelAndJoin(); assertTrue(pending.isCancelled); assertEquals(1, server.requestCount)
        }
        MockWebServer().use { server ->
            var valid = true
            server.enqueue(response(one("root", "Root", true)))
            server.enqueue(response("""{"value":[],"@odata.nextLink":"${server.url("/graph/drives/drive/items/root/children?cursor=2")}"}""").setBodyDelay(1, TimeUnit.SECONDS))
            val pending = async { drive(server, validate = { if (!valid) throw CancellationException("revoked") }).list(key(id = "root")) }
            withContext(Dispatchers.IO) { server.takeRequest(); server.takeRequest() }
            valid = false
            assertFailsWith<CancellationException> { pending.await() }; assertEquals(2, server.requestCount)
        }
    }

    @Test fun realNativeKdbxCiphertextDownloadsAndOpensWithOriginalProtectedFields(): Unit = runBlocking {
        val password = "synthetic-cloud-kdbx"
        val credentials = Credentials.from(EncryptedValue.fromString(password))
        val initial = KeePassDatabase.Ver4x.create("Root", Meta(name = "Synthetic cloud"), credentials)
        val entry = Entry(uuid = java.util.UUID.randomUUID(), fields = EntryFields(mapOf("Title" to EntryValue.Plain("Native title"), "UserName" to EntryValue.Plain("native-user"),
            "Password" to EntryValue.Encrypted(EncryptedValue.fromString(" secret\r\n ")), "Plugin field" to EntryValue.Plain("retained"))))
        val native = initial.copy(header = initial.header.copy(kdfParameters = KdfParameters.Aes(6000UL, ByteArray(32) { 7 }.toByteString())),
            content = initial.content.copy(group = initial.content.group.copy(entries = listOf(entry))))
        val encrypted = ByteArrayOutputStream().also { native.encode(it) }.toByteArray()
        for (provider in CloudProvider.entries) MockWebServer().use { server ->
            val md5 = MessageDigest.getInstance("MD5").digest(encrypted).joinToString("") { "%02x".format(it) }
            val metadata = if (provider == CloudProvider.ONEDRIVE) one(size = encrypted.size) else google(size = encrypted.size, extra = ",\"md5Checksum\":\"$md5\"")
            repeat(2) {
                server.enqueue(response(metadata)); server.enqueue(MockResponse().setBody(Buffer().write(encrypted))); server.enqueue(response(metadata))
            }
            val drive = drive(server, provider)
            val source = object : KeePassSource {
                override val writable = false
                override suspend fun read(): KeePassSourceSnapshot = drive.read(key(provider)).let { KeePassSourceSnapshot(it.bytes, it.sha256) }
                override suspend fun write(expectedRevision: String, previousBytes: ByteArray, newBytes: ByteArray, ensureActive: () -> Unit): String = error("read fixture")
            }
            val session = createNativeKeePassSession(source)
            try {
                val workspace = session.open(KdbxCredentials(password))
                val detail = session.entry(workspace.entries.single().id)
                assertEquals("native-user", detail.entry.userName)
                assertEquals(" secret\r\n ", detail.fields.single { it.name == "Password" }.value)
                assertTrue(detail.fields.single { it.name == "Password" }.protected)
                assertEquals("retained", detail.fields.single { it.name == "Plugin field" }.value)
            } finally { session.lock() }
        }
        encrypted.fill(0)
    }
}
