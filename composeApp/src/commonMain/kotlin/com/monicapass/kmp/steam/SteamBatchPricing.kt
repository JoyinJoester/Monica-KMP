package com.monicapass.kmp.steam

import kotlin.math.floor
import kotlin.math.roundToLong

enum class SteamBatchPriceMode { LOWEST_LISTING, MEDIAN, RECENT_HIGH, RECENT_LOW, MANUAL }
data class SteamSaleEntry(val item: SteamInventoryItem, val priceReceive: Int)
data class SteamItemQuote(val item: SteamInventoryItem, val wallet: SteamWalletInfo,
    val price: SteamMarketPrice?, val history: List<SteamMarketHistoryPoint>)

/** Android fee semantics with checked bounds; unavailable prices never turn into a minimum-price sale. */
object SteamBatchPricing {
    fun validReceive(value: Int, wallet: SteamWalletInfo): Boolean = validWallet(wallet) &&
        value >= wallet.marketMinimum && value % wallet.currencyIncrement == 0

    private fun validWallet(wallet: SteamWalletInfo) = wallet.currencyCode != null && wallet.marketMinimum > 0 &&
        wallet.currencyIncrement > 0 && wallet.steamFeePercent.isFinite() && wallet.steamFeePercent in 0.0..1.0 &&
        wallet.publisherFeePercent.isFinite() && wallet.publisherFeePercent in 0.0..1.0

    fun buyerPays(receive: Int, wallet: SteamWalletInfo, publisherPercent: Double? = null): Int? {
        if (!validReceive(receive, wallet)) return null
        val publisher = publisherPercent ?: wallet.publisherFeePercent
        if (!publisher.isFinite() || publisher !in 0.0..1.0) return null
        fun fee(percent: Double): Long {
            if (percent == 0.0) return 0L
            val raw = floor(receive.toDouble() * percent).toLong()
            val increment = wallet.currencyIncrement.toLong()
            return when {
                raw <= wallet.marketMinimum -> wallet.marketMinimum.toLong()
                raw <= increment -> increment
                else -> (raw.toDouble() / increment).roundToLong() * increment
            }
        }
        return (receive.toLong() + fee(wallet.steamFeePercent) + fee(publisher)).takeIf { it <= Int.MAX_VALUE }?.toInt()
    }

    fun receiveFromTotal(total: Int, wallet: SteamWalletInfo, publisherPercent: Double? = null): Int? {
        if (!validWallet(wallet) || total <= 0) return null
        val increment = wallet.currencyIncrement.toLong()
        var low = (wallet.marketMinimum.toLong() + increment - 1) / increment
        var high = total.toLong() / increment
        var best: Int? = null
        while (low <= high) {
            val mid = low + (high - low) / 2
            val receive = (mid * increment).toInt()
            val buyer = buyerPays(receive, wallet, publisherPercent)
            if (buyer != null && buyer <= total) { best = receive; low = mid + 1 } else high = mid - 1
        }
        return best
    }

    fun resolve(mode: SteamBatchPriceMode, item: SteamInventoryItem, quote: SteamItemQuote?, wallet: SteamWalletInfo,
        manual: Int? = null): Int? {
        if (mode == SteamBatchPriceMode.MANUAL) return manual?.takeIf { buyerPays(it, wallet, item.publisherFeePercent) != null }
        if (quote?.item != item || quote.wallet != wallet) return null
        val total = when (mode) {
            SteamBatchPriceMode.LOWEST_LISTING -> parseLocalizedPrice(quote.price?.lowestPrice)
            SteamBatchPriceMode.MEDIAN -> parseLocalizedPrice(quote.price?.medianPrice)
            SteamBatchPriceMode.RECENT_HIGH, SteamBatchPriceMode.RECENT_LOW -> {
                val values = quote.history.map { it.price }
                if (values.isEmpty() || values.any { !it.isFinite() || it <= 0 }) return null
                val value = if (mode == SteamBatchPriceMode.RECENT_HIGH) values.max() else values.min()
                val scaled = value * 100.0
                if (!scaled.isFinite() || scaled > Int.MAX_VALUE || scaled < 1) null else scaled.roundToLong().toInt()
            }
            SteamBatchPriceMode.MANUAL -> null
        } ?: return null
        return receiveFromTotal(total, wallet, item.publisherFeePercent)
    }

    /** Decimal/manual values and unambiguous grouped prices only. Reject signs, ranges and truncated fractions. */
    fun parseLocalizedPrice(raw: String?): Int? {
        val text = raw?.trim()?.takeIf { it.length in 1..96 } ?: return null
        if (text.any { it in "-+−–—()%" }) return null
        val match = Regex("[0-9][0-9.,\\s\\u00a0\\u202f]*").findAll(text).toList().singleOrNull() ?: return null
        // A decimal mark outside the matched number must never turn .50 into 50.00.
        if (text.substring(0, match.range.first).any { it == '.' || it == ',' } ||
            text.substring(match.range.last + 1).any { it == '.' || it == ',' }) return null
        val token = match.value.trim()
        if (token.any { it.isWhitespace() || it == '\u00a0' || it == '\u202f' } &&
            !Regex("[0-9]{1,3}([\\s\\u00a0\\u202f][0-9]{3})+([.,][0-9]{1,2})?").matches(token)) return null
        val compact = token.replace(Regex("[\\s\\u00a0\\u202f]"), "")
        val dot = compact.lastIndexOf('.'); val comma = compact.lastIndexOf(',')
        val decimal = maxOf(dot, comma).takeIf { it >= 0 && compact.length - it - 1 in 1..2 }
        val whole = if (decimal == null) compact else compact.substring(0, decimal)
        val fraction = if (decimal == null) "" else compact.substring(decimal + 1)
        // A single separator followed by three digits is ambiguous between grouping and a fraction.
        if (decimal == null && whole.any { it == '.' || it == ',' }) return null
        val grouping = if (decimal == null) null else when (compact[decimal]) { '.' -> ','; else -> '.' }
        if (whole.any { it !in '0'..'9' && it != grouping }) return null
        if (grouping != null && grouping in whole && !Regex("[0-9]{1,3}(\\${grouping}[0-9]{3})+").matches(whole)) return null
        val integer = whole.filter { it in '0'..'9' }.toLongOrNull() ?: return null
        if (integer > Int.MAX_VALUE / 100L) return null
        val minor = integer * 100 + fraction.padEnd(2, '0').toInt()
        return minor.takeIf { it in 1..Int.MAX_VALUE }?.toInt()
    }

    fun formatMinor(value: Int, wallet: SteamWalletInfo): String =
        "${wallet.currencyCode ?: "?"} ${value / 100}.${(value % 100).toString().padStart(2, '0')}"
}
