package com.monicapass.kmp.platform

import com.monicapass.kmp.exchange.ExchangeFile

/** The caller owns and clears the returned bytes; cancellation never creates a vault attachment. */
interface PhotoCaptureGateway {
    val isAvailable: Boolean
    suspend fun capture(): ExchangeFile?
}

object UnavailablePhotoCaptureGateway : PhotoCaptureGateway {
    override val isAvailable: Boolean = false
    override suspend fun capture(): ExchangeFile? = null
}
