package com.monicapass.kmp.providers.mdbx

import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.passkey.PortablePasskeyCrypto
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.vault.*
import java.nio.file.Files
import javax.swing.JPanel
import kotlinx.coroutines.*
import org.junit.Test
import kotlin.test.*

class MdbxPasskeyTransferTest {
    private suspend fun settle(state: MdbxWorkspaceState) { withTimeout(20_000) { while (state.busy) delay(5) } }
    private fun key(algorithm: Int = -7): VaultPasskey {
        val material = PortablePasskeyCrypto.generate(algorithm)
        return VaultPasskey("key", "Y3JlZA", "example.test", "Synthetic RP", "dXNlcg", "Alice", "Alice",
            publicKey = material.publicSpki, privateKeyReference = "", privateKeyPkcs8 = material.privatePkcs8,
            isBackupEligible = true, publicKeyAlgorithm = algorithm, passkeyMode = VaultPasskey.softwareMode(algorithm))
    }
    @Test fun movedKeyRecoversAfterTargetCommitAndColdSourceDeletionWithoutRecreatingTarget() = runBlocking {
        val storage = MemoryVaultStorage()
        var vault = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
        vault.create("local-master"); vault.savePasskey(key(-50).copy(
            fido2Extensions = kotlinx.serialization.json.Json.parseToJsonElement("""{"future":{"version":1}}""")), 1)
        val original = vault.getPasskeys().single()
        val actual = testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        var fault = true; var writes = 0
        val gateway = object : MdbxWorkspaceGateway by actual {
            override fun session(location: String): MdbxWorkspaceSession {
                val real = actual.session(location)
                return object : MdbxWorkspaceSession by real {
                    override suspend fun write(expected: MdbxRevision, change: MdbxChange): MdbxWriteResult =
                        real.write(expected, change).also {
                            if (change is MdbxChange.Entry && change.type == "passkey") {
                                writes++; if (fault) throw MdbxWorkspaceException(MdbxProblem.UNCERTAIN)
                            }
                        }
                }
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var state = MdbxWorkspaceState(vault, scope, gateway)
        val conn = SavedMdbxConnection(Files.createTempDirectory("mdbx-key-").resolve("native.mdbx").toString(), "Synthetic")
        suspend fun open(create: Boolean) {
            state.connect(conn, "synthetic-native-master", null, create, false) {}; settle(state)
            assertTrue(state.unlocked, "open: " + state.problem)
        }
        try {
            open(true); state.saveFolder("keys") {}; settle(state); state.select(state.folders.single()); settle(state)
            state.choosePasskeys(); settle(state)
            state.transferPasskey(state.passkeySources!!.single(), true); settle(state)
            assertFalse(state.unlocked); assertEquals(original, vault.getPasskeys().single())
            val prepared = assertNotNull(vault.mdbxPasskeyTransfer()); assertFalse(prepared.complete)
            fault = false
            open(false); state.resumePasskeyTransfer(); settle(state)
            assertTrue(vault.getPasskeys().isEmpty(), "resume: " + state.problem)
            assertTrue(assertNotNull(vault.mdbxPasskeyTransfer()).complete)
            assertEquals(1, writes)
            state.lock(); vault.close()
            vault = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
            vault.unlock("local-master"); state = MdbxWorkspaceState(vault, scope, gateway); open(false)
            assertTrue(vault.getPasskeys().isEmpty())
            state.finishPasskeyReview(true); settle(state)
            assertEquals(original, vault.getPasskeys().single()); assertNull(vault.mdbxPasskeyTransfer())
            state.select(state.folders.single()); settle(state)
            assertEquals(prepared.targetId, state.items.single().id)
            state.choosePasskeys(); settle(state)
            state.transferPasskey(state.passkeySources!!.single(), false); settle(state)
            assertEquals(1, writes); assertNull(vault.mdbxPasskeyTransfer()); assertEquals(original, vault.getPasskeys().single())
        } finally { state.lock(); scope.cancel(); vault.close() }
    }

    @Test fun twoNativeVaultsRefuseDuplicateCredentialAndVerifyPortablePairBeforeRetiringSource() = runBlocking<Unit> {
        val gateway = testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        val root = Files.createTempDirectory("mdbx-native-key-")
        val source = gateway.session(root.resolve("source.mdbx").toString()); val target = gateway.session(root.resolve("target.mdbx").toString())
        val duplicate = gateway.session(root.resolve("duplicate.mdbx").toString())
        fun id() = java.util.UUID.randomUUID().toString()
        suspend fun write(s: MdbxWorkspaceSession, rev: MdbxRevision, change: MdbxChange): MdbxRevision {
            val result = s.write(rev, change); s.acknowledgeOperation(result.operation!!); return result.revision
        }
        try {
            var from = source.open("master", null, true, false); var dest = target.open("target",null,true,false)
            var dupRev = duplicate.open("duplicate",null,true,false)
            from = write(source, from, MdbxChange.Folder(title = "Keys")); dupRev = write(duplicate, dupRev,MdbxChange.Folder(title = "Other"))
            val folder = source.folders(expected = from).items.single(); val other = duplicate.folders(expected=dupRev).items.single()
            val record = key()
            val payload = MdbxPasskeyIntent(id(),"local","id","rev",folder.id,record,false).payload()
            from = write(source,from,MdbxChange.Entry(folder=folder.id,type="passkey",title="Key",payload=payload))
            dupRev = write(duplicate,dupRev,MdbxChange.Entry(folder=other.id,type="passkey",title="Duplicate",payload=payload))
            val info = source.treeInfo(from,folder.id,true)
            suspend fun plan(peer:MdbxWorkspaceSession, to:MdbxRevision) = MdbxTreeIntent("source",source.sourceIdentity()!!,from.frontierProof!!,
                "target",peer.sourceIdentity()!!,to.frontierProof!!,folder.id,folder.title,true,info,id(),id())
            val collision = plan(duplicate,dupRev)
            assertFails { duplicate.installTree(dupRev,source,from,collision) }
            assertFalse(duplicate.treeReceipt(dupRev,collision.installId)); assertEquals(info,source.treeInfo(from,folder.id,true))
            val plan = plan(target,dest); dest = target.installTree(dest,source,from,plan).revision
            val transferred = target.reveal(target.items(folder.id,dest).items.single().id,dest)
            assertEquals(source.reveal(transferred.item.id,from).payload,transferred.payload); assertEquals(record.credentialId,nativePortableCredential(transferred.payload,true))
            val wrong = key(); val mismatched = MdbxPasskeyIntent(id(),"local","id","rev",folder.id,wrong,false).payload()
            val publicKey = kotlinx.serialization.json.Json.parseToJsonElement(mismatched) as kotlinx.serialization.json.JsonObject
            val original = kotlinx.serialization.json.Json.parseToJsonElement(payload) as kotlinx.serialization.json.JsonObject
            assertFails { nativePortableCredential(kotlinx.serialization.json.JsonObject(original + ("public_key" to publicKey.getValue("public_key"))).toString(),true) }
            from = source.retireTree(from,target,dest,plan).revision
            assertTrue(source.treeReceipt(from,plan.retireId)); assertEquals(info,target.treeInfo(dest,folder.id,false))
        } finally { source.lock(); target.lock(); duplicate.lock() }
    }

    @Test fun unrelatedAndroidBindingsDoNotBlockAnIndependentKeyAndUnknownBindingsDo() {
        assertTrue(hasNoMdbxKeyBinding("""[{"credentialId":"b3RoZXI","rpId":"example.test"}]""", "Y3JlZA"))
        assertFalse(hasNoMdbxKeyBinding("""[{"credentialId":"Y3JlZA=="}]""", "Y3JlZA"))
        assertFalse(hasNoMdbxKeyBinding("""[{"credentialId":"Y3JlZA","credentialId":"b3RoZXI"}]""", "Y3JlZA"))
        assertFalse(hasNoMdbxKeyBinding("""[{"credentialId":"b3RoZXI","future":"Y3JlZA"}]""", "Y3JlZA"))
        assertFalse(hasNoMdbxKeyBinding("""[{}]""", "Y3JlZA"))
        assertFalse(hasNoMdbxKeyBinding("bad", "Y3JlZA"))
    }

    @Test fun portableTransferRejectsBoundDeviceAndBackupRestrictedKeysAndLateLocalEdits() = runBlocking {
        val record = key(); assertTrue(record.independentlyPortable())
        for (unsupported in listOf(record.copy(isBackupEligible = false), record.copy(boundPasswordId = "other"),
            record.copy(signCount = 1), record.copy(privateKeyReference = "device"))) assertFalse(unsupported.independentlyPortable())
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        try {
            vault.create("master"); vault.savePasskey(record, 1)
            val base = vault.getPasskeys().single()
            val plan = MdbxPasskeyIntent("test", "source", "identity", "revision", "folder", base, true)
            vault.advanceMdbxPasskeyTransfer(null, plan, vault.sessionGeneration)
            vault.savePasskey(base.copy(notes = "new edits"), 2)
            assertFails { vault.advanceMdbxPasskeyTransfer(plan, plan.copy(complete = true), vault.sessionGeneration) }
            assertEquals("new edits", vault.getPasskeys().single().notes)
            assertEquals(plan, vault.mdbxPasskeyTransfer())
            vault.advanceMdbxPasskeyTransfer(plan, null, vault.sessionGeneration)
            assertNull(vault.mdbxPasskeyTransfer()); assertEquals("new edits", vault.getPasskeys().single().notes)
        } finally { vault.close() }
    }
}
