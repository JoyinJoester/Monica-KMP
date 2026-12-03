package com.monicapass.kmp.platform

import com.sun.jna.Platform
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*

class DesktopCliInstallationTest {
    @Test fun migrationSwitchesAllAliasesPreservesOriginalsAndExpiresOldGrants() = runBlocking {
        Fixture().use { f ->
            val old=f.root.resolve("旧 CLI").apply { mkdir() }
            f.programs.forEach { f.payload.resolve(it).copyTo(old.resolve(it)) }
            old.resolve("monica-pass.portable").writeBytes(byteArrayOf())
            val config=old.resolve("data/gateway.json")
            f.command(f.payload.resolve("monica-pass"+f.suffix),listOf("-C",config.path,"add","work","--repo","org/repo","--json","--secrets-stdin"),
                """{"password":"synthetic-migration","token":"synthetic-service-key-125009"}""")
            val source=assertNotNull(f.manager.inspectDirectory(old))
            val before=config.readBytes()
            val preview=f.manager.preview(source)
            assertEquals(1,preview.databases.size)
            val original=preview.databases.single().path.readBytes()
            assertFailsWith<Exception> { f.manager.migrate(preview,buildJsonObject { putJsonObject("current") { put("password","wrong") } }) }
            assertNull(f.manager.installed());assertContentEquals(before,config.readBytes())
            val migrated=f.manager.migrate(preview,buildJsonObject { putJsonObject("current") { put("password","synthetic-migration") } })
            val installed=f.manager.install(migrated,source,true)
            assertEquals(installed,f.manager.installed())
            assertContentEquals(original,preview.databases.single().path.readBytes())
            assertContentEquals(before,config.readBytes())
            f.programs.forEach { name -> assertFalse(old.resolve(name).exists());assertTrue(installed.directory.resolve(name).isFile) }
            assertEquals(1,old.listFiles()!!.count { it.name.startsWith("kmp-retired-") })
            val data=Json.parseToJsonElement(migrated.readText()).jsonObject
            assertTrue(data.getValue("grants").jsonArray.all { it.jsonObject.getValue("expires_at").jsonPrimitive.long < System.currentTimeMillis()/1000 })
            for(name in listOf("monica","monicapass","monica-pass")) {
                val status=f.command(installed.directory.resolve(name+f.suffix),listOf("status","--json"))
                assertTrue(status.contains("work"));assertFalse(status.contains("synthetic-service-key"))
            }
        }
    }

    @Test fun changedSourceActivationFailureAndLockedSessionKeepThePreviousInstall() = runBlocking {
        Fixture().use { f ->
            val first=f.manager.install()
            assertEquals(first,f.manager.install())
            assertEquals(1,f.runtime.resolve("versions").listFiles()!!.size)
            val record=f.runtime.resolve("installed.json").readBytes()
            val old=f.root.resolve("old").apply { mkdir() }
            f.programs.forEach { f.payload.resolve(it).copyTo(old.resolve(it)) }
            old.resolve("monica-pass.portable").writeBytes(byteArrayOf())
            val config=old.resolve("data/gateway.json")
            f.command(f.payload.resolve("monica-pass"+f.suffix),listOf("-C",config.path,"init","--json","--secrets-stdin"),"""{"password":"synthetic"}""")
            val source=assertNotNull(f.manager.inspectDirectory(old))
            val migrated=f.manager.migrate(f.manager.preview(source),buildJsonObject { putJsonObject("current") { put("password","synthetic") } })
            assertFailsWith<Exception> { f.manager.install(migrated,source.copy(config=old.resolve("other.json")),true) }
            old.resolve("data/gateway.preferences.json").writeText("""{"language":"en"}""")
            assertFailsWith<Exception> { f.manager.install(migrated,source,true) }
            assertContentEquals(record,f.runtime.resolve("installed.json").readBytes())
            f.programs.forEach { assertTrue(old.resolve(it).isFile) }
            f.activation.fail=true
            assertFailsWith<Exception> { f.manager.install(config=first.config) }
            assertEquals(first,f.manager.installed())
            f.activation.fail=false;f.live.set(false)
            assertFailsWith<Exception> { f.manager.install() }
            assertEquals(first,f.manager.installed())
            assertContentEquals(record,f.runtime.resolve("installed.json").readBytes())
        }
    }

