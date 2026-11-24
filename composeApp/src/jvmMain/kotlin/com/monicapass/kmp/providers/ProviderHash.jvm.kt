package com.monicapass.kmp.providers

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import com.monicapass.kmp.providers.webdav.WebDavAccount
import okhttp3.HttpUrl.Companion.toHttpUrl

actual suspend fun providerSha256(bytes: ByteArray): String = withContext(Dispatchers.Default) {
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

actual fun webDavProviderIdentity(account: WebDavAccount): String {
    val url = account.endpoint.toHttpUrl()
    return (listOf(url.scheme, url.host, url.port.toString()) + url.pathSegments.dropLastWhile { it.isEmpty() } + account.username).joinToString("") { "${it.length}:$it" }
}
