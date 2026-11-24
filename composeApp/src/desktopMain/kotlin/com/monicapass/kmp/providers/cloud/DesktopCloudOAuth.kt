package com.monicapass.kmp.providers.cloud

import java.awt.Desktop
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The client must be registered for desktop loopback callbacks; Android IDs are not defaults. */
class CloudOAuthConfiguration(val provider: CloudProvider, val clientId: String, internal val googleDesktopClientSecret: String? = null) {
    init {
        if (!clientId.matches(Regex("[A-Za-z0-9._-]{1,512}")) ||
            googleDesktopClientSecret != null && (provider != CloudProvider.GOOGLE_DRIVE || googleDesktopClientSecret.isBlank() ||
                googleDesktopClientSecret.length > 4096 || googleDesktopClientSecret.any { it < ' ' || it == '\u007f' })) {
            throw CloudAuthException(CloudAuthFailure.CONFIGURATION)
        }
    }
    override fun toString() = "CloudOAuthConfiguration(<redacted>)"
}

internal data class CloudOAuthEndpoints(val authorization: URI, val token: URI, val profile: URI) {
    companion object {
        fun official(provider: CloudProvider) = when (provider) {
            CloudProvider.ONEDRIVE -> CloudOAuthEndpoints(
                URI("https://login.microsoftonline.com/common/oauth2/v2.0/authorize"),
                URI("https://login.microsoftonline.com/common/oauth2/v2.0/token"),
                URI("https://graph.microsoft.com/v1.0/me"))
            CloudProvider.GOOGLE_DRIVE -> CloudOAuthEndpoints(
                URI("https://accounts.google.com/o/oauth2/v2/auth"),
                URI("https://oauth2.googleapis.com/token"),
                URI("https://www.googleapis.com/oauth2/v3/userinfo"))
        }
    }
}

