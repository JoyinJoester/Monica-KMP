package com.monicapass.kmp.platform

import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer

internal fun decodeBarcodeSource(source: LuminanceSource): ScannedBarcode? {
    val reader = MultiFormatReader()
    return try {
        val result = reader.decode(BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true))
        ScannedBarcode(result.text, result.barcodeFormat.name)
    } catch (_: NotFoundException) { null } finally { reader.reset() }
}
