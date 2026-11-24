package com.monicapass.kmp.steam

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal actual fun currentEpochSeconds(): Long = System.currentTimeMillis() / 1_000L

/** JVM transport shared by the Windows desktop and Android targets. */
class JvmSteamHttpTransport(
    private val connectTimeoutMillis: Int = 15_000,
    private val readTimeoutMillis: Int = 30_000,
    private val maxResponseBytes: Int = 32 * 1024 * 1024,
    private val allowedHost: (String?) -> Boolean = { isAllowedCommunityHost(it) },
) : SteamHttpTransport {
    private val client = com.monicapass.kmp.send.JvmBitwardenHttpTransport(connectTimeoutMillis, readTimeoutMillis, maxResponseBytes)
    override suspend fun execute(request: SteamHttpRequest): SteamHttpResponse {
        val uri = URI(request.url)
        require(uri.scheme.equals("https", true) && allowedHost(uri.host) && uri.userInfo == null && uri.fragment == null)
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        val response = client.execute(com.monicapass.kmp.send.BitwardenHttpRequest(request.method, request.url, request.headers, request.body))
        return SteamHttpResponse(response.statusCode, response.headers, response.body, request.url)
    }

    companion object {
        internal fun isAllowedCommunityHost(host: String?): Boolean {
            val normalized = host?.lowercase().orEmpty()
            return normalized == "steamcommunity.com" || normalized.endsWith(".steamcommunity.com")
        }
    }
}

