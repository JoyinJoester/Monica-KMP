package com.monicapass.kmp.platform

import com.monicapass.kmp.mdbx.NativeMdbxSession
import kotlinx.coroutines.runBlocking
import java.nio.file.Path

/** Invoked by desktopGateway/verify-package.py against its own synthetic CLI-created vault. */
fun main(args: Array<String>) = runBlocking {
    require(args.size == 1)
    val binary = checkNotNull(DesktopCredentialGateway.executable())
    val preview = DesktopCredentialGateway.preview(binary, "desktop-reader")
    check("--repository-only" in preview && "desktop-reader.client.json" in preview)
    val session = NativeMdbxSession(Path.of(args.single()), "desktop-gateway-fixture")
    try {
        val revision = session.open("Synthetic-Desktop-Interop-64!")
        val folders = session.collections(expected = revision).items
        check(folders.any { it.title == "CLI-created folder" })
        val rows = folders.flatMap { session.objects(it.id, revision).items }
        check(rows.any { it.type == "api-token" })
        println("Verified desktop configuration preview and native MDBX folder/token metadata")
    } finally {
        session.lock()
    }
}
