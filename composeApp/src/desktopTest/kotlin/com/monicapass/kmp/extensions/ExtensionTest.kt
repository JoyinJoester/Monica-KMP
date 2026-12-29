package com.monicapass.kmp.extensions

import com.monicapass.kmp.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.*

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

internal fun testRunner() = ScriptRunner(File(System.getProperty("monica.plugins.testDir")))

class ExtensionTest {
    @get:Rule val temp = TemporaryFolder()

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
