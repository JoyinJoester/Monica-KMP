package com.monicapass.kmp.ui.secondary

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class WalletBoardingPassParityTest {
    private val sample = "M1DESMARAIS/LUC       EABC123 YULFRAAC 0834 326J001A0025 100"

    @Test fun mandatoryFieldsAndNearestYearMatchOriginal() {
        val pass = assertNotNull(WalletBoardingPassParser.parse(sample, 20755)) // 2026-10-29
        assertEquals("DESMARAIS/LUC", pass.passenger)
        assertEquals("ABC123", pass.bookingReference)
        assertEquals("YUL", pass.origin)
        assertEquals("FRA", pass.destination)
        assertEquals("AC834", pass.serviceNumber)
        assertEquals("2026-11-22", pass.departure)
        assertEquals("1A", pass.seat)
        assertEquals("J", pass.compartment)
    }

    @Test fun conditionalDataDoesNotCorruptSecondLeg() {
        val pass = assertNotNull(WalletBoardingPassParser.parse(
            "M2DESMARAIS/LUC       EABC123 YULFRAAC 0834 326J001A0025 10A>5180  W0D" +
                "DEF456 FRAGVALH 3664 327Y012C0012 100", 20755))
        assertEquals("YUL", pass.origin)
        assertEquals("GVA", pass.destination)
        assertEquals("ABC123 / DEF456", pass.bookingReference)
        assertEquals("AC834 / LH3664", pass.serviceNumber)
        assertEquals("1A / 12C", pass.seat)
    }

    @Test fun invalidCodesAndIncompleteLegsAreRejected() {
        assertNull(WalletBoardingPassParser.parse(sample.dropLast(1), 20755))
        assertNull(WalletBoardingPassParser.parse(sample.replace("YUL", "yul"), 20755))
        assertNull(WalletBoardingPassParser.parse("otpauth://totp/example?secret=ABC", 20755))
        assertNull(WalletBoardingPassParser.parse(sample.replace("326J", "367J"), 20755))
    }

    @Test fun yearBoundaryChoosesClosestValidDate() {
        assertEquals("2026-12-26", WalletBoardingPassParser.flightDate(360, 20820)) // 2027-01-02
        assertEquals("2027-01-03", WalletBoardingPassParser.flightDate(3, 20817)) // 2026-12-30
    }
}
