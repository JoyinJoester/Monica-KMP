package com.monicapass.kmp.platform.globalfill

import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

enum class WindowsFillStatus { FILLED, PARTIAL, UNSUPPORTED, STALE_TARGET, SESSION_REVOKED, CANCELLED, TIMEOUT, FAILED }

data class FillResult(
    val status: WindowsFillStatus,
    val fieldsWritten: Int = 0,
    val usedKeyboard: Boolean = false,
    val charactersWritten: Int = 0,
) {
    val succeeded: Boolean get() = status == WindowsFillStatus.FILLED
}

/** An opaque, process-memory snapshot. Runtime ids identify controls, never their existing contents. */
class WindowsFillTarget internal constructor(
    val windowHandle: Long,
    val processId: Long,
    val processName: String,
    val isPasswordField: Boolean,
    val supportsFocusedValueFill: Boolean,
    val supportsKeyboardFill: Boolean,
    val supportsLoginFill: Boolean,
    internal val descriptor: JsonObject,
    internal val generation: Long,
    internal val capturedAtNanos: Long,
)

internal interface WindowsAccessibilityBackend : AutoCloseable {
    suspend fun execute(request: JsonObject, secrets: (() -> ByteArray?)? = null, isCurrent: () -> Boolean): JsonObject
    fun cancel()
}

