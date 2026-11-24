package com.monicapass.kmp.passkey

/** Public request metadata only. No master password, private key, record or response. */
internal object AndroidCredentialRuntime {
    val requests = AndroidCredentialRequestRegistry()
}
