package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.*

internal fun passwordGroupKey(entry: VaultEntry, groupMode: String, websiteMatchMode: String): String {
    if (entry.customFields.any {
            it.title == VaultCustomField.NO_STACK_FIELD_TITLE && it.value != "0"
        }
    ) {
        return "entry:${entry.id}"
    }
    entry.customFields.firstOrNull { it.title == VaultCustomField.MANUAL_STACK_GROUP_FIELD_TITLE }
        ?.value
        ?.trim()
        ?.takeIf(String::isNotBlank)
        ?.let { return "manual:$it" }
    val note = entry.notes.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    val website = passwordGroupWebsite(entry.website, websiteMatchMode)
    val app = entry.appName.ifBlank { entry.appPackageName }.trim()
    val title = entry.title.trim()
    val value = when (groupMode) {
        UiCustomizationPreferences.PASSWORD_GROUP_NOTE -> note
        UiCustomizationPreferences.PASSWORD_GROUP_WEBSITE -> website
        UiCustomizationPreferences.PASSWORD_GROUP_APP -> app
        UiCustomizationPreferences.PASSWORD_GROUP_TITLE -> title
        else -> note.ifBlank { website }.ifBlank { app }.ifBlank { title }
    }
    return if (value.isBlank()) "entry:${entry.id}" else "$groupMode:$value"
}

internal fun passwordGroupWebsite(value: String, matchMode: String): String {
    val host = value.trim().lowercase()
        .substringAfter("://")
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
        .removePrefix("www.")
        .substringBefore(':')
    if (matchMode != UiCustomizationPreferences.WEBSITE_MATCH_RELAXED) return host
    val labels = host.split('.').filter(String::isNotBlank)
    if (labels.size <= 2) return host
    val commonSecondLevelDomains = setOf("ac", "co", "com", "edu", "gov", "mil", "net", "nom", "org")
    val tld = labels.last()
    val secondLevel = labels[labels.lastIndex - 1]
    return if (
        tld.length == 2 && tld.all { it in 'a'..'z' } &&
        secondLevel in commonSecondLevelDomains && labels.size >= 3
    ) {
        labels.takeLast(3).joinToString(".")
    } else {
        labels.takeLast(2).joinToString(".")
    }
}
