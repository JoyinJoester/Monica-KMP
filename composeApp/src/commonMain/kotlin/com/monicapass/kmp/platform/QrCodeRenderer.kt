package com.monicapass.kmp.platform

expect fun renderQrCodePng(payload: String, size: Int = 512): ByteArray