    @Test fun discoveryNeverExecutesUntrustedProgramsAndTamperedPayloadCannotActivate() = runBlocking {
        Fixture().use { f ->
            val old=f.root.resolve("old").apply { mkdir() }
            old.resolve("monica-pass"+f.suffix).writeText("not executable")
            assertNull(f.manager.inspectDirectory(old))
            old.resolve("monica-pass.portable").writeBytes(byteArrayOf())
            assertNotNull(f.manager.inspectDirectory(old))
            f.payload.resolve("NOTICE.md").appendText("tampered")
            assertFailsWith<Exception> { f.manager.install() }
            assertNull(f.manager.installed());assertEquals(0,f.activation.calls)
        }
    }

    internal class Activation : CliActivation {
        var fail=false;var calls=0
        override fun activate(directory:File,previous:File?,legacy:File?,programs:List<String>):()->Unit {
            calls++;check(!fail);return {}
        }
    }

    internal class Fixture : AutoCloseable {
        val suffix=if(Platform.isWindows()) ".exe" else ""
        val root=Files.createTempDirectory("cli-succession-test-").toFile()
        val payload=root.resolve("payload").apply { mkdir() }
        val runtime=root.resolve("runtime").apply { mkdir() }
        val programs=listOf("monica-pass","monica","monicapass","monica-browser-host").map { it+suffix }
        val live=AtomicBoolean(true)
        val activation=Activation()
        val manager=DesktopCliInstallation(payload,runtime,live::get,emptyMap(),activation,{ CliDiscoveryHints() })
        val owner=DesktopLoginGrant(runtime,DesktopLoginLibrary("owner","fixture",live::get,live::get,{emptyList()},{_,_->""},{_,_,_,_->},live::get),false,maxRequests=Int.MAX_VALUE,fileName="owner-session")
        init {
            val binary=File(checkNotNull(System.getenv("MONICA_DESKTOP_TEST_ACCESS")))
            val source=binary.parentFile
            (programs+"monica-desktop-access$suffix").forEach { name ->
                val original=if(name in listOf("monica$suffix","monicapass$suffix")) source.resolve("monica-pass$suffix") else source.resolve(name)
                check(original.isFile);original.copyTo(payload.resolve(name))
            }
            listOf("LICENSE","NOTICE.md","THIRD_PARTY_NOTICES.md").forEach { payload.resolve(it).writeText("fixture notice") }
            if (Platform.isWindows()) {
                val script=payload.resolve("scripts/install-browser.ps1")
                script.parentFile.mkdir()
                source.resolve("scripts/install-browser.ps1").copyTo(script)
            }
            val hashes=payload.walkTopDown().filter { it.isFile }.associate { file -> file.relativeTo(payload).invariantSeparatorsPath to JsonPrimitive(MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString(""){"%02x".format(it)}) }
            payload.resolve("manifest.json").writeText(buildJsonObject {put("version",1);put("files",JsonObject(hashes))}.toString())
            owner.start()
        }
        fun command(binary:File,args:List<String>,input:String?=null):String {
            val process=ProcessBuilder(listOf(binary.path)+args).redirectError(ProcessBuilder.Redirect.DISCARD).apply {environment()["MONICA_KMP_OWNER"]=owner.file.path}.start()
            try {
                process.outputStream.use { if(input!=null) it.write(input.encodeToByteArray()) }
                val result=process.inputStream.bufferedReader().readText()
                check(process.waitFor(30,TimeUnit.SECONDS) && process.exitValue()==0) {result}
                return result
            } finally {if(process.isAlive)process.destroyForcibly()}
        }
        override fun close() {owner.close();root.deleteRecursively()}
    }
}
