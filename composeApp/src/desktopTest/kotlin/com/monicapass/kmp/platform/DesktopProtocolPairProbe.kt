package com.monicapass.kmp.platform

import java.io.File
import java.util.concurrent.TimeUnit
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import com.sun.jna.Platform
import com.sun.jna.platform.win32.Crypt32Util
import kotlinx.serialization.json.*

/** Runs unchanged against the previous app JAR as well as this one. */
fun main(args: Array<String>) {
    val (exe, path, version) = args
    val dir = File(path).also { check(it.mkdir()) }
    val source = DesktopLoginLibrary("local","fixture",{true},{true},{ listOf(LoginTitle("1", "hello")) },{_,_ -> "rev"},{_,_,_,_ -> error("No write") })
    DesktopLoginGrant(dir,source,false).use { grant ->
        grant.start()
        fun request(vararg command: String): JsonObject {
            val p=ProcessBuilder(listOf(exe,"--json","desktop","--client",grant.file.path)+command).redirectErrorStream(true).start()
            check(p.waitFor(10,TimeUnit.SECONDS) && p.exitValue()==0)
            return Json.parseToJsonElement(p.inputStream.bufferedReader().readText()).jsonObject.getValue("data").jsonObject
        }
        val metadata=request("sources")
        val protocol=metadata.getValue("protocol").jsonObject
        check(protocol["version"]==JsonPrimitive(1) && protocol["capabilitiesAdvertised"]==JsonPrimitive(version=="new-server"))
        if (version=="new-server") check(protocol["operations"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet()==setOf("sources","search","catalog","catalogSearch","catalogOpen"))
        val item=request("search","hello").getValue("items").jsonArray.single().jsonObject
        check(item.keys==setOf("title") && item["title"]==JsonPrimitive("hello"))
    }
    if (version == "previous-server") {
        val descriptor = File(dir,"diagnostic.fixture")
        fun expectFailure(code: String, action: String) {
            val p = ProcessBuilder(exe,"--json","desktop","--client",descriptor.path,"sources").redirectErrorStream(true).start()
            check(p.waitFor(10,TimeUnit.SECONDS) && p.exitValue()!=0)
            val error = Json.parseToJsonElement(p.inputStream.bufferedReader().readText()).jsonObject.getValue("error").jsonObject
            check(error["code"]==JsonPrimitive(code) && error.getValue("recovery").jsonObject["retry"]==JsonPrimitive(action))
        }
        expectFailure("desktop_grant_unavailable","renew_desktop_grant")
        val future = """{"version":2,"transport":"future"}""".encodeToByteArray()
        if (Platform.isWindows()) {
            descriptor.writeText("not a sealed descriptor")
            expectFailure("desktop_grant_unavailable","renew_desktop_grant")
            descriptor.writeBytes(Crypt32Util.cryptProtectData(future))
        } else {
            Files.createFile(descriptor.toPath(),PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
            descriptor.writeBytes(future)
        }
        expectFailure("desktop_protocol_mismatch","use_desktop_client")
    }
    println("Real v1 pair verified: "+version+"; grant discovery and read-only search")
}
