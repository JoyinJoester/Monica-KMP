package com.monicapass.kmp.send

import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URLEncoder
import java.time.Instant
import java.util.Base64
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

internal data class BitwardenHttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
    val maxResponseBytes: Int? = null,
    val allowBodyWrite: (() -> Boolean)? = null,
)

internal data class BitwardenHttpResponse(
    val statusCode: Int,
    val headers: Map<String, List<String>> = emptyMap(),
    val body: ByteArray = ByteArray(0),
) {
    val isSuccessful: Boolean
        get() = statusCode in 200..299

    val isRedirect: Boolean
        get() = statusCode in 300..399
}

internal fun interface BitwardenHttpTransport {
    suspend fun execute(request: BitwardenHttpRequest): BitwardenHttpResponse
}

/** Each request is cancellable; redirects, authentication retries and connection retries are disabled. */
internal class JvmBitwardenHttpTransport(
    connectTimeoutMillis: Int = 15_000,
    readTimeoutMillis: Int = 45_000,
    private val maxResponseBytes: Int = 64 * 1024 * 1024,
    client: okhttp3.OkHttpClient? = null,
) : BitwardenHttpTransport {
    private val httpClient by lazy {
        (client?.newBuilder() ?: okhttp3.OkHttpClient.Builder())
            .followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).authenticator(okhttp3.Authenticator.NONE)
            .proxyAuthenticator(okhttp3.Authenticator.NONE).cookieJar(okhttp3.CookieJar.NO_COOKIES)
            .connectTimeout(connectTimeoutMillis.toLong(), java.util.concurrent.TimeUnit.MILLISECONDS)
            .readTimeout(readTimeoutMillis.toLong(), java.util.concurrent.TimeUnit.MILLISECONDS)
            .callTimeout((connectTimeoutMillis + readTimeoutMillis).toLong(), java.util.concurrent.TimeUnit.MILLISECONDS)
            .build()
    }

    override suspend fun execute(request: BitwardenHttpRequest): BitwardenHttpResponse {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        val responseLimit = request.maxResponseBytes?.also { require(it > 0) }?.coerceAtMost(maxResponseBytes) ?: maxResponseBytes
        val uri = URI(request.url)
        require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null && uri.fragment == null) {
            "Bitwarden requests require a credential-free HTTPS URL"
        }
        val builder = okhttp3.Request.Builder().url(request.url)
        request.headers.forEach { (name, value) -> builder.header(name, value) }
        val method = request.method.uppercase()
        // First use loads the platform trust store. Keep it off the UI thread and out of local startup.
        val client = withContext(Dispatchers.IO) { httpClient }
        val outgoing = request.body?.copyOf()
        val payload = outgoing?.toRequestBody() ?: if (method !in setOf("GET", "HEAD")) ByteArray(0).toRequestBody() else null
        builder.method(method, payload?.let { original -> object : okhttp3.RequestBody() {
            override fun contentType() = original.contentType()
            override fun contentLength() = original.contentLength()
            override fun writeTo(sink: okio.BufferedSink) {
                if (request.allowBodyWrite?.invoke() == false) throw java.io.IOException("Request expired")
                original.writeTo(sink)
            }
            override fun isOneShot() = true
        } })
        val call = client.newCall(builder.build())
        return kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, failure: java.io.IOException) {
                    outgoing?.fill(0)
                    continuation.resumeWith(Result.failure(failure))
                }
                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    try {
                        val result = response.use {
                            val input = it.body
                            require(input == null || input.contentLength() <= responseLimit) { "Bitwarden response exceeds the size limit" }
                            val bytes = input?.byteStream()?.use { stream ->
                                val output = object : ByteArrayOutputStream() { fun clear() { buf.fill(0); reset() } }
                                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                                try {
                                    while (true) {
                                        if (!continuation.isActive) throw CancellationException("Bitwarden request revoked")
                                        val count = stream.read(buffer)
                                        if (count < 0) break
                                        require(output.size().toLong() + count <= responseLimit) { "Bitwarden response exceeds the size limit" }
                                        output.write(buffer, 0, count)
                                    }
                                    output.toByteArray()
                                } finally { buffer.fill(0); output.clear() }
                            } ?: ByteArray(0)
                            BitwardenHttpResponse(it.code, it.headers.toMultimap(), bytes)
                        }
                        continuation.resume(result) { _, value, _ -> value.body.fill(0) }
                    } catch (failure: Throwable) { continuation.resumeWith(Result.failure(failure)) }
                    finally { outgoing?.fill(0) }
                }
            })
        }
    }
}

