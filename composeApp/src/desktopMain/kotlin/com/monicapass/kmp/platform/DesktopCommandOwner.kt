package com.monicapass.kmp.platform

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableLongStateOf
import com.monicapass.kmp.presentation.VaultAppState
import java.io.File
import java.nio.file.Files

internal val LocalCommandOwner = staticCompositionLocalOf<DesktopCommandOwner?> { null }

/** Authority for the installed command line. Every unlock has a new IPC capability. */
internal class DesktopCommandOwner(val directory: File, private val state: () -> VaultAppState?) : AutoCloseable {
    val descriptor = File(directory,"owner-session")
    private var session: DesktopLoginGrant? = null
    var revision by mutableLongStateOf(0)
        private set
    fun permission(): () -> Boolean {
        val app = state(); val generation = app?.desktopSessionVersion
        val grant = session
        return { app != null && state() === app && app.isUnlocked && app.desktopSessionVersion == generation &&
            grant != null && session === grant && grant.live() }
    }
    suspend fun registerImported(databases: List<LegacyDatabase>) {
        val allowed=permission();check(allowed())
        val app=checkNotNull(state())
        app.providers.registerImportedCommandVaults(databases.map { com.monicapass.kmp.providers.mdbx.SavedMdbxConnection(it.path.absolutePath,it.name) })
        check(allowed())
    }
    fun start() {
        close()
        val app = checkNotNull(state()); check(app.isUnlocked)
        val generation = app.desktopSessionVersion
        fun active() = state() === app && app.isUnlocked && app.desktopSessionVersion == generation
        val source = DesktopLoginLibrary("owner","Monica KMP",::active,::active,
            { emptyList() }, { _,_ -> error("Owner channel cannot read records") },
            { _,_,_,_ -> error("Owner channel cannot modify records") }, ::active)
        DesktopCliInstallation.safe(directory)
        Files.createDirectories(directory.toPath())
        check(!Files.isSymbolicLink(descriptor.toPath()))
        Files.deleteIfExists(descriptor.toPath())
        session = DesktopLoginGrant(directory,source,false,lifetimeNanos=Long.MAX_VALUE / 4,
            maxRequests=Int.MAX_VALUE,fileName=descriptor.name).also { it.start() }
        revision++
    }
    override fun close() { if(session!=null) { session?.close(); session = null; revision++ } }
}
