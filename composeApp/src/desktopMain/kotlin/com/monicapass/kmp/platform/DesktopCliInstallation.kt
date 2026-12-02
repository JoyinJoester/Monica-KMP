package com.monicapass.kmp.platform

import com.sun.jna.Platform
import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.*
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.DosFileAttributes
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal data class LegacyCli(val directory: File?, val config: File?, val programs: Map<String,String>)
internal data class LegacyDatabase(val id: String, val name: String, val path: File)
internal data class LegacyPreview(val source: LegacyCli, val fingerprint: String, val databases: List<LegacyDatabase>, val running: Boolean, val grants: Int)
internal data class CliInstalled(val directory: File, val config: File)

/** All mutations are explicit wizard actions. Discovery never executes the old CLI. */
internal class DesktopCliInstallation(
    val payload: File,
    val runtime: File,
    private val allowed: () -> Boolean,
    private val environment: Map<String,String> = System.getenv(),
    private val activation: CliActivation = SystemCliActivation(),
) {
    private val suffix = if (Platform.isWindows()) ".exe" else ""
    val programNames = listOf("monica-pass","monica","monicapass","monica-browser-host").map { it+suffix }
    private val files = programNames + listOf("monica-desktop-access"+suffix,"LICENSE","NOTICE.md","THIRD_PARTY_NOTICES.md") +
        if (Platform.isWindows()) listOf("scripts/install-browser.ps1") else emptyList()
    private val helper = File(payload,"monica-desktop-access"+suffix)

    private fun session() = check(allowed()) { "Desktop session changed" }

    suspend fun discover(): List<LegacyCli> = runInterruptible(Dispatchers.IO) {
        session()
        val candidates = linkedSetOf<File>()
        environment["LOCALAPPDATA"]?.let { candidates += File(it,"Programs/MonicaCLI") }
        environment["PATH"]?.split(File.pathSeparator)?.filter { it.isNotBlank() }?.forEach { candidates += File(it) }
        environment["HOME"]?.let { candidates += File(it,".local/bin") }
        val found = candidates.take(512).mapNotNull { runCatching { inspectDirectory(it) }.getOrNull() }.toMutableList()
        val global = if (Platform.isWindows()) environment["LOCALAPPDATA"]?.let { File(it,"MonicaPass/gateway.json") }
            else (environment["XDG_STATE_HOME"]?.let(::File) ?: environment["HOME"]?.let { File(it,".local/state") })?.let { File(it,"monica-pass/gateway.json") }
        if (global?.isFile == true && found.none { it.config == global }) { safe(global); found += LegacyCli(null,global,emptyMap()) }
        found.distinctBy { it.directory?.absolutePath ?: it.config?.absolutePath }
    }

    fun inspectDirectory(directory: File): LegacyCli? {
        if (!directory.isAbsolute || !directory.isDirectory) return null
        safe(directory)
        if (File(directory,"monica-kmp-install.json").exists()) return null
        val binary = File(directory,"monica-pass"+suffix)
        if (!binary.isFile) return null
        val portable = File(directory,"monica-pass.portable")
        if (!portable.isFile || portable.length()!=0L) return null
        safe(portable)
        val programs = programNames.mapNotNull { name -> File(directory,name).takeIf { it.isFile }?.let { name to hash(it) } }.toMap()
        return LegacyCli(directory,File(directory,"data/gateway.json").takeIf { it.isFile },programs)
    }

    suspend fun selected(file: File): LegacyCli = runInterruptible(Dispatchers.IO) {
        session(); safe(file)
        if (file.name.endsWith(".json",true)) LegacyCli(null,file,emptyMap())
        else checkNotNull(inspectDirectory(if(file.isDirectory) file else file.parentFile)) { "Unrecognized legacy installation" }
    }

    suspend fun preview(source: LegacyCli): LegacyPreview = runInterruptible(Dispatchers.IO) {
        session(); val config = checkNotNull(source.config); safe(config)
        val data = control(listOf("legacy-inspect",config.absolutePath))
        session()
        LegacyPreview(source,data.getValue("fingerprint").jsonPrimitive.content,
            data.getValue("databases").jsonArray.map { it.jsonObject.let { db -> LegacyDatabase(db.getValue("id").jsonPrimitive.content,db.getValue("name").jsonPrimitive.content,File(db.getValue("path").jsonPrimitive.content)) } },
            data.getValue("broker_running").jsonPrimitive.boolean,data.getValue("grants").jsonPrimitive.int)
    }

    suspend fun migrate(preview: LegacyPreview, credentials: JsonObject): File = runInterruptible(Dispatchers.IO) {
        session(); require(!preview.running)
        safe(runtime); Files.createDirectories(File(runtime,"profiles").toPath())
        val destination = File(runtime,"profiles/import-${UUID.randomUUID()}")
        val input = buildJsonObject { put("fingerprint",preview.fingerprint); put("credentials",credentials) }.toString().encodeToByteArray()
        try {
            val result = control(listOf("legacy-import",checkNotNull(preview.source.config).absolutePath,destination.absolutePath),input)
            session(); File(result.getValue("config").jsonPrimitive.content).also { check(it == File(destination,"gateway.json")) }
        } finally { input.fill(0) }
    }

    fun installed(): CliInstalled? {
        val file = File(runtime,"installed.json")
        if (!file.exists()) return null
        safe(file); val json = read(file,8192)
        require(json["version"] == JsonPrimitive(1))
        val directory = File(json.getValue("directory").jsonPrimitive.content)
        val config = File(json.getValue("config").jsonPrimitive.content)
        safe(directory); safe(config)
        require(directory.parentFile == File(runtime,"versions"))
        val marker = read(File(directory,"monica-kmp-install.json"),8192)
        require(marker["config"] == JsonPrimitive(config.absolutePath))
        return CliInstalled(directory,config)
    }

    suspend fun install(config: File? = null, legacy: LegacyCli? = null, removeLegacy: Boolean = false): CliInstalled = runInterruptible(Dispatchers.IO) {
        session(); safe(runtime); safe(payload)
        require(!removeLegacy || legacy?.directory != null && legacy.programs.isNotEmpty())
        require(!removeLegacy || legacy!!.directory!!.absoluteFile != payload.absoluteFile)
        if (removeLegacy) {
            require(config != null)
            val receipt = read(File(config.parentFile,"migration.json"),16*1024*1024)
            require(receipt["state"] == JsonPrimitive("verified") &&
                receipt["source"] == JsonPrimitive(checkNotNull(legacy?.config).absolutePath))
        }
        val previous = installed()
        val profile = config ?: previous?.config ?: File(runtime,"profiles/default/gateway.json")
        safe(profile); Files.createDirectories(profile.parentFile.toPath())
        val manifest = read(File(payload,"manifest.json"),16384)
        require(manifest["version"] == JsonPrimitive(1))
        val hashes = manifest.getValue("files").jsonObject.mapValues { it.value.jsonPrimitive.content }
        require(hashes.keys == files.toSet())
        for ((name,sha) in hashes) require(hash(File(payload,name)) == sha)
        if (legacy == null && config == null && previous != null && hashes.all { (name, sha) ->
                File(previous.directory,name).let { it.isFile && hash(it) == sha }
            }) {
            session()
            return@runInterruptible previous
        }
        val needed=files.sumOf { File(payload,it).length() }
        val volume=generateSequence(runtime) { it.parentFile }.first { it.exists() }
        require(volume.usableSpace > needed + 64L*1024*1024) { "Insufficient installation space" }
        val versions = File(runtime,"versions"); safe(versions); Files.createDirectories(versions.toPath())
        val destination = File(versions,UUID.randomUUID().toString()); Files.createDirectory(destination.toPath())
        for ((name,sha) in hashes) {
            val target = File(destination,name)
            Files.createDirectories(target.parentFile.toPath())
            Files.copy(File(payload,name).toPath(),target.toPath())
            if (!Platform.isWindows() && name in programNames + "monica-desktop-access") check(target.setExecutable(true,true))
            require(hash(target) == sha)
        }
        write(File(destination,"monica-kmp-install.json"),buildJsonObject {
            put("version",1); put("owner",File(runtime,"owner-session").absolutePath); put("config",profile.absolutePath)
        })
        val cli = File(destination,"monica-pass"+suffix)
        require(run(cli,listOf("--version")).decodeToString().trim().matches(Regex("""monica \d+\.\d+\.\d+(?:[-+][\w.+-]+)?""")))
        val contract = Json.parseToJsonElement(run(cli,listOf("commands","--summary","--json")).decodeToString()).jsonObject
        require(contract["ok"] == JsonPrimitive(true))
        if (legacy != null) verifyLegacy(legacy)
        session()
        val installedFile=File(runtime,"installed.json")
        val previousRecord=installedFile.takeIf { it.exists() }?.readBytes()
        val hold = if(config != null && File(config.parentFile,"migration.json").exists()) holdMigration(config) else null
        var rollback: (() -> Unit)? = null
        var restoreLegacy: (() -> Unit)? = null
        try {
            check(hold == null || hold.isAlive)
            session()
            rollback = activation.activate(destination,previous?.directory,legacy?.directory.takeIf { removeLegacy },programNames)
            check(hold == null || hold.isAlive)
            write(installedFile,buildJsonObject { put("version",1); put("directory",destination.absolutePath); put("config",profile.absolutePath) })
            if (removeLegacy) restoreLegacy=retire(checkNotNull(legacy))
            session(); check(hold == null || hold.isAlive)
        } catch (e: Exception) {
            runCatching { restoreLegacy?.invoke() }.exceptionOrNull()?.let(e::addSuppressed)
            runCatching { rollback?.invoke() }.exceptionOrNull()?.let(e::addSuppressed)
            runCatching {
                if(previousRecord==null) Files.deleteIfExists(installedFile.toPath())
                else write(installedFile,Json.parseToJsonElement(previousRecord.decodeToString()).jsonObject)
            }.exceptionOrNull()?.let(e::addSuppressed)
            throw e
        } finally {
            hold?.let { runCatching { it.outputStream.close() }; if(!it.waitFor(2,TimeUnit.SECONDS)) it.destroyForcibly() }
        }
        CliInstalled(destination,profile)
    }

    private fun verifyLegacy(legacy: LegacyCli) {
        val directory = legacy.directory ?: return
        safe(directory)
        check(inspectDirectory(directory)?.programs == legacy.programs) { "Legacy files changed" }
        val running = ProcessHandle.allProcesses().use { processes -> processes.anyMatch { process ->
            process.info().command().orElse(null)?.let { File(it).absoluteFile.parentFile == directory.absoluteFile } == true
        } }
        check(!running) { "Close the old CLI before switching" }
    }

    /** Retire only fingerprinted executables, retaining data and reversible program recovery. */
    private fun retire(legacy: LegacyCli): () -> Unit {
        verifyLegacy(legacy)
        val directory = checkNotNull(legacy.directory)
        val recovery = File(directory,"kmp-retired-${UUID.randomUUID()}"); Files.createDirectory(recovery.toPath())
        val moved = mutableListOf<String>()
        val restore: () -> Unit = {
            moved.reversed().forEach { name ->
                val original=File(directory,name); val backup=File(recovery,name)
                safe(original);safe(backup)
                check(!original.exists() && hash(backup)==legacy.programs.getValue(name))
                Files.move(backup.toPath(),original.toPath(),StandardCopyOption.ATOMIC_MOVE)
            }
        }
        try {
            for ((name,sha) in legacy.programs) {
                val source=File(directory,name); safe(source); require(hash(source)==sha)
                Files.move(source.toPath(),File(recovery,name).toPath(),StandardCopyOption.ATOMIC_MOVE); moved += name
            }
        } catch (e: Exception) {
            runCatching(restore).exceptionOrNull()?.let(e::addSuppressed)
            throw e
        }
        return restore
    }

    private fun holdMigration(config:File): Process {
        val process=ProcessBuilder(helper.absolutePath,"--json","legacy-hold",config.absolutePath)
            .redirectError(ProcessBuilder.Redirect.DISCARD).apply {
                environment()["MONICA_KMP_OWNER"]=File(runtime,"owner-session").absolutePath
            }.start()
        val reply=FutureTask { process.inputStream.bufferedReader().readLine() }
        thread(isDaemon=true,name="monica-migration-hold") { reply.run() }
        try {
            val line=checkNotNull(reply.get(120,TimeUnit.SECONDS)); require(line.length<=4096)
            check(Json.parseToJsonElement(line).jsonObject["ok"]==JsonPrimitive(true) && process.isAlive)
            return process
        } catch(e:Exception) { process.destroyForcibly();throw e }
    }

    private fun control(args: List<String>, input: ByteArray? = null): JsonObject {
        val bytes = run(helper,listOf("--json") + (if(input!=null) listOf("--secrets-stdin") else emptyList()) + args,input)
        try { return Json.parseToJsonElement(bytes.decodeToString()).jsonObject.also { check(it["ok"]==JsonPrimitive(true)) }.getValue("data").jsonObject }
        finally { bytes.fill(0) }
    }
    private fun run(binary: File, args: List<String>, input: ByteArray?=null): ByteArray {
        safe(binary)
        val process = ProcessBuilder(listOf(binary.absolutePath)+args).redirectError(ProcessBuilder.Redirect.DISCARD).apply {
            environment()["MONICA_KMP_OWNER"] = File(runtime,"owner-session").absolutePath
        }.start()
        val reader = FutureTask { process.inputStream.use { it.readNBytes(1048577) } }
        thread(isDaemon=true,name="monica-cli-install") { reader.run() }
        try {
            process.outputStream.use { if(input!=null) it.write(input) }
            val output=reader.get(120,TimeUnit.SECONDS)
            check(output.size<=1048576 && process.waitFor(5,TimeUnit.SECONDS) && process.exitValue()==0) { "CLI operation failed; originals are retained" }
            return output
        } finally { if(process.isAlive) process.destroyForcibly() }
    }

    companion object {
        fun safe(file: File) {
            require(file.isAbsolute && file.toPath().normalize() == file.toPath())
            var p: java.nio.file.Path? = file.toPath()
            while(p!=null) {
                require(!Files.isSymbolicLink(p))
                if(Platform.isWindows() && Files.exists(p,LinkOption.NOFOLLOW_LINKS)) {
                    require(!Files.readAttributes(p,DosFileAttributes::class.java,LinkOption.NOFOLLOW_LINKS).isOther)
                    // Windows junctions carry the reparse flag even when reported as directories.
                    require(com.sun.jna.platform.win32.Kernel32.INSTANCE.GetFileAttributes(p.toString()) and 0x400 == 0)
                }
                p=p.parent
            }
        }
        private fun hash(file: File): String {
            safe(file); require(file.isFile)
            val digest=MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input -> val bytes=ByteArray(65536); while(true) { val n=input.read(bytes); if(n<0) break; digest.update(bytes,0,n) } }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
        private fun read(file: File, limit: Int): JsonObject {
            safe(file); require(file.isFile && file.length()<=limit)
            val bytes=file.inputStream().use { it.readNBytes(limit+1) }; require(bytes.size<=limit)
            return Json.parseToJsonElement(bytes.decodeToString()).jsonObject
        }
        private fun write(file: File, value: JsonObject) {
            safe(file); val temporary=File(file.parentFile,".install-${UUID.randomUUID()}")
            Files.writeString(temporary.toPath(),value.toString(),StandardOpenOption.CREATE_NEW)
            Files.move(temporary.toPath(),file.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE)
        }
    }
}

