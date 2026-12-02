package com.monicapass.kmp.platform

import androidx.compose.runtime.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.providers.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.File
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal val LocalClientAccess = staticCompositionLocalOf<DesktopClientAccess?> { null }
internal data class ClientAccessRequest(val name:String,val provider:String,val endpoint:String,val protocol:String,
    val repositories:List<String>,val operations:List<String>,val minutes:Int,val rpm:Int,val calls:Int,val approval:String)
internal class ClientAccessSession(val id:String,val name:String,val source:String,val entry:String,val field:String,
    val directory:File,val grant:DesktopLoginGrant,val process:Process,val models:Boolean,val protocol:String) {
    var ready by mutableStateOf<JsonObject?>(null)
    var approvals by mutableStateOf<List<JsonObject>>(emptyList())
    var stopped by mutableStateOf(false)
    fun stop() { grant.close(); process.destroyForcibly(); stopped=true; approvals=emptyList() }
    fun decide(id:Long,allow:Boolean) {
        check(!stopped && process.isAlive)
        process.outputStream.apply { write(buildJsonObject { put("op","approve");put("id",id);put("allow",allow) }.toString().encodeToByteArray());write(10);flush() }
        approvals=approvals.filterNot { it["id"]?.jsonPrimitive?.long==id }
    }
}

internal class DesktopClientAccess(val binary:File,val directory:File,private val state:()->VaultAppState?,private val owner:DesktopCommandOwner) : AutoCloseable {
    val sessions=mutableStateListOf<ClientAccessSession>()
    private var epoch=0L
    fun sources():List<ClientCredentialSource> {
        val app=state() ?: return emptyList();if(!app.isUnlocked) return emptyList()
        val gen=app.desktopSessionVersion
        fun current()=state()===app && app.isUnlocked && app.desktopSessionVersion==gen
        fun entry(id:String)=app.entries.single { it.id==id && searchableLocalEntry(it) }
        val local=ClientCredentialSource("local","Monica",::current,{
            app.entries.filter(::searchableLocalEntry).map { ClientCredentialEntry(it.id,it.title) }
        },{ id -> val e=entry(id); buildList {
            if(e.password.isNotEmpty()) add(ClientCredentialField("password","Password"))
            e.customFields.filterNot { it.isInternalMonicaField() }.forEach { f -> if(f.value.isNotEmpty()) add(ClientCredentialField(f.id,f.title)) }
        } },{ id,field -> val e=entry(id); if(field=="password") e.password else e.customFields.single { it.id==field && !it.isInternalMonicaField() }.value })
        // Any change to a local record invalidates its selected value, including secret-only edits.
        return listOf(local)+app.providers.clientCredentialSources()
    }
    suspend fun authorize(source:ClientCredentialSource,entry:ClientCredentialEntry,field:ClientCredentialField,request:ClientAccessRequest):ClientAccessSession {
        val allowed=owner.permission();val ticket=epoch
        check(allowed() && source.current() && source.entries().any { it==entry } && field in source.fields(entry.id))
        // Pin the exact selected field without keeping the secret in the long-lived closure.
        val stamp=digest(source.resolve(entry.id,field.id))
        suspend fun checkSource():Boolean {
            if(ticket!=epoch || !allowed() || !source.current()) return false
            if(source.entries().none { it==entry } || field !in source.fields(entry.id)) return false
            return java.security.MessageDigest.isEqual(digest(source.resolve(entry.id,field.id)),stamp)
        }
        val library=DesktopLoginLibrary("credential",source.name,{ticket==epoch && allowed()},
            {ticket==epoch && allowed() && source.current()},{emptyList()},{_,_->""},{_,_,_,_->error("Read-only credential")},
            credential={ reveal ->
                check(checkSource())
                if(reveal) source.resolve(entry.id,field.id).also { check(checkSource()) } else null
            })
        DesktopCliInstallation.safe(directory);directory.mkdirs()
        val grant=DesktopLoginGrant(directory,library,false,lifetimeNanos=request.minutes*60_000_000_000L,maxRequests=Int.MAX_VALUE)
        grant.start()
        var child:Process?=null
        try {
            val id=UUID.randomUUID().toString();val work=File(directory,"client-$id")
            val options=buildJsonObject {
                put("name",request.name);put("provider",request.provider);put("api_base",request.endpoint);put("protocol",request.protocol)
                put("repositories",JsonArray(request.repositories.map(::JsonPrimitive)));put("operations",JsonArray(request.operations.map(::JsonPrimitive)))
                put("minutes",request.minutes);put("requests_per_minute",request.rpm);put("max_calls",request.calls);put("approval",request.approval)
            }
            val process=withContext(Dispatchers.IO) {
                ProcessBuilder(binary.absolutePath,"--json","--secrets-stdin","source-serve",work.absolutePath,grant.file.absolutePath)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).apply { environment()["MONICA_KMP_OWNER"]=owner.descriptor.absolutePath }.start()
            };child=process
            val session=ClientAccessSession(id,request.name,source.name,entry.title,field.label,work,grant,process,request.provider=="api-key",request.protocol)
            val ready=CompletableFuture<JsonObject>()
            thread(isDaemon=true,name="monica-client-access") {
                try {
                    process.inputStream.bufferedReader().use { lines ->
                        while(true) {
                            val line=lines.readLine() ?: break;check(line.length<=65536)
                            val event=Json.parseToJsonElement(line).jsonObject
                            when(event["event"]?.jsonPrimitive?.content) {
                                "ready" -> ready.complete(event)
                                "approvals" -> java.awt.EventQueue.invokeLater {
                                    if(!session.stopped && ticket==epoch) session.approvals=event.getValue("requests").jsonArray.map { it.jsonObject }
                                }
                            }
                        }
                    }
                } catch(_:Exception) { ready.completeExceptionally(IllegalStateException("Client service failed")) }
                finally { ready.completeExceptionally(IllegalStateException("Client service stopped"));java.awt.EventQueue.invokeLater { session.stop() } }
            }
            process.outputStream.apply { write(options.toString().encodeToByteArray());write(10);flush() }
            val result=withContext(Dispatchers.IO) { ready.get(20,TimeUnit.SECONDS) }
            check(ticket==epoch && allowed() && source.current() && process.isAlive)
            session.ready=result;sessions+=session
            return session
        } catch(e:Exception) { grant.close();child?.destroyForcibly();throw e }
    }
    override fun close() { epoch++;sessions.forEach { it.stop() };sessions.clear() }
    companion object {
        private fun digest(value:String):ByteArray = value.encodeToByteArray().let { bytes ->
            try { java.security.MessageDigest.getInstance("SHA-256").digest(bytes) } finally { bytes.fill(0) }
        }
    }
}
