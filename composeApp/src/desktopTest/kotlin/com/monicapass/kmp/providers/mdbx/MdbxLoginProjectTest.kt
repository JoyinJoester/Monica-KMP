package com.monicapass.kmp.providers.mdbx

import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import java.nio.file.Files
import javax.swing.JPanel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Test
import kotlin.test.*

class MdbxLoginProjectTest {
    @Test fun projectOpensExactLinkedNoteAndTotpAndPreservesBindingsOnEdit() = runBlocking<Unit> {
        val gateway = testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        val source = gateway.session(Files.createTempDirectory("mdbx-linked-").resolve("native.mdbx").toString())
        try {
            var rev = source.open("master", null, true, false)
            suspend fun write(change: MdbxChange) {
                val result = source.write(rev, change); rev = result.revision; source.acknowledgeOperation(result.operation!!)
            }
            write(MdbxChange.Folder(title = "Passwords")); write(MdbxChange.Folder(title = "Content"))
            val dirs = source.folders(expected = rev).items
            val a = dirs.single { it.title == "Passwords" }.id; val b = dirs.single { it.title == "Content" }.id
            val owner = java.util.UUID.randomUUID().toString(); val note = java.util.UUID.randomUUID().toString()
            val login = buildJsonObject { put("username", "name"); put("bound_note_entry_id", note) }
            write(MdbxChange.Entry(folder = a, type = "login", title = "Login", payload = login.toString(), createId = owner))
            val noteRaw = buildJsonObject { put("kind", "note"); put("item_data", "old note") }
            write(MdbxChange.Entry(folder = b, type = "note", title = "Same", payload = noteRaw.toString(), createId = note))
            write(MdbxChange.Entry(folder = b, type = "note", title = "Same", payload = noteRaw.toString()))
            val otpRaw = buildJsonObject { put("kind","totp"); put("bound_password_entry_id",owner)
                put("item_data", buildJsonObject { put("secret", "AAA"); put("boundPasswordId", 42); put("unknown", 9007199254740993L) }.toString()) }
            write(MdbxChange.Entry(folder = b, type = "totp", title = "Code", payload = otpRaw.toString()))
            val current = source.reveal(owner, rev)
            val rows = source.linkedContent(rev, current); assertEquals(setOf("note", "totp"), rows.map { it.type }.toSet())
            assertEquals(note, rows.single { it.type == "note" }.id)
            val otp = source.reveal(rows.single { it.type == "totp" }.id, rev)
            val fields = assertNotNull(MdbxSecureFields.read(otp)); val changed = fields.encode(fields.values + ("secret" to "BBB"))
            write(MdbxChange.Entry(otp.item.id, b, otp.item.type, otp.item.title, changed))
            val after = Json.parseToJsonElement(source.reveal(otp.item.id, rev).payload).jsonObject
            assertEquals(otpRaw["bound_password_entry_id"], after["bound_password_entry_id"])
            val data = Json.parseToJsonElement(after.getValue("item_data").jsonPrimitive.content).jsonObject
            assertEquals(JsonPrimitive(42), data["boundPasswordId"]); assertEquals(JsonPrimitive(9007199254740993L), data["unknown"])
            assertEquals(JsonPrimitive("BBB"), data["secret"]); assertEquals(current.payload, source.reveal(owner, rev).payload)
        } finally { source.lock() }
    }

    @Test fun groupSpansTwoFoldersAndEditsExistingRowsAtomicallyWithUnknownAndRepeatedFields() = runBlocking<Unit> {
        val gateway = testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        val source = gateway.session(Files.createTempDirectory("mdbx-project-").resolve("native.mdbx").toString())
        try {
            var rev = source.open("master", null, true, false)
            suspend fun write(change: MdbxChange) {
                val saved = source.write(rev, change); rev = saved.revision; source.acknowledgeOperation(saved.operation!!)
            }
            write(MdbxChange.Folder(title = "A")); write(MdbxChange.Folder(title = "B"))
            val folders = source.folders(expected = rev).items
            for (i in 0..1) {
                val raw = buildJsonObject {
                    put("username", "alice"); put("password_plain", "p" + i); put("password_group_id", "project")
                    put("custom_fields", buildJsonArray {
                        add(buildJsonObject { put("title", "Repeated"); put("value", "first"); put("future", 9007199254740993L) })
                        add(buildJsonObject { put("title", "Repeated"); put("value", "second"); put("is_protected", true) })
                        add(buildJsonObject { put("title", "monica.content.credential"); put("value", buildJsonObject {
                            put("version", 1); put("groupId", "group"); put("passwordId", "key" + i)
                            put("passwordOrder", i); put("future", "retained")
                        }.toString()) })
                    })
                    put("outside", 9007199254740993L)
                }
                write(MdbxChange.Entry(folder = folders[i].id, type = "login", title = "Member" + i, payload = raw.toString()))
            }
            val before = source.readLoginProject(rev, "project"); assertEquals(2, before.size)
            val old = before.map(MdbxLoginPayload::decode); assertEquals(setOf("p0","p1"), old.map { it.password }.toSet())
            val wrong = listOf(old.first().copy(username = "bob"), old.last())
            assertFails { source.saveLoginProject(rev, "project", before, wrong) }
            val edited = old.mapIndexed { i, draft -> draft.copy(username = "bob", password = if (i == 1) "new" else draft.password,
                fields = draft.fields.mapIndexed { index, field -> if (i == 0 && index == 1) field.copy(value = "new field") else field }) }
            val last = source.saveLoginProject(rev, "project", before, edited); rev = last.revision
            val after = source.readLoginProject(rev, "project")
            assertEquals(edited, after.map(MdbxLoginPayload::decode))
            before.zip(after).forEach { (a,b) ->
                val left = Json.parseToJsonElement(a.payload).jsonObject; val right = Json.parseToJsonElement(b.payload).jsonObject
                assertEquals(left["outside"], right["outside"]); assertEquals(left["custom_fields"]!!.jsonArray.last(), right["custom_fields"]!!.jsonArray.last())
                assertEquals(left["custom_fields"]!!.jsonArray.first(), right["custom_fields"]!!.jsonArray.first())
            }
            assertFails { source.saveLoginProject(rev, "project", before, old) }
        } finally { source.lock() }
    }
}
