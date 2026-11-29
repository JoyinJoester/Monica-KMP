package com.monicapass.kmp.mdbx

import android.os.Process
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.monicapass.kmp.MainActivity
import com.monicapass.kmp.platform.AndroidVaultRuntime
import com.monicapass.kmp.providers.AndroidMdbxWorkspaceGateway
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.vault.*
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.*

@RunWith(AndroidJUnit4::class)
class AndroidMdbxTreeTransferDeviceTest {
    @Test fun verifiedTargetRetainsAttachmentWhenSourceRetiresItsTreeInOneCommit() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val args = InstrumentationRegistry.getArguments()
        val user = Process.myUid() / 100_000
        require(context.packageName == "com.monicapass.kmp.parityux" && user > 0 &&
            args.getString("fixtureUserId") == user.toString() && args.getString("recoveryFixture") == "true")
        val local = AndroidVaultRuntime.get(context)
        val fixturePassword = "Synthetic-MDBX-20261129!"
        if (local.hasVault()) assertIs<VaultOpenResult.Success>(local.unlock(fixturePassword))
        else assertIs<VaultCreateResult.Success>(local.create(fixturePassword))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var gateway: AndroidMdbxWorkspaceGateway
            scenario.onActivity { gateway = it.mdbxGateway }
            val left = assertNotNull(gateway.choose(true))
            val right = assertNotNull(gateway.choose(true))
            val source = gateway.session(left.location)
            val target = gateway.session(right.location)
            val bytes = byteArrayOf(12, 0, 34, -1)
            try {
                val start = source.open("synthetic-source", null, create = true, glitter = false)
                val dest = target.open("synthetic-target", null, create = true, glitter = false)
                val folderWrite = source.write(start, MdbxChange.Folder(title = "Tree"))
                source.acknowledgeOperation(assertNotNull(folderWrite.operation))
                val folder = source.folders(expected = folderWrite.revision).items.single()
                val upload = MdbxUpload("fixture.bin", "application/octet-stream", bytes.copyOf())
                val written = try { source.write(folderWrite.revision, MdbxChange.Entry(folder = folder.id,
                    type = "login", title = "Test login", payload = """{"kind":"password","username":"test","password_plain":"fixture"}""",
                    uploads = listOf(upload))) } finally { upload.clear() }
                source.acknowledgeOperation(assertNotNull(written.operation))
                val from = written.revision
                val info = source.treeInfo(from, folder.id, true)
                assertEquals(1, info.files)
                val intent = MdbxTreeIntent(left.location, assertNotNull(source.sourceIdentity()), assertNotNull(from.frontierProof),
                    right.location, assertNotNull(target.sourceIdentity()), assertNotNull(dest.frontierProof), folder.id, folder.title,
                    true, info, UUID.randomUUID().toString(), UUID.randomUUID().toString())
                val installed = target.installTree(dest, source, from, intent)
                assertEquals(info, target.treeInfo(installed.revision, folder.id, false))
                target.acknowledgeOperation(assertNotNull(installed.operation))
                val retired = source.retireTree(from, target, installed.revision, intent)
                val entry = target.items(folder.id, installed.revision).items.single()
                val attachment = target.reveal(entry.id, installed.revision).attachments.single()
                val receipt = assertNotNull(retired.operation)
                val changes = source.history(retired.revision).items.single { it.id == receipt.commitId }.changes
                assertTrue(changes.map { it.id }.containsAll(listOf(folder.id, entry.id, attachment.id)))
                assertTrue(source.folders(expected = retired.revision).items.isEmpty())
                assertTrue(source.treeReceipt(retired.revision, intent.retireId))
                source.acknowledgeOperation(receipt)
                target.lock()
                val reopened = target.open("synthetic-target", null, create = false, glitter = false)
                assertContentEquals(bytes, target.attachment(reopened, attachment))
            } finally { source.lock(); target.lock() }
        }
    }
}
