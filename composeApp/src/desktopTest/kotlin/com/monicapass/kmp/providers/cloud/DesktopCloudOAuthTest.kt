package com.monicapass.kmp.providers.cloud

import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Test
import kotlin.test.*

class DesktopCloudOAuthTest {
    private fun endpoints(server: MockWebServer) = CloudOAuthEndpoints(URI(server.url("/authorize").toString()), URI(server.url("/token").toString()), URI(server.url("/profile").toString()))
    private fun token(refresh: String? = "synthetic-refresh", scope: String? = null) = """{"token_type":"Bearer","access_token":"synthetic-access","expires_in":3600${refresh?.let { ",\"refresh_token\":\"$it\"" }.orEmpty()}${scope?.let { ",\"scope\":\"$it\"" }.orEmpty()}}"""
    private fun profile(provider: CloudProvider, id: String = "stable-account") = if (provider == CloudProvider.GOOGLE_DRIVE)
        """{"sub":"$id","email":"synthetic@example.invalid","email_verified":true,"name":"Synthetic"}""" else
        """{"id":"$id","userPrincipalName":"synthetic@example.invalid","displayName":"Synthetic"}"""
    private fun form(value: String) = value.split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
    private fun previous(provider: CloudProvider) = SavedCloudAccount(provider, "synthetic-desktop", "stable-account", "old@example.invalid", "Old", CloudOAuthTokens("old-access", "old-refresh", 2000,
        if (provider == CloudProvider.ONEDRIVE) setOf("User.Read", "Files.ReadWrite") else setOf("openid", "email", "profile", "https://www.googleapis.com/auth/drive")))