internal class JvmBitwardenSendService(
    private val transport: BitwardenHttpTransport = JvmBitwardenHttpTransport(),
    private val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    },
    private val nowEpochMillis: () -> Long = System::currentTimeMillis,
) : BitwardenSendService {
    private data class ServerUrls(
        val vault: String,
        val identity: String,
        val api: String,
    )

    private data class PendingLogin(
        val urls: ServerUrls,
        val email: String,
        val passwordHash: String,
        val deviceIdentifier: String,
        val stretchedKey: JvmBitwardenCrypto.SymmetricKey,
        val providers: List<Int>,
        val newDeviceVerification: Boolean,
        val passwordVerification: BitwardenPasswordVerification,
    ) {
        fun clear() = stretchedKey.clear()
    }

    private val pendingLogins = ConcurrentHashMap<String, PendingLogin>()

    override suspend fun beginLogin(
        vaultUrl: String,
        email: String,
        password: String,
        captchaResponse: String?,
    ): BitwardenLoginResult {
        val normalizedEmail = email.trim()
        if (normalizedEmail.isBlank() || password.isBlank()) {
            return BitwardenLoginResult.Failure("Bitwarden email and master password are required", retryable = false)
        }
        var masterKey: ByteArray? = null
        var stretchedKey: JvmBitwardenCrypto.SymmetricKey? = null
        return try {
            val urls = inferServerUrls(vaultUrl)
            val preLogin = executeJson(
                BitwardenHttpRequest(
                    method = "POST",
                    url = "${urls.identity}/accounts/prelogin",
                    headers = jsonHeaders(urls.vault),
                    body = json.encodeToString(
                        JsonObject.serializer(),
                        buildJsonObject { put("email", normalizedEmail) },
                    ).encodeToByteArray(),
                ),
            )
            val kdfType = preLogin.int("kdf", "Kdf") ?: KDF_PBKDF2
            val iterations = preLogin.int("kdfIterations", "KdfIterations")
                ?.takeIf { it > 0 }
                ?: if (kdfType == KDF_ARGON2ID) 3 else 600_000
            val memory = preLogin.int("kdfMemory", "KdfMemory")?.takeIf { it > 0 } ?: 64
            val parallelism = preLogin.int("kdfParallelism", "KdfParallelism")?.takeIf { it > 0 } ?: 4
            val emailSalt = normalizedEmail.lowercase(Locale.ROOT)
            masterKey = when (kdfType) {
                KDF_PBKDF2 -> JvmBitwardenCrypto.deriveMasterKeyPbkdf2(password, emailSalt, iterations)
                KDF_ARGON2ID -> JvmBitwardenCrypto.deriveMasterKeyArgon2(
                    password = password,
                    salt = emailSalt,
                    iterations = iterations,
                    memoryMb = memory,
                    parallelism = parallelism,
                )
                else -> return BitwardenLoginResult.Failure("Unsupported Bitwarden KDF type: $kdfType", retryable = false)
            }
            val passwordHash = JvmBitwardenCrypto.deriveMasterPasswordHash(masterKey, password)
            stretchedKey = JvmBitwardenCrypto.stretchMasterKey(masterKey)
            val deviceIdentifier = UUID.randomUUID().toString()
            val response = execute(
                BitwardenHttpRequest(
                    method = "POST",
                    url = "${urls.identity}/connect/token",
                    headers = tokenHeaders(urls.vault, normalizedEmail),
                    body = formEncode(
                        buildMap {
                            put("grant_type", "password")
                            put("username", normalizedEmail)
                            put("password", passwordHash)
                            put("scope", "api offline_access")
                            put("client_id", "desktop")
                            put("deviceIdentifier", deviceIdentifier)
                            put("deviceType", "8")
                            put("deviceName", "linux")
                            captchaResponse?.trim()?.takeIf(String::isNotBlank)?.let { put("captchaResponse", it) }
                        },
                    ),
                ),
            )
            val result = handleInitialTokenResponse(
                response = response,
                urls = urls,
                email = normalizedEmail,
                passwordHash = passwordHash,
                deviceIdentifier = deviceIdentifier,
                stretchedKey = stretchedKey,
                passwordVerification = BitwardenPasswordVerification(kdfType, iterations, memory, parallelism),
            )
            result
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Throwable) {
            BitwardenLoginResult.Failure(failure.message ?: "Bitwarden login failed")
        } finally {
            masterKey?.fill(0)
            stretchedKey?.clear()
        }
    }

    override suspend fun submitTwoFactor(
        pendingSessionId: String,
        code: String,
        provider: Int,
        remember: Boolean,
    ): BitwardenLoginResult {
        val pending = pendingLogins[pendingSessionId]
            ?: return BitwardenLoginResult.Failure("Bitwarden login session expired", retryable = false)
        if (code.isBlank()) return BitwardenLoginResult.Failure("Bitwarden verification code is required", retryable = false)
        if (provider !in pending.providers) {
            return BitwardenLoginResult.Failure("Unsupported Bitwarden verification method", retryable = false)
        }
        return try {
            val form = buildMap {
                put("grant_type", "password")
                put("username", pending.email)
                put("password", pending.passwordHash)
                put("scope", "api offline_access")
                put("client_id", "desktop")
                put("deviceIdentifier", pending.deviceIdentifier)
                put("deviceType", "8")
                put("deviceName", "linux")
                if (provider == BitwardenSendService.PROVIDER_NEW_DEVICE_EMAIL) {
                    put("newDeviceOtp", code.trim())
                } else {
                    put("twoFactorToken", code.trim())
                    put("twoFactorProvider", provider.toString())
                    put("twoFactorRemember", if (remember) "1" else "0")
                }
            }
            val response = execute(
                BitwardenHttpRequest(
                    method = "POST",
                    url = "${pending.urls.identity}/connect/token",
                    headers = tokenHeaders(pending.urls.vault, pending.email),
                    body = formEncode(form),
                ),
            )
            val root = parseObject(response.body)
            if (response.isSuccessful && !root.string("access_token").isNullOrBlank()) {
                val ready = buildConnection(root, pending.urls, pending.email, pending.deviceIdentifier, pending.stretchedKey)
                pendingLogins.remove(pendingSessionId)?.clear()
                BitwardenLoginResult.Ready(ready, pending.passwordVerification.copy(keyEnvelope = root.string("key", "Key").orEmpty()))
            } else {
                BitwardenLoginResult.Failure(tokenErrorMessage(root, response.statusCode))
            }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Throwable) {
            BitwardenLoginResult.Failure(failure.message ?: "Bitwarden verification failed")
        }
    }

    override suspend fun requestEmailCode(pendingSessionId: String): Boolean {
        val pending = pendingLogins[pendingSessionId] ?: return false
        if (BitwardenSendService.PROVIDER_EMAIL !in pending.providers) return false
        val body = json.encodeToString(
            JsonObject.serializer(),
            buildJsonObject {
                put("deviceIdentifier", pending.deviceIdentifier)
                put("email", pending.email)
                put("masterPasswordHash", pending.passwordHash)
            },
        ).encodeToByteArray()
        return try {
            execute(
                BitwardenHttpRequest(
                    method = "POST",
                    url = "${pending.urls.api}/two-factor/send-email-login",
                    headers = jsonHeaders(pending.urls.vault),
                    body = body,
                ),
            ).isSuccessful
        } finally {
            body.fill(0)
        }
    }

    override suspend fun sync(connection: BitwardenSendConnection): BitwardenSendSyncResult {
        val (authorized, response) = authorizedRequest(connection) { current ->
            BitwardenHttpRequest(
                method = "GET",
                url = "${current.apiUrl}/sync?excludeDomains=true",
                headers = authorizedHeaders(current),
            )
        }
        require(response.isSuccessful && !response.isRedirect) {
            "Bitwarden Send sync failed: HTTP ${response.statusCode}"
        }
        val root = parseObject(response.body)
        return projectSync(authorized, root)
    }

    internal fun projectSync(authorized: BitwardenSendConnection, root: JsonObject): BitwardenSendSyncResult {
        val rawSends = (root["sends"] ?: root["Sends"]) as? JsonArray
            ?: error("Bitwarden returned an incomplete Send collection")
        val vaultKey = JvmBitwardenCrypto.decodeKey(authorized.vaultKeyBase64)
        val items = try {
            rawSends.map { value ->
                val source = value as? JsonObject ?: error("Bitwarden returned an invalid Send")
                mapSend(authorized.vaultUrl, source, vaultKey) ?: error("Bitwarden returned an unreadable Send")
            }
        } finally {
            vaultKey.clear()
        }
        val profile = root.obj("profile", "Profile")
        val premium = profile?.boolean("premium", "Premium") == true ||
            profile?.boolean("premiumFromOrganization", "PremiumFromOrganization") == true
        return BitwardenSendSyncResult(
            connection = authorized.copy(premium = premium),
            items = items.sortedByDescending { parseInstant(it.revisionDate) ?: 0L },
        )
    }

    override suspend fun createTextSend(
        connection: BitwardenSendConnection,
        draft: BitwardenTextSendDraft,
        nowEpochMillis: Long,
    ): BitwardenSendCreateResult {
        require(draft.canCreate) { "Bitwarden text Send fields are invalid" }
        val days = draft.validDays.coerceIn(1, 30)
        val expiration = nowEpochMillis + days * DAY_MILLIS
        val deletion = nowEpochMillis + (days + 1).coerceAtMost(31) * DAY_MILLIS
        val vaultKey = JvmBitwardenCrypto.decodeKey(connection.vaultKeyBase64)
        val keyMaterial = JvmBitwardenCrypto.generateSendKeyMaterial()
        val sendKey = JvmBitwardenCrypto.deriveSendKey(keyMaterial)
        val requestJson = try {
            buildJsonObject {
                put("key", JvmBitwardenCrypto.encrypt(keyMaterial, vaultKey))
                put("type", BitwardenSendItem.TYPE_TEXT)
                put("name", JvmBitwardenCrypto.encryptString(draft.name.trim(), sendKey))
                draft.notes.trim().takeIf(String::isNotBlank)?.let {
                    put("notes", JvmBitwardenCrypto.encryptString(it, sendKey))
                }
                draft.password.takeIf(String::isNotBlank)?.let {
                    put("password", JvmBitwardenCrypto.hashSendPassword(it, keyMaterial))
                }
                put("disabled", false)
                put("hideEmail", draft.hideEmail)
                put("deletionDate", Instant.ofEpochMilli(deletion).toString())
                put("expirationDate", Instant.ofEpochMilli(expiration).toString())
                draft.maxAccessCount?.takeIf { it > 0 }?.let { put("maxAccessCount", it) }
                put(
                    "text",
                    buildJsonObject {
                        put("text", JvmBitwardenCrypto.encryptString(draft.text, sendKey))
                        put("hidden", draft.hideText)
                    },
                )
            }
        } finally {
            vaultKey.clear()
            sendKey.clear()
        }
        val body = json.encodeToString(JsonObject.serializer(), requestJson).encodeToByteArray()
        return try {
            val (authorized, response) = authorizedRequest(connection) { current ->
                BitwardenHttpRequest(
                    method = "POST",
                    url = "${current.apiUrl}/sends",
                    headers = authorizedHeaders(current) + ("Content-Type" to "application/json"),
                    body = body,
                )
            }
            require(response.isSuccessful && !response.isRedirect) {
                "Bitwarden Send creation failed: HTTP ${response.statusCode}"
            }
            val returned = parseObject(response.body)
            val mappedVaultKey = JvmBitwardenCrypto.decodeKey(authorized.vaultKeyBase64)
            val mapped = try {
                mapSend(authorized.vaultUrl, returned, mappedVaultKey)
            } finally {
                mappedVaultKey.clear()
            } ?: error("Bitwarden created the Send but returned an unreadable response")
            BitwardenSendCreateResult(authorized, mapped)
        } finally {
            body.fill(0)
            keyMaterial.fill(0)
        }
    }

    override suspend fun createFileSend(
        connection: BitwardenSendConnection,
        draft: BitwardenFileSendDraft,
        nowEpochMillis: Long,
    ): BitwardenSendCreateResult {
        require(connection.premium) { "Bitwarden file Sends require a Premium account" }
        require(draft.canCreate) { "Bitwarden file Send fields are invalid" }
        val days = draft.validDays.coerceIn(1, 30)
        val expiration = nowEpochMillis + days * DAY_MILLIS
        val deletion = nowEpochMillis + (days + 1).coerceAtMost(31) * DAY_MILLIS
        val vaultKey = JvmBitwardenCrypto.decodeKey(connection.vaultKeyBase64)
        val keyMaterial = JvmBitwardenCrypto.generateSendKeyMaterial()
        val sendKey = JvmBitwardenCrypto.deriveSendKey(keyMaterial)
        var encryptedFile: ByteArray? = null
        var authorizedConnection = connection
        return try {
            encryptedFile = JvmBitwardenCrypto.encryptFile(draft.fileBytes, sendKey)
            require(encryptedFile.size <= BitwardenFileSendDraft.MAX_FILE_BYTES) {
                "Encrypted Bitwarden file Send exceeds the 32 MiB client limit"
            }
            val encryptedFileName = JvmBitwardenCrypto.encryptString(draft.fileName.trim(), sendKey)
            val requestJson = buildJsonObject {
                put("key", JvmBitwardenCrypto.encrypt(keyMaterial, vaultKey))
                put("type", BitwardenSendItem.TYPE_FILE)
                put("fileLength", encryptedFile.size)
                put("name", JvmBitwardenCrypto.encryptString(draft.name.trim(), sendKey))
                draft.notes.trim().takeIf(String::isNotBlank)?.let {
                    put("notes", JvmBitwardenCrypto.encryptString(it, sendKey))
                }
                draft.password.takeIf(String::isNotBlank)?.let {
                    put("password", JvmBitwardenCrypto.hashSendPassword(it, keyMaterial))
                }
                put("disabled", false)
                put("hideEmail", draft.hideEmail)
                put("deletionDate", Instant.ofEpochMilli(deletion).toString())
                put("expirationDate", Instant.ofEpochMilli(expiration).toString())
                draft.maxAccessCount?.takeIf { it > 0 }?.let { put("maxAccessCount", it) }
                put("file", buildJsonObject { put("fileName", encryptedFileName) })
            }
            val metadataBody = json.encodeToString(JsonObject.serializer(), requestJson).encodeToByteArray()
            val createResponse = try {
                authorizedRequest(connection) { current ->
                    BitwardenHttpRequest(
                        method = "POST",
                        url = "${current.apiUrl}/sends/file/v2",
                        headers = authorizedHeaders(current) + ("Content-Type" to "application/json"),
                        body = metadataBody,
                    )
                }
            } finally {
                metadataBody.fill(0)
            }
            authorizedConnection = createResponse.first
            val response = createResponse.second
            require(response.isSuccessful && !response.isRedirect) {
                "Bitwarden file Send creation failed: HTTP ${response.statusCode}"
            }
            val uploadData = parseObject(response.body)
            val sendResponse = uploadData.obj("sendResponse", "SendResponse")
                ?: error("Bitwarden file Send response has no Send data")
            val sendId = sendResponse.string("id", "Id")?.takeIf(String::isNotBlank)
                ?: error("Bitwarden file Send response has no Send ID")
            val fileId = sendResponse.obj("file", "File")?.string("id", "Id")?.takeIf(String::isNotBlank)
                ?: error("Bitwarden file Send response has no file ID")
            uploadFileSend(
                connection = authorizedConnection,
                sendId = sendId,
                fileId = fileId,
                encryptedFileName = encryptedFileName,
                encryptedFile = encryptedFile,
                uploadType = uploadData.int("fileUploadType", "FileUploadType") ?: FILE_UPLOAD_DIRECT,
                uploadUrl = uploadData.string("url", "Url"),
            )
            val mappedVaultKey = JvmBitwardenCrypto.decodeKey(authorizedConnection.vaultKeyBase64)
            val mapped = try {
                mapSend(authorizedConnection.vaultUrl, sendResponse, mappedVaultKey)
            } finally {
                mappedVaultKey.clear()
            } ?: error("Bitwarden created the file Send but returned an unreadable response")
            BitwardenSendCreateResult(authorizedConnection, mapped)
        } finally {
            encryptedFile?.fill(0)
            vaultKey.clear()
            sendKey.clear()
            keyMaterial.fill(0)
        }
    }

    override suspend fun deleteSend(
        connection: BitwardenSendConnection,
        sendId: String,
    ): BitwardenSendConnection {
        require(sendId.matches(SAFE_ID)) { "Bitwarden Send ID is invalid" }
        val (authorized, response) = authorizedRequest(connection) { current ->
            BitwardenHttpRequest(
                method = "DELETE",
                url = "${current.apiUrl}/sends/$sendId",
                headers = authorizedHeaders(current),
            )
        }
        require(response.isSuccessful && !response.isRedirect) {
            "Bitwarden Send deletion failed: HTTP ${response.statusCode}"
        }
        return authorized
    }

    override suspend fun editSend(connection: BitwardenSendConnection, expected: BitwardenSendItem,
        draft: BitwardenSendEditDraft, nowEpochMillis: Long): BitwardenSendCreateResult {
        require(expected.id.matches(SAFE_ID) && expected.encryptedJson.isNotBlank())
        require(draft.valid(nowEpochMillis, expected.isTextType))
        require(expected.type in setOf(BitwardenSendItem.TYPE_TEXT, BitwardenSendItem.TYPE_FILE))
        val baseline = json.parseToJsonElement(expected.encryptedJson).jsonObject
        val (authorized, observed) = authorizedRequest(connection) { current ->
            BitwardenHttpRequest("GET", "${current.apiUrl}/sends/${expected.id}", authorizedHeaders(current))
        }
        require(observed.isSuccessful && !observed.isRedirect)
        val current = parseObject(observed.body)
        fun normalized(value: JsonObject) = value.entries.associate { it.key.lowercase() to it.value }
            .filterKeys { it != "accesscount" }
        require(normalized(current) == normalized(baseline)) { "Send changed; refresh before editing" }
        val keyMaterial = Base64.getDecoder().decode(expected.keyBase64)
        val key = JvmBitwardenCrypto.deriveSendKey(keyMaterial)
        val patch = try {
            val values = current.toMutableMap()
            fun put(name: String, value: JsonElement) {
                values.keys.filter { it.equals(name, true) }.forEach(values::remove)
                values[name] = value
            }
            put("name", JsonPrimitive(JvmBitwardenCrypto.encryptString(draft.name.trim(), key)))
            put("notes", JsonPrimitive(JvmBitwardenCrypto.encryptString(draft.notes, key)))
            put("password", if (draft.passwordAction == SendPasswordAction.REPLACE)
                JsonPrimitive(JvmBitwardenCrypto.hashSendPassword(draft.password, keyMaterial)) else kotlinx.serialization.json.JsonNull)
            put("disabled", JsonPrimitive(draft.disabled)); put("hideEmail", JsonPrimitive(draft.hideEmail))
            put("maxAccessCount", draft.maxAccessCount?.let(::JsonPrimitive) ?: kotlinx.serialization.json.JsonNull)
            put("deletionDate", JsonPrimitive(Instant.ofEpochMilli(draft.deletionAtEpochMillis).toString()))
            put("expirationDate", draft.expirationAtEpochMillis?.let { JsonPrimitive(Instant.ofEpochMilli(it).toString()) } ?: kotlinx.serialization.json.JsonNull)
            if (expected.isTextType) {
                val text = (current.obj("text") ?: error("Missing Send text")).toMutableMap()
                text.keys.filter { it.equals("text", true) || it.equals("hidden", true) }.forEach(text::remove)
                text["text"] = JsonPrimitive(JvmBitwardenCrypto.encryptString(draft.text, key))
                text["hidden"] = JsonPrimitive(draft.hideText)
                put("text", JsonObject(text))
            }
            JsonObject(values)
        } finally { key.clear(); keyMaterial.fill(0) }
        val body = patch.toString().encodeToByteArray()
        val (updated, response) = try { authorizedRequest(authorized) { account ->
            BitwardenHttpRequest("PUT", "${account.apiUrl}/sends/${expected.id}", authorizedHeaders(account), body)
        } } finally { body.fill(0) }
        require(response.isSuccessful && !response.isRedirect)
        val returned = parseObject(response.body)
        fun mapped(account: BitwardenSendConnection, value: JsonObject): BitwardenSendItem {
            val vaultKey = JvmBitwardenCrypto.decodeKey(account.vaultKeyBase64)
            return try { mapSend(account.vaultUrl, value, vaultKey) ?: error("Unreadable Send update") }
            finally { vaultKey.clear() }
        }
        var item = mapped(updated, returned)
        fun contentVerified(item: BitwardenSendItem) = item.id == expected.id && item.type == expected.type &&
            item.name == draft.name.trim() && item.notes == draft.notes && item.keyBase64 == expected.keyBase64 &&
            (!expected.isTextType || item.isTextHidden == draft.hideText && item.textContent == draft.text) &&
            (!expected.isFileType || item.fileName == expected.fileName && item.fileSize == expected.fileSize) && item.disabled == draft.disabled &&
            item.hideEmail == draft.hideEmail && item.maxAccessCount == draft.maxAccessCount &&
            item.deletionAtEpochMillis == draft.deletionAtEpochMillis && item.expirationAtEpochMillis == draft.expirationAtEpochMillis
        require(contentVerified(item) &&
            (if (draft.passwordAction == SendPasswordAction.REPLACE) item.hasPassword else item.hasPassword == expected.hasPassword)) {
            "Send update was not verified"
        }
        var finalConnection = updated
        if (draft.passwordAction == SendPasswordAction.REMOVE && expected.hasPassword) {
            val (account, removed) = authorizedRequest(updated) { account ->
                BitwardenHttpRequest("PUT", "${account.apiUrl}/sends/${expected.id}/remove-password", authorizedHeaders(account))
            }
            require(removed.isSuccessful && !removed.isRedirect)
            finalConnection = account
            item = mapped(account, parseObject(removed.body))
            require(contentVerified(item) && !item.hasPassword) { "Password removal was not verified" }
        }
        return BitwardenSendCreateResult(finalConnection, item)
    }

    private suspend fun uploadFileSend(
        connection: BitwardenSendConnection,
        sendId: String,
        fileId: String,
        encryptedFileName: String,
        encryptedFile: ByteArray,
        uploadType: Int,
        uploadUrl: String?,
    ) {
        if (uploadType == FILE_UPLOAD_DIRECT) {
            val boundary = "----MonicaKmp${UUID.randomUUID().toString().replace("-", "")}"
            val body = buildMultipartBody(boundary, encryptedFileName, encryptedFile)
            try {
                val (_, response) = authorizedRequest(connection) { current ->
                    BitwardenHttpRequest(
                        method = "POST",
                        url = "${current.apiUrl}/sends/$sendId/file/$fileId",
                        headers = authorizedHeaders(current) +
                            ("Content-Type" to "multipart/form-data; boundary=$boundary"),
                        body = body,
                    )
                }
                require(response.isSuccessful && !response.isRedirect) {
                    "Bitwarden file Send upload failed: HTTP ${response.statusCode}"
                }
            } finally {
                body.fill(0)
            }
            return
        }

        val target = uploadUrl?.trim()?.takeIf(String::isNotBlank)
            ?: error("Bitwarden file Send response has no upload URL")
        val uri = URI(target)
        require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() && uri.userInfo == null) {
            "Bitwarden file Send upload URL is invalid"
        }
        val response = execute(
            BitwardenHttpRequest(
                method = "PUT",
                url = target,
                headers = mapOf(
                    "Content-Type" to "application/octet-stream",
                    "x-ms-blob-type" to "BlockBlob",
                ),
                body = encryptedFile.copyOf(),
            ),
        )
        require(response.isSuccessful && !response.isRedirect) {
            "Bitwarden file Send upload failed: HTTP ${response.statusCode}"
        }
    }

    private fun buildMultipartBody(boundary: String, encryptedFileName: String, encryptedFile: ByteArray): ByteArray {
        require(!encryptedFileName.contains('\r') && !encryptedFileName.contains('\n') && !encryptedFileName.contains('"')) {
            "Bitwarden encrypted file name is invalid"
        }
        val prefix = (
            "--$boundary\r\n" +
                "Content-Disposition: form-data; name=\"data\"; filename=\"$encryptedFileName\"\r\n" +
                "Content-Type: application/octet-stream\r\n\r\n"
            ).encodeToByteArray()
        val suffix = "\r\n--$boundary--\r\n".encodeToByteArray()
        return try {
            prefix + encryptedFile + suffix
        } finally {
            prefix.fill(0)
            suffix.fill(0)
        }
    }

    override fun cancel(pendingSessionId: String) {
        pendingLogins.remove(pendingSessionId)?.clear()
    }

    private fun handleInitialTokenResponse(
        response: BitwardenHttpResponse,
        urls: ServerUrls,
        email: String,
        passwordHash: String,
        deviceIdentifier: String,
        stretchedKey: JvmBitwardenCrypto.SymmetricKey,
        passwordVerification: BitwardenPasswordVerification,
    ): BitwardenLoginResult {
        val root = parseObject(response.body)
        if (response.isSuccessful && !root.string("access_token").isNullOrBlank()) {
            return BitwardenLoginResult.Ready(buildConnection(root, urls, email, deviceIdentifier, stretchedKey),
                passwordVerification.copy(keyEnvelope = root.string("key", "Key").orEmpty()))
        }
        val providers = root.array("twoFactorProviders", "TwoFactorProviders")
            ?.mapNotNull { element ->
                (element as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }
            }
            .orEmpty()
            .distinct()
        val newDevice = tokenMessage(root).contains("new device verification required", ignoreCase = true)
        if (providers.isNotEmpty() || newDevice) {
            val pendingId = UUID.randomUUID().toString()
            val available = if (newDevice) listOf(BitwardenSendService.PROVIDER_NEW_DEVICE_EMAIL) else providers
            pendingLogins[pendingId] = PendingLogin(
                urls = urls,
                email = email,
                passwordHash = passwordHash,
                deviceIdentifier = deviceIdentifier,
                stretchedKey = stretchedKey.copy(),
                providers = available,
                newDeviceVerification = newDevice,
                passwordVerification = passwordVerification,
            )
            return BitwardenLoginResult.ChallengeRequired(
                BitwardenTwoFactorChallenge(pendingId, available, newDevice),
            )
        }
        val captchaSiteKey = root.string("HCaptcha_SiteKey", "hCaptcha_SiteKey")
        if (!captchaSiteKey.isNullOrBlank() || tokenMessage(root).contains("captcha", ignoreCase = true)) {
            return BitwardenLoginResult.CaptchaRequired(tokenErrorMessage(root, response.statusCode), captchaSiteKey)
        }
        return BitwardenLoginResult.Failure(tokenErrorMessage(root, response.statusCode))
    }

    private fun buildConnection(
        root: JsonObject,
        urls: ServerUrls,
        email: String,
        deviceIdentifier: String,
        stretchedKey: JvmBitwardenCrypto.SymmetricKey,
    ): BitwardenSendConnection {
        val accessToken = root.string("access_token")?.takeIf(String::isNotBlank)
            ?: error("Bitwarden login response has no access token")
        val encryptedKey = root.string("key", "Key")?.takeIf(String::isNotBlank)
            ?: error("Bitwarden login response has no protected vault key")
        val vaultKey = JvmBitwardenCrypto.decryptSymmetricKey(encryptedKey, stretchedKey)
        return try {
            BitwardenSendConnection(
                vaultUrl = urls.vault,
                identityUrl = urls.identity,
                apiUrl = urls.api,
                email = email,
                deviceIdentifier = deviceIdentifier,
                accessToken = accessToken,
                refreshToken = root.string("refresh_token").orEmpty(),
                accessTokenExpiresAtEpochMillis = nowEpochMillis() +
                    (root.int("expires_in") ?: 3_600).coerceAtLeast(60) * 1_000L,
                vaultKeyBase64 = JvmBitwardenCrypto.encodeKey(vaultKey),
            )
        } finally {
            vaultKey.clear()
        }
    }

    /** Shared native-vault transport; retries only an explicit authentication rejection. */
    internal suspend fun authorizedRequest(
        connection: BitwardenSendConnection,
        replayable: Boolean = true,
        request: (BitwardenSendConnection) -> BitwardenHttpRequest,
    ): Pair<BitwardenSendConnection, BitwardenHttpResponse> {
        var current = refreshIfNeeded(connection, force = false)
        fun copiedRequest(value: BitwardenSendConnection): BitwardenHttpRequest {
            val original = request(value)
            return original.copy(body = original.body?.copyOf())
        }
        var response = execute(copiedRequest(current))
        if (replayable && response.statusCode == 401 && current.refreshToken.isNotBlank()) {
            response.body.fill(0)
            current = refreshIfNeeded(current, force = true)
            response = execute(copiedRequest(current))
        }
        return current to response
    }

    private suspend fun refreshIfNeeded(
        connection: BitwardenSendConnection,
        force: Boolean,
    ): BitwardenSendConnection {
        if (!force && connection.accessTokenExpiresAtEpochMillis > nowEpochMillis() + 60_000L) return connection
        if (connection.refreshToken.isBlank()) {
            if (!force && connection.accessToken.isNotBlank()) return connection
            error("Bitwarden session expired and has no refresh token")
        }
        val body = formEncode(
            mapOf(
                "grant_type" to "refresh_token",
                "refresh_token" to connection.refreshToken,
                "client_id" to "desktop",
            ),
        )
        val response = try {
            execute(
                BitwardenHttpRequest(
                    method = "POST",
                    url = "${connection.identityUrl}/connect/token",
                    headers = formHeaders(connection.vaultUrl),
                    body = body,
                ),
            )
        } finally {
            body.fill(0)
        }
        val root = parseObject(response.body)
        require(response.isSuccessful && !response.isRedirect) { tokenErrorMessage(root, response.statusCode) }
        return connection.copy(
            accessToken = root.string("access_token")?.takeIf(String::isNotBlank)
                ?: error("Bitwarden refresh response has no access token"),
            refreshToken = root.string("refresh_token")?.takeIf(String::isNotBlank) ?: connection.refreshToken,
            accessTokenExpiresAtEpochMillis = nowEpochMillis() +
                (root.int("expires_in") ?: 3_600).coerceAtLeast(60) * 1_000L,
        )
    }

    private fun mapSend(
        vaultUrl: String,
        source: JsonObject,
        vaultKey: JvmBitwardenCrypto.SymmetricKey,
    ): BitwardenSendItem? = runCatching {
        val encryptedKey = source.string("key", "Key")?.takeIf(String::isNotBlank) ?: return@runCatching null
        val decryptedKey = JvmBitwardenCrypto.decrypt(encryptedKey, vaultKey)
        val keyMaterial = try {
            decodeSendKeyMaterial(decryptedKey) ?: return@runCatching null
        } finally {
            decryptedKey.fill(0)
        }
        val sendKey = JvmBitwardenCrypto.deriveSendKey(keyMaterial)
        try {
            fun decrypted(container: JsonObject?, lower: String, upper: String, required: Boolean = false): String {
                val raw = container?.get(lower) ?: container?.get(upper)
                if (raw == null || raw is kotlinx.serialization.json.JsonNull) {
                    require(!required) { "Required Send field missing" }
                    return ""
                }
                require(raw is JsonPrimitive && raw.isString && raw.content.isNotBlank()) { "Invalid Send field" }
                val bytes = JvmBitwardenCrypto.decrypt(raw.content, sendKey)
                return try { bytes.decodeToString(throwOnInvalidSequence = true) } finally { bytes.fill(0) }
            }
            val id = source.string("id", "Id")?.takeIf(String::isNotBlank) ?: return@runCatching null
            val accessId = source.string("accessId", "AccessId")?.takeIf(String::isNotBlank) ?: return@runCatching null
            val text = source.obj("text", "Text")
            val file = source.obj("file", "File")
            val type = source.int("type", "Type") ?: return@runCatching null
            require(type == BitwardenSendItem.TYPE_TEXT || type == BitwardenSendItem.TYPE_FILE)
            BitwardenSendItem(
                encryptedJson = source.toString(),
                id = id,
                accessId = accessId,
                keyBase64 = Base64.getEncoder().encodeToString(keyMaterial),
                type = type,
                name = decrypted(source, "name", "Name", required = true),
                notes = decrypted(source, "notes", "Notes"),
                textContent = decrypted(text, "text", "Text", required = type == BitwardenSendItem.TYPE_TEXT),
                isTextHidden = text?.boolean("hidden", "Hidden") == true,
                fileName = decrypted(file, "fileName", "FileName", required = type == BitwardenSendItem.TYPE_FILE),
                fileSize = file?.string("size", "Size").orEmpty(),
                accessCount = source.int("accessCount", "AccessCount") ?: 0,
                maxAccessCount = source.int("maxAccessCount", "MaxAccessCount"),
                hasPassword = !source.string("password", "Password").isNullOrBlank(),
                disabled = source.boolean("disabled", "Disabled") == true,
                hideEmail = source.boolean("hideEmail", "HideEmail") == true,
                revisionDate = source.string("revisionDate", "RevisionDate").orEmpty(),
                expirationAtEpochMillis = parseInstant(source.string("expirationDate", "ExpirationDate")),
                deletionAtEpochMillis = parseInstant(source.string("deletionDate", "DeletionDate")),
                shareUrl = buildShareUrl(
                    vaultUrl = vaultUrl,
                    accessId = accessId,
                    keyMaterial = keyMaterial,
                    urlB64Key = source.string("urlB64Key", "UrlB64Key"),
                ),
            )
        } finally {
            sendKey.clear()
            keyMaterial.fill(0)
        }
    }.getOrNull()

    private fun decodeSendKeyMaterial(raw: ByteArray): ByteArray? {
        if (raw.size == SEND_KEY_BYTES) return raw.copyOf()
        val text = runCatching { raw.decodeToString().trim() }.getOrNull().orEmpty()
        if (text.isBlank()) return null
        return listOf(Base64.getDecoder(), Base64.getUrlDecoder()).firstNotNullOfOrNull { decoder ->
            runCatching { decoder.decode(text + "=".repeat((4 - text.length % 4) % 4)) }
                .getOrNull()
                ?.takeIf { it.size == SEND_KEY_BYTES }
        }
    }

    private fun buildShareUrl(
        vaultUrl: String,
        accessId: String,
        keyMaterial: ByteArray,
        urlB64Key: String?,
    ): String {
        val host = URI(vaultUrl).host.lowercase()
        val base = when {
            host == "bitwarden.eu" || host.endsWith(".bitwarden.eu") -> "https://send.bitwarden.eu/#/send/"
            host == "bitwarden.com" || host.endsWith(".bitwarden.com") -> "https://send.bitwarden.com/#/send/"
            else -> "${vaultUrl.trimEnd('/')}/#/send/"
        }
        val key = urlB64Key?.takeIf(String::isNotBlank)
            ?: Base64.getUrlEncoder().withoutPadding().encodeToString(keyMaterial)
        return "$base$accessId/$key"
    }

    private suspend fun executeJson(request: BitwardenHttpRequest): JsonObject {
        val response = execute(request)
        require(response.isSuccessful && !response.isRedirect) {
            "Bitwarden request failed: HTTP ${response.statusCode}"
        }
        return parseObject(response.body)
    }

    private suspend fun execute(request: BitwardenHttpRequest): BitwardenHttpResponse {
        val body = request.body
        return try {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            transport.execute(request).also { response ->
                try { kotlinx.coroutines.currentCoroutineContext().ensureActive() }
                catch (failure: Throwable) { response.body.fill(0); throw failure }
            }
        } finally {
            body?.fill(0)
        }
    }

    private fun parseObject(bytes: ByteArray): JsonObject {
        if (bytes.isEmpty()) return JsonObject(emptyMap())
        return try {
            runCatching { json.parseToJsonElement(bytes.decodeToString()).jsonObject }
                .getOrElse { throw IllegalArgumentException("Bitwarden returned invalid JSON", it) }
        } finally {
            bytes.fill(0)
        }
    }

    private fun inferServerUrls(vaultUrl: String): ServerUrls {
        val raw = vaultUrl.trim().ifBlank { OFFICIAL_VAULT_URL }
        val uri = URI(raw)
        require(uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()) {
            "Bitwarden server URL must use HTTPS"
        }
        require(uri.userInfo == null && uri.query == null && uri.fragment == null) {
            "Bitwarden server URL contains unsupported components"
        }
        val normalized = URI(
            "https",
            null,
            uri.host.lowercase(),
            uri.port,
            uri.path.trimEnd('/').ifBlank { null },
            null,
            null,
        ).toString().trimEnd('/')
        val host = uri.host.lowercase()
        return when {
            host == "bitwarden.eu" || host.endsWith(".bitwarden.eu") -> ServerUrls(
                OFFICIAL_EU_VAULT_URL,
                OFFICIAL_EU_IDENTITY_URL,
                OFFICIAL_EU_API_URL,
            )
            host == "bitwarden.com" || host.endsWith(".bitwarden.com") -> ServerUrls(
                OFFICIAL_VAULT_URL,
                OFFICIAL_IDENTITY_URL,
                OFFICIAL_API_URL,
            )
            else -> ServerUrls(normalized, "$normalized/identity", "$normalized/api")
        }
    }

    private fun tokenHeaders(vaultUrl: String, email: String): Map<String, String> = formHeaders(vaultUrl) + mapOf(
        "Auth-Email" to Base64.getUrlEncoder().withoutPadding().encodeToString(email.encodeToByteArray()),
        "device-type" to "8",
        "cache-control" to "no-store",
    )

    private fun authorizedHeaders(connection: BitwardenSendConnection): Map<String, String> = jsonHeaders(connection.vaultUrl) +
        ("Authorization" to "Bearer ${connection.accessToken}")

    private fun jsonHeaders(vaultUrl: String): Map<String, String> = defaultHeaders(vaultUrl) +
        ("Content-Type" to "application/json")

    private fun formHeaders(vaultUrl: String): Map<String, String> = defaultHeaders(vaultUrl) +
        ("Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8")

    private fun defaultHeaders(vaultUrl: String): Map<String, String> = mapOf(
        "User-Agent" to USER_AGENT,
        "Accept" to "application/json",
        "Bitwarden-Client-Name" to "desktop",
        "Bitwarden-Client-Version" to CLIENT_VERSION,
        "Origin" to vaultUrl,
        "Referer" to "${vaultUrl.trimEnd('/')}/",
    )

    private fun formEncode(values: Map<String, String>): ByteArray = values.entries.joinToString("&") { (key, value) ->
        "${urlEncode(key)}=${urlEncode(value)}"
    }.encodeToByteArray()

    private fun urlEncode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

    private fun tokenErrorMessage(root: JsonObject, statusCode: Int): String = tokenMessage(root)
        .ifBlank { "Bitwarden authentication failed: HTTP $statusCode" }

    private fun tokenMessage(root: JsonObject): String = root.string("error_description")
        ?: root.obj("errorModel", "ErrorModel")?.string("message", "Message")
        ?: root.string("error")
        ?: ""

    private fun parseInstant(value: String?): Long? = value?.takeIf(String::isNotBlank)?.let {
        runCatching { Instant.parse(it).toEpochMilli() }.getOrNull()
    }

    private fun JsonObject.element(vararg keys: String): JsonElement? = entries.firstOrNull { (key, _) ->
        keys.any { it.equals(key, ignoreCase = true) }
    }?.value

    private fun JsonObject.string(vararg keys: String): String? = (element(*keys) as? JsonPrimitive)
        ?.contentOrNull
        ?.takeIf(String::isNotBlank)

    private fun JsonObject.int(vararg keys: String): Int? = (element(*keys) as? JsonPrimitive)?.let { primitive ->
        primitive.intOrNull ?: primitive.contentOrNull?.toIntOrNull()
    }

    private fun JsonObject.boolean(vararg keys: String): Boolean? = (element(*keys) as? JsonPrimitive)?.let { primitive ->
        primitive.booleanOrNull ?: when (primitive.contentOrNull?.lowercase()) {
            "1", "true" -> true
            "0", "false" -> false
            else -> null
        }
    }

    private fun JsonObject.obj(vararg keys: String): JsonObject? = element(*keys) as? JsonObject

    private fun JsonObject.array(vararg keys: String): JsonArray? = element(*keys) as? JsonArray

    companion object {
        private const val OFFICIAL_VAULT_URL = "https://vault.bitwarden.com"
        private const val OFFICIAL_IDENTITY_URL = "https://identity.bitwarden.com"
        private const val OFFICIAL_API_URL = "https://api.bitwarden.com"
        private const val OFFICIAL_EU_VAULT_URL = "https://vault.bitwarden.eu"
        private const val OFFICIAL_EU_IDENTITY_URL = "https://identity.bitwarden.eu"
        private const val OFFICIAL_EU_API_URL = "https://api.bitwarden.eu"
        private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Monica-KMP/1.0"
        private const val CLIENT_VERSION = "2025.9.1"
        private const val KDF_PBKDF2 = 0
        private const val KDF_ARGON2ID = 1
        private const val SEND_KEY_BYTES = 16
        private const val DAY_MILLIS = 24L * 60L * 60L * 1_000L
        private const val FILE_UPLOAD_DIRECT = 0
        private val SAFE_ID = Regex("[A-Za-z0-9-]{1,128}")
    }
}
