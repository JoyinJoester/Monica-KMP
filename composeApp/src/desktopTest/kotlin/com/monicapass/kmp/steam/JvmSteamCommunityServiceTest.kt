package com.monicapass.kmp.steam

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class JvmSteamCommunityServiceTest {
    @Test fun artworkUsesPublicSteamHostsWithoutCredentialsAndRejectsRedirectsOrTruncation() = runTest {
        val image = java.awt.image.BufferedImage(2, 2, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val bytes = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(image, "png", it) }.toByteArray()
        val transport = RecordingTransport(SteamHttpResponse(200, body = bytes))
        val service = JvmSteamCommunityService(imageTransport = transport)
        kotlin.test.assertContentEquals(bytes, service.fetchItemImage("https://community.fastly.steamstatic.com/economy/image/example"))
        assertFalse(transport.requests.single().headers.keys.any { it.equals("Cookie", true) || it.equals("Authorization", true) })
        for (url in listOf("http://steamstatic.com/x", "https://steamstatic.com.evil.example/x", "https://127.0.0.1/x",
            "https://token@steamstatic.com/x", "https://steamstatic.com:8443/x")) {
            assertTrue(runCatching { service.fetchItemImage(url) }.isFailure)
        }
        assertEquals(1, transport.requests.size)
        for (response in listOf(SteamHttpResponse(302, headers = mapOf("Location" to listOf("https://steamstatic.com/next"))),
            SteamHttpResponse(200, body = bytes.copyOf(bytes.size - 1)), SteamHttpResponse(200, body = ByteArray(2 * 1024 * 1024 + 1)))) {
            val invalid = RecordingTransport(response)
            assertTrue(runCatching { JvmSteamCommunityService(imageTransport = invalid).fetchItemImage("https://steamstatic.com/x") }.isFailure)
            assertEquals(1, invalid.requests.size)
        }
    }
    @Test fun inventoryAndHistoryNeverSilentlyDropMalformedMembers() {
        val valid = """{"assets":[{"appid":730,"contextid":"2","assetid":"9","classid":"1","instanceid":"0","amount":"1"}],"descriptions":[{"classid":"1","instanceid":"0","marketable":1,"tradable":true}],"more_items":false,"total_inventory_count":1}"""
        for (raw in listOf(valid.replace("\"amount\":\"1\"", "\"amount\":\"0\""),
            valid.replace("\"marketable\":1,", ""), valid.replace("\"descriptions\":[{", "\"descriptions\":[null,{"),
            valid.replace("\"assets\":[{", "\"assets\":[null,{"), valid.replace("\"assetid\":\"9\"", "\"assetid\":\"invalid\""),
            valid.replace("\"more_items\":false", "\"more_items\":true"))) {
            kotlin.test.assertFails { SteamNetworkParsers.parseInventoryPage(Json.parseToJsonElement(raw).jsonObject) }
        }
        for (price in listOf("NaN", "Infinity", "-1")) kotlin.test.assertFails {
            SteamNetworkParsers.parseMarketHistory(Json.parseToJsonElement("""{"success":true,"prices":[["a","$price",1]]}""").jsonObject)
        }
    }
    @Test fun incompleteServerRepliesNeverCountAsSuccessfulRefreshOrCancellation() = runTest {
        val session = SteamSession("76561198000000000", "device", "aWRlbnRpdHk=", "token")
        for (body in listOf("", "{}", "{\"success\":false}", "<html>sign in</html>")) {
            val service = JvmSteamCommunityService(RecordingTransport(SteamHttpResponse(200, body = body.encodeToByteArray())))
            assertTrue(runCatching { service.fetchConfirmations(session, 100) }.isFailure)
            assertTrue(runCatching { service.fetchMyListings(session) }.isFailure)
        }
        assertFalse(SteamNetworkParsers.isCancelSuccess(kotlinx.serialization.json.JsonObject(emptyMap())))
    }

    @Test
    fun sessionBuildsAndroidCompatibleCookiesAndCapabilities() {
        val session = SteamSession(
            steamId = "76561198000000000",
            deviceId = "android-device",
            identitySecret = "aWRlbnRpdHk=",
            accessToken = "access-token",
        )

        assertTrue(session.hasRealSteamId)
        assertTrue(session.hasCommunitySession)
        assertTrue(session.canUseConfirmations)
        assertEquals("76561198000000000||access-token", session.effectiveSteamLoginSecure)
        assertEquals("android", session.cookies()["mobileClient"])

        val pasted = session.copy(
            accessToken = "",
            steamLoginSecure = "steamLoginSecure=76561198000000000||pasted; sessionid=session-value",
            sessionId = "session-value",
        )
        assertEquals("76561198000000000||pasted", pasted.effectiveSteamLoginSecure)
        assertEquals("session-value", pasted.effectiveSessionId)
    }

    @Test
    fun confirmationAndInventoryPayloadsAreParsedLikeAndroid() {
        val json = Json { ignoreUnknownKeys = true }
        val confirmationPayload = json.parseToJsonElement(
            """{"success":true,"conf":[{"id":"42","nonce":"abc","type":"2","headline":"Market","summary":["Sell","Item"],"icon":"https://img","creation_time":1234}]}""",
        ).jsonObject
        val confirmations = SteamNetworkParsers.parseConfirmationPayload(confirmationPayload)
        assertEquals(1, confirmations.size)
        assertEquals("42", confirmations.single().id)
        assertEquals("Sell\nItem", confirmations.single().summary)

        val html = """
            <script>g_rgAppContextData = {"730":{"name":"Counter-Strike","icon":"icon","rgContexts":{"2":{"name":"Inventory","asset_count":3}}}};
            g_rgWalletInfo = {"wallet_currency":23,"wallet_fee_percent":0.05,"wallet_market_minimum":1,"wallet_currency_increment":1};</script>
        """.trimIndent()
        val overview = SteamNetworkParsers.parseInventoryOverviewHtml(html, json)
        assertEquals(1, overview.games.size)
        assertEquals(730, overview.games.single().appId)
        assertEquals(23, overview.wallet.currency)

        val pagePayload = json.parseToJsonElement(
            """{"assets":[{"appid":730,"contextid":"2","assetid":"9","classid":"1","instanceid":"0","amount":"1"}],"descriptions":[{"classid":"1","instanceid":"0","market_hash_name":"Test | Item","name":"Test Item","icon_url":"icon-path","marketable":1,"tradable":true,"commodity":false,"market_fee":"0.10"}],"more_items":false,"total_inventory_count":1}""",
        ).jsonObject
        val page = SteamNetworkParsers.parseInventoryPage(pagePayload)
        assertEquals("Test | Item", page.items.single().marketHashName)
        assertTrue(page.items.single().marketable)
        assertTrue(page.items.single().iconUrl.startsWith("https://community.fastly.steamstatic.com/economy/image/"))
    }

    @Test
    fun marketPayloadsAndDomainGuardAreHandled() {
        val json = Json { ignoreUnknownKeys = true }
        val price = SteamNetworkParsers.parseMarketPrice(
            json.parseToJsonElement("""{"success":true,"lowest_price":"$1.20","median_price":"$1.50","volume":"1,234"}""").jsonObject,
        )
        assertNotNull(price)
        assertEquals(1234, price.volume)

        val listings = SteamNetworkParsers.parseListingsPage(
            json.parseToJsonElement("""{"num_active_listings":1,"listings":[{"listingid":"7","price":100,"fee":15,"active":true,"time_created":"10","asset":{"appid":730,"contextid":"2","id":"9","market_hash_name":"Test","icon_url":"icon"}}]}""").jsonObject,
            start = 0,
            count = 100,
        )
        assertEquals("7", listings.items.single().listingId)
        assertEquals(115, listings.items.single().buyerPrice)
        assertTrue(JvmSteamCommunityService.isAllowedCommunityUrl("https://steamcommunity.com/market/"))
        assertTrue(JvmSteamCommunityService.isAllowedCommunityUrl("https://community.steamcommunity.com/x"))
        assertFalse(JvmSteamCommunityService.isAllowedCommunityUrl("https://evil.example/x"))
        assertFalse(JvmSteamCommunityService.isAllowedCommunityUrl("http://steamcommunity.com/x"))
    }

    @Test
    fun serviceUsesExpectedConfirmationEndpointAndNeverLeavesCommunityDomain() = runTest {
        val transport = RecordingTransport(
            SteamHttpResponse(
                statusCode = 200,
                body = """{"success":true,"conf":[]}""".encodeToByteArray(),
            ),
        )
        val service = JvmSteamCommunityService(transport)
        val session = SteamSession(
            steamId = "76561198000000000",
            deviceId = "device",
            identitySecret = "aWRlbnRpdHk=",
            accessToken = "token",
        )
        assertTrue(service.fetchConfirmations(session, nowSeconds = 1_700_000_000L).isEmpty())
        val request = transport.requests.single()
        assertTrue(request.url.startsWith("https://steamcommunity.com/mobileconf/getlist?"))
        assertTrue(request.url.contains("k="))
        assertTrue(request.headers["Cookie"].orEmpty().contains("steamLoginSecure=76561198000000000||token"))
    }

    @Test
    fun protectedMarketWritesRequireValidItemsAndExposeMobileConfirmation() = runTest {
        val transport = QueueTransport(
            listOf(
                SteamHttpResponse(
                    statusCode = 200,
                    body = """{"success":true,"requires_confirmation":true}""".encodeToByteArray(),
                ),
                SteamHttpResponse(
                    statusCode = 200,
                    body = """{"success":true}""".encodeToByteArray(),
                ),
            ),
        )
        val service = JvmSteamCommunityService(transport)
        val session = SteamSession(
            steamId = "76561198000000000",
            deviceId = "device",
            identitySecret = "aWRlbnRpdHk=",
            accessToken = "token",
        )
        val item = SteamInventoryItem(
            appId = 730,
            contextId = "2",
            assetId = "9",
            classId = "1",
            instanceId = "0",
            amount = 1,
            marketHashName = "Test",
            name = "Test",
            type = "",
            iconUrl = "",
            marketable = true,
            tradable = true,
            commodity = false,
            publisherFeePercent = null,
        )
        val sell = service.sellInventoryItem(session, item, priceReceive = 123)
        assertTrue(sell.success)
        assertTrue(sell.requiresConfirmation)
        val listing = SteamMarketListing("77", 730, "2", "9", "Test", "Test", "", 123, 10, 0, true)
        assertTrue(service.cancelMarketListing(session, listing))

        assertTrue(transport.requests[0].url.contains("/market/sellitem/"))
        assertTrue(transport.requests[0].body!!.decodeToString().contains("price=123"))
        assertTrue(transport.requests[1].url.contains("/market/removelisting/77"))
        assertTrue(transport.requests[1].body!!.decodeToString().contains("sessionid="))
    }

    private class RecordingTransport(private val response: SteamHttpResponse) : SteamHttpTransport {
        val requests = mutableListOf<SteamHttpRequest>()

        override suspend fun execute(request: SteamHttpRequest): SteamHttpResponse {
            requests += request
            return response.copy(requestUrl = request.url)
        }
    }

    private class QueueTransport(private val responses: List<SteamHttpResponse>) : SteamHttpTransport {
        val requests = mutableListOf<SteamHttpRequest>()
        private var index = 0

        override suspend fun execute(request: SteamHttpRequest): SteamHttpResponse {
            requests += request
            return responses[index++].copy(requestUrl = request.url)
        }
    }
}