class JvmSteamCommunityService(
    private val transport: SteamHttpTransport = JvmSteamHttpTransport(),
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val imageTransport: SteamHttpTransport = JvmSteamHttpTransport(maxResponseBytes = 2 * 1024 * 1024,
        allowedHost = { host -> host != null && (host == "steamstatic.com" || host.endsWith(".steamstatic.com") ||
            host == "steamusercontent.com" || host.endsWith(".steamusercontent.com")) }),
) : SteamCommunityService {
    private val imageSlots = kotlinx.coroutines.sync.Semaphore(3)

    override suspend fun fetchItemImage(url: String): ByteArray? {
        if (url.isBlank()) return null
        val uri = URI(url)
        val host = uri.host?.lowercase().orEmpty()
        require(uri.scheme == "https" && uri.rawUserInfo == null && uri.fragment == null && (uri.port == -1 || uri.port == 443) &&
            (host == "steamstatic.com" || host.endsWith(".steamstatic.com") || host == "steamusercontent.com" || host.endsWith(".steamusercontent.com")))
        imageSlots.acquire()
        try {
            val response = imageTransport.execute(SteamHttpRequest("GET", url, headers = mapOf("Accept" to "image/png,image/jpeg,image/webp")))
            require(response.statusCode == 200 && response.body.size in 1..2 * 1024 * 1024)
            require(com.monicapass.kmp.platform.hasCompletePhotoContainer(response.body))
            return response.body
        } finally { imageSlots.release() }
    }
    override suspend fun fetchConfirmations(
        session: SteamSession,
        nowSeconds: Long,
    ): List<SteamConfirmation> {
        require(session.canUseConfirmations) {
            "Steam 确认请求需要真实 Steam ID、设备 ID、身份密钥和社区会话"
        }
        val query = linkedMapOf(
            "p" to session.deviceId,
            "a" to session.steamId,
            "k" to confirmationHash(session.identitySecret, nowSeconds, "list"),
            "t" to nowSeconds.toString(),
            "m" to "react",
            "tag" to "list",
        )
        val payload = communityGetJson("/mobileconf/getlist", query, session.cookies())
        require(payload.boolValue("success") == true && payload["conf"] is JsonArray) { "Steam confirmation refresh failed" }
        val results = SteamNetworkParsers.parseConfirmationPayload(payload)
        require(results.size == (payload["conf"] as JsonArray).size) { "Incomplete Steam confirmation list" }
        return results
    }

    override suspend fun respondConfirmation(
        session: SteamSession,
        confirmation: SteamConfirmation,
        accept: Boolean,
        nowSeconds: Long,
    ): Boolean {
        require(session.canUseConfirmations) {
            "Steam 确认操作需要真实 Steam ID、设备 ID、身份密钥和社区会话"
        }
        val op = if (accept) "allow" else "cancel"
        val form = linkedMapOf(
            "p" to session.deviceId,
            "a" to session.steamId,
            "k" to confirmationHash(session.identitySecret, nowSeconds, op),
            "t" to nowSeconds.toString(),
            "m" to "react",
            "tag" to op,
            "op" to op,
            "cid" to confirmation.id,
            "ck" to confirmation.nonce,
        )
        val payload = communityPostJson("/mobileconf/ajaxop", form, session.cookies())
        return payload.boolValue("success") == true
    }

    override suspend fun fetchInventoryOverview(session: SteamSession): SteamInventoryOverview {
        require(session.hasCommunitySession) { "Steam 库存需要真实 Steam ID 和社区会话" }
        val html = communityGetText(
            path = "/profiles/${requireSteamId(session)}/inventory/",
            cookies = marketCookies(session),
        )
        return SteamNetworkParsers.parseInventoryOverviewHtml(html, json)
    }

    override suspend fun fetchInventory(
        session: SteamSession,
        appId: Int,
        contextId: String,
        language: String,
        startAssetId: String?,
        count: Int,
    ): SteamInventoryPage {
        require(session.hasCommunitySession) { "Steam 库存需要真实 Steam ID 和社区会话" }
        require(appId > 0) { "Steam appId 无效" }
        require(contextId.isNotBlank()) { "Steam inventory contextId 不能为空" }
        val query = linkedMapOf(
            "l" to language.ifBlank { "english" },
            "count" to count.coerceIn(1, 2_000).toString(),
        )
        startAssetId?.takeIf(String::isNotBlank)?.let { query["start_assetid"] = it }
        val payload = communityGetJson(
            path = "/inventory/${requireSteamId(session)}/$appId/$contextId",
            query = query,
            cookies = marketCookies(session),
        )
        require(payload.boolValue("success") != false && payload["assets"] is JsonArray && payload["descriptions"] is JsonArray) { "Steam inventory refresh failed" }
        return SteamNetworkParsers.parseInventoryPage(payload)
    }

    override suspend fun fetchMarketPrice(
        appId: Int,
        marketHashName: String,
        currency: Int,
    ): SteamMarketPrice? {
        require(appId > 0) { "Steam market appId 无效" }
        require(marketHashName.isNotBlank()) { "Steam market_hash_name 不能为空" }
        val payload = communityGetJson(
            path = "/market/priceoverview/",
            query = mapOf(
                "appid" to appId.toString(),
                "currency" to currency.coerceAtLeast(1).toString(),
                "market_hash_name" to marketHashName,
            ),
            cookies = emptyMap(),
        )
        return SteamNetworkParsers.parseMarketPrice(payload)
    }

    override suspend fun fetchMarketHistory(
        session: SteamSession,
        appId: Int,
        marketHashName: String,
        points: Int,
    ): List<SteamMarketHistoryPoint> {
        require(session.hasCommunitySession) { "Steam 市场历史需要社区会话" }
        val payload = communityGetJson(
            path = "/market/pricehistory/",
            query = mapOf("appid" to appId.toString(), "market_hash_name" to marketHashName),
            cookies = marketCookies(session),
        )
        return SteamNetworkParsers.parseMarketHistory(payload, points)
    }

    override suspend fun fetchMyListings(
        session: SteamSession,
        start: Int,
        count: Int,
    ): SteamMarketListingsPage {
        require(session.hasCommunitySession) { "Steam 市场挂单需要社区会话" }
        val normalizedStart = start.coerceAtLeast(0)
        val normalizedCount = count.coerceIn(1, 100)
        val payload = communityGetJson(
            path = "/market/mylistings/",
            query = mapOf(
                "norender" to "1",
                "start" to normalizedStart.toString(),
                "count" to normalizedCount.toString(),
                "l" to session.language.ifBlank { "english" },
            ),
            cookies = marketCookies(session),
        )
        require(payload.boolValue("success") != false && payload["num_active_listings"] is JsonPrimitive && payload["listings"] is JsonArray) { "Steam listing refresh failed" }
        return SteamNetworkParsers.parseListingsPage(payload, normalizedStart, normalizedCount)
    }

    override suspend fun sellInventoryItem(
        session: SteamSession,
        item: SteamInventoryItem,
        priceReceive: Int,
    ): SteamMarketSellResult {
        require(session.hasCommunitySession) { "Steam 出售需要社区会话" }
        require(item.marketable && item.tradable) { "此库存物品不可出售或转移" }
        require(priceReceive > 0) { "出售价格必须是正整数（货币最小单位）" }
        val sessionId = newSessionId()
        val payload = communityPostJson(
            path = "/market/sellitem/",
            form = mapOf(
                "sessionid" to sessionId,
                "appid" to item.appId.toString(),
                "contextid" to item.contextId,
                "assetid" to item.assetId,
                "amount" to "1",
                "price" to priceReceive.toString(),
            ),
            cookies = session.cookies(includeSession = true) + ("sessionid" to sessionId),
            referer = "https://steamcommunity.com/profiles/${requireSteamId(session)}/inventory/",
        )
        return SteamNetworkParsers.parseSellResult(payload)
    }

    override suspend fun cancelMarketListing(
        session: SteamSession,
        listing: SteamMarketListing,
    ): Boolean {
        require(session.hasCommunitySession) { "Steam 撤单需要社区会话" }
        require(listing.listingId.matches(Regex("\\d+"))) { "Steam 挂单 ID 无效" }
        val sessionId = newSessionId()
        val payload = communityPostJson(
            path = "/market/removelisting/${listing.listingId}",
            form = mapOf("sessionid" to sessionId),
            cookies = session.cookies(includeSession = true) + ("sessionid" to sessionId),
            referer = "https://steamcommunity.com/market/",
        )
        return SteamNetworkParsers.isCancelSuccess(payload)
    }

    private suspend fun communityGetJson(
        path: String,
        query: Map<String, String>,
        cookies: Map<String, String>,
        referer: String? = null,
    ): JsonObject {
        val response = communityRequest(
            method = "GET",
            path = path,
            query = query,
            cookies = cookies,
            referer = referer,
        )
        return parseJsonResponse(response)
    }

    private suspend fun communityPostJson(
        path: String,
        form: Map<String, String>,
        cookies: Map<String, String>,
        referer: String? = null,
    ): JsonObject {
        val body = form.entries.joinToString("&") { (key, value) ->
            "${urlEncode(key)}=${urlEncode(value)}"
        }.encodeToByteArray()
        val response = communityRequest(
            method = "POST",
            path = path,
            query = emptyMap(),
            cookies = cookies,
            referer = referer,
            body = body,
        )
        return parseJsonResponse(response)
    }

    private suspend fun communityGetText(
        path: String,
        query: Map<String, String> = emptyMap(),
        cookies: Map<String, String>,
        referer: String? = null,
    ): String {
        var currentUrl = buildUrl(path, query)
        var currentReferer = referer
        val cookieJar = LinkedHashMap(cookies)
        repeat(MAX_REDIRECTS + 1) { redirectIndex ->
            val response = transport.execute(
                SteamHttpRequest(
                    method = "GET",
                    url = currentUrl,
                    headers = communityHeaders(cookieJar, currentReferer, acceptJson = false),
                ),
            )
            absorbCookies(response, cookieJar)
            if (response.isSuccessful) return response.body.decodeToString()
            if (!response.isRedirect) throw communityFailure(response)
            val target = resolveRedirect(currentUrl, response.header("Location"))
            if (redirectIndex == MAX_REDIRECTS) throw SteamNetworkException("Steam community 重定向次数超限")
            currentReferer = currentUrl
            currentUrl = target
        }
        throw SteamNetworkException("Steam community 请求失败")
    }

    private suspend fun communityRequest(
        method: String,
        path: String,
        query: Map<String, String>,
        cookies: Map<String, String>,
        referer: String?,
        body: ByteArray? = null,
    ): SteamHttpResponse {
        val url = buildUrl(path, query)
        val response = transport.execute(
            SteamHttpRequest(
                method = method,
                url = url,
                headers = communityHeaders(cookies, referer, acceptJson = true, hasBody = body != null),
                body = body,
            ),
        )
        if (!response.isSuccessful) throw communityFailure(response)
        return response
    }

    private fun parseJsonResponse(response: SteamHttpResponse): JsonObject {
        val body = response.body.decodeToString().trim()
        require(body.isNotBlank() && body.startsWith("{")) { "Steam response is incomplete" }
        return runCatching { json.parseToJsonElement(body).jsonObject }
            .getOrElse { throw SteamNetworkException("Steam 返回的 JSON 无法解析", it) }
    }

    private fun communityHeaders(
        cookies: Map<String, String>,
        referer: String?,
        acceptJson: Boolean,
        hasBody: Boolean = false,
    ): Map<String, String> = buildMap {
        put("User-Agent", "Monica-KMP/1.0 (Steam Android compatible)")
        put("Accept", if (acceptJson) "application/json, text/plain, */*" else "text/html, */*")
        put("X-Requested-With", "com.valvesoftware.android.steam.community")
        if (hasBody) put("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
        referer?.let {
            require(isAllowedCommunityUrl(it)) { "Steam referer 域名不在允许范围内" }
            put("Referer", it)
        }
        if (cookies.isNotEmpty()) put("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
    }

    private fun communityFailure(response: SteamHttpResponse): SteamNetworkException {
        if (response.isRedirect) {
            val location = response.header("Location").orEmpty()
            val target = runCatching { URI(response.requestUrl).resolve(location).toString() }.getOrNull()
            return if (target?.contains("/login/") == true) {
                SteamNetworkException("Steam community 会话已过期，请重新导入会话")
            } else {
                SteamNetworkException("Steam community 重定向被阻止")
            }
        }
        return SteamNetworkException("Steam community 请求失败：HTTP ${response.statusCode}")
    }

    private fun absorbCookies(response: SteamHttpResponse, cookieJar: MutableMap<String, String>) {
        response.headers.entries
            .filter { it.key.equals("Set-Cookie", ignoreCase = true) }
            .flatMap { it.value }
            .forEach { raw ->
                val pair = raw.substringBefore(';').split('=', limit = 2)
                if (pair.size == 2) {
                    val name = pair[0].trim()
                    val value = pair[1].trim()
                    if (name.isNotBlank()) {
                        if (raw.contains("max-age=0", ignoreCase = true) || raw.contains("expires=Thu, 01 Jan 1970", ignoreCase = true)) {
                            cookieJar.remove(name)
                        } else {
                            cookieJar[name] = value
                        }
                    }
                }
            }
    }

    private fun resolveRedirect(currentUrl: String, location: String?): String {
        require(!location.isNullOrBlank()) { "Steam community 重定向缺少 Location" }
        val target = runCatching { URI(currentUrl).resolve(location).toString() }
            .getOrElse { throw SteamNetworkException("Steam community 重定向地址无效", it) }
        require(isAllowedCommunityUrl(target)) { "Steam community 重定向域名不在允许范围内" }
        return target
    }

    private fun buildUrl(path: String, query: Map<String, String>): String {
        require(path.startsWith('/')) { "Steam community 路径必须以 / 开头" }
        val base = "https://steamcommunity.com$path"
        if (query.isEmpty()) return base
        return base + "?" + query.entries.joinToString("&") { (key, value) ->
            "${urlEncode(key)}=${urlEncode(value)}"
        }
    }

    private fun marketCookies(session: SteamSession): Map<String, String> = buildMap {
        putAll(session.cookies(includeSession = true))
        if (get("sessionid").isNullOrBlank()) put("sessionid", newSessionId())
    }

    private fun requireSteamId(session: SteamSession): String {
        require(session.hasRealSteamId) { "Steam 真实 Steam ID 无效" }
        return session.steamId
    }

    companion object {
        private const val MAX_REDIRECTS = 6
        private val random = SecureRandom()

        fun newSessionId(): String {
            val bytes = ByteArray(12)
            random.nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }

        fun isAllowedCommunityUrl(url: String): Boolean {
            val uri = runCatching { URI(url) }.getOrNull() ?: return false
            return uri.scheme.equals("https", ignoreCase = true) &&
                JvmSteamHttpTransport.isAllowedCommunityHost(uri.host)
        }
    }
}

object SteamNetworkParsers {
    private const val ITEM_IMAGE_BASE = "https://community.fastly.steamstatic.com/economy/image/"

    fun parseInventoryOverviewHtml(html: String, json: Json = Json { ignoreUnknownKeys = true }): SteamInventoryOverview {
        val apps = requireNotNull(extractJsonObject(html, "g_rgAppContextData", json)) { "Steam inventory page is unavailable" }
        val walletObject = extractJsonObject(html, "g_rgWalletInfo", json)
        val wallet = walletObject?.let(::parseWallet) ?: SteamWalletInfo.Fallback.copy(currency = 0)
        val games = buildList {
            apps?.forEach { (appIdText, rawApp) ->
                val app = rawApp as? JsonObject ?: return@forEach
                val contexts = app["rgContexts"] as? JsonObject ?: return@forEach
                contexts.forEach { (contextId, rawContext) ->
                    val context = rawContext as? JsonObject ?: return@forEach
                    val count = context.intValue("asset_count")
                    if (count <= 0) return@forEach
                    add(
                        SteamInventoryGame(
                            appId = appIdText.toIntOrNull() ?: 0,
                            contextId = contextId,
                            name = app.stringValue("name"),
                            contextName = context.stringValue("name"),
                            iconUrl = app.stringValue("icon"),
                            itemCount = count,
                        ),
                    )
                }
            }
        }.sortedByDescending { it.itemCount }
        return SteamInventoryOverview(games = games, wallet = wallet)
    }

    fun parseInventoryPage(payload: JsonObject): SteamInventoryPage {
        val descriptions = requireNotNull(payload["descriptions"] as? JsonArray)
            .map { requireNotNull(it as? JsonObject) }
            .groupBy { "${it.stringValue("classid")}_${it.stringValue("instanceid")}" }
        require(descriptions.values.all { rows -> rows.distinct().size == 1 }) { "Ambiguous Steam descriptions" }
        val items = requireNotNull(payload["assets"] as? JsonArray).map { rawAsset ->
            val asset = requireNotNull(rawAsset as? JsonObject)
            val key = "${asset.stringValue("classid")}_${asset.stringValue("instanceid")}"
            val description = requireNotNull(descriptions[key]?.firstOrNull()) { "Missing Steam asset description" }
            require(asset.intValue("appid") > 0 && listOf("contextid", "assetid", "classid", "instanceid").all {
                asset.stringValue(it).matches(Regex("[0-9]+"))
            } && asset.intValue("amount") > 0) { "Invalid Steam asset" }
            require(description.boolValue("marketable") != null && description.boolValue("tradable") != null)
            SteamInventoryItem(
                appId = asset.intValue("appid"),
                contextId = asset.stringValue("contextid"),
                assetId = asset.stringValue("assetid"),
                classId = asset.stringValue("classid"),
                instanceId = asset.stringValue("instanceid"),
                amount = asset.intValue("amount"),
                marketHashName = description.stringValue("market_hash_name"),
                name = description.stringValue("name").ifBlank { description.stringValue("market_name") },
                type = description.stringValue("type"),
                iconUrl = itemImageUrl(description.stringValue("icon_url")),
                marketable = description.boolValue("marketable") == true,
                tradable = description.boolValue("tradable") == true,
                commodity = description.boolValue("commodity") == true,
                publisherFeePercent = description.doubleValueOrNull("market_fee"),
            )
        }
        require(items.distinctBy { Triple(it.appId, it.contextId, it.assetId) }.size == items.size) { "Duplicate Steam assets" }
        require(payload.intValue("total_inventory_count") >= items.size)
        require(payload.boolValue("more_items") != true || payload.stringValue("last_assetid").matches(Regex("[0-9]+")))
        return SteamInventoryPage(
            items = items,
            lastAssetId = payload.stringValue("last_assetid").takeIf(String::isNotBlank),
            hasMore = payload.boolValue("more_items") == true,
            totalCount = payload.intValue("total_inventory_count"),
        )
    }

    fun parseMarketPrice(payload: JsonObject): SteamMarketPrice? {
        if (payload.boolValue("success") != true) return null
        return SteamMarketPrice(
            lowestPrice = payload.stringValue("lowest_price").takeIf(String::isNotBlank),
            medianPrice = payload.stringValue("median_price").takeIf(String::isNotBlank),
            volume = payload.stringValue("volume").replace(",", "").toIntOrNull(),
        )
    }

    fun parseMarketHistory(payload: JsonObject, points: Int = 60): List<SteamMarketHistoryPoint> {
        if (payload.boolValue("success") != true) return emptyList()
        return requireNotNull(payload["prices"] as? JsonArray).map { raw ->
            val point = requireNotNull(raw as? JsonArray)
            val price = requireNotNull((point.getOrNull(1) as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull())
            require(price.isFinite() && price > 0) { "Invalid Steam history price" }
            SteamMarketHistoryPoint(
                label = (point.getOrNull(0) as? JsonPrimitive)?.contentOrNull.orEmpty(),
                price = price,
                volume = (point.getOrNull(2) as? JsonPrimitive)?.contentOrNull?.replace(",", "")?.toIntOrNull(),
            )
        }.takeLast(points.coerceAtLeast(1))
    }

    fun parseListingsPage(payload: JsonObject, start: Int, count: Int): SteamMarketListingsPage {
        val total = requireNotNull((payload["num_active_listings"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull())
        require(total >= 0)
        val rawListings = requireNotNull(payload["listings"] as? JsonArray)
        val listings = rawListings.mapNotNull { raw ->
            val listing = requireNotNull(raw as? JsonObject)
            val asset = requireNotNull(listing["asset"] as? JsonObject)
            require(listing.stringValue("listingid").matches(Regex("[0-9]+")) && listing.boolValue("active") != null)
            SteamMarketListing(
                listingId = listing.stringValue("listingid"),
                appId = asset.intValue("appid"),
                contextId = asset.stringValue("contextid"),
                assetId = asset.stringValue("id").ifBlank { asset.stringValue("assetid") },
                marketHashName = asset.stringValue("market_hash_name"),
                name = asset.stringValue("name").ifBlank { asset.stringValue("market_name") },
                iconUrl = itemImageUrl(asset.stringValue("icon_url")),
                sellerReceives = listing.intValue("price"),
                fee = listing.intValue("fee"),
                createdAt = listing.stringValue("time_created").toLongOrNull()
                    ?: listing.intValue("time_created").toLong(),
                active = listing.boolValue("active") == true,
            )
        }.filter { it.active }
        val nextStart = start.coerceAtLeast(0) + rawListings.size
        return SteamMarketListingsPage(
            items = listings,
            totalActive = total,
            nextStart = nextStart,
            hasMore = if (total > 0) rawListings.isNotEmpty() && nextStart < total else rawListings.size >= count.coerceAtLeast(1),
        )
    }

    fun parseSellResult(payload: JsonObject): SteamMarketSellResult = SteamMarketSellResult(
        success = payload.boolValue("success") == true,
        requiresConfirmation = payload.boolValue("requires_confirmation") == true ||
            payload.boolValue("needs_mobile_confirmation") == true,
        message = payload.stringValue("message").takeIf(String::isNotBlank),
    )

    fun isCancelSuccess(payload: JsonObject): Boolean {
        if (payload.boolValue("needauth") == true || payload.boolValue("needsauth") == true) return false
        val success = payload["success"] as? JsonPrimitive ?: return false
        return success.booleanOrNull == true
    }

    fun parseConfirmationPayload(payload: JsonObject): List<SteamConfirmation> {
        if (payload.boolValue("success") != true) return emptyList()
        return (payload["conf"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.toConfirmation() }
    }

    private fun JsonObject.toConfirmation(): SteamConfirmation? {
        val id = stringAny("id", "confid") ?: return null
        val nonce = stringAny("nonce", "key") ?: return null
        val summary = when (val value = this["summary"]) {
            is JsonArray -> value.joinToString("\n") { it.textValue() }
            else -> value.textValue()
        }
        return SteamConfirmation(
            id = id,
            nonce = nonce,
            type = stringAny("type", "conf_type").orEmpty(),
            headline = stringAny("headline", "creator").orEmpty(),
            summary = summary,
            imageUrl = imageUrl(),
            creationTime = longAny("creation_time", "time") ?: 0L,
        )
    }

    private fun JsonObject.imageUrl(): String {
        val direct = stringAny("icon", "icon_url", "image", "image_url", "imageUrl", "creator_avatar")
        if (!direct.isNullOrBlank()) return direct
        val details = this["details"] as? JsonObject ?: return ""
        return details.stringAny("icon", "icon_url", "image", "image_url", "imageUrl", "asset_icon", "asset_icon_url").orEmpty()
    }

    private fun parseWallet(payload: JsonObject): SteamWalletInfo = SteamWalletInfo(
        currency = payload.intValue("wallet_currency").coerceAtLeast(0),
        steamFeePercent = payload.doubleValueOrNull("wallet_fee_percent") ?: 0.05,
        publisherFeePercent = payload.doubleValueOrNull("wallet_publisher_fee_percent_default") ?: 0.10,
        marketMinimum = payload.intValue("wallet_market_minimum").coerceAtLeast(1),
        currencyIncrement = payload.intValue("wallet_currency_increment").coerceAtLeast(1),
    )

    private fun extractJsonObject(html: String, variableName: String, json: Json): JsonObject? {
        val match = Regex("${Regex.escape(variableName)}\\s*=\\s*").find(html) ?: return null
        var index = match.range.last + 1
        if (index >= html.length || html[index] != '{') return null
        val start = index
        var depth = 0
        var quote: Char? = null
        while (index < html.length) {
            val char = html[index]
            if (quote != null) {
                if (char == '\\') index++ else if (char == quote) quote = null
            } else {
                when (char) {
                    '\'', '"' -> quote = char
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return runCatching { json.parseToJsonElement(html.substring(start, index + 1)).jsonObject }.getOrNull()
                    }
                }
            }
            index++
        }
        return null
    }

    private fun itemImageUrl(raw: String): String {
        if (raw.isBlank()) return ""
        if (raw.startsWith("https://")) return raw
        return ITEM_IMAGE_BASE + raw.removePrefix("/")
    }

    private fun JsonObject.stringAny(vararg keys: String): String? {
        keys.forEach { key -> this[key].textValue().takeIf(String::isNotBlank)?.let { return it } }
        return null
    }

    private fun JsonObject.longAny(vararg keys: String): Long? {
        keys.forEach { key ->
            val value = this[key]?.jsonPrimitive ?: return@forEach
            value.contentOrNull?.toLongOrNull()?.let { return it }
        }
        return null
    }
}

private fun JsonObject.stringValue(key: String): String = this[key].textValue()

private fun JsonObject.intValue(key: String): Int {
    val value = this[key] as? JsonPrimitive ?: return 0
    return value.intOrNull ?: value.contentOrNull?.toIntOrNull() ?: 0
}

private fun JsonObject.doubleValueOrNull(key: String): Double? {
    val value = this[key] as? JsonPrimitive ?: return null
    return value.doubleOrNull ?: value.contentOrNull?.toDoubleOrNull()
}

private fun JsonObject.boolValue(key: String): Boolean? {
    val value = this[key] as? JsonPrimitive ?: return null
    return value.booleanOrNull ?: when (value.contentOrNull?.lowercase()) {
        "1", "true" -> true
        "0", "false" -> false
        else -> null
    }
}

private fun JsonElement?.textValue(): String = (this as? JsonPrimitive)?.contentOrNull.orEmpty()

private fun JsonArray?.orEmpty(): JsonArray = this ?: JsonArray(emptyList())

private fun isAllowedCommunityUrl(url: String): Boolean = JvmSteamCommunityService.isAllowedCommunityUrl(url)

private fun urlEncode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

private fun confirmationHash(identitySecretBase64: String, unixTimeSeconds: Long, tag: String): String {
    val key = decodeBase64(identitySecretBase64)
    val time = ByteBuffer.allocate(Long.SIZE_BYTES).order(ByteOrder.BIG_ENDIAN).putLong(unixTimeSeconds).array()
    val payload = time + tag.take(32).encodeToByteArray()
    return Base64.getEncoder().encodeToString(hmacSha1(key, payload))
}

private fun hmacSha1(key: ByteArray, payload: ByteArray): ByteArray = Mac.getInstance("HmacSHA1").run {
    init(SecretKeySpec(key, "HmacSHA1"))
    doFinal(payload)
}

private fun decodeBase64(value: String): ByteArray {
    val clean = value.filterNot(Char::isWhitespace)
    require(clean.isNotBlank()) { "Steam Base64 密钥为空" }
    val padded = clean + "=".repeat((4 - clean.length % 4) % 4)
    return runCatching { Base64.getDecoder().decode(padded) }
        .getOrElse { Base64.getUrlDecoder().decode(padded) }
}
