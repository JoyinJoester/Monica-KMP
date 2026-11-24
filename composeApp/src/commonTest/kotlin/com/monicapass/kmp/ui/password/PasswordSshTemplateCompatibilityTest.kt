package com.monicapass.kmp.ui.password

import kotlinx.serialization.json.*
import kotlin.test.*

class PasswordSshTemplateCompatibilityTest {
    @Test fun currentAndLegacyFieldsRetainUnknownExtensions() {
        val raw = """{"schema":"monica.ssh-key.v1","keySize":256,"publicKeyOpenSsh":"ssh-ed25519 synthetic","vendor":{"integer":9007199254740993}}"""
        val parsed = assertNotNull(passwordSshTemplateObject(raw))
        assertEquals(Json.parseToJsonElement(raw).jsonObject["vendor"], parsed["vendor"])
        assertNotNull(passwordSshTemplateObject(""))
        assertNotNull(passwordSshTemplateObject("""{"publicKeyOpenSsh":"legacy","keySize":2048}"""))
    }
    @Test fun unreadableKnownFieldsAndFutureSchemasAreNeverEditable() {
        for (raw in listOf(
            """{"publicKeyOpenSsh":{"ref":"opaque"}}""", """{"privateKeyOpenSsh":["opaque"]}""",
            """{"comment":false}""", """{"keySize":"256"}""", """{"keySize":-1}""",
            """{"keySize":256.5}""", """{"keySize":9007199254740993}""",
            """{"schema":"monica.ssh-key.v2","publicKeyOpenSsh":"future"}""", "not-json"
        )) assertNull(passwordSshTemplateObject(raw))
    }
}
