package com.monicapass.kmp.platform

import com.monicapass.kmp.mdbx.NativeMdbxSession
import kotlinx.coroutines.runBlocking
import java.nio.file.Path

/** Invoked by desktopGateway/verify-package.py against its own synthetic desktop proxy vault. */
fun main(args: Array<String>) = runBlocking {
    require(args.size == 1)
    val binary = checkNotNull(DesktopCredentialGateway.executable())
    check(binary.nameWithoutExtension == "monica-desktop-access")
    val session = NativeMdbxSession(Path.of(args.single()), "desktop-gateway-fixture")
    try {
        val revision = session.open("Synthetic-Desktop-Interop-64!")
        val folders = session.collections(expected = revision).items
        check(folders.isNotEmpty())
        val rows = folders.flatMap { session.objects(it.id, revision).items }
        check(rows.any { it.type == "api-token" })
        println("Verified packaged desktop access service and native MDBX token metadata")
    } finally {
        session.lock()
    }
}