/** Normal fills never submit. Only a reviewed KeePass sequence can request Enter. */
class WindowsAccessibilityFill internal constructor(
    private val backend: WindowsAccessibilityBackend,
    private val nanoTime: () -> Long = System::nanoTime,
    private val ownPid: Long = ProcessHandle.current().pid(),
) : AutoCloseable {
    constructor() : this(PowerShellWindowsAccessibilityBackend())
    private val mutex = Mutex()
    private val generation = AtomicLong(0)
    @Volatile private var closed = false
    @Volatile private var recentTarget: WindowsFillTarget? = null

    suspend fun capture(isCurrent: () -> Boolean = { true }): WindowsFillTarget? {
        if (closed || !runCatching(isCurrent).getOrDefault(false)) return null
        return mutex.withLock {
        if (closed || !runCatching(isCurrent).getOrDefault(false)) return@withLock null
        val expected = generation.get()
        val result = backend.execute(buildJsonObject { put("mode", "capture"); put("ownPid", ownPid) },
            isCurrent = { !closed && generation.get() == expected && runCatching(isCurrent).getOrDefault(false) })
        if (closed || expected != generation.get() || !runCatching(isCurrent).getOrDefault(false)) return@withLock null
        if (result.code() == "blocked") return@withLock recentTarget?.takeIf(::valid)
        if (result.code() != "captured") { recentTarget = null; return@withLock null }
        val descriptor = result["target"] as? JsonObject ?: return@withLock null
        val hwnd = descriptor["hwnd"]?.jsonPrimitive?.content?.toLongOrNull() ?: return@withLock null
        val pid = descriptor["pid"]?.jsonPrimitive?.longOrNull ?: return@withLock null
        if (hwnd == 0L || pid <= 0 || pid == ownPid) return@withLock null
        WindowsFillTarget(hwnd, pid, descriptor["processName"]?.jsonPrimitive?.content.orEmpty(),
            descriptor.flag("isPassword"), descriptor.flag("canValue"), descriptor.flag("canKeyboard"),
            descriptor.flag("canLogin"), descriptor, expected, nanoTime()).also { recentTarget = it }
        }
    }

    suspend fun fillFocused(target: WindowsFillTarget, text: CharArray, sessionIsCurrent: () -> Boolean,
        allowKeyboard: Boolean = false): FillResult = mutex.withLock {
        if (!sessionIsCurrent()) return@withLock FillResult(WindowsFillStatus.SESSION_REVOKED)
        if (!valid(target)) return@withLock FillResult(WindowsFillStatus.STALE_TARGET)
        if (text.size > MAX_FIELD_CHARS || text.any { it == '\u0000' } ||
            (!target.supportsFocusedValueFill && text.any(Char::isISOControl)) ||
            (!target.supportsFocusedValueFill && (!allowKeyboard || !target.supportsKeyboardFill))) {
            return@withLock FillResult(WindowsFillStatus.UNSUPPORTED)
        }
        val owned = text.copyOf()
        try {
            val current = { valid(target) && sessionIsCurrent() }
            val response = backend.execute(request("focused", target, allowKeyboard), secrets = {
                if (!current()) null else buildJsonObject { put("text", String(owned)) }.toString().encodeToByteArray()
            }, isCurrent = current)
            result(response)
        } finally { owned.fill('\u0000') }
    }

    suspend fun fillLogin(target: WindowsFillTarget, username: CharArray, password: CharArray,
        sessionIsCurrent: () -> Boolean): FillResult = mutex.withLock {
        if (!sessionIsCurrent()) return@withLock FillResult(WindowsFillStatus.SESSION_REVOKED)
        if (!valid(target)) return@withLock FillResult(WindowsFillStatus.STALE_TARGET)
        if (!target.supportsLoginFill || username.size > MAX_FIELD_CHARS || password.size > MAX_FIELD_CHARS ||
            username.any { it == '\u0000' } || password.any { it == '\u0000' }) return@withLock FillResult(WindowsFillStatus.UNSUPPORTED)
        val ownedUser = username.copyOf()
        val ownedPassword = password.copyOf()
        try {
            val current = { valid(target) && sessionIsCurrent() }
            val response = backend.execute(request("login", target, false), secrets = {
                if (!current()) null else buildJsonObject { put("username", String(ownedUser)); put("password", String(ownedPassword)) }
                    .toString().encodeToByteArray()
            }, isCurrent = current)
            result(response)
        } finally { ownedUser.fill('\u0000'); ownedPassword.fill('\u0000') }
    }

    internal suspend fun autoType(target: WindowsFillTarget, plan: KeePassAutoTypePlan,
        username: CharArray?, password: CharArray?, authorized: () -> Boolean): FillResult = mutex.withLock {
        if (!authorized()) return@withLock FillResult(WindowsFillStatus.SESSION_REVOKED)
        if (!valid(target)) return@withLock FillResult(WindowsFillStatus.STALE_TARGET)
        if (target.windowTitle.isBlank() || !plan.supports(target) || plan.needsPassword != (password != null) ||
            plan.needsUsername != (username != null) || listOfNotNull(username, password).any { value ->
                value.size !in 1..MAX_FIELD_CHARS || value.any(Char::isISOControl)
            }) return@withLock FillResult(WindowsFillStatus.UNSUPPORTED)
        val current = { valid(target) && authorized() }
        val metadata = JsonObject(request("autoType", target, false) + ("steps" to JsonArray(plan.steps.map { JsonPrimitive(it) })))
        result(backend.execute(metadata, secrets = {
            if (!current()) null else buildJsonObject {
                username?.let { put("username", String(it)) }
                password?.let { put("password", String(it)) }
            }.toString().encodeToByteArray()
        }, isCurrent = current))
    }

    private fun request(mode: String, target: WindowsFillTarget, keyboard: Boolean) = buildJsonObject {
        put("mode", mode); put("ownPid", ownPid); put("target", target.descriptor); put("allowKeyboard", keyboard)
    }
    private fun valid(target: WindowsFillTarget): Boolean = !closed && recentTarget === target &&
        target.generation == generation.get() && nanoTime() - target.capturedAtNanos in 0..MAX_TARGET_AGE_NANOS
    fun cancel() { generation.incrementAndGet(); recentTarget = null; backend.cancel() }
    override fun close() { closed = true; cancel(); backend.close() }

    private fun result(value: JsonObject): FillResult {
        val status = when (value.code()) {
            "filled" -> WindowsFillStatus.FILLED
            "partial" -> WindowsFillStatus.PARTIAL
            "unsupported", "permission" -> WindowsFillStatus.UNSUPPORTED
            "stale" -> WindowsFillStatus.STALE_TARGET
            "revoked" -> WindowsFillStatus.SESSION_REVOKED
            "cancelled" -> WindowsFillStatus.CANCELLED
            "timeout" -> WindowsFillStatus.TIMEOUT
            else -> WindowsFillStatus.FAILED
        }
        return FillResult(status, value["fieldsWritten"]?.jsonPrimitive?.intOrNull?.coerceIn(0, 2) ?: 0,
            value.flag("usedKeyboard"), value["charactersWritten"]?.jsonPrimitive?.intOrNull?.coerceIn(0, MAX_FIELD_CHARS) ?: 0)
    }
    private companion object {
        const val MAX_FIELD_CHARS = 4096
        const val MAX_TARGET_AGE_NANOS = 60_000_000_000L
    }
}

internal fun JsonObject.code(): String = this["status"]?.jsonPrimitive?.content.orEmpty()
internal fun JsonObject.flag(name: String): Boolean = this[name]?.jsonPrimitive?.booleanOrNull == true
