package com.monicapass.kmp.platform

import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinError
import com.sun.jna.platform.win32.WinNT
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val READY = 1
private const val COMMIT = 2

private fun trayEventName(directory: File) =
    "Local\\MonicaLockedTray-" + desktopSecretAccount(directory, "locked-tray-v1")

/** A local event can only dismiss the tray or select the cancellation-only browser response. */
internal fun lockedTrayActive(directory: File, retire: Boolean = false): Boolean {
    if (desktopOperatingSystem() != DesktopOperatingSystem.WINDOWS) return false
    val kernel = Kernel32.INSTANCE
    val access = if (retire) WinNT.EVENT_MODIFY_STATE else WinNT.SYNCHRONIZE
    val event = kernel.OpenEvent(access, false, trayEventName(directory)) ?: return false
    return try {
        if (retire) kernel.SetEvent(event) else kernel.WaitForSingleObject(event, 0) == WinError.WAIT_TIMEOUT
    } finally {
        kernel.CloseHandle(event)
    }
}

/** The incoming desktop takes the same OS file lock before it can open storage. */
internal fun acquireDesktopWorkspace(directory: File, startup: Boolean): DesktopWorkspaceInstance? {
    if (startup && lockedTrayActive(directory)) return null
    val retiring = !startup && lockedTrayActive(directory, retire = true)
    val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(2500)
    do {
        DesktopWorkspaceInstance.acquire(directory)?.let { return it }
        if (!retiring) return null
        Thread.sleep(40)
    } while (System.nanoTime() < deadline)
    return null
}

/** Wire format shared with windowsTray/LockedTray.cs. No session or vault data crosses the pipe. */
internal data class LockedTraySettings(
    val labels: DesktopFillTrayLabels,
    val fill: GlobalFillShortcut?,
    val search: GlobalFillShortcut?,
) {
    fun write(output: DataOutputStream, directory: File) {
        fun text(value: String) {
            val bytes = value.encodeToByteArray()
            output.writeInt(bytes.size)
            output.write(bytes)
        }
        output.writeByte(1)
        text(directory.canonicalPath)
        text(trayEventName(directory))
        with(labels) {
            listOf(tooltip, showFill, openMonica, search, lock, exit).forEach(::text)
        }
        for (key in listOf(fill, search)) {
            output.writeByte(key?.modifiers ?: 0)
            output.writeByte(key?.virtualKey ?: 0)
        }
        output.flush()
    }
}

internal fun packagedWindowsTray(): File? {
    if (desktopOperatingSystem() != DesktopOperatingSystem.WINDOWS) return null
    val packaged = System.getProperty("jpackage.app-path") ?: return null
    val executable = ProcessHandle.current().info().command().orElse(null)?.let(::File) ?: return null
    if (!executable.isAbsolute || executable != File(packaged) || !executable.isFile) return null
    return File(executable.parentFile, "app/resources/tray/MonicaLockedTray.exe").takeIf { it.isFile }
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
                ProcessBuilder(launcher.path)
                    .directory(launcher.parentFile)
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
