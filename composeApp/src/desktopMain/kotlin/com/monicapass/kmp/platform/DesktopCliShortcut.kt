package com.monicapass.kmp.platform

import java.io.File
import java.util.concurrent.TimeUnit
import java.security.MessageDigest

/** Retarget only the previous installer's exact shortcut; never execute its target. */
internal fun retargetCliShortcut(directory:File,oldDirectories:List<File>,shortcut:File):()->Unit {
    if(!shortcut.isFile || oldDirectories.isEmpty()) return {}
    DesktopCliInstallation.safe(shortcut)
    require(shortcut.length()<=65536)
    val original=shortcut.readBytes()
    val script="""
        ${'$'}ErrorActionPreference='Stop'
        ${'$'}shell=New-Object -ComObject WScript.Shell
        ${'$'}link=${'$'}shell.CreateShortcut(${'$'}env:MONICA_LINK)
        ${'$'}targets=${'$'}env:MONICA_OLD_TARGETS | ConvertFrom-Json
        if (@(${'$'}targets) -contains ${'$'}link.TargetPath) {
            ${'$'}link.TargetPath=${'$'}env:MONICA_NEW_TARGET
            ${'$'}link.WorkingDirectory=[System.IO.Path]::GetDirectoryName(${'$'}env:MONICA_NEW_TARGET)
            ${'$'}link.Save()
        }
    """.trimIndent()
    val executable=File(System.getenv("SystemRoot") ?: "C:/Windows","System32/WindowsPowerShell/v1.0/powershell.exe")
    val process=ProcessBuilder(executable.path,"-NoLogo","-NoProfile","-NonInteractive","-WindowStyle","Hidden","-Command",script)
        .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).apply {
            environment()["MONICA_LINK"]=shortcut.path
            environment()["MONICA_OLD_TARGETS"]=kotlinx.serialization.json.JsonArray(oldDirectories.map {kotlinx.serialization.json.JsonPrimitive(File(it,"monica-pass.exe").path)}).toString()
            environment()["MONICA_NEW_TARGET"]=File(directory,"monica-pass.exe").path
        }.start()
    try {
        check(process.waitFor(15,TimeUnit.SECONDS) && process.exitValue()==0)
    } catch(e:Exception) {
        if(process.isAlive) {process.destroyForcibly();process.waitFor(2,TimeUnit.SECONDS)}
        // The script's only possible write is this already-verified shortcut.
        shortcut.writeBytes(original)
        throw e
    }
    val after=MessageDigest.getInstance("SHA-256").digest(shortcut.readBytes())
    File(directory,"previous-cli-shortcut.lnk").writeBytes(original)
    return {
        DesktopCliInstallation.safe(shortcut)
        if(shortcut.isFile && shortcut.length()<=65536 && MessageDigest.isEqual(after,MessageDigest.getInstance("SHA-256").digest(shortcut.readBytes())))
            shortcut.writeBytes(original)
    }
}
