package com.monicapass.kmp.platform

import com.sun.jna.Platform
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.serialization.json.*

/** Production RegisterHotKey/WM thread fixture; no default hotkey, window, target, or input injection. */
object WindowsGlobalHotkeyNativeProbe {
    @JvmStatic fun main(args: Array<String>) {
        require(args.size == 1)
        val directoryArgument = Path.of(args[0])
        require(directoryArgument.isAbsolute)
        val directory = directoryArgument.normalize()
        require(Files.isDirectory(directory) && directory.fileName.toString() == "native-hotkey-fixture")
        val controllers = mutableListOf<WindowsGlobalHotkey>()
        val callbacks = AtomicInteger()
        val results = mutableListOf<JsonObject>()
        var passed = false
        var errorKind: String? = null
        var cleanupCompleted = true
        fun create(): WindowsGlobalHotkey = WindowsGlobalHotkey { callbacks.incrementAndGet(); Unit }.also(controllers::add)
        fun checkUpdate(name: String, owner: WindowsGlobalHotkey, shortcut: GlobalFillShortcut?, status: GlobalHotkeyUpdateStatus) {
            val result = owner.update(shortcut).boundedAwait()
            results += buildJsonObject {
                put("check", name)
                put("requested", shortcut?.canonicalLabel.orEmpty())
                put("status", result.status.name)
                put("current", owner.currentShortcut?.canonicalLabel.orEmpty())
                put("expectedStatus", status.name)
            }
            check(result.status == status) { "Synthetic native hotkey registration assertion failed" }
        }
        try {
            check(Platform.isWindows()) { "Windows native probe unavailable" }
            val firstKey = checkNotNull(GlobalFillShortcut.parse("Ctrl+Alt+Shift+F23"))
            val secondKey = checkNotNull(GlobalFillShortcut.parse("Ctrl+Alt+Shift+F24"))
            val first = create()
            checkUpdate("first registration", first, firstKey, GlobalHotkeyUpdateStatus.SUCCESS)
            val second = create()
            checkUpdate("independent registration", second, secondKey, GlobalHotkeyUpdateStatus.SUCCESS)
            checkUpdate("replacement conflict preserves first key", first, secondKey, GlobalHotkeyUpdateStatus.CONFLICT)
            check(first.currentShortcut == firstKey)
            val third = create()
            checkUpdate("same key conflicts across message threads", third, firstKey, GlobalHotkeyUpdateStatus.CONFLICT)
            first.close()
            first.termination.boundedAwait()
            checkUpdate("closed owner releases native registration", third, firstKey, GlobalHotkeyUpdateStatus.SUCCESS)
            second.close()
            second.termination.boundedAwait()
            checkUpdate("released candidate replaces old binding", third, secondKey, GlobalHotkeyUpdateStatus.SUCCESS)
            val fourth = create()
            checkUpdate("replacement releases prior native key", fourth, firstKey, GlobalHotkeyUpdateStatus.SUCCESS)
            checkUpdate("disable unregisters current key", third, null, GlobalHotkeyUpdateStatus.SUCCESS)
            checkUpdate("disabled key can be reclaimed", fourth, secondKey, GlobalHotkeyUpdateStatus.SUCCESS)
            check(callbacks.get() == 0)
            passed = true
        } catch (failure: Exception) {
            errorKind = failure.javaClass.simpleName
        } finally {
            controllers.forEach { it.close() }
            controllers.forEach { owner ->
                if (runCatching { owner.termination.boundedAwait() }.isFailure) cleanupCompleted = false
            }
        }
        val report = buildJsonObject {
            put("passed", passed && cleanupCompleted)
            put("cleanupCompleted", cleanupCompleted)
            put("controllerCount", controllers.size)
            put("callbacks", callbacks.get())
            put("nativeRegistrationVerified", passed)
            put("nativePhysicalShortcutVerified", false)
            put("inputInjected", false)
            put("defaultShortcutRegistered", false)
            put("scope", "Production native registration/conflict/replacement/disable/cleanup only; synthetic F23/F24 bindings")
            errorKind?.let { put("errorKind", it) }
            putJsonArray("checks") { results.forEach(::add) }
        }
        Files.writeString(directory.resolve("native-hotkey-result.json"), report.toString())
        println(report)
        if (!passed || !cleanupCompleted) kotlin.system.exitProcess(1)
    }

    private fun <T> CompletableFuture<T>.boundedAwait(): T = get(4, TimeUnit.SECONDS)
}
