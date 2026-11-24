package com.monicapass.kmp.platform

expect fun renderQrCodePng(payload: String, size: Int = 512): ByteArray

expect fun renderBarcodePng(rawValue: String, format: String, size: Int = 512): ByteArray

expect fun decodeBarcodeImage(bytes: ByteArray): ScannedBarcode?
