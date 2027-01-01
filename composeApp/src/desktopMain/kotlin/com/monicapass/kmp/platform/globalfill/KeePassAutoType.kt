package com.monicapass.kmp.platform.globalfill

import com.monicapass.kmp.providers.keepass.*
import kotlinx.serialization.json.*

/** Only the reviewed tokens are executable. Never interpret substituted field data as keystrokes. */
internal class KeePassAutoTypePlan private constructor(val sequence: String, val steps: List<String>) {
    val login = "TAB" in steps
    val needsPassword = "PASSWORD" in steps
    val needsUsername = "USERNAME" in steps

    fun supports(target: WindowsFillTarget) = when {
        login -> target.supportsLoginFill && !target.isPasswordField
        else -> target.supportsFocusedValueFill && needsPassword == target.isPasswordField
    }

    companion object {
        private val token = Regex("[{](USERNAME|PASSWORD|TAB|ENTER|DELAY [0-9]{1,4})[}]")
        private val forms = setOf(listOf("USERNAME"), listOf("PASSWORD"), listOf("USERNAME", "TAB", "PASSWORD"))

        fun parse(sequence: String): KeePassAutoTypePlan? {
            if (sequence.length !in 1..256 || sequence.any { it.code > 127 }) return null
            val normalized = sequence.uppercase()
            val steps = token.findAll(normalized).map { it.groupValues[1] }.toList()
            if (steps.joinToString("") { "{$it}" } != normalized || steps.size > 12) return null
            val delays = steps.filter { it.startsWith("DELAY ") }.map { it.substringAfter(' ').toInt() }
            if (delays.sum() > 1500) return null
            val keys = steps.filterNot { it.startsWith("DELAY ") }
            if ("ENTER" in steps && steps.lastOrNull() != "ENTER") return null
            val fields = if (keys.lastOrNull() == "ENTER") keys.dropLast(1) else keys
            if (fields !in forms) return null
            return KeePassAutoTypePlan(normalized, steps)
        }
    }
}

internal val WindowsFillTarget.windowTitle get() = descriptor["windowTitle"]?.jsonPrimitive?.content.orEmpty()

private fun windowMatches(pattern: String, title: String): Boolean {
    if (pattern.isBlank() || pattern.length > 256 || pattern.startsWith("//")) return false
    var p = 0
    var i = 0
    var star = -1
    var restart = 0
    while (i < title.length) {
        when {
            pattern.getOrNull(p) == '*' -> { star = p++; restart = i }
            p < pattern.length && (pattern[p] == '?' || pattern[p].equals(title[i], ignoreCase = true)) -> { p++; i++ }
            star >= 0 -> { p = star + 1; i = ++restart }
            else -> return false
        }
    }
    return pattern.drop(p).all { it == '*' }
}

internal fun autoTypePlan(ws: NativeKeePassWorkspace, detail: NativeKeePassEntryDetail, title: String): KeePassAutoTypePlan? {
    if (title.isBlank() || title.length > 512 || title.any(Char::isISOControl) || detail.historical ||
        detail.sourceRevision != ws.revision || detail.entry.recycled || detail.options.expires ||
        ws.readOnlyReasons.any { it != KeePassReadOnlyReason.SOURCE_READ_ONLY }) return null
    val entry = ws.entries.singleOrNull { it.id == detail.entry.id && it.passwordListEligible } ?: return null
    val policy = detail.options.autoType
    if (policy?.enabled == false || policy?.useClipboard == true) return null
    var groupId: String? = entry.groupId
    var inherited: String? = null
    val seen = mutableSetOf<String>()
    while (groupId != null) {
        if (!seen.add(groupId)) return null
        val group = ws.groups.singleOrNull { it.id == groupId } ?: return null
        if (group.recycled || group.options.expires || group.options.autoType == NativeKeePassPolicy.DISABLED ||
            group.options.searching == NativeKeePassPolicy.DISABLED) return null
        if (inherited == null) inherited = group.options.defaultSequence?.takeIf { it.isNotEmpty() }
        groupId = group.parentId
    }
    val rules = policy?.rules.orEmpty()
    val rule = if (rules.isEmpty()) null else rules.firstOrNull { windowMatches(it.window, title) } ?: return null
    val sequence = rule?.sequence?.takeIf { it.isNotEmpty() } ?: policy?.defaultSequence?.takeIf { it.isNotEmpty() }
        ?: inherited ?: "{USERNAME}{TAB}{PASSWORD}{ENTER}"
    return KeePassAutoTypePlan.parse(sequence)
}
