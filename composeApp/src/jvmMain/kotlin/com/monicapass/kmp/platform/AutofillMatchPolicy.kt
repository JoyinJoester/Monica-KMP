package com.monicapass.kmp.platform

import com.monicapass.kmp.domain.VaultEntry
import java.net.IDN
import java.net.URI
import java.util.Locale

/** Platform-independent matching after Android has supplied the activity identity. */
internal object AutofillMatchPolicy {
    // A browser package is a container for unrelated sites, never a credential match by itself.
    private val browserPackages = setOf(
        "com.android.browser", "com.android.chrome", "com.chrome.beta", "com.chrome.dev",
        "com.chrome.canary", "com.google.android.apps.chrome", "org.mozilla.firefox",
        "org.mozilla.firefox_beta", "org.mozilla.fenix", "org.mozilla.fenix.nightly",
        "io.github.forkmaintainers.iceraven", "com.microsoft.emmx", "com.sec.android.app.sbrowser",
        "com.mi.globalbrowser", "mark.via", "mark.via.gp", "com.ucmobile", "com.uc.browser.en",
        "com.uc.browser.hd", "com.tencent.mtt", "com.baidu.browser.apps", "com.qihoo.browser",
        "com.ijinshan.browser_fast", "com.opera.browser", "com.brave.browser", "com.kiwibrowser.browser",
    )

    fun isBrowser(packageName: String): Boolean = packageName.lowercase(Locale.ROOT) in browserPackages

    fun matches(entry: VaultEntry, packageName: String, webDomain: String?, webScheme: String?): Boolean {
        if (packageName.isBlank() || entry.isDeleted || entry.isArchived) return false
        if (!isBrowser(packageName)) {
            // Any app can provide webDomain in a ViewNode. It grants no website identity.
            return entry.appPackageName == packageName || entry.linkedApps.any { it.packageName == packageName }
        }
        if (!webScheme.equals("https", ignoreCase = true)) return false
        val host = canonicalHost(webDomain) ?: return false
        return entry.hostMatchWebsites.any { website ->
            runCatching {
                val uri = URI(if ("://" in website) website else "https://$website")
                uri.scheme.equals("https", ignoreCase = true) && uri.userInfo == null &&
                    canonicalHost(uri.host) == host
            }.getOrDefault(false)
        }
    }

    /** A native URL grants no identity to a WebView host app. Accept an exact Android package
     * URI for native apps, or the exact HTTPS host and default port for a trusted browser. */
    fun matchesNative(url: String, packageName: String, webDomain: String?, webScheme: String?): Boolean {
        if (packageName.isBlank() || url.length > 8192) return false
        if (!isBrowser(packageName)) return webDomain == null && url == "androidapp://$packageName"
        if (!webScheme.equals("https", ignoreCase = true)) return false
        val host = canonicalHost(webDomain) ?: return false
        return runCatching {
            val uri = URI(url)
            uri.scheme.equals("https", true) && uri.userInfo == null && uri.port in setOf(-1, 443) &&
                uri.host != null && canonicalHost(uri.host) == host
        }.getOrDefault(false)
    }

    private fun canonicalHost(value: String?): String? = runCatching {
        val host = value?.takeIf { it.isNotBlank() && it == it.trim() && !it.endsWith('.') } ?: return null
        require(host.none { it in "/:@?#\\" || it.isWhitespace() })
        IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES).lowercase(Locale.ROOT)
    }.getOrNull()
}
