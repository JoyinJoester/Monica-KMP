package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.components.ExpressiveTopBar
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DesktopKeyboardInteractionTest {
    @Test fun searchCommandWorksAfterEscapeClearsTheLastFocusedField() = runComposeUiTest {
        val expanded = mutableStateOf(false)
        val query = mutableStateOf("")
        lateinit var focusManager: FocusManager
        setContent {
            MaterialTheme {
                focusManager = LocalFocusManager.current
                DesktopCommandHost(modifier = Modifier.fillMaxSize().testTag("command_root")) {
                    ExpressiveTopBar("Synthetic vault", query.value, { query.value = it }, expanded.value,
                        { expanded.value = it }, modifier = Modifier.testTag("search_topbar"))
                }
            }
        }
        runOnIdle { focusManager.clearFocus(force = true) }
        onNodeWithTag("command_root").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.F) } }
        waitForIdle()
        onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("search_topbar"))).assertIsFocused()
    }

    @Test fun disposedAndDisabledCommandScopesCannotExecuteStaleActions() {
        val router = DesktopCommandRouter()
        var parent = 0
        var child = 0
        var childEnabled = true
        val removeParent = router.register(DesktopCommand.SAVE) { parent++ }
        val removeChild = router.register(DesktopCommand.SAVE, { childEnabled }) { child++ }
        assertTrue(router.execute(DesktopCommand.SAVE))
        assertEquals(1, child)
        assertEquals(0, parent)
        childEnabled = false
        assertFalse(router.execute(DesktopCommand.SAVE))
        assertEquals(0, parent)
        removeChild()
        assertTrue(router.execute(DesktopCommand.SAVE))
        assertEquals(1, parent)
        removeParent()
        assertFalse(router.execute(DesktopCommand.SAVE))
        assertFalse(router.execute(DesktopCommand.LOCK))
    }

    @Test fun removedOrFilteredListItemsCannotBeOpenedByNavigation() {
        val visible = listOf("a", "b", "d")
        assertEquals("a", desktopListDestination(visible, "hidden", DesktopListMove.NEXT))
        assertEquals("d", desktopListDestination(visible, "hidden", DesktopListMove.PREVIOUS))
        assertEquals("a", desktopListDestination(visible, "b", DesktopListMove.FIRST))
        assertEquals("d", desktopListDestination(visible, "b", DesktopListMove.LAST))
        assertEquals("d", desktopListDestination(visible, "d", DesktopListMove.NEXT))
        assertEquals(null, desktopListDestination(emptyList(), "a", DesktopListMove.NEXT))
        assertEquals("d", desktopListDestination(visible, "a", DesktopListMove.NEXT, 2))
        assertEquals("a", desktopListDestination(visible, "d", DesktopListMove.PREVIOUS, 10))
    }

    @Test fun applicationCommandsLeaveTextSelectAllAndMultilineEnterUntouched() = runComposeUiTest {
        val text = mutableStateOf("Synthetic text")
        val executed = mutableListOf<DesktopCommand>()
        setContent {
            MaterialTheme {
                DesktopCommandHost(modifier = Modifier.fillMaxSize()) {
                    DesktopCommand.entries.forEach { command -> RegisterDesktopCommand(command) { executed += command } }
                    val focus = remember { FocusRequester() }
                    BasicTextField(text.value, { text.value = it }, Modifier.testTag("desktop_editor").focusRequester(focus))
                    LaunchedEffect(Unit) { focus.requestFocus() }
                }
            }
        }
        val editor = onNodeWithTag("desktop_editor")
        editor.assertIsFocused().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.A) } }
        editor.assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(0, text.value.length)))
        editor.performKeyInput { pressKey(Key.Enter) }
        assertEquals("\n", text.value)
        editor.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.F); pressKey(Key.N); pressKey(Key.S); pressKey(Key.L) } }
        assertEquals(listOf(DesktopCommand.SEARCH, DesktopCommand.NEW, DesktopCommand.SAVE, DesktopCommand.LOCK), executed)
        editor.performKeyInput { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.S) } } }
        editor.performKeyInput { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.AltLeft) { pressKey(Key.S) } } }
        editor.performKeyInput { withKeyDown(Key.AltLeft) { pressKey(Key.S) } }
        assertEquals(4, executed.size)
    }

    @Test fun repeatedSearchShortcutReturnsFocusToActualSearchFieldAndPreservesQuery() = runComposeUiTest {
        val expanded = mutableStateOf(false)
        val query = mutableStateOf("")
        val otherText = mutableStateOf("Other editor")
        setContent {
            MaterialTheme {
                DesktopCommandHost(modifier = Modifier.fillMaxSize()) {
                    val focus = remember { FocusRequester() }
                    Column {
                        ExpressiveTopBar("Synthetic vault", query.value, { query.value = it }, expanded.value,
                            { expanded.value = it }, modifier = Modifier.testTag("search_topbar"))
                        BasicTextField(otherText.value, { otherText.value = it },
                            Modifier.testTag("other_editor").focusRequester(focus))
                    }
                    LaunchedEffect(Unit) { focus.requestFocus() }
                }
            }
        }
        val other = onNodeWithTag("other_editor")
        other.assertIsFocused().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.F) } }
        waitForIdle()
        val search = onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("search_topbar")))
        search.assertIsFocused().performTextInput("synthetic")
        assertEquals("synthetic", query.value)
        other.performClick().assertIsFocused().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.F) } }
        waitForIdle()
        search.assertIsFocused()
        assertEquals("synthetic", query.value)
        assertEquals("Other editor", otherText.value)
        search.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.A) } }
        search.assert(SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(0, query.value.length)))
    }

    @Test fun changingCommandCallbackAndRemovingCurrentEditorNeverExecutesOldActions() = runComposeUiTest {
        val version = mutableStateOf(1)
        val editorEnabled = mutableStateOf(true)
        val editorVisible = mutableStateOf(true)
        val executed = mutableListOf<Int>()
        setContent {
            MaterialTheme {
                DesktopCommandHost(modifier = Modifier.fillMaxSize()) {
                    RegisterDesktopCommand(DesktopCommand.SAVE) { executed += 0 }
                    if (editorVisible.value) {
                        val currentVersion = version.value
                        RegisterDesktopCommand(DesktopCommand.SAVE, editorEnabled.value) { executed += currentVersion }
                    }
                    val focus = remember { FocusRequester() }
                    BasicTextField("Synthetic field", {}, Modifier.testTag("command_editor").focusRequester(focus))
                    LaunchedEffect(Unit) { focus.requestFocus() }
                }
            }
        }
        val editor = onNodeWithTag("command_editor")
        fun save() { editor.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.S) } } }
        save()
        runOnIdle { version.value = 2 }
        save()
        runOnIdle { editorEnabled.value = false }
        save()
        assertEquals(listOf(1, 2), executed)
        runOnIdle { editorVisible.value = false }
        save()
        assertEquals(listOf(1, 2, 0), executed)
    }

    @Test fun listArrowsHomeEndEnterAndSelectAllAreScopedToListFocus() = runComposeUiTest {
        val active = mutableStateOf<String?>(null)
        val opened = mutableListOf<String>()
        var selectedAll = 0
        val text = mutableStateOf("Nested text")
        setContent {
            MaterialTheme {
                val listFocus = remember { FocusRequester() }
                Box(Modifier.size(300.dp).testTag("desktop_list").focusRequester(listFocus)
                    .desktopListKeyboardNavigation(listOf("one", "two", "three"), active.value,
                        { active.value = it }, { opened += it }, onSelectAll = { selectedAll++ })) {
                    Column {
                        Text(active.value.orEmpty())
                        BasicTextField(text.value, { text.value = it }, Modifier.testTag("nested_text"))
                    }
                }
                LaunchedEffect(Unit) { listFocus.requestFocus() }
            }
        }
        val list = onNodeWithTag("desktop_list")
        list.assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        assertEquals("one", active.value)
        list.performKeyInput { pressKey(Key.MoveEnd) }
        assertEquals("three", active.value)
        list.performKeyInput { pressKey(Key.DirectionUp) }
        assertEquals("two", active.value)
        list.performKeyInput { pressKey(Key.Enter) }
        assertEquals(listOf("two"), opened)
        list.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.A) } }
        assertEquals(1, selectedAll)
        val editor = onNodeWithTag("nested_text")
        editor.performClick().assertIsFocused().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.A) }; pressKey(Key.DirectionDown) }
        assertEquals(1, selectedAll)
        assertEquals("two", active.value)
    }

    @Test fun gridArrowsMoveByColumnAndPageKeysUseTheViewport() = runComposeUiTest {
        val active = mutableStateOf("1")
        setContent {
            val focus = remember { FocusRequester() }
            Box(Modifier.size(300.dp).testTag("grid").focusRequester(focus)
                .desktopListKeyboardNavigation((0..12).map { it.toString() }, active.value,
                    { active.value = it }, {}, columns = { 3 }, pageSize = { 6 }))
            LaunchedEffect(Unit) { focus.requestFocus() }
        }
        val grid = onNodeWithTag("grid").assertIsFocused()
        grid.performKeyInput { pressKey(Key.DirectionDown) }
        assertEquals("4", active.value)
        grid.performKeyInput { pressKey(Key.DirectionRight) }
        assertEquals("5", active.value)
        grid.performKeyInput { pressKey(Key.PageDown) }
        assertEquals("11", active.value)
        grid.performKeyInput { pressKey(Key.PageUp) }
        assertEquals("5", active.value)
        grid.performKeyInput { pressKey(Key.DirectionUp) }
        assertEquals("2", active.value)
    }

    @Test fun tabAndShiftTabMoveBetweenControlsWithoutExecutingCommands() = runComposeUiTest {
        var commands = 0
        setContent {
            MaterialTheme {
                DesktopCommandHost(modifier = Modifier.fillMaxSize()) {
                    RegisterDesktopCommand(DesktopCommand.SAVE) { commands++ }
                    val first = remember { FocusRequester() }
                    Column {
                        // Compose multiline fields consume Tab as text; ordinary single-line
                        // desktop fields propagate it to the existing focus traversal system.
                        BasicTextField("first", {}, Modifier.testTag("first").focusRequester(first), singleLine = true)
                        BasicTextField("second", {}, Modifier.testTag("second"), singleLine = true)
                        Button({}, Modifier.testTag("button")) { Text("Synthetic action") }
                    }
                    LaunchedEffect(Unit) { first.requestFocus() }
                }
            }
        }
        onNodeWithTag("first").assertIsFocused().performKeyInput { pressKey(Key.Tab) }
        onNodeWithTag("second").assertIsFocused().performKeyInput { pressKey(Key.Tab) }
        onNodeWithTag("button").assertIsFocused().performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } }
        onNodeWithTag("second").assertIsFocused()
        onNodeWithTag("first").assertTextEquals("first")
        onNodeWithTag("second").assertTextEquals("second")
        assertEquals(0, commands)
    }
}
