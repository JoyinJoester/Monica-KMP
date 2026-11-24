package com.monicapass.kmp.platform

import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.awt.im.InputContext
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE
import kotlinx.serialization.json.*

/** No windows are shown and no vault is opened. Environment facts are not typing/DPI acceptance. */
object DesktopWorkspaceNativeProbe {
    @JvmStatic fun main(args: Array<String>) {
        require(args.size in 2..3)
        val mode = args[0]
        val directory = Path.of(args[1]).toAbsolutePath().normalize()
        require(Files.isDirectory(directory) && directory.fileName.toString() == "native-workspace-fixture")
        val log = directory.resolve("instance-events.txt")
        fun record(value: String) {
            Files.writeString(log, "${ProcessHandle.current().pid()} $value\n", CREATE, APPEND)
            println(value)
        }
        when (mode) {
            "hold" -> {
                val millis = args.getOrNull(2)?.toLong() ?: 30_000L
                require(millis in 100..120_000)
                val instance = checkNotNull(DesktopWorkspaceInstance.acquire(directory.toFile())) { "Synthetic workspace already busy" }
                try { record("ACQUIRED"); Thread.sleep(millis) }
                finally { instance.close(); record("RELEASED") }
            }
            "attempt" -> {
                val instance = DesktopWorkspaceInstance.acquire(directory.toFile())
                if (instance == null) record("BUSY") else {
                    instance.close()
                    record("ACQUIRED_AND_RELEASED")
                }
            }
            "environment" -> {
                val environment = environmentFacts()
                Files.writeString(directory.resolve("environment.json"), environment.toString())
                println(environment)
            }
            else -> error("Unsupported synthetic probe mode")
        }
    }

    private fun environmentFacts(): JsonObject = buildJsonObject {
        put("headless", GraphicsEnvironment.isHeadless())
        put("nativeTypingVerified", false)
        put("nativeDpiInteractionVerified", false)
        put("scope", "Read-only environment inventory; no window, typing, user vault, or system setting changes")
        if (!GraphicsEnvironment.isHeadless()) {
            val toolkit = Toolkit.getDefaultToolkit()
            putJsonArray("monitors") {
                GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.forEachIndexed { index, monitor ->
                    val config = monitor.defaultConfiguration
                    val bounds = config.bounds
                    val insets = toolkit.getScreenInsets(config)
                    add(buildJsonObject {
                        put("index", index)
                        put("x", bounds.x); put("y", bounds.y)
                        put("width", bounds.width); put("height", bounds.height)
                        put("scaleX", config.defaultTransform.scaleX)
                        put("scaleY", config.defaultTransform.scaleY)
                        put("workWidth", bounds.width - insets.left - insets.right)
                        put("workHeight", bounds.height - insets.top - insets.bottom)
                    })
                }
            }
            val context = InputContext.getInstance()
            try {
                put("inputContextLanguage", context.locale?.toLanguageTag().orEmpty())
                put("compositionAvailable", runCatching { context.isCompositionEnabled }.getOrNull()?.let(::JsonPrimitive) ?: JsonNull)
            } finally { context.dispose() }
        }
    }
}
