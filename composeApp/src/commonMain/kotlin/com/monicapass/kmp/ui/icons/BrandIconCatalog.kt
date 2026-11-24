package com.monicapass.kmp.ui.icons

/** Offline Stratum v1.4.0 inventory. Unknown user slugs never become resource paths. */
internal data class BrandIconOption(val slug: String, val label: String)

internal object BrandIconCatalog {
    private val paths = bundledBrandIconPaths.toSet()
    val options: List<BrandIconOption> = paths.map { it.substringAfterLast('/').removeSuffix(".png").removeSuffix("_dark") }
        .distinct().map { BrandIconOption(it, prettyLabel(it)) }.sortedBy { it.label.lowercase() }
    val slugs: Set<String> = options.mapTo(linkedSetOf()) { it.slug }

    fun search(query: String): List<BrandIconOption> {
        val needle = query.trim().lowercase()
        return if (needle.isEmpty()) options else options.filter {
            needle in it.slug || needle in it.label.lowercase()
        }
    }

    fun assetPath(slug: String, darkTheme: Boolean): String? {
        val normalized = slug.trim().lowercase().replace(" ", "")
        if (normalized !in slugs) return null
        val variants = if (darkTheme) listOf("${normalized}_dark", normalized) else listOf(normalized, "${normalized}_dark")
        return variants.flatMap { listOf("icons/$it.png", "extraicons/$it.png") }
            .firstOrNull { it in paths }?.let { "files/stratum_icons/$it" }
    }

    private fun prettyLabel(slug: String): String = slug.replace('_', ' ').replace('-', ' ')
        .split(' ').filter(String::isNotBlank).joinToString(" ") {
            if (it.length <= 3) it.uppercase() else it.replaceFirstChar(Char::titlecase)
        }
}

private val aliases = mapOf("steampowered" to "steam", "steamcommunity" to "steam", "office365" to "office", "live" to "microsoft", "x" to "twitter")
private val genericHostLabels = setOf("www", "m", "mobile", "login", "auth", "account", "accounts", "secure", "id", "api", "app", "store", "com", "net", "org", "io", "co", "dev", "android")
private val genericPackageParts = setOf("com", "net", "org", "io", "co", "dev", "app", "android")
private val multipartSuffixes = setOf("co.uk", "org.uk", "ac.uk", "gov.uk", "com.cn", "com.hk", "co.jp", "com.au", "com.br", "co.in")
private val nonAlphanumeric = Regex("[^a-z0-9]")
private val nonAlphanumericOrSpace = Regex("[^a-z0-9 ]")

/** Mirrors Android's website-first matching. A known website never borrows another app's brand. */
internal fun resolveAutomaticBrandIcon(website: String, title: String = "", appPackageName: String = "", availableSlugs: Set<String> = BrandIconCatalog.slugs): String? {
    val candidates = linkedSetOf<String>()
    fun add(raw: String) {
        val token = raw.trim().lowercase().replace(nonAlphanumeric, "")
        if (token.isNotEmpty()) { candidates += token; aliases[token]?.let { candidates += it } }
    }
    val raw = website.trim()
    val scheme = if ("://" in raw) raw.substringBefore("://").lowercase() else "https"
    val host = offlineWebsiteHost(raw)
    val isWeb = scheme == "https" || scheme == "http"
    if (host.isNotEmpty()) {
        val labels = host.removePrefix("www.").split('.').filter(String::isNotBlank)
        if (isWeb) {
            val position = if (labels.takeLast(2).joinToString(".") in multipartSuffixes && labels.size >= 3) labels.size - 3 else (labels.size - 2).coerceAtLeast(0)
            add(labels[position]); add(labels.joinToString(""))
            labels.forEachIndexed { i, label -> if (i < labels.lastIndex && label !in genericHostLabels) add(label) }
        } else {
            labels.filterNot { it in genericHostLabels }.forEach(::add)
            add(labels[(labels.size - 2).coerceAtLeast(0)])
        }
    }
    if (host.isNotEmpty() && isWeb) return candidates.firstOrNull { it in availableSlugs }
    val cleanTitle = title.lowercase().replace(nonAlphanumericOrSpace, " ")
    cleanTitle.split(' ').filter { it.length > 1 && it !in genericHostLabels }.forEach(::add)
    add(cleanTitle.replace(" ", ""))
    appPackageName.lowercase().split('.').asReversed().filterNot { it in genericPackageParts }.forEach(::add)
    return candidates.firstOrNull { it in availableSlugs }
}

/** Only extracts an ASCII authority; no DNS, network, or platform URI parser is involved. */
internal fun offlineWebsiteHost(website: String): String {
    val raw = website.trim()
    if (raw.isEmpty() || raw.any(Char::isWhitespace)) return ""
    val authority = raw.substringAfter("://", raw).substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@')
    if (authority.startsWith('[')) {
        val address = authority.substringBefore(']') + "]"
        return address.takeIf { ']' in authority && it.drop(1).dropLast(1).all { char -> char.digitToIntOrNull(16) != null || char == ':' || char == '.' } }.orEmpty()
    }
    val host = authority.substringBefore(':').trimEnd('.').lowercase()
    return host.takeIf { it.isNotEmpty() && it.all { char -> char in 'a'..'z' || char in '0'..'9' || char == '.' || char == '-' } && !it.startsWith('.') && ".." !in it }.orEmpty()
}
