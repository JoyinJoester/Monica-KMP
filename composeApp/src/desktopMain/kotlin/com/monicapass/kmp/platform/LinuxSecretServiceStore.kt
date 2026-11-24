package com.monicapass.kmp.platform

import java.io.File
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class SecretToolResult(val exitCode: Int, val output: ByteArray)
internal fun interface SecretToolRunner { fun run(arguments: List<String>, input: ByteArray?): SecretToolResult }

/** The provider receives secret bytes on stdin; neither argv nor a plaintext fallback file contains them. */
private object SystemSecretToolRunner : SecretToolRunner {
    override fun run(arguments: List<String>, input: ByteArray?): SecretToolResult {
        val executable = listOf("/usr/bin/secret-tool", "/bin/secret-tool").firstOrNull { File(it).canExecute() }
            ?: error("Install libsecret's secret-tool to use system secret storage")
        val process = ProcessBuilder(listOf(executable) + arguments).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val io = Executors.newFixedThreadPool(2) { task -> Thread(task, "monica-secret-service").apply { isDaemon = true } }
        val output = io.submit<ByteArray> {
            process.inputStream.use { stream ->
                stream.readNBytes(MAX_OUTPUT + 1).also { if (it.size > MAX_OUTPUT) { it.fill(0); error("Invalid system secret size") } }
            }
        }
        val writer = io.submit { process.outputStream.use { if (input != null) it.write(input) } }
        try {
            check(process.waitFor(20, TimeUnit.SECONDS)) { "System secret storage timed out" }
            writer.get(2, TimeUnit.SECONDS)
            return SecretToolResult(process.exitValue(), output.get(2, TimeUnit.SECONDS))
        } finally {
            if (process.isAlive) { process.destroyForcibly(); process.waitFor(2, TimeUnit.SECONDS) }
            writer.cancel(true); output.cancel(true); io.shutdownNow()
        }
    }
    private const val MAX_OUTPUT = 1_400_000
}

internal class LinuxSecretServiceStore(
    private val directory: File,
    private val runner: SecretToolRunner = SystemSecretToolRunner,
) : SecureSecretStore {
    private fun attributes(alias: String) = listOf("application", "com.monicapass.kmp", "account", desktopSecretAccount(directory, alias))
    override suspend fun put(alias: String, secret: ByteArray) {
        require(secret.size <= 1_048_576) { "Secret is too large" }
        val input = Base64.getEncoder().encode(secret)
        try {
            withContext(Dispatchers.IO) {
                val result = runner.run(listOf("store", "--label=Monica KMP") + attributes(alias), input)
                result.output.fill(0)
                check(result.exitCode == 0) { "System secret storage is unavailable or locked" }
            }
        } finally { input.fill(0) }
    }
    override suspend fun get(alias: String): ByteArray? = withContext(Dispatchers.IO) {
        val result = runner.run(listOf("lookup") + attributes(alias), null)
        try {
            if (result.exitCode != 0) return@withContext null
            require(result.output.size <= 1_400_000)
            Base64.getDecoder().decode(result.output.toString(Charsets.US_ASCII).trim()).also {
                if (it.size > 1_048_576) { it.fill(0); error("Secret is too large") }
            }
        } finally { result.output.fill(0) }
    }
    override suspend fun contains(alias: String): Boolean = withSecret(alias) { it != null }
    override suspend fun delete(alias: String) = withContext(Dispatchers.IO) {
        val result = runner.run(listOf("clear") + attributes(alias), null)
        result.output.fill(0)
        check(result.exitCode == 0) { "System secret storage is unavailable" }
    }
}