/** No retries, redirects, cookie jar or token logging. The caller owns encrypted persistence. */
class DesktopCloudOAuth internal constructor(
    private val configuration: CloudOAuthConfiguration,
    private val endpoints: CloudOAuthEndpoints,
    private val openBrowser: (URI) -> Unit,
    private val timeoutMillis: Long = 180_000,
    private val nowSeconds: () -> Long = { Instant.now().epochSecond },
    private val client: OkHttpClient = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS).build(),
) {
    constructor(configuration: CloudOAuthConfiguration) : this(configuration, CloudOAuthEndpoints.official(configuration.provider), {
        if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) throw CloudAuthException(CloudAuthFailure.BROWSER)
        Desktop.getDesktop().browse(it)
    })

    private val gate = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val scopes: Set<String> get() = when (configuration.provider) {
        CloudProvider.ONEDRIVE -> setOf("User.Read", "Files.ReadWrite", "offline_access")
        CloudProvider.GOOGLE_DRIVE -> setOf("https://www.googleapis.com/auth/drive", "openid", "email", "profile")
    }

    suspend fun signIn(expectedAccountId: String? = null): SavedCloudAccount = exclusive {
        DesktopOAuthCallback(timeoutMillis).use { callback ->
            val parameters = linkedMapOf("client_id" to configuration.clientId, "response_type" to "code",
                "redirect_uri" to callback.redirectUri.toASCIIString(), "scope" to scopes.joinToString(" "),
                "state" to callback.state, "code_challenge" to callback.challenge, "code_challenge_method" to "S256")
            if (configuration.provider == CloudProvider.GOOGLE_DRIVE) {
                parameters["access_type"] = "offline"
                parameters["prompt"] = "consent select_account"
            } else {
                parameters["response_mode"] = "query"
                parameters["prompt"] = "select_account"
            }
            currentCoroutineContext().ensureActive()
            try { openBrowser(URI(endpoints.authorization.toASCIIString() + "?" + parameters.entries.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" })) }
            catch (error: CancellationException) { throw error }
            catch (_: Exception) { throw CloudAuthException(CloudAuthFailure.BROWSER) }
            currentCoroutineContext().ensureActive()
            val code = callback.awaitCode()
            val body = tokenForm("authorization_code").add("code", code).add("redirect_uri", callback.redirectUri.toASCIIString())
                .add("code_verifier", callback.verifier).build()
            val tokens = parseTokens(request(Request.Builder().url(endpoints.token.toASCIIString()).post(body).build()), null)
            account(tokens, expectedAccountId)
        }
    }

    /** Always rechecks the provider's authenticated profile before returning rotated tokens. */
    suspend fun refresh(previous: SavedCloudAccount): SavedCloudAccount = exclusive {
        if (previous.provider != configuration.provider || previous.clientId != configuration.clientId) throw CloudAuthException(CloudAuthFailure.IDENTITY)
        val refreshToken = previous.tokens.refreshToken ?: throw CloudAuthException(CloudAuthFailure.AUTHENTICATION)
        val body = tokenForm("refresh_token").add("refresh_token", refreshToken).build()
        val tokens = parseTokens(request(Request.Builder().url(endpoints.token.toASCIIString()).post(body).build()), previous.tokens)
        account(tokens, previous.accountId)
    }

    private fun tokenForm(grant: String): FormBody.Builder = FormBody.Builder().add("grant_type", grant).add("client_id", configuration.clientId).apply {
        configuration.googleDesktopClientSecret?.let { add("client_secret", it) }
        if (configuration.provider == CloudProvider.ONEDRIVE) add("scope", scopes.joinToString(" "))
    }

    private fun parseTokens(value: JsonObject, previous: CloudOAuthTokens?): CloudOAuthTokens {
        if (!value.text("token_type").equals("Bearer", ignoreCase = true)) throw CloudAuthException(CloudAuthFailure.PROTOCOL)
        val seconds = value["expires_in"]?.jsonPrimitive?.longOrNull ?: throw CloudAuthException(CloudAuthFailure.PROTOCOL)
        if (seconds !in 1..604_800) throw CloudAuthException(CloudAuthFailure.PROTOCOL)
        val granted = value.text("scope")?.split(' ')?.filter(String::isNotBlank)?.toSet() ?: previous?.scopes ?: scopes
        // Providers may omit offline_access or expand Google's OIDC scope aliases in the response.
        val normalized = granted.map {
            when (it) { "https://www.googleapis.com/auth/userinfo.email" -> "email"; "https://www.googleapis.com/auth/userinfo.profile" -> "profile"; else -> it }
        }.toSet()
        if (!(scopes - "offline_access").all(normalized::contains)) throw CloudAuthException(CloudAuthFailure.AUTHENTICATION)
        return CloudOAuthTokens(value.text("access_token") ?: throw CloudAuthException(CloudAuthFailure.PROTOCOL),
            value.text("refresh_token") ?: previous?.refreshToken, Math.addExact(nowSeconds(), seconds), normalized)
    }

    private suspend fun account(tokens: CloudOAuthTokens, expectedId: String?): SavedCloudAccount {
        val profile = request(Request.Builder().url(endpoints.profile.toASCIIString()).header("Authorization", "Bearer ${tokens.accessToken}").build())
        val google = configuration.provider == CloudProvider.GOOGLE_DRIVE
        val id = profile.text(if (google) "sub" else "id")?.takeIf { it.isNotBlank() } ?: throw CloudAuthException(CloudAuthFailure.PROTOCOL)
        if (expectedId != null && expectedId != id) throw CloudAuthException(CloudAuthFailure.IDENTITY)
        if (google && profile["email_verified"]?.jsonPrimitive?.contentOrNull != "true") throw CloudAuthException(CloudAuthFailure.IDENTITY)
        val email = if (google) profile.text("email") else profile.text("mail") ?: profile.text("userPrincipalName")
        currentCoroutineContext().ensureActive()
        return SavedCloudAccount(configuration.provider, configuration.clientId, id, email.orEmpty(), profile.text(if (google) "name" else "displayName").orEmpty(), tokens)
    }

    private suspend fun request(value: Request): JsonObject = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(value)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(CloudAuthException(CloudAuthFailure.NETWORK))
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use {
                        if (!it.isSuccessful) throw CloudAuthException(if (it.code in setOf(400, 401, 403)) CloudAuthFailure.AUTHENTICATION else CloudAuthFailure.NETWORK)
                        val body = it.body ?: throw CloudAuthException(CloudAuthFailure.PROTOCOL)
                        if (body.contentLength() > 131_072) throw CloudAuthException(CloudAuthFailure.PROTOCOL)
                        val bytes = body.byteStream().readNBytes(131_073)
                        if (bytes.size > 131_072) throw CloudAuthException(CloudAuthFailure.PROTOCOL)
                        try { json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)).jsonObject } finally { bytes.fill(0) }
                    }
                    if (continuation.isActive) continuation.resume(result)
                } catch (error: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(if (error is CloudAuthException) error else CloudAuthException(CloudAuthFailure.PROTOCOL))
                }
            }
        })
    }

    private suspend fun <T> exclusive(action: suspend () -> T): T {
        if (!gate.tryLock()) throw CloudAuthException(CloudAuthFailure.BUSY)
        try {
            currentCoroutineContext().ensureActive()
            val result = action()
            currentCoroutineContext().ensureActive()
            return result
        } catch (error: CancellationException) { throw error }
        catch (error: CloudAuthException) { throw error }
        catch (_: Exception) { throw CloudAuthException(CloudAuthFailure.PROTOCOL) }
        finally { gate.unlock() }
    }

    override fun toString() = "DesktopCloudOAuth(<redacted>)"
}

private fun encode(value: String) = URLEncoder.encode(value, Charsets.UTF_8.name())
private fun JsonObject.text(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull
