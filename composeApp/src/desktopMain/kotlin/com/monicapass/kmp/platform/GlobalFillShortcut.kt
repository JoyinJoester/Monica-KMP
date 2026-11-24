package com.monicapass.kmp.platform

import java.util.Locale

enum class GlobalFillShortcutError { EMPTY, INVALID_FORMAT, UNKNOWN_KEY, MISSING_MODIFIER, RESERVED_COMBINATION }

data class GlobalFillShortcutValidation(val shortcut: GlobalFillShortcut?, val error: GlobalFillShortcutError?)

/** Non-secret Windows shortcut metadata. Construction is restricted to the validated whitelist. */
class GlobalFillShortcut private constructor(val modifiers: Int, val virtualKey: Int) {
    val canonicalLabel: String get() = buildList {
        if (modifiers and CONTROL != 0) add("Ctrl")
        if (modifiers and ALT != 0) add("Alt")
        if (modifiers and SHIFT != 0) add("Shift")
        if (modifiers and WINDOWS != 0) add("Win")
        add(checkNotNull(keyLabels[virtualKey]))
    }.joinToString("+")

    override fun toString(): String = canonicalLabel
    override fun equals(other: Any?): Boolean = other is GlobalFillShortcut && modifiers == other.modifiers && virtualKey == other.virtualKey
    override fun hashCode(): Int = modifiers * 31 + virtualKey

    companion object {
        const val ALT = 0x0001
        const val CONTROL = 0x0002
        const val SHIFT = 0x0004
        const val WINDOWS = 0x0008
        internal const val MODIFIER_MASK = ALT or CONTROL or SHIFT or WINDOWS
        val DEFAULT = GlobalFillShortcut(CONTROL or ALT, 0x20)

        private val keyLabels: Map<Int, String> = buildMap {
            ('A'..'Z').forEach { put(it.code, it.toString()) }
            ('0'..'9').forEach { put(it.code, it.toString()) }
            (1..24).forEach { put(0x6F + it, "F$it") }
            (0..9).forEach { put(0x60 + it, "Num$it") }
            put(0x08, "Backspace"); put(0x09, "Tab"); put(0x0D, "Enter"); put(0x1B, "Escape")
            put(0x20, "Space"); put(0x21, "PageUp"); put(0x22, "PageDown"); put(0x23, "End"); put(0x24, "Home")
            put(0x25, "Left"); put(0x26, "Up"); put(0x27, "Right"); put(0x28, "Down")
            put(0x2C, "PrintScreen"); put(0x2D, "Insert"); put(0x2E, "Delete")
            put(0xBA, "Semicolon"); put(0xBB, "Equal"); put(0xBC, "Comma"); put(0xBD, "Minus")
            put(0xBE, "Period"); put(0xBF, "Slash"); put(0xC0, "BackQuote")
            put(0xDB, "LeftBracket"); put(0xDC, "Backslash"); put(0xDD, "RightBracket"); put(0xDE, "Quote")
        }
        private val keyCodes = keyLabels.entries.associate { it.value.uppercase(Locale.ROOT) to it.key } + mapOf(
            "ESC" to 0x1B, "RETURN" to 0x0D, "PGUP" to 0x21, "PGDN" to 0x22, "DEL" to 0x2E,
            "SPACEBAR" to 0x20, "空格" to 0x20,
        )
        private val modifierCodes = mapOf("CTRL" to CONTROL, "CONTROL" to CONTROL, "ALT" to ALT,
            "SHIFT" to SHIFT, "WIN" to WINDOWS, "WINDOWS" to WINDOWS)

        fun parse(value: String): GlobalFillShortcut? = validate(value).shortcut

        fun validate(value: String): GlobalFillShortcutValidation {
            fun invalid(error: GlobalFillShortcutError) = GlobalFillShortcutValidation(null, error)
            if (value.isBlank()) return invalid(GlobalFillShortcutError.EMPTY)
            if (value.length > 80) return invalid(GlobalFillShortcutError.INVALID_FORMAT)
            val parts = value.split('+').map { it.trim().uppercase(Locale.ROOT) }
            if (parts.size !in 2..5 || parts.any(String::isBlank)) {
                return invalid(if (parts.size == 1) GlobalFillShortcutError.MISSING_MODIFIER else GlobalFillShortcutError.INVALID_FORMAT)
            }
            var modifiers = 0
            for (part in parts.dropLast(1)) {
                val modifier = modifierCodes[part] ?: return invalid(GlobalFillShortcutError.INVALID_FORMAT)
                if (modifiers and modifier != 0) return invalid(GlobalFillShortcutError.INVALID_FORMAT)
                modifiers = modifiers or modifier
            }
            val key = keyCodes[parts.last()] ?: return invalid(GlobalFillShortcutError.UNKNOWN_KEY)
            if (modifiers == 0) return invalid(GlobalFillShortcutError.MISSING_MODIFIER)
            if (isReserved(modifiers, key)) return invalid(GlobalFillShortcutError.RESERVED_COMBINATION)
            return GlobalFillShortcutValidation(GlobalFillShortcut(modifiers, key), null)
        }

        private fun isReserved(modifiers: Int, key: Int): Boolean {
            val control = modifiers and CONTROL != 0
            val alt = modifiers and ALT != 0
            val shift = modifiers and SHIFT != 0
            val windows = modifiers and WINDOWS != 0
            // F12 is reserved by Windows debuggers. Keep screenshot and ordinary Shift typing native.
            if (key == 0x7B || key == 0x2C) return true
            if (modifiers == SHIFT && (key in 0x30..0x5A || key in 0x60..0x69 || key >= 0xBA || key == 0x20)) return true
            if (control && alt && key == 0x2E) return true // Secure attention sequence.
            if (!windows && alt && !control && key in setOf(0x09, 0x1B, 0x73, 0x20, 0x0D)) return true
            if (!windows && control && !alt && key == 0x1B) return true // Start / Task Manager.
            // Windows/Windows+Shift keys are reserved for the OS. Other modifier combinations
            // may be offered, while known virtual-desktop and accessibility bindings stay native.
            if (windows && !control && !alt) return true
            if (windows && control && !alt && (key in setOf(0x44, 0x73, 0x25, 0x27, 0x20, 0x0D) || shift && key == 0x42)) return true
            if (windows && alt && !control && key in setOf(0x44, 0x52, 0x47, 0x54)) return true
            return false
        }
    }
}
