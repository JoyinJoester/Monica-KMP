package com.monicapass.kmp.platform

import com.monicapass.kmp.domain.VaultBoardingPassBarcode

/** The stored BCBP and symbology are immutable inputs; no itinerary-derived replacement. */
internal expect fun renderBoardingPassBarcodePng(
    code: VaultBoardingPassBarcode, width: Int, height: Int, rotateToFit: Boolean = false,
): ByteArray?
