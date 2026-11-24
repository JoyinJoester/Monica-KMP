package com.monicapass.kmp.platform

import com.sun.jna.Native
import com.sun.jna.Platform
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.win32.StdCallLibrary
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

enum class GlobalHotkeyUpdateStatus { SUCCESS, CONFLICT, UNAVAILABLE, CLOSED }
data class GlobalHotkeyUpdateResult(val status: GlobalHotkeyUpdateStatus, val shortcut: GlobalFillShortcut?)

/** Owns a Windows message thread. It never reads a vault, target content, or credentials. */
class WindowsGlobalHotkey internal constructor(
    onActivated: () -> Unit,
    private val backend: WindowsGlobalHotkeyBackend,
) : AutoCloseable {
    constructor(onActivated: () -> Unit) : this(onActivated, NativeWindowsGlobalHotkeyBackend())

    private data class Binding(val id: Int, val shortcut: GlobalFillShortcut)
    private data class Update(val shortcut: GlobalFillShortcut?, val future: CompletableFuture<GlobalHotkeyUpdateResult>)
    private val closed = AtomicBoolean(false)
    private val updates = ConcurrentLinkedQueue<Update>()
    private val ready = CompletableFuture<Boolean>()
    val termination = CompletableFuture<Unit>()
    @Volatile private var callback: (() -> Unit)? = onActivated
    @Volatile private var threadId = 0
    @Volatile private var queueAlive = false
    @Volatile private var binding: Binding? = null
    val currentShortcut: GlobalFillShortcut? get() = binding?.shortcut
    private val worker = Thread(::messageLoop, "Monica-global-fill-hotkey").apply { isDaemon = true; start() }

    /** Null disables the binding. Wait for this future off the UI thread before saving settings. */
    fun update(shortcut: GlobalFillShortcut?): CompletableFuture<GlobalHotkeyUpdateResult> {
        val future = CompletableFuture<GlobalHotkeyUpdateResult>()
        if (closed.get()) return future.apply { complete(GlobalHotkeyUpdateResult(GlobalHotkeyUpdateStatus.CLOSED, currentShortcut)) }
        val update = Update(shortcut, future)
        updates.add(update)
        if (closed.get()) {
            if (updates.remove(update)) future.complete(GlobalHotkeyUpdateResult(GlobalHotkeyUpdateStatus.CLOSED, currentShortcut))
            return future
        }
        ready.whenComplete { available, failure ->
            if (closed.get()) {
                completePending(GlobalHotkeyUpdateStatus.CLOSED)
            } else if (failure != null || available != true || !queueAlive || !runCatching { backend.wake(threadId) }.getOrDefault(false)) {
                completePending(GlobalHotkeyUpdateStatus.UNAVAILABLE)
            }
        }
        return future
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        callback = null
        ready.whenComplete { available, _ -> if (available == true && queueAlive) runCatching { backend.wake(threadId) } }
        completePending(GlobalHotkeyUpdateStatus.CLOSED)
        // Cleanup completes on the owner thread; no EDT wait or credential-bearing callback survives close.
    }

    private fun messageLoop() {
        val ownedIds = mutableSetOf<Int>()
        try {
            threadId = backend.beginQueue()
            if (threadId == 0) { ready.complete(false); return }
            queueAlive = true
            ready.complete(true)
            while (!closed.get()) {
                when (val message = backend.nextMessage()) {
                    WindowsGlobalHotkeyMessage.Wake -> {
                        while (!closed.get()) {
                            val update = updates.poll() ?: break
                            if (update.future.isCancelled) continue
                            try { applyUpdate(update, ownedIds) }
                            catch (failure: Exception) {
                                update.future.complete(GlobalHotkeyUpdateResult(GlobalHotkeyUpdateStatus.UNAVAILABLE, currentShortcut))
                                throw failure
                            }
                            catch (failure: LinkageError) {
                                update.future.complete(GlobalHotkeyUpdateResult(GlobalHotkeyUpdateStatus.UNAVAILABLE, currentShortcut))
                                throw failure
                            }
                        }
                    }
                    WindowsGlobalHotkeyMessage.Quit -> break
                    is WindowsGlobalHotkeyMessage.Activated -> {
                        val active = binding
                        if (!closed.get() && active != null && message.id == active.id &&
                            message.modifiers == active.shortcut.modifiers && message.virtualKey == active.shortcut.virtualKey) {
                            // The caller must capture/revalidate the external target and schedule UI work.
                            runCatching { callback?.invoke() }
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Native failures are reported as availability; callback exceptions never print secret-bearing messages.
            ready.complete(false)
        } catch (_: LinkageError) {
            ready.complete(false)
        } finally {
            queueAlive = false
            ownedIds.forEach { id -> runCatching { backend.unregister(id) } }
            binding = null
            ready.complete(false)
            completePending(if (closed.get()) GlobalHotkeyUpdateStatus.CLOSED else GlobalHotkeyUpdateStatus.UNAVAILABLE)
            termination.complete(Unit)
        }
    }

    private fun applyUpdate(update: Update, ownedIds: MutableSet<Int>) {
        val old = binding
        val requested = update.shortcut
        if (requested == old?.shortcut) {
            update.future.complete(GlobalHotkeyUpdateResult(GlobalHotkeyUpdateStatus.SUCCESS, currentShortcut))
            return
        }
        if (requested == null) {
            if (old == null || backend.unregister(old.id)) {
                old?.let { ownedIds.remove(it.id) }
                binding = null
                update.future.complete(GlobalHotkeyUpdateResult(GlobalHotkeyUpdateStatus.SUCCESS, null))
            } else update.future.complete(GlobalHotkeyUpdateResult(GlobalHotkeyUpdateStatus.UNAVAILABLE, currentShortcut))
            return
        }
        val newId = if (old?.id == FIRST_ID) SECOND_ID else FIRST_ID
        when (backend.register(newId, requested)) {
            WindowsHotkeyRegistration.CONFLICT -> update.future.complete(GlobalHotkeyUpdateResult(GlobalHotkeyUpdateStatus.CONFLICT, currentShortcut))
            WindowsHotkeyRegistration.FAILED -> update.future.complete(GlobalHotkeyUpdateResult(GlobalHotkeyUpdateStatus.UNAVAILABLE, currentShortcut))
            WindowsHotkeyRegistration.REGISTERED -> {
                ownedIds += newId
                if (closed.get() || update.future.isCancelled || old != null && !backend.unregister(old.id)) {
                    if (backend.unregister(newId)) ownedIds.remove(newId)
                    update.future.complete(GlobalHotkeyUpdateResult(
                        if (closed.get()) GlobalHotkeyUpdateStatus.CLOSED else GlobalHotkeyUpdateStatus.UNAVAILABLE, currentShortcut))
                } else {
                    old?.let { ownedIds.remove(it.id) }
                    binding = Binding(newId, requested)
                    update.future.complete(GlobalHotkeyUpdateResult(GlobalHotkeyUpdateStatus.SUCCESS, requested))
                }
            }
        }
    }

    private fun completePending(status: GlobalHotkeyUpdateStatus) {
        while (true) {
            val update = updates.poll() ?: return
            update.future.complete(GlobalHotkeyUpdateResult(status, currentShortcut))
        }
    }

    private companion object { const val FIRST_ID = 0x4D43; const val SECOND_ID = 0x4D44 }
}

internal enum class WindowsHotkeyRegistration { REGISTERED, CONFLICT, FAILED }
internal sealed interface WindowsGlobalHotkeyMessage {
    data object Wake : WindowsGlobalHotkeyMessage
    data object Quit : WindowsGlobalHotkeyMessage
    data class Activated(val id: Int, val modifiers: Int, val virtualKey: Int) : WindowsGlobalHotkeyMessage
}
internal interface WindowsGlobalHotkeyBackend {
    fun beginQueue(): Int
    fun nextMessage(): WindowsGlobalHotkeyMessage
    fun wake(threadId: Int): Boolean
    fun register(id: Int, shortcut: GlobalFillShortcut): WindowsHotkeyRegistration
    fun unregister(id: Int): Boolean
}

private interface User32GlobalHotkeys : StdCallLibrary {
    fun RegisterHotKey(window: WinDef.HWND?, id: Int, modifiers: Int, virtualKey: Int): Boolean
    fun UnregisterHotKey(window: WinDef.HWND?, id: Int): Boolean
    fun GetMessageW(message: WinUser.MSG, window: WinDef.HWND?, min: Int, max: Int): Int
    fun PeekMessageW(message: WinUser.MSG, window: WinDef.HWND?, min: Int, max: Int, remove: Int): Boolean
    fun PostThreadMessageW(threadId: Int, message: Int, wParam: WinDef.WPARAM, lParam: WinDef.LPARAM): Boolean
}

private class NativeWindowsGlobalHotkeyBackend : WindowsGlobalHotkeyBackend {
    private val user32 by lazy { Native.load("user32", User32GlobalHotkeys::class.java) }
    override fun beginQueue(): Int {
        if (!Platform.isWindows()) return 0
        user32.PeekMessageW(WinUser.MSG(), null, 0, 0, 0)
        return Kernel32.INSTANCE.GetCurrentThreadId()
    }
    override fun nextMessage(): WindowsGlobalHotkeyMessage {
        val message = WinUser.MSG()
        while (true) {
            val result = user32.GetMessageW(message, null, 0, 0)
            if (result == 0) return WindowsGlobalHotkeyMessage.Quit
            check(result != -1) { "Global hotkey message queue unavailable" }
            if (message.message == WAKE_MESSAGE) return WindowsGlobalHotkeyMessage.Wake
            if (message.message == WM_HOTKEY) {
                val details = message.lParam.toLong()
                return WindowsGlobalHotkeyMessage.Activated(message.wParam.toInt(),
                    (details and GlobalFillShortcut.MODIFIER_MASK.toLong()).toInt(), ((details ushr 16) and 0xFFFF).toInt())
            }
        }
    }
    override fun wake(threadId: Int): Boolean = runCatching {
        threadId != 0 && user32.PostThreadMessageW(threadId, WAKE_MESSAGE, WinDef.WPARAM(0), WinDef.LPARAM(0))
    }.getOrDefault(false)
    override fun register(id: Int, shortcut: GlobalFillShortcut): WindowsHotkeyRegistration {
        val result = user32.RegisterHotKey(null, id, shortcut.modifiers or MOD_NOREPEAT, shortcut.virtualKey)
        return if (result) WindowsHotkeyRegistration.REGISTERED
        else if (Native.getLastError() == ERROR_HOTKEY_ALREADY_REGISTERED) WindowsHotkeyRegistration.CONFLICT
        else WindowsHotkeyRegistration.FAILED
    }
    override fun unregister(id: Int): Boolean = user32.UnregisterHotKey(null, id)
    private companion object {
        const val WM_HOTKEY = 0x0312
        const val WAKE_MESSAGE = 0x8000 + 0x4D
        const val MOD_NOREPEAT = 0x4000
        const val ERROR_HOTKEY_ALREADY_REGISTERED = 1409
    }
}
