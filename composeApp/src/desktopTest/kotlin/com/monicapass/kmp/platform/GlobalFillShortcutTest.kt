package com.monicapass.kmp.platform

import org.junit.Test
import kotlin.test.*

class GlobalFillShortcutTest {
    @Test fun defaultIsControlAltSpaceAndCanonicalParsingIgnoresCaseAndModifierOrder() {
        assertEquals("Ctrl+Alt+Space", GlobalFillShortcut.DEFAULT.canonicalLabel)
        assertEquals(GlobalFillShortcut.DEFAULT, GlobalFillShortcut.parse(" alt + control + space "))
        assertEquals(GlobalFillShortcut.DEFAULT, GlobalFillShortcut.parse("Ctrl+Alt+空格"))
        assertEquals("Ctrl+Shift+F9", assertNotNull(GlobalFillShortcut.parse("shift+ctrl+f9")).canonicalLabel)
        assertEquals("Ctrl+Alt+A", assertNotNull(GlobalFillShortcut.parse("CTRL+ALT+A")).canonicalLabel)
    }

    @Test fun bareCharactersModifierKeysUnknownKeysDuplicatesAndOversizedInputAreRejected() {
        listOf("A", "F9", "Ctrl", "Ctrl+Ctrl+A", "Ctrl+Control+A", "Ctrl++A", "Ctrl+Alt", "Ctrl+Unknown",
            "Ctrl+Alt+A+B", "Ctrl+" + "A".repeat(81)).forEach { value ->
            assertNull(GlobalFillShortcut.parse(value), "Invalid non-secret shortcut must be rejected")
        }
        assertEquals(GlobalFillShortcutError.EMPTY, GlobalFillShortcut.validate("  ").error)
        assertEquals(GlobalFillShortcutError.MISSING_MODIFIER, GlobalFillShortcut.validate("A").error)
        assertEquals(GlobalFillShortcutError.UNKNOWN_KEY, GlobalFillShortcut.validate("Ctrl+Unknown").error)
    }

    @Test fun windowsSecureAttentionDebuggerAndNativeNavigationCombinationsAreReserved() {
        listOf("Ctrl+Alt+Delete", "Alt+Tab", "Alt+Shift+Tab", "Alt+F4", "Alt+Space", "Ctrl+Escape",
            "Ctrl+Shift+Escape", "Ctrl+F12", "Win+L", "Win+Shift+S", "Ctrl+Win+D", "Ctrl+Win+Left",
            "Ctrl+Shift+Win+B", "Alt+Win+R", "Ctrl+PrintScreen", "Shift+A", "Shift+1", "Shift+Space").forEach { value ->
            assertEquals(GlobalFillShortcutError.RESERVED_COMBINATION, GlobalFillShortcut.validate(value).error)
        }
    }

    @Test fun nonReservedModifierNavigationFunctionAndWindowsCombinationsCanBeConfigured() {
        listOf("Shift+F9", "Ctrl+Alt+Space", "Ctrl+Shift+Insert", "Alt+F9", "Ctrl+Win+K",
            "Ctrl+Alt+Win+F9", "Ctrl+Alt+Semicolon", "Ctrl+Alt+Num2").forEach { value ->
            val shortcut = assertNotNull(GlobalFillShortcut.parse(value))
            assertEquals(shortcut, GlobalFillShortcut.parse(shortcut.canonicalLabel))
        }
    }
}
