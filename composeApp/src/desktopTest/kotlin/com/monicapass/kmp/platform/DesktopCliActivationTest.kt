package com.monicapass.kmp.platform

import com.sun.jna.Platform
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import kotlinx.serialization.json.*
import java.nio.file.Files
import java.util.UUID
import kotlin.test.*

class DesktopCliActivationTest {
    @Test fun pathAndExistingBrowserOriginsSwitchTogetherAndRollback() {
        if(!Platform.isWindows()) return
        val dir=Files.createTempDirectory("activation-test-").toFile()
        val key=WinReg.HKEY_CURRENT_USER
        val base="Software\\MonicaKmpTests\\"+UUID.randomUUID()
        val environment="$base\\Environment"
        val registry="$base\\Microsoft\\Edge\\NativeMessagingHosts\\app.monica.cli"
        val old=dir.resolve("old").apply {mkdir()};val next=dir.resolve("next").apply {mkdir()}
        val manifest=old.resolve("edge.json")
        val origins=JsonArray(listOf(JsonPrimitive("chrome-extension://abcdefghijklmnopabcdefghijklmnop/")))
        manifest.writeText(buildJsonObject {put("name","app.monica.cli");put("type","stdio");put("path",old.resolve("monica-browser-host.exe").path);put("allowed_origins",origins)}.toString())
        try {
            Advapi32Util.registryCreateKey(key,environment);Advapi32Util.registryCreateKey(key,registry)
            val path=old.path+";C:\\unrelated"
            Advapi32Util.registrySetExpandableStringValue(key,environment,"Path",path)
            Advapi32Util.registrySetStringValue(key,registry,"",manifest.path)
            val activation=SystemCliActivation(dir,environment,base)
            val undo=activation.activate(next,null,old,listOf("monica.exe"))
            assertEquals(next.path+";C:\\unrelated",Advapi32Util.registryGetStringValue(key,environment,"Path"))
            val moved=java.io.File(Advapi32Util.registryGetStringValue(key,registry,""))
            val value=Json.parseToJsonElement(moved.readText()).jsonObject
            assertEquals(origins,value["allowed_origins"])
            assertEquals(JsonPrimitive(next.resolve("monica-browser-host.exe").path),value["path"])
            assertTrue(manifest.isFile)
            undo()
            assertEquals(path,Advapi32Util.registryGetStringValue(key,environment,"Path"))
            assertEquals(manifest.path,Advapi32Util.registryGetStringValue(key,registry,""))
        } finally {
            fun remove(path:String) { if(Advapi32Util.registryKeyExists(key,path)) { Advapi32Util.registryGetKeys(key,path).forEach {remove("$path\\$it")};Advapi32Util.registryDeleteKey(key,path) } }
            remove(base);dir.deleteRecursively()
        }
    }
}
