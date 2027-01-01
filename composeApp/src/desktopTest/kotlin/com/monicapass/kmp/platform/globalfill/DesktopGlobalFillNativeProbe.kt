package com.monicapass.kmp.platform.globalfill

import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.ptr.IntByReference
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*

/** Explicit synthetic native diagnostic only. No supplied credential values are accepted or logged. */
object DesktopGlobalFillNativeProbe {
    @JvmStatic fun main(args: Array<String>) = runBlocking {
        try { execute(args) } catch (_: Exception) { emit("probe", "PROBE_FAILED") }
    }
    private suspend fun execute(args: Array<String>) {
        require(args.size >= 2 && args[0] in setOf("capture", "fillLogin", "fillFocused", "autoType"))
        val directory = Path.of(args[1]).toAbsolutePath().normalize()
        require(directory.fileName.toString() == "native-globalfill-fixture" && Files.isDirectory(directory, NOFOLLOW_LINKS))
        val options = args.drop(2)
        require(options.all { it in setOf("--keyboard", "--revoked", "--cancel-before-fill", "--password") ||
            it.matches(Regex("--(capture-delay|fill-delay)=[0-9]{1,4}")) })
        fun optionMillis(name: String): Long = options.firstOrNull { it.startsWith("--$name=") }
            ?.substringAfter('=')?.toLong()?.also { require(it in 0..5000) } ?: 0L
        delay(optionMillis("capture-delay"))
        val events = directory.resolve("native-target-events.jsonl")
        require(Files.isRegularFile(events, NOFOLLOW_LINKS) && Files.size(events) <= 64 * 1024)
        val ready = Files.readAllLines(events).asReversed().asSequence().mapNotNull {
            runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull()
        }.firstOrNull { it["event"]?.jsonPrimitive?.content == "ready" }
            ?: error("Synthetic target is not ready")
        val expectedPid = checkNotNull(ready["pid"]?.jsonPrimitive?.longOrNull)
        val expectedHwnd = checkNotNull(ready["hwnd"]?.jsonPrimitive?.content?.toLongOrNull())
        val expectedStarted = checkNotNull(ready["startedTicks"]?.jsonPrimitive?.content)
        val currentHwnd = User32.INSTANCE.GetForegroundWindow()
        val currentPid = IntByReference()
        if (currentHwnd == null || User32.INSTANCE.GetWindowThreadProcessId(currentHwnd, currentPid) == 0 ||
            currentPid.value.toLong() != expectedPid || Pointer.nativeValue(currentHwnd.pointer) != expectedHwnd) {
            emit("capture", "SYNTHETIC_TARGET_NOT_FOCUSED"); return
        }
        val backend = DiagnosticsBackend(PowerShellWindowsAccessibilityBackend())
        WindowsAccessibilityFill(backend).use { engine ->
            val target = engine.capture()
            if (target == null) { emit("capture", backend.lastCode.uppercase()); return@use }
            if (target.processId != expectedPid || target.windowHandle != expectedHwnd ||
                target.descriptor["startedTicks"]?.jsonPrimitive?.content != expectedStarted) {
                emit("capture", "SYNTHETIC_TARGET_IDENTITY_CHANGED"); return@use
            }
            emit("capture", "CAPTURED", target = target)
            if (args[0] == "capture") return@use
            delay(optionMillis("fill-delay"))
            if ("--cancel-before-fill" in options) engine.cancel()
            val username = "synthetic-global-user@example.invalid".toCharArray()
            val password = "Synthetic-Global-Password!".toCharArray()
            try {
                val authorized = { "--revoked" !in options }
                val result = if (args[0] == "autoType") {
                    require(target.windowTitle == "Monica Auto-Type Fixture")
                    val plan = checkNotNull(KeePassAutoTypePlan.parse("{USERNAME}{TAB}{DELAY 100}{PASSWORD}{ENTER}"))
                    engine.autoType(target, plan, username, password, authorized)
                } else if (args[0] == "fillLogin") engine.fillLogin(target, username, password, authorized)
                else engine.fillFocused(target, if (target.isPasswordField || "--password" in options) password else username,
                    authorized, "--keyboard" in options)
                emit("fill", result.status.name, result)
            } finally { username.fill('\u0000'); password.fill('\u0000') }
        }
    }

    private fun emit(phase: String, status: String, result: FillResult? = null, target: WindowsFillTarget? = null) {
        println(buildJsonObject {
            put("phase", phase); put("status", status)
            put("fieldsWritten", result?.fieldsWritten ?: 0); put("charactersWritten", result?.charactersWritten ?: 0)
            put("usedKeyboard", result?.usedKeyboard ?: false)
            put("syntheticTargetOnly", true); put("secretLogged", false); put("actualAppPickerVerified", false)
            target?.let {
                put("canValue", it.supportsFocusedValueFill); put("canKeyboard", it.supportsKeyboardFill); put("canLogin", it.supportsLoginFill)
                put("passwordField", it.isPasswordField)
            }
        })
    }
    private class DiagnosticsBackend(private val delegate: WindowsAccessibilityBackend) : WindowsAccessibilityBackend {
        var lastCode = "failed"
        override suspend fun execute(request: JsonObject, secrets: (() -> ByteArray?)?, isCurrent: () -> Boolean): JsonObject =
            delegate.execute(request, secrets, isCurrent).also { lastCode = it.code() }
        override fun cancel() = delegate.cancel()
        override fun close() = delegate.close()
    }
}
