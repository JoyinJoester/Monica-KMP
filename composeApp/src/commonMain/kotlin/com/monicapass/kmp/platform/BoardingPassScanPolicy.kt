package com.monicapass.kmp.platform

import com.monicapass.kmp.ui.secondary.WalletBoardingPassParser

internal val boardingPassFormats = setOf("PDF_417", "AZTEC", "QR_CODE", "DATA_MATRIX")

/** Keep the scanned payload intact: editable itinerary fields are never a barcode source. */
internal fun ScannedBarcode.isSupportedBoardingPass(): Boolean =
    format in boardingPassFormats && rawValue.length <= 8192 &&
        rawValue.all { it.code <= 127 } && WalletBoardingPassParser.parse(rawValue) != null
