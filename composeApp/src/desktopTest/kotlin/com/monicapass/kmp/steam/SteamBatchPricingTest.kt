package com.monicapass.kmp.steam

import kotlin.test.*

class SteamBatchPricingTest {
    private val wallet = SteamWalletInfo.Fallback
    private val item = SteamInventoryItem(730, "2", "1", "1", "0", 1, "Example", "Example", "", "", true, true, false, .10)

    @Test fun knownFeeVectorsAndMaximumReceiveNeverExceedReviewedBuyerPrice() {
        assertEquals(115, SteamBatchPricing.buyerPays(100, wallet))
        assertEquals(3, SteamBatchPricing.buyerPays(1, wallet))
        assertEquals(100, SteamBatchPricing.receiveFromTotal(115, wallet))
        assertNull(SteamBatchPricing.receiveFromTotal(2, wallet))
        assertNull(SteamBatchPricing.buyerPays(Int.MAX_VALUE, wallet))
        assertNull(SteamBatchPricing.buyerPays(100, wallet.copy(currency = 0)))
        assertNull(SteamBatchPricing.buyerPays(100, wallet, Double.NaN))
        assertNull(SteamBatchPricing.buyerPays(100, wallet.copy(currencyIncrement = 0)))
        for (total in 3..1000) {
            val receive = assertNotNull(SteamBatchPricing.receiveFromTotal(total, wallet))
            assertTrue(SteamBatchPricing.buyerPays(receive, wallet)!! <= total)
            assertTrue(SteamBatchPricing.buyerPays(receive + 1, wallet)!! > total)
        }
    }

    @Test fun pricesRejectAmbiguousTruncatedNegativeAndOverflowValues() {
        for (raw in listOf(".5", ",5", "$.50", "EUR ,50", "-1.00", "1.234", "1,234", "1..00", "1 2", "1.2.3", "1e3", "1-2", "1/2", "0", "NaN", "21474836.48", "999999999999999999999"))
            assertNull(SteamBatchPricing.parseLocalizedPrice(raw), raw)
        for (raw in listOf("$1,234.56", "1.234,56 EUR", "1 234,56", "1\u00a0234,56"))
            assertEquals(123456, SteamBatchPricing.parseLocalizedPrice(raw), raw)
        assertEquals(120, SteamBatchPricing.parseLocalizedPrice("1.2"))
        assertEquals(100, SteamBatchPricing.parseLocalizedPrice("1"))
        assertEquals(Int.MAX_VALUE, SteamBatchPricing.parseLocalizedPrice("21474836.47"))
    }

    @Test fun everyPresetUsesOnlyItsBoundItemAndWalletAndRejectsInvalidHistory() {
        val quote = SteamItemQuote(item, wallet, SteamMarketPrice("1.15", "2.30", 1),
            listOf(SteamMarketHistoryPoint("a", 3.45, 1), SteamMarketHistoryPoint("b", 4.60, 1)))
        assertEquals(100, SteamBatchPricing.resolve(SteamBatchPriceMode.LOWEST_LISTING, item, quote, wallet))
        assertEquals(200, SteamBatchPricing.resolve(SteamBatchPriceMode.MEDIAN, item, quote, wallet))
        assertEquals(400, SteamBatchPricing.resolve(SteamBatchPriceMode.RECENT_HIGH, item, quote, wallet))
        assertEquals(300, SteamBatchPricing.resolve(SteamBatchPriceMode.RECENT_LOW, item, quote, wallet))
        assertEquals(99, SteamBatchPricing.resolve(SteamBatchPriceMode.MANUAL, item, null, wallet, 99))
        assertNull(SteamBatchPricing.resolve(SteamBatchPriceMode.LOWEST_LISTING, item.copy(assetId = "2"), quote, wallet))
        assertNull(SteamBatchPricing.resolve(SteamBatchPriceMode.LOWEST_LISTING, item, quote, wallet.copy(currency = 23)))
        assertNull(SteamBatchPricing.resolve(SteamBatchPriceMode.RECENT_HIGH, item,
            quote.copy(history = listOf(SteamMarketHistoryPoint("x", Double.POSITIVE_INFINITY, null))), wallet))
    }
}