    @Test fun bothProvidersSendPkceExactRedirectAndVerifyAuthenticatedProfileWithoutIdTokenTrust() = runBlocking {
        for (provider in CloudProvider.entries) MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(token())); server.enqueue(MockResponse().setBody(profile(provider)))
            val opened = CompletableDeferred<URI>()
            val oauth = DesktopCloudOAuth(CloudOAuthConfiguration(provider, "synthetic-desktop"), endpoints(server), { opened.complete(it) }, nowSeconds = { 1000 })
            val result = async { oauth.signIn() }
            val authorization = opened.await(); val query = form(authorization.rawQuery)
            assertEquals("S256", query["code_challenge_method"]); assertEquals("code", query["response_type"])
            assertEquals("synthetic-desktop", query["client_id"])
            assertFalse(query.containsKey("client_secret")); assertFalse(query.containsKey("code_verifier"))
            assertTrue(query["scope"]!!.contains(if (provider == CloudProvider.ONEDRIVE) "Files.ReadWrite" else "https://www.googleapis.com/auth/drive"))
            val redirect = URI(query["redirect_uri"]!!)
            assertEquals(204, sendCallback(redirect, "?state=${query["state"]}&code=synthetic-code"))
            val account = result.await()
            assertEquals(provider, account.provider); assertEquals("stable-account", account.accountId)
            assertEquals(4600L, account.tokens.expiresAtEpochSeconds); assertEquals("synthetic-refresh", account.tokens.refreshToken)
            val request = server.takeRequest(1, TimeUnit.SECONDS)!!
            assertEquals("/token", request.path); assertNull(request.getHeader("Authorization"))
            val sent = form(request.body.readUtf8())
            assertEquals(query["redirect_uri"], sent["redirect_uri"]); assertEquals("synthetic-code", sent["code"])
            assertEquals(query["code_challenge"], Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(sent["code_verifier"]!!.toByteArray())))
            val user = server.takeRequest(1, TimeUnit.SECONDS)!!
            assertEquals("/profile", user.path); assertEquals("Bearer synthetic-access", user.getHeader("Authorization"))
            assertFailsWith<java.net.ConnectException> { Socket(redirect.host, redirect.port).close() }
        }
    }

    @Test fun refreshRetainsOmittedRefreshTokenAndNeverAcceptsAnotherAccountOrClient() = runBlocking {
        for (provider in CloudProvider.entries) MockWebServer().use { server ->
            val oauth = DesktopCloudOAuth(CloudOAuthConfiguration(provider, "synthetic-desktop"), endpoints(server), { error("no browser during refresh") }, nowSeconds = { 1000 })
            val old = previous(provider)
            server.enqueue(MockResponse().setBody(token(refresh = null))); server.enqueue(MockResponse().setBody(profile(provider)))
            val refreshed = oauth.refresh(old)
            assertEquals("old-refresh", refreshed.tokens.refreshToken); assertEquals(old.identity, refreshed.identity)
            assertEquals("synthetic@example.invalid", refreshed.email)
            val sent = form(server.takeRequest().body.readUtf8())
            assertEquals("refresh_token", sent["grant_type"]); assertEquals("old-refresh", sent["refresh_token"])
            assertNull(sent["code_verifier"]); server.takeRequest()
            server.enqueue(MockResponse().setBody(token("rotated"))); server.enqueue(MockResponse().setBody(profile(provider, "different-account")))
            assertEquals(CloudAuthFailure.IDENTITY, assertFailsWith<CloudAuthException> { oauth.refresh(old) }.failure)
            assertEquals("old-refresh", old.tokens.refreshToken)
            assertEquals(CloudAuthFailure.IDENTITY, assertFailsWith<CloudAuthException> { oauth.refresh(old.copy(clientId = "different-client")) }.failure)
            assertEquals(4, server.requestCount)
        }
    }

    @Test fun reducedScopeMalformedBearerAndExpiredOrOversizedTokensAreRejectedBeforeProfileRequest() = runBlocking {
        val responses = listOf(token(scope = "User.Read"), token().replace("Bearer", "Basic"), token().replace("3600", "0"), token().replace("synthetic-access", "bad\\r\\nheader"), "x".repeat(131_073))
        MockWebServer().use { server ->
            val oauth = DesktopCloudOAuth(CloudOAuthConfiguration(CloudProvider.ONEDRIVE, "synthetic-desktop"), endpoints(server), {})
            for (body in responses) {
                server.enqueue(MockResponse().setBody(body))
                assertFailsWith<CloudAuthException> { oauth.refresh(previous(CloudProvider.ONEDRIVE)) }
            }
            assertEquals(responses.size, server.requestCount)
            repeat(responses.size) { assertEquals("/token", server.takeRequest().path) }
        }
    }

    @Test fun redirectAndProviderErrorAreNotFollowedOrExposedAndNoAutomaticRetryOccurs() = runBlocking {
        MockWebServer().use { server ->
            val oauth = DesktopCloudOAuth(CloudOAuthConfiguration(CloudProvider.ONEDRIVE, "synthetic-desktop"), endpoints(server), {})
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", server.url("/steal")))
            assertEquals(CloudAuthFailure.NETWORK, assertFailsWith<CloudAuthException> { oauth.refresh(previous(CloudProvider.ONEDRIVE)) }.failure)
            server.enqueue(MockResponse().setResponseCode(400).setBody("synthetic secret token provider failure"))
            val error = assertFailsWith<CloudAuthException> { oauth.refresh(previous(CloudProvider.ONEDRIVE)) }
            assertEquals(CloudAuthFailure.AUTHENTICATION, error.failure); assertFalse(error.toString().contains("secret"))
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun busyCancellationAndBrowserFailureCloseTheAttemptAndDoNotPublishLateTokens() = runBlocking {
        MockWebServer().use { server ->
            val opened = CompletableDeferred<URI>()
            val oauth = DesktopCloudOAuth(CloudOAuthConfiguration(CloudProvider.ONEDRIVE, "synthetic-desktop"), endpoints(server), { opened.complete(it) })
            val result = async { oauth.signIn() }
            val redirect = URI(form(opened.await().rawQuery)["redirect_uri"]!!)
            assertEquals(CloudAuthFailure.BUSY, assertFailsWith<CloudAuthException> { oauth.refresh(previous(CloudProvider.ONEDRIVE)) }.failure)
            result.cancelAndJoin()
            assertFailsWith<java.net.ConnectException> { Socket(redirect.host, redirect.port).close() }
            assertEquals(0, server.requestCount)
            val broken = DesktopCloudOAuth(CloudOAuthConfiguration(CloudProvider.ONEDRIVE, "synthetic-desktop"), endpoints(server), { throw IllegalStateException("synthetic-browser-secret") })
            val error = assertFailsWith<CloudAuthException> { broken.signIn() }
            assertEquals(CloudAuthFailure.BROWSER, error.failure); assertFalse(error.toString().contains("synthetic-browser-secret"))
        }
    }

    @Test fun cancellationDuringHttpExchangeDoesNotReturnDelayedTokenAndReleasesBusyGate() = runBlocking {
        MockWebServer().use { server ->
            val oauth = DesktopCloudOAuth(CloudOAuthConfiguration(CloudProvider.ONEDRIVE, "synthetic-desktop"), endpoints(server), {})
            server.enqueue(MockResponse().setBody(token()).setBodyDelay(2, TimeUnit.SECONDS))
            val result = async { oauth.refresh(previous(CloudProvider.ONEDRIVE)) }
            withContext(Dispatchers.IO) { assertEquals("/token", server.takeRequest(2, TimeUnit.SECONDS)!!.path) }
            result.cancelAndJoin(); assertTrue(result.isCancelled)
            server.enqueue(MockResponse().setResponseCode(401))
            assertEquals(CloudAuthFailure.AUTHENTICATION, assertFailsWith<CloudAuthException> { oauth.refresh(previous(CloudProvider.ONEDRIVE)) }.failure)
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun officialEndpointsAreProviderBoundAndDesktopSecretNeverAppearsInAuthorizationUrlOrDiagnostics() = runBlocking {
        assertEquals("login.microsoftonline.com", CloudOAuthEndpoints.official(CloudProvider.ONEDRIVE).token.host)
        assertEquals("oauth2.googleapis.com", CloudOAuthEndpoints.official(CloudProvider.GOOGLE_DRIVE).token.host)
        for (provider in CloudProvider.entries) {
            val official = CloudOAuthEndpoints.official(provider)
            assertTrue(listOf(official.authorization, official.token, official.profile).all { it.scheme == "https" })
        }
        assertEquals(CloudAuthFailure.CONFIGURATION, assertFailsWith<CloudAuthException> { CloudOAuthConfiguration(CloudProvider.ONEDRIVE, "bad client\r\n") }.failure)
        val config = CloudOAuthConfiguration(CloudProvider.GOOGLE_DRIVE, "synthetic-desktop", "synthetic-installed-client-credential")
        assertFalse(config.toString().contains("credential"))
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(token())); server.enqueue(MockResponse().setBody(profile(CloudProvider.GOOGLE_DRIVE)))
            val oauth = DesktopCloudOAuth(config, endpoints(server), {})
            oauth.refresh(previous(CloudProvider.GOOGLE_DRIVE))
            assertEquals("synthetic-installed-client-credential", form(server.takeRequest().body.readUtf8())["client_secret"])
        }
    }
}
