package com.monicapass.kmp.send

import java.util.Base64
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class JvmBitwardenSendServiceTest {
    private val json = Json { explicitNulls = false }

    @Test fun incompleteOrMalformedSyncCannotReplaceTheReviewedCollection() = runTest {
        val key = deterministicVaultKey()
        try {
            val valid = encryptedTextSend(key, "id", "access", "name", "body")
            val damaged = listOf(
                JsonObject(emptyMap()),
                buildJsonObject { put("sends", JsonPrimitive("wrong collection")) },
                buildJsonObject { put("sends", kotlinx.serialization.json.JsonArray(listOf(valid, JsonPrimitive("bad item")))) },
                buildJsonObject { put("sends", kotlinx.serialization.json.JsonArray(listOf(JsonObject(valid - "Name")))) },
                buildJsonObject { put("sends", kotlinx.serialization.json.JsonArray(listOf(JsonObject(valid - "Text")))) },
                buildJsonObject { put("sends", kotlinx.serialization.json.JsonArray(listOf(JsonObject(valid + ("Name" to JsonPrimitive("bad cipher")))))) },
            )
            for (root in damaged) {
                val service = JvmBitwardenSendService(BitwardenHttpTransport { jsonResponse(root) })
                assertTrue(runCatching { service.sync(connection(key)) }.isFailure)
            }
        } finally { key.clear() }
    }

    @Test
    fun pbkdf2AndCipherStringMatchKnownBehavior() {
        val derived = JvmBitwardenCrypto.deriveMasterKeyPbkdf2("password", "salt", 1)
        assertEquals(
            "120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b",
            derived.joinToString("") { "%02x".format(it.toInt() and 0xff) },
        )
        val key = deterministicVaultKey()
        val encrypted = JvmBitwardenCrypto.encryptString("secret text", key)
        assertEquals("secret text", JvmBitwardenCrypto.decryptToString(encrypted, key))
        val tampered = encrypted.dropLast(1) + if (encrypted.last() == 'A') 'B' else 'A'
        assertTrue(runCatching { JvmBitwardenCrypto.decryptToString(tampered, key) }.isFailure)
        derived.fill(0)
        key.clear()
    }

    @Test
    fun argon2idMatchesIndependentKnownVector() {
        val derived = JvmBitwardenCrypto.deriveMasterKeyArgon2(
            password = "correct horse battery staple",
            salt = "alice@example.com",
            iterations = 2,
            memoryMb = 8,
            parallelism = 2,
        )

        assertEquals(
            "b4a91831ce2dc3bdd03b23aa39c78981df39c4e064ef866669b9a4e75d581c28",
            derived.joinToString("") { "%02x".format(it.toInt() and 0xff) },
        )
        derived.fill(0)
    }

    @Test
    fun passwordLoginDerivesAndReturnsEncryptedVaultSession() = runTest {
        val fixture = loginFixture("alice@example.com", "master-password")
        val transport = QueueTransport(
            mutableListOf(
                { jsonResponse(buildJsonObject { put("kdf", 0); put("kdfIterations", 1) }) },
                {
                    jsonResponse(
                        buildJsonObject {
                            put("access_token", "access-token")
                            put("refresh_token", "refresh-token")
                            put("expires_in", 3600)
                            put("Key", fixture.protectedVaultKey)
                        },
                    )
                },
            ),
        )
        val service = JvmBitwardenSendService(transport, nowEpochMillis = { 1_000L })

        val result = assertIs<BitwardenLoginResult.Ready>(
            service.beginLogin("https://vault.bitwarden.com", fixture.email, "master-password"),
        )

        assertEquals("access-token", result.connection.accessToken)
        assertEquals("refresh-token", result.connection.refreshToken)
        assertEquals(JvmBitwardenCrypto.encodeKey(fixture.vaultKey), result.connection.vaultKeyBase64)
        val loginRequest = transport.requests[1]
        assertTrue(loginRequest.url == "https://identity.bitwarden.com/connect/token")
        assertFalse(loginRequest.body!!.decodeToString().contains("master-password"))
        assertFalse(loginRequest.url.contains(fixture.email))
        assertTrue(loginRequest.headers["Auth-Email"].orEmpty().isNotBlank())
        fixture.clear()
    }

    @Test
    fun twoFactorChallengeKeepsOnlyDerivedStateAndCompletesLogin() = runTest {
        val fixture = loginFixture("alice@example.com", "master-password")
        val transport = QueueTransport(
            mutableListOf(
                { jsonResponse(buildJsonObject { put("Kdf", 0); put("KdfIterations", 1) }) },
                {
                    jsonResponse(
                        buildJsonObject {
                            put("error", "invalid_grant")
                            put("error_description", "Two-factor required")
                            put("TwoFactorProviders", kotlinx.serialization.json.buildJsonArray {
                                add(JsonPrimitive("0"))
                                add(JsonPrimitive("1"))
                            })
                        },
                        status = 400,
                    )
                },
                {
                    jsonResponse(
                        buildJsonObject {
                            put("access_token", "two-factor-access")
                            put("refresh_token", "two-factor-refresh")
                            put("expires_in", 3600)
                            put("Key", fixture.protectedVaultKey)
                        },
                    )
                },
            ),
        )
        val service = JvmBitwardenSendService(transport)
        val challenge = assertIs<BitwardenLoginResult.ChallengeRequired>(
            service.beginLogin("https://vault.bitwarden.com", fixture.email, "master-password"),
        ).challenge
        assertEquals(listOf(0, 1), challenge.providers)

        val ready = assertIs<BitwardenLoginResult.Ready>(
            service.submitTwoFactor(challenge.pendingSessionId, "123456", 0),
        )

        assertEquals("two-factor-access", ready.connection.accessToken)
        val form = transport.requests[2].body!!.decodeToString()
        assertTrue(form.contains("twoFactorToken=123456"))
        assertTrue(form.contains("twoFactorProvider=0"))
        assertFalse(form.contains("master-password"))
        fixture.clear()
    }

    @Test
    fun newDeviceEmailChallengeUsesNewDeviceOtpField() = runTest {
        val fixture = loginFixture("alice@example.com", "master-password")
        val transport = QueueTransport(
            mutableListOf(
                { jsonResponse(buildJsonObject { put("Kdf", 0); put("KdfIterations", 1) }) },
                {
                    jsonResponse(
                        buildJsonObject {
                            put("error", "invalid_grant")
                            put("error_description", "new device verification required")
                        },
                        status = 400,
                    )
                },
                {
                    jsonResponse(
                        buildJsonObject {
                            put("access_token", "new-device-access")
                            put("refresh_token", "new-device-refresh")
                            put("expires_in", 3600)
                            put("Key", fixture.protectedVaultKey)
                        },
                    )
                },
            ),
        )
        val service = JvmBitwardenSendService(transport)
        val challenge = assertIs<BitwardenLoginResult.ChallengeRequired>(
            service.beginLogin("https://vault.bitwarden.com", fixture.email, "master-password"),
        ).challenge

        assertTrue(challenge.newDeviceVerification)
        assertEquals(listOf(BitwardenSendService.PROVIDER_NEW_DEVICE_EMAIL), challenge.providers)
        val ready = assertIs<BitwardenLoginResult.Ready>(
            service.submitTwoFactor(
                pendingSessionId = challenge.pendingSessionId,
                code = "654321",
                provider = BitwardenSendService.PROVIDER_NEW_DEVICE_EMAIL,
            ),
        )

        assertEquals("new-device-access", ready.connection.accessToken)
        val form = transport.requests[2].body!!.decodeToString()
        assertTrue(form.contains("newDeviceOtp=654321"))
        assertFalse(form.contains("twoFactorToken"))
        fixture.clear()
    }

    @Test
    fun emailTwoFactorRequestUsesDerivedPasswordHash() = runTest {
        val fixture = loginFixture("alice@example.com", "master-password")
        val transport = QueueTransport(
            mutableListOf(
                { jsonResponse(buildJsonObject { put("Kdf", 0); put("KdfIterations", 1) }) },
                {
                    jsonResponse(
                        buildJsonObject {
                            put("error", "invalid_grant")
                            put("error_description", "Two-factor required")
                            put("TwoFactorProviders", kotlinx.serialization.json.buildJsonArray {
                                add(JsonPrimitive(BitwardenSendService.PROVIDER_EMAIL))
                            })
                        },
                        status = 400,
                    )
                },
                { BitwardenHttpResponse(statusCode = 200) },
            ),
        )
        val service = JvmBitwardenSendService(transport)
        val challenge = assertIs<BitwardenLoginResult.ChallengeRequired>(
            service.beginLogin("https://vault.bitwarden.com", fixture.email, "master-password"),
        ).challenge

        assertTrue(service.requestEmailCode(challenge.pendingSessionId))

        val request = transport.requests[2]
        assertEquals("https://api.bitwarden.com/two-factor/send-email-login", request.url)
        val body = request.body!!.decodeToString()
        assertTrue(body.contains("masterPasswordHash"))
        assertTrue(body.contains("alice@example.com"))
        assertFalse(body.contains("master-password"))
        fixture.clear()
    }

    @Test
    fun captchaChallengeCanBeRetriedWithManualResponse() = runTest {
        val fixture = loginFixture("alice@example.com", "master-password")
        val transport = QueueTransport(
            mutableListOf(
                { jsonResponse(buildJsonObject { put("Kdf", 0); put("KdfIterations", 1) }) },
                {
                    jsonResponse(
                        buildJsonObject {
                            put("error", "invalid_grant")
                            put("error_description", "Captcha required")
                            put("HCaptcha_SiteKey", "site-key")
                        },
                        status = 400,
                    )
                },
                { jsonResponse(buildJsonObject { put("Kdf", 0); put("KdfIterations", 1) }) },
                {
                    jsonResponse(
                        buildJsonObject {
                            put("access_token", "captcha-access")
                            put("refresh_token", "captcha-refresh")
                            put("expires_in", 3600)
                            put("Key", fixture.protectedVaultKey)
                        },
                    )
                },
            ),
        )
        val service = JvmBitwardenSendService(transport)

        val captcha = assertIs<BitwardenLoginResult.CaptchaRequired>(
            service.beginLogin("https://vault.bitwarden.com", fixture.email, "master-password"),
        )
        assertEquals("site-key", captcha.siteKey)

        val ready = assertIs<BitwardenLoginResult.Ready>(
            service.beginLogin(
                vaultUrl = "https://vault.bitwarden.com",
                email = fixture.email,
                password = "master-password",
                captchaResponse = "captcha-token-123",
            ),
        )
        assertEquals("captcha-access", ready.connection.accessToken)
        assertTrue(transport.requests[3].body!!.decodeToString().contains("captchaResponse=captcha-token-123"))
        fixture.clear()
    }

    @Test
    fun syncDecryptsTextSendsAndRefreshesExpiredAccessToken() = runTest {
        val vaultKey = deterministicVaultKey()
        val sendJson = encryptedTextSend(vaultKey, "send-1", "access-1", "Shared secret", "hello")
        val transport = QueueTransport(
            mutableListOf(
                {
                    jsonResponse(
                        buildJsonObject {
                            put("access_token", "new-access")
                            put("refresh_token", "new-refresh")
                            put("expires_in", 3600)
                        },
                    )
                },
                {
                    jsonResponse(
                        buildJsonObject {
                            put("Profile", buildJsonObject { put("Premium", true) })
                            put("Sends", kotlinx.serialization.json.buildJsonArray { add(sendJson) })
                        },
                    )
                },
            ),
        )
        val service = JvmBitwardenSendService(transport, nowEpochMillis = { 10_000L })
        val connection = connection(vaultKey).copy(
            accessTokenExpiresAtEpochMillis = 1L,
            refreshToken = "old-refresh",
        )

        val result = service.sync(connection)

        assertEquals("new-access", result.connection.accessToken)
        assertTrue(result.connection.premium)
        assertEquals("Shared secret", result.items.single().name)
        assertEquals("hello", result.items.single().textContent)
        assertTrue(result.items.single().shareUrl.startsWith("https://send.bitwarden.com/#/send/access-1/"))
        assertFalse(transport.requests[0].url.contains("old-refresh"))
        assertEquals("Bearer new-access", transport.requests[1].headers["Authorization"])
        vaultKey.clear()
    }

    @Test
    fun createAndDeleteTextSendUseEncryptedPayloadsAndServerResults() = runTest {
        val vaultKey = deterministicVaultKey()
        val requests = mutableListOf<BitwardenHttpRequest>()
        val transport = BitwardenHttpTransport { request ->
            requests += request.copy(body = request.body?.copyOf())
            when {
                request.method == "POST" && request.url.endsWith("/sends") -> {
                    val submitted = json.parseToJsonElement(request.body!!.decodeToString()).jsonObject
                    val returned = JsonObject(
                        (submitted - "file") + mapOf(
                            "Id" to JsonPrimitive("created-send"),
                            "AccessId" to JsonPrimitive("created-access"),
                            "RevisionDate" to JsonPrimitive("2026-07-28T00:00:00Z"),
                            "AccessCount" to JsonPrimitive(0),
                        ),
                    )
                    jsonResponse(returned)
                }
                request.method == "DELETE" && request.url.endsWith("/sends/created-send") ->
                    BitwardenHttpResponse(204)
                else -> error("Unexpected request: ${request.method} ${request.url}")
            }
        }
        val service = JvmBitwardenSendService(transport, nowEpochMillis = { 100_000L })
        val connection = connection(vaultKey)

        val created = service.createTextSend(
            connection = connection,
            draft = BitwardenTextSendDraft(
                name = "Release secret",
                text = "plaintext body",
                notes = "private note",
                password = "access-password",
                maxAccessCount = 3,
                validDays = 7,
                hideEmail = true,
                hideText = true,
            ),
            nowEpochMillis = 100_000L,
        )

        assertEquals("created-send", created.item.id)
        assertEquals("Release secret", created.item.name)
        assertEquals("plaintext body", created.item.textContent)
        val submittedBody = requests.first().body!!.decodeToString()
        assertFalse(submittedBody.contains("Release secret"))
        assertFalse(submittedBody.contains("plaintext body"))
        assertFalse(submittedBody.contains("access-password"))
        assertTrue(submittedBody.contains("\"hideEmail\":true"))

        service.deleteSend(created.connection, created.item.id)
        assertEquals("DELETE", requests.last().method)
        assertEquals("Bearer access", requests.last().headers["Authorization"])
        vaultKey.clear()
    }

    @Test
    fun createFileSendEncryptsMetadataAndContentBeforeDirectUpload() = runTest {
        val vaultKey = deterministicVaultKey()
        val requests = mutableListOf<BitwardenHttpRequest>()
        val transport = BitwardenHttpTransport { request ->
            requests += request.copy(body = request.body?.copyOf())
            when {
                request.url.endsWith("/sends/file/v2") -> {
                    val submitted = json.parseToJsonElement(request.body!!.decodeToString()).jsonObject
                    val send = buildJsonObject {
                        submitted.forEach { (key, value) -> if (!key.equals("file", ignoreCase = true)) put(key, value) }
                        put("Id", "file-send")
                        put("AccessId", "file-access")
                        put("RevisionDate", "2026-08-01T00:00:00Z")
                        put("AccessCount", 0)
                        put("File", buildJsonObject {
                            submitted.getValue("file").jsonObject.forEach { (key, value) -> put(key, value) }
                            put("Id", "file-id")
                            put("Size", "65")
                        })
                    }
                    jsonResponse(
                        buildJsonObject {
                            put("FileUploadType", 0)
                            put("SendResponse", send)
                        },
                    )
                }
                request.url.endsWith("/sends/file-send/file/file-id") -> BitwardenHttpResponse(201)
                else -> error("Unexpected request: ${request.method} ${request.url}")
            }
        }
        val service = JvmBitwardenSendService(transport, nowEpochMillis = { 100_000L })
        val plaintext = "private file payload".encodeToByteArray()

        val created = service.createFileSend(
            connection(vaultKey),
            BitwardenFileSendDraft(
                name = "Private archive",
                fileName = "secrets.txt",
                fileBytes = plaintext,
                notes = "do not expose",
                password = "download-password",
            ),
            nowEpochMillis = 100_000L,
        )

        assertEquals("file-send", created.item.id)
        assertEquals("secrets.txt", created.item.fileName)
        val metadataBody = requests[0].body!!.decodeToString()
        assertFalse(metadataBody.contains("Private archive"))
        assertFalse(metadataBody.contains("secrets.txt"))
        assertFalse(metadataBody.contains("do not expose"))
        assertFalse(metadataBody.contains("download-password"))
        val upload = requests[1]
        assertTrue(upload.headers["Content-Type"].orEmpty().startsWith("multipart/form-data; boundary="))
        assertFalse(upload.body!!.decodeToString().contains("private file payload"))
        vaultKey.clear()
        plaintext.fill(0)
    }

    @Test
    fun failedFileUploadRetainsServerRecordWithoutAutomaticDeleteOrReplay() = runTest {
        val vaultKey = deterministicVaultKey()
        val requests = mutableListOf<BitwardenHttpRequest>()
        val transport = BitwardenHttpTransport { request ->
            requests += request.copy(body = request.body?.copyOf())
            when {
                request.url.endsWith("/sends/file/v2") -> {
                    val submitted = json.parseToJsonElement(request.body!!.decodeToString()).jsonObject
                    jsonResponse(buildJsonObject {
                        put("FileUploadType", 1)
                        put("Url", "https://blob.example.test/upload")
                        put("SendResponse", buildJsonObject {
                            submitted.forEach { (key, value) -> if (!key.equals("file", ignoreCase = true)) put(key, value) }
                            put("Id", "rollback-send")
                            put("AccessId", "rollback-access")
                            put("File", buildJsonObject { put("Id", "rollback-file") })
                        })
                    })
                }
                request.url == "https://blob.example.test/upload" -> BitwardenHttpResponse(500)
                request.method == "DELETE" && request.url.endsWith("/sends/rollback-send") -> BitwardenHttpResponse(204)
                else -> error("Unexpected request: ${request.method} ${request.url}")
            }
        }
        val service = JvmBitwardenSendService(transport)

        assertTrue(runCatching {
            service.createFileSend(
                connection(vaultKey),
                BitwardenFileSendDraft("Archive", "archive.bin", byteArrayOf(1, 2, 3)),
                100_000L,
            )
        }.isFailure)
        assertEquals(2, requests.size)
        assertEquals("PUT", requests.last().method)
        assertFalse(requests.any { it.method == "DELETE" })
        vaultKey.clear()
    }

    @Test
    fun insecureSelfHostedServerIsRejectedBeforeNetworkAccess() = runTest {
        var requests = 0
        val service = JvmBitwardenSendService(BitwardenHttpTransport {
            requests++
            error("network should not be reached")
        })

        val result = assertIs<BitwardenLoginResult.Failure>(
            service.beginLogin("http://vault.example.com", "alice@example.com", "password"),
        )

        assertTrue(result.message.contains("HTTPS"))
        assertEquals(0, requests)
    }

    @Test fun editPreservesOpaqueFieldsAndWhitespaceThenRejectsChangedRevisionBeforePut() = runTest {
        val key = deterministicVaultKey()
        var remote = JsonObject(encryptedTextSend(key, "edit-send", "access", "Original", " Original text ") +
            ("extension" to buildJsonObject { put("mustKeep", "opaque") }))
        val requests = mutableListOf<String>()
        val service = JvmBitwardenSendService(BitwardenHttpTransport { request ->
            requests += request.method
            when {
                request.url.contains("/sync") -> jsonResponse(buildJsonObject { put("sends", kotlinx.serialization.json.JsonArray(listOf(remote))) })
                request.method == "GET" -> jsonResponse(remote)
                request.method == "PUT" -> {
                    val body = json.parseToJsonElement(request.body!!.decodeToString()).jsonObject
                    assertEquals(remote["extension"], body["extension"])
                    assertFalse(request.body.decodeToString().contains(" edited secret "))
                    remote = body; jsonResponse(remote)
                }
                else -> error("unexpected mutation")
            }
        })
        val connection = connection(key)
        val original = service.sync(connection).items.single()
        val draft = BitwardenSendEditDraft("Edited", " edited secret \n", " notes ", true, true, true,
            4, 100_000 + 7 * 86_400_000L, 100_000 + 6 * 86_400_000L)
        val result = service.editSend(connection, original, draft, 100_000)
        assertEquals(draft.text, result.item.textContent)
        assertEquals(draft.notes, result.item.notes)
        val before = requests.count { it == "PUT" }
        assertTrue(runCatching { service.editSend(connection, original, draft, 100_000) }.isFailure)
        assertEquals(before, requests.count { it == "PUT" })
        assertEquals(original.keyBase64, result.item.keyBase64)
        key.clear()
    }

    private fun loginFixture(email: String, password: String): LoginFixture {
        val masterKey = JvmBitwardenCrypto.deriveMasterKeyPbkdf2(password, email.lowercase(), 1)
        val stretched = JvmBitwardenCrypto.stretchMasterKey(masterKey)
        val vaultKey = deterministicVaultKey()
        val rawVaultKey = vaultKey.encKey + vaultKey.macKey
        val protectedKey = try {
            JvmBitwardenCrypto.encrypt(rawVaultKey, stretched)
        } finally {
            rawVaultKey.fill(0)
            masterKey.fill(0)
            stretched.clear()
        }
        return LoginFixture(email, vaultKey, protectedKey)
    }

    private fun deterministicVaultKey() = JvmBitwardenCrypto.SymmetricKey(
        encKey = ByteArray(32) { (it + 1).toByte() },
        macKey = ByteArray(32) { (it + 33).toByte() },
    )

    private fun connection(vaultKey: JvmBitwardenCrypto.SymmetricKey) = BitwardenSendConnection(
        vaultUrl = "https://vault.bitwarden.com",
        identityUrl = "https://identity.bitwarden.com",
        apiUrl = "https://api.bitwarden.com",
        email = "alice@example.com",
        deviceIdentifier = "device",
        accessToken = "access",
        refreshToken = "refresh",
        accessTokenExpiresAtEpochMillis = Long.MAX_VALUE,
        vaultKeyBase64 = JvmBitwardenCrypto.encodeKey(vaultKey),
        premium = true,
    )

    private fun encryptedTextSend(
        vaultKey: JvmBitwardenCrypto.SymmetricKey,
        id: String,
        accessId: String,
        name: String,
        text: String,
    ): JsonObject {
        val keyMaterial = ByteArray(16) { (it + 7).toByte() }
        val sendKey = JvmBitwardenCrypto.deriveSendKey(keyMaterial)
        val encryptedKey = JvmBitwardenCrypto.encrypt(keyMaterial, vaultKey)
        return try {
            buildJsonObject {
                put("Id", id)
                put("AccessId", accessId)
                put("Key", encryptedKey)
                put("Type", 0)
                put("Name", JvmBitwardenCrypto.encryptString(name, sendKey))
                put("Text", buildJsonObject {
                    put("Text", JvmBitwardenCrypto.encryptString(text, sendKey))
                    put("Hidden", false)
                })
                put("RevisionDate", "2026-07-28T00:00:00Z")
                put("DeletionDate", "2026-08-05T00:00:00Z")
            }
        } finally {
            keyMaterial.fill(0)
            sendKey.clear()
        }
    }

    private fun jsonResponse(value: JsonObject, status: Int = 200) = BitwardenHttpResponse(
        statusCode = status,
        body = json.encodeToString(JsonObject.serializer(), value).encodeToByteArray(),
    )

    private class QueueTransport(
        private val responses: MutableList<(BitwardenHttpRequest) -> BitwardenHttpResponse>,
    ) : BitwardenHttpTransport {
        val requests = mutableListOf<BitwardenHttpRequest>()

        override suspend fun execute(request: BitwardenHttpRequest): BitwardenHttpResponse {
            requests += request.copy(body = request.body?.copyOf())
            return responses.removeAt(0)(request)
        }
    }

    private data class LoginFixture(
        val email: String,
        val vaultKey: JvmBitwardenCrypto.SymmetricKey,
        val protectedVaultKey: String,
    ) {
        fun clear() = vaultKey.clear()
    }
}
