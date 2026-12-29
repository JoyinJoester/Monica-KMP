package com.monicapass.kmp.extensions

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.*

internal val lagoon get() = File("../pluginRuntime/examples/lagoon.json").readText()

internal const val student = """{"id":"com.example.card","name":"Student pass","version":"1.0",
    "runtime":"declarative","type":"wallet.template","face":"Library",
    "fields":[{"id":"school","label":"School"},{"id":"student","label":"Student ID","sensitive":true},
    {"id":"active","label":"Active","type":"boolean"}]}"""

internal fun archive(vararg files: Pair<String, String>): ByteArray {
    val data = ByteArrayOutputStream()
    ZipOutputStream(data).use { zip ->
        for ((name, content) in files) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(content.encodeToByteArray())
            zip.closeEntry()
        }
    }
    return data.toByteArray()
}

internal fun scriptPackage(runtime: String, source: String): ByteArray {
    val entry = if (runtime == "lua54") "main.lua" else "main.luau"
    val manifest = """{"id":"example.upper","name":"Upper case","version":"1","entry":"$entry","runtime":"$runtime"}"""
    return archive("manifest.json" to manifest, entry to source)
}

internal fun formTool(runtime: String): LocalExtension {
    val entry = if (runtime == "lua54") "main.lua" else "main.luau"
    val manifest = """{"id":"example.convert","name":"Format lines","version":"1","entry":"$entry","runtime":"$runtime",
        "form":[{"id":"lines","label":"Lines","required":true},
            {"id":"order","label":"Order","type":"select","options":["Original","Sorted"]},
            {"id":"unique","label":"Remove duplicates","type":"boolean"}]}"""
    val script = """local m = require("@monica/sdk")
        m.commands.register({execute = function(text, values)
            assert(text == "" and values == m.values and type(values.unique) == "boolean")
            return values.order .. ":" .. tostring(values.unique) .. ":" .. values.lines
        end})"""
    return parseExtension(archive("manifest.json" to manifest, entry to script))
}

internal fun entryTool(runtime: String): LocalExtension {
    val entry = if (runtime == "lua54") "main.lua" else "main.luau"
    val manifest = """{"id":"example.labels","name":"Labels","version":"1","entry":"$entry","runtime":"$runtime",
        "permissions":["entry.preview"],"form":[
            {"id":"style","label":"Order","type":"radio","options":["Title first","Host first"]},
            {"id":"number","label":"Number","type":"counter"}]}"""
    val source = """local v = require("@monica/sdk").values
        local count = 0
        for key in pairs(v) do count = count + 1 end
        assert(count == 4 and input == "" and type(v.number) == "number")
        assert(not v.username and not v.password and not v.id and not v.notes)
        local title, host = v["entry.title"], v["entry.host"]
        if v.style == "Host first" then title, host = host, title end
        return tostring(v.number) .. ". " .. title .. " / " .. host"""
    return parseExtension(archive("manifest.json" to manifest, entry to source))
}

internal fun testRunner() = ScriptRunner(File(System.getProperty("monica.plugins.testDir")))

class ExtensionTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun wheelThemesAreOptInExclusiveAndIndependentOfScriptPermissions() = runBlocking {
        val store = ExtensionStore(temp.root)
        val host = DesktopExtensions(temp.root, UnavailableExchangeFileGateway)
        val theme = parseExtension(lagoon.encodeToByteArray())
        val active = theme.copy(themeApplied = true)
        val tool = entryTool("luau").let {
            it.copy(manifest = it.manifest.copy(wheelTheme = WheelTheme(center = "burst"), wheel = WheelStyle("Label")))
        }
        assertFails { store.update(null, active) }
        store.update(null, theme)
        store.update(null, tool)
        assertEquals(WheelContent(), host.wheelContent())
        store.update(theme, active)
        assertEquals(theme.manifest.wheelTheme, host.wheelContent().theme)
        val appliedTool = tool.copy(themeApplied = true)
        store.update(tool, appliedTool)
        assertEquals(listOf(theme, appliedTool), ExtensionStore(temp.root).read())
        assertFalse(appliedTool.canRun)
        assertEquals(WheelContent(theme = WheelTheme(center = "burst")), host.wheelContent())
        assertFails { store.update(active, null) }
        store.update(appliedTool, tool.copy(enabled = false))
        assertEquals(WheelContent(), host.wheelContent())
        store.update(theme, active)
        store.update(active, null)
        assertEquals(WheelContent(), host.wheelContent())
    }

    @Test fun wheelThemeRejectsInvalidVisualsAndMixedPayloads() {
        for (theme in listOf(WheelTheme(primary = "#00000000"), WheelTheme(secondary = "red"),
            WheelTheme(center = "unknown"), WheelTheme(cornerRadius = 37), WheelTheme(iconSize = 0))) {
            assertFails { theme.validate() }
        }
        val manifest = parseExtension(lagoon.encodeToByteArray()).manifest
        assertFails { LocalExtension(manifest.copy(wheelTheme = null)).validate() }
        assertFails { LocalExtension(manifest.copy(permissions = listOf("entry.preview"))).validate() }
        assertFails { LocalExtension(manifest.copy(entry = "main.lua"), "return input").validate() }
        assertFails { LocalExtension(manifest.copy(fields = listOf(TemplateField("a", "A")))).validate() }
        assertFails { LocalExtension(manifest, enabled = false, themeApplied = true).validate() }
        assertFails { parseExtension(lagoon.replace("#006A68", "file:///palette").encodeToByteArray()) }
    }

    @Test fun templatesCreateNativeFieldsAndPreserveUserValues() {
        val preset = parseExtension(student.encodeToByteArray()).manifest.preset()
        val saved = VaultSecureField("School", "Example University")
        val draft = VaultDocumentData(VaultDocumentType.ID_CARD, "42", "Test", customFields = listOf(saved))
        val pass = preset.applyTo(draft)
        assertEquals("Library", pass.cardFace?.template)
        assertEquals("MEMBERSHIP", pass.walletTemplate)
        assertEquals("42", pass.documentNumber)
        assertEquals(listOf(saved, VaultSecureField("Student ID", "", VaultSecureFieldType.HIDDEN),
            VaultSecureField("Active", "false", VaultSecureFieldType.BOOLEAN)), pass.customFields)
        assertEquals(pass, preset.applyTo(pass))
    }

    @Test fun storeValidatesEveryWriteAndRejectsStaleChanges() {
        val item = parseExtension(scriptPackage("luau", "return input"))
        val first = ExtensionStore(temp.root)
        first.update(null, item)
        val reopened = ExtensionStore(temp.root)
        assertEquals(item, reopened.read().single())
        val disabled = item.copy(enabled = false)
        reopened.update(item, disabled)
        assertFails { first.update(item, null) }
        assertFails { first.update(null, item) }
        assertFails { first.update(disabled, item.copy(manifest = item.manifest.copy(permissions = listOf("network")))) }
        assertEquals(disabled, first.read().single())
        val replacement = disabled.copy(manifest = disabled.manifest.copy(version = "2"))
        first.update(disabled, replacement)
        assertEquals(replacement, reopened.read().single())
        reopened.update(replacement, null)
        assertTrue(first.read().isEmpty())
        val catalog = temp.root.resolve("extensions-v1.json")
        catalog.writeText("malformed")
        assertFails { first.update(null, item) }
        assertEquals("malformed", catalog.readText())
    }

    @Test fun refusesExcessAuthorityInvalidLayoutsAndCompressedOversizeFiles() {
        val manifest = "manifest.json" to student
        listOf(
            student.replace("\"face\"", "\"permissions\":[\"vault.read\"],\"face\"").encodeToByteArray(),
            student.replace("\"face\"", "\"apiVersion\":2,\"face\"").encodeToByteArray(),
            student.replace("\"face\"", "\"permissions\":[\"network\"],\"permissions\":[],\"face\"").encodeToByteArray(),
            ("{\"fields\":" + "[".repeat(1000) + "]".repeat(1000) + "}").encodeToByteArray(),
            student.replace("Library", "../external").encodeToByteArray(),
            student.replace("Student ID", "School").encodeToByteArray(),
            student.replace("student\"", "school\"").encodeToByteArray(),
            student.replace("boolean", "password").encodeToByteArray(),
            archive(manifest, "../main.lua" to "return input"),
            archive(manifest, "main.lua" to "return input"),
            archive("manifest.json" to " ".repeat(16385)),
            scriptPackage("lua54", " ".repeat(65536) + "return input"),
            scriptPackage("lua54", "\u001bLua"),
            scriptPackage("native", "return input"),
            ByteArray(PACKAGE_LIMIT + 1),
        ).forEach { bytes -> assertFails { parseExtension(bytes) } }
    }

    @Test fun rejectsInvalidAndAmbiguousFormDeclarations() {
        val tool = formTool("lua54")
        val fields = tool.manifest.form
        val text = fields.first()
        for (form in listOf(
            fields + text.copy(label = "Other"), fields + text.copy(id = "other"),
            listOf(text.copy(id = "../file")), listOf(text.copy(type = "path")),
            listOf(text.copy(options = listOf("a", "b"))), listOf(fields.last().copy(required = true)),
            listOf(fields[1].copy(options = listOf("a", "a"))), listOf(fields[1].copy(options = emptyList())),
            listOf(fields[1].copy(options = listOf("a", " "))),
            List(17) { text.copy(id = "field$it", label = "Field $it") },
        )) {
            assertFails { tool.copy(manifest = tool.manifest.copy(form = form)).validate() }
        }
        val preset = parseExtension(student.encodeToByteArray())
        assertFails { preset.copy(manifest = preset.manifest.copy(form = fields)).validate() }
    }

    @Test fun bothRuntimesReceiveTypedValuesOnlyAndShareOneInputLimit() = runBlocking {
        val runner = testRunner()
        for (runtime in listOf("lua54", "luau")) {
            val tool = formTool(runtime)
            val defaults = tool.manifest.form.associate { it.id to it.initialValue }
            val text = "名字\n\u0000' .. error() .. '"
            val values = defaults + ("lines" to text)
            assertEquals("Original:false:$text", runner.run(tool, values = values))
            val selected = values + mapOf("order" to "Sorted", "unique" to "true")
            assertEquals("Sorted:true:$text", runner.run(tool, values = selected))
            val exact = "字".repeat(1363) // 4089 bytes, plus six for Sorted and one for the switch.
            val echo = tool.copy(source = "return require('@monica/sdk').values.lines")
            assertEquals(exact, runner.run(echo, values = selected + ("lines" to exact)))
            for (bad in listOf(defaults, values - "order", values + ("unknown" to "1"), values + ("order" to "other"),
                values + ("unique" to "0"), values + ("lines" to " "), selected + ("lines" to exact + "!"))) {
                assertFails { runner.run(echo, values = bad) }
            }
            assertFails { runner.run(tool, "extra", values) }
            val legacy = parseExtension(scriptPackage(runtime, "return input"))
            assertFails { runner.run(legacy, values = values) }
        }
    }

    @Test fun defaultsAndGrantsAreLocalToTheInstalledCode() {
        val tool = entryTool("luau")
        val defaults = mapOf("style" to "Host first", "number" to "2")
        val allowed = tool.copy(allowEntryPicker = true, defaults = defaults)
        val store = ExtensionStore(temp.root)
        assertFails { store.update(null, allowed) }
        store.update(null, tool)
        store.update(tool, allowed)
        val other = formTool("lua54")
        store.update(null, other)
        assertEquals(defaults, ExtensionStore(temp.root).read().first().initialValues())
        assertFails { store.update(other, other.copy(defaults = mapOf("lines" to "user input"))) }
        assertFails { store.update(other, other.copy(allowEntryPicker = true)) }
        assertFails { store.update(allowed, allowed.copy(enabled = false)) }
        assertFails { store.update(allowed, allowed.copy(source = "return 'replacement'")) }
        for (value in listOf("0", "01", "101", "1.0", "-1")) {
            assertFails { store.update(allowed, allowed.copy(defaults = mapOf("number" to value))) }
        }
        val replacement = tool.copy(manifest = tool.manifest.copy(version = "2"))
        store.update(allowed, replacement)
        assertFalse(store.read().first().canRun)
        assertEquals(mapOf("style" to "Title first", "number" to "1"), store.read().first().initialValues())
        assertEquals(other, store.read().last())
    }

    @Test fun permissionIsLimitedToScriptsWithRoomForBothReservedFields() {
        val tool = entryTool("lua54")
        val template = parseExtension(student.encodeToByteArray())
        assertFails { template.copy(manifest = template.manifest.copy(permissions = listOf("entry.preview"))).validate() }
        for (extra in listOf("network", "entry.preview", "vault.read")) {
            assertFails { tool.copy(manifest = tool.manifest.copy(permissions = listOf("entry.preview", extra))).validate() }
        }
        for (form in listOf(listOf(ToolField("entry.title", "Title")), listOf(ToolField("entry.host", "Host")),
            List(15) { ToolField("item$it", "Field $it") },
            listOf(ToolField("r", "Radio", "radio", options = List(6) { it.toString() })))) {
            assertFails { tool.copy(manifest = tool.manifest.copy(form = form)).validate() }
        }
    }

    @Test fun pickerExcludesNonLocalAndStaleEntriesAndStripsUrlDetails() {
        val entry = VaultEntry("test", "Example", "user", "secret", "https://example.org:8080/private?q=hidden#fragment")
        val preview = assertNotNull(EntryPreview.from(entry))
        assertEquals("example.org", preview.host)
        assertTrue(preview.isCurrent(listOf(entry)))
        assertFalse(preview.isCurrent(listOf(entry, entry)))
        assertFalse(preview.isCurrent(listOf(entry.copy(title = "Changed"))))
        assertFalse(preview.isCurrent(listOf(entry.copy(website = "https://other.org"))))
        for (url in listOf("https://user:pass@example.com/", "file:///local", "https://invalid host", "", "mailto:test")) {
            assertEquals("", EntryPreview.from(entry.copy(website = url))?.host)
        }
        for (bad in listOf(entry.copy(isArchived = true), entry.copy(isDeleted = true), entry.copy(isGroupCover = true),
            entry.copy(title = "x\ny"), entry.copy(loginType = VaultEntry.LOGIN_TYPE_WIFI), entry.copy(keepassDatabaseId = 1),
            entry.copy(bitwardenVaultId = 1), entry.copy(bitwardenCipherId = "old"), entry.copy(mdbxDatabaseId = 1))) {
            assertNull(EntryPreview.from(bad))
            assertFalse(preview.isCurrent(listOf(bad)))
        }
    }

    @Test fun bothRuntimesRequireAnExplicitSelectionAndOnlyReceivePreviewFields() = runBlocking {
        val runner = testRunner()
        val preview = assertNotNull(EntryPreview.from(VaultEntry("id", "名字", "name", "private", "https://example.org/path")))
        for (runtime in listOf("lua54", "luau")) {
            val tool = entryTool(runtime)
            val values = tool.initialValues()
            assertFails { runner.run(tool, values = values, preview = preview) }
            val allowed = tool.copy(allowEntryPicker = true)
            assertFails { runner.run(allowed, values = values) }
            assertFails { runner.run(formTool(runtime), preview = preview) }
            assertFails { runner.run(allowed, values = values + ("entry.host" to "other"), preview = preview) }
            assertEquals("1. 名字 / example.org", runner.run(allowed, values = values, preview = preview))
            val simple = allowed.copy(manifest = tool.manifest.copy(form = emptyList()),
                source = "return require('@monica/sdk').values['entry.title']")
            assertEquals("名字", runner.run(simple, preview = preview))
            val withText = simple.copy(manifest = simple.manifest.copy(form = listOf(ToolField("x", "Extra"))))
            val exact = "a".repeat(TEXT_LIMIT - 17)
            assertEquals("名字", runner.run(withText, values = mapOf("x" to exact), preview = preview))
            assertFails { runner.run(withText, values = mapOf("x" to exact + "!"), preview = preview) }
        }
    }

    @Test fun actualRunnersEnforceTheSameContract() = runBlocking {
        val runner = testRunner()
        for (runtime in listOf("lua54", "luau")) {
            val source = if (runtime == "luau") "local s: string = input; return s .. '!'"
                else "local s <const> = input; return s .. '!'"
            val item = parseExtension(scriptPackage(runtime, source))
            assertEquals("Monica!", runner.run(item, "Monica"))
            val sdk = """local m = require("@monica/sdk")
                assert(not io and not os and not debug and not load and not loadstring and not string.dump)
                m.commands.register({execute = function(text) m.ui.toast(string.upper(text)) end})"""
            assertEquals("ABC", runner.run(item.copy(source = sdk), "abc"))
            assertFails { runner.run(item.copy(enabled = false), "abc") }
            assertFails { runner.run(item, "x".repeat(TEXT_LIMIT + 1)) }
            for (code in listOf("require('io')", "while true do end", "return string.rep('a', 10000000)",
                "return string.rep('x', 4097)", "return {}", "return string.char(255)")) {
                assertFails { runner.run(item.copy(source = code), "") }
            }
            assertEquals("ok!", runner.run(item, "ok"))
        }
    }
}
