package com.monicapass.kmp.platform

import com.monicapass.kmp.browser.BrowserNativeChannel
import com.monicapass.kmp.browser.KmpBrowserExtensionIdentity
import com.monicapass.kmp.browser.lockedBrowserReply
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal const val LOCKED_TRAY_ARGUMENT = "--locked-tray"
private const val READY = 1
private const val COMMIT = 2

/** Exchange only the workspace identity, display strings and active shortcuts through an anonymous pipe. */
internal data class LockedTraySettings(
    val labels: DesktopFillTrayLabels,
    val fill: GlobalFillShortcut?,
    val search: GlobalFillShortcut?,
) {
    fun write(output: DataOutputStream, directory: File) {
        output.writeUTF(directory.canonicalPath)
        with(labels) {
            listOf(tooltip, showFill, openMonica, lock, exit, search).forEach(output::writeUTF)
        }
        output.writeUTF(fill?.canonicalLabel.orEmpty())
        output.writeUTF(search?.canonicalLabel.orEmpty())
        output.flush()
    }

    companion object {
        fun read(input: DataInputStream, directory: File): LockedTraySettings {
            require(input.readUTF() == directory.canonicalPath)
            fun label() = input.readUTF().also { require(it.length <= 512) }
            fun shortcut() = input.readUTF().takeIf { it.isNotEmpty() }?.let { requireNotNull(GlobalFillShortcut.parse(it)) }
            val labels = DesktopFillTrayLabels(label(), label(), label(), label(), label(), label())
            return LockedTraySettings(labels, fill = shortcut(), search = shortcut())
        }
    }
}

internal fun packagedWindowsLauncher(): File? {
    if (desktopOperatingSystem() != DesktopOperatingSystem.WINDOWS) return null
    val packaged = System.getProperty("jpackage.app-path") ?: return null
    val executable = ProcessHandle.current().info().command().orElse(null) ?: return null
    return File(executable).takeIf { it.isAbsolute && it == File(packaged) && it.isFile }
}

/** Until COMMIT, cancellation or a failed launch leaves the current window and tray in charge. */
internal suspend fun handOffLockedTray(
    launcher: File,
    directory: File,
    settings: LockedTraySettings,
    gate: DesktopShowGate,
    stillIdle: () -> Boolean,
    exit: () -> Unit,
) {
    val revision = gate.revision
    val ui = currentCoroutineContext().minusKey(Job)
    withContext(Dispatchers.IO) {
        try {
            val child = try {
                ProcessBuilder(launcher.path, LOCKED_TRAY_ARGUMENT)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start()
            } catch (_: SecurityException) {
                return@withContext
            }
            child.inputStream.use { reply ->
                DataOutputStream(child.outputStream).use { output ->
                    settings.write(output, directory)
                    val ready = withTimeoutOrNull(10_000) {
                        while (child.isAlive && reply.available() == 0) delay(40)
                        child.isAlive && reply.read() == READY
                    }
                    if (ready != true) return@withContext
                    withContext(ui) {
                        if (child.isAlive && stillIdle()) {
                            val committed = gate.retire(revision) {
                                output.write(COMMIT)
                                output.flush()
                            }
                            if (committed) exit()
                        }
                    }
                }
            }
        } catch (_: IOException) {
            // The child exits on EOF, including when the user restored during startup.
        }
    }
}

/** Return the still-owned workspace on wake. Exit, EOF and failed preparation never open the UI. */
internal fun waitInLockedTray(directory: File): DesktopWorkspaceInstance? {
    if (packagedWindowsLauncher() == null) return null
    val input = DataInputStream(System.`in`)
    val settings = CompletableFuture.supplyAsync { LockedTraySettings.read(input, directory) }.get(12, TimeUnit.SECONDS)
    val open = CompletableFuture<Boolean>()
    val wake = { open.complete(true); Unit }
    DesktopFillTray(settings.labels, onShowFill = wake, onOpenMonica = wake, onSearch = wake,
        onLock = {}, onExit = { open.complete(false) }).use { tray ->
        if (!tray.start()) return null
        System.out.write(READY)
        System.out.flush()
        if (CompletableFuture.supplyAsync { input.read() }.get(12, TimeUnit.SECONDS) != COMMIT) return null
        val instance = awaitWorkspace(directory) ?: return null
        try {
            if (waitForActivation(directory, settings, open)) return instance
        } catch (failure: Exception) {
            instance.close()
            throw failure
        }
        instance.close()
        return null
    }
}

private fun awaitWorkspace(directory: File): DesktopWorkspaceInstance? {
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
    do {
        DesktopWorkspaceInstance.acquire(directory)?.let { return it }
        Thread.sleep(40)
    } while (System.nanoTime() < deadline)
    DesktopWorkspaceInstance.requestShow(directory)
    return null
}

private fun waitForActivation(directory: File, settings: LockedTraySettings, open: CompletableFuture<Boolean>): Boolean {
    val listener = runCatching { DesktopWorkspaceInstance.listenForShow(directory) { open.complete(true) } }.getOrNull()
    val keys = listOfNotNull(settings.fill, settings.search).map { binding ->
        WindowsGlobalHotkey { open.complete(true) }.also { it.update(binding) }
    }
    val browser = runCatching {
        BrowserNativeChannel(KmpBrowserExtensionIdentity.allowedOrigins, onMessage = { peer, message ->
            lockedBrowserReply(message)?.let { peer.send(it) }
        }, onDisconnected = {}).also { runBlocking { it.start() } }
    }.getOrNull()
    try {
        System.gc()
        return open.get()
    } finally {
        listener?.close()
        keys.forEach { it.close() }
        browser?.close()
        keys.forEach { key -> runCatching { key.termination.get(2, TimeUnit.SECONDS) }.getOrDefault(Unit) }
    }
}