internal interface CliActivation {
    /** Returns a guarded rollback of only the changes made by this operation. */
    fun activate(directory: File, previous: File?, legacy: File?, programs: List<String>): () -> Unit
}

internal class SystemCliActivation(private val home: File = File(System.getProperty("user.home")),
    private val environmentKey:String="Environment",private val browserRoot:String="Software") : CliActivation {
    override fun activate(directory: File, previous: File?, legacy: File?, programs: List<String>): () -> Unit {
        if(Platform.isWindows()) {
            val key=WinReg.HKEY_CURRENT_USER
            val old=if(Advapi32Util.registryValueExists(key,environmentKey,"Path")) Advapi32Util.registryGetStringValue(key,environmentKey,"Path") else ""
            val removed=listOfNotNull(previous,legacy,directory).map { it.absolutePath.trimEnd('\\','/').lowercase() }.toSet()
            val next=(listOf(directory.absolutePath)+old.split(';').filter { it.isNotBlank() && it.trim().trimEnd('\\','/').lowercase() !in removed }).joinToString(";")
            var restoreBrowser: (() -> Unit)? = null
            var restoreShortcut: (() -> Unit)? = null
            val restore: () -> Unit = {
                try { try { restoreShortcut?.invoke() } finally { restoreBrowser?.invoke() } } finally {
                    if(Advapi32Util.registryGetStringValue(key,environmentKey,"Path")==next)
                        Advapi32Util.registrySetExpandableStringValue(key,environmentKey,"Path",old)
                    broadcastEnvironment()
                }
            }
            try {
                Advapi32Util.registrySetExpandableStringValue(key,environmentKey,"Path",next)
                check(Advapi32Util.registryGetStringValue(key,environmentKey,"Path")==next)
                restoreBrowser=retargetBrowsers(directory,listOfNotNull(previous,legacy))
                val appData=System.getenv("APPDATA")?.let(::File)
                if(environmentKey=="Environment" && appData!=null)
                    restoreShortcut=retargetCliShortcut(directory,listOfNotNull(previous,legacy),File(appData,"Microsoft/Windows/Start Menu/Programs/Monica CLI.lnk"))
                broadcastEnvironment()
            } catch(e:Exception) { runCatching(restore).exceptionOrNull()?.let(e::addSuppressed);throw e }
            return restore
        }
        val bin=File(home,".local/bin"); DesktopCliInstallation.safe(bin); Files.createDirectories(bin.toPath())
        val old=programs.associateWith { name ->
            val p=File(bin,name).toPath()
            if(Files.exists(p,LinkOption.NOFOLLOW_LINKS)) {
                require(Files.isSymbolicLink(p)); val target=Files.readSymbolicLink(p)
                require(previous!=null && target==File(previous,name).toPath())
                target
            } else null
        }
        val changed=mutableListOf<String>()
        val undo: () -> Unit = {
            changed.reversed().forEach { name -> val p=File(bin,name).toPath()
                if(Files.isSymbolicLink(p) && Files.readSymbolicLink(p)==File(directory,name).toPath()) {
                    Files.delete(p); old[name]?.let { Files.createSymbolicLink(p,it) }
                }
            }
        }
        try {
            programs.forEach { name -> val p=File(bin,name).toPath()
                val temp=File(bin,".monica-${UUID.randomUUID()}").toPath()
                Files.createSymbolicLink(temp,File(directory,name).toPath())
                Files.move(temp,p,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE); changed+=name
            }
        } catch(e: Exception) { undo(); throw e }
        return undo
    }

    private fun broadcastEnvironment() {
        // Explorer must see the new user PATH before it starts the next terminal.
        if(environmentKey!="Environment") return
        runCatching {
            com.sun.jna.platform.win32.User32.INSTANCE.SendMessageTimeout(
                com.sun.jna.platform.win32.WinDef.HWND(com.sun.jna.Pointer.createConstant(0xffff)),0x1a,
                com.sun.jna.platform.win32.WinDef.WPARAM(0),environmentMessage(),2,2000,
                com.sun.jna.platform.win32.WinDef.DWORDByReference())
        }
    }
    private fun environmentMessage(): com.sun.jna.platform.win32.WinDef.LPARAM {
        // Keep the native buffer alive for the synchronous call via the field below.
        environmentBuffer.setWideString(0,"Environment")
        return com.sun.jna.platform.win32.WinDef.LPARAM(com.sun.jna.Pointer.nativeValue(environmentBuffer))
    }
    private val environmentBuffer=com.sun.jna.Memory(24L*com.sun.jna.Native.WCHAR_SIZE)

    private fun retargetBrowsers(directory:File,oldDirectories:List<File>): () -> Unit {
        val changes=mutableListOf<Triple<String,String,String>>()
        val key=WinReg.HKEY_CURRENT_USER
        val undo: () -> Unit = { changes.reversed().forEach { (registry,old,next) ->
            if(Advapi32Util.registryGetStringValue(key,registry,"")==next) Advapi32Util.registrySetStringValue(key,registry,"",old)
        } }
        try {
            for ((browser,path) in listOf("edge" to "Microsoft\\Edge","chrome" to "Google\\Chrome","firefox" to "Mozilla")) {
                val registry="$browserRoot\\$path\\NativeMessagingHosts\\app.monica.cli"
                if(!Advapi32Util.registryValueExists(key,registry,"")) continue
                val old=Advapi32Util.registryGetStringValue(key,registry,"")
                val file=File(old);DesktopCliInstallation.safe(file);require(file.isFile && file.length()<=16384)
                val manifest=Json.parseToJsonElement(file.readText()).jsonObject
                val host=manifest["path"]?.jsonPrimitive?.content?.let(::File) ?: continue
                if(oldDirectories.none { host==File(it,"monica-browser-host.exe") }) continue
                require(manifest["name"]==JsonPrimitive("app.monica.cli") && manifest["type"]==JsonPrimitive("stdio"))
                if(browser=="firefox") require(manifest["allowed_extensions"]==JsonArray(listOf(JsonPrimitive("monica@monica-pass.github.io"))) && "allowed_origins" !in manifest)
                else require(manifest["allowed_origins"]?.jsonArray?.let { origins -> origins.isNotEmpty() && origins.all { Regex("chrome-extension://[a-p]{32}/").matches(it.jsonPrimitive.content) } }==true && "allowed_extensions" !in manifest)
                val nextFile=File(directory,"app.monica.cli.$browser.json")
                Files.writeString(nextFile.toPath(),JsonObject(manifest+ ("path" to JsonPrimitive(File(directory,"monica-browser-host.exe").absolutePath))).toString(),StandardOpenOption.CREATE_NEW)
                Advapi32Util.registrySetStringValue(key,registry,"",nextFile.absolutePath)
                changes+=Triple(registry,old,nextFile.absolutePath)
            }
        } catch(e:Exception) { runCatching(undo).exceptionOrNull()?.let(e::addSuppressed);throw e }
        return undo
    }
}
