package com.monicapass.kmp.domain

data class CommonNameCandidate(val value: String, val uses: Int)

fun normalizeCommonName(value: String): String = value.trim().replace(Regex("\\s+"), " ")
fun commonNameKey(value: String): String = normalizeCommonName(value).lowercase()
fun isCommonNameTemplate(type: String, localizedNameType: String): Boolean =
    type.trim().let { it.equals("NAME", true) || it == "姓名" || it.equals(localizedNameType, true) }

/** Ephemeral index. Input matching preserves internal whitespace; template equality collapses it. */
class CommonNameSuggestions(
    values: List<String>,
    templates: List<VaultCommonAccountTemplate>,
    localizedNameType: String,
) {
    val templates: List<VaultCommonAccountTemplate> = templates
        .filter { isCommonNameTemplate(it.type, localizedNameType) }
        .map { it.copy(content = normalizeCommonName(it.content)) }
        .filter { it.content.isNotEmpty() }
        .distinctBy { commonNameKey(it.content) }

    val candidates: List<CommonNameCandidate> = values.asSequence()
        .map(String::trim).filter(String::isNotEmpty)
        .groupBy { it.lowercase() }.values.map { CommonNameCandidate(it.first(), it.size) }

    val analyzed: List<CommonNameCandidate> = candidates
        .filterNot { hasTemplate(it.value) }
        .sortedWith(compareByDescending<CommonNameCandidate> { it.uses }.thenBy { it.value })

    fun hasTemplate(name: String): Boolean = templates.any { commonNameKey(it.content) == commonNameKey(name) }

    fun match(query: String, limit: Int = 3): List<CommonNameCandidate> {
        val text = query.trim()
        if (text.isEmpty() || limit <= 0) return emptyList()
        return candidates.asSequence()
            .filter { it.value != text && it.value.contains(text, ignoreCase = true) }
            .sortedWith(compareByDescending<CommonNameCandidate> { it.value.startsWith(text, ignoreCase = true) }
                .thenByDescending { it.uses }.thenBy { it.value.length }
                .thenBy { it.value.lowercase() }.thenBy { it.value })
            .take(limit).toList()
    }

    companion object { val Empty = CommonNameSuggestions(emptyList(), emptyList(), "NAME") }
}
