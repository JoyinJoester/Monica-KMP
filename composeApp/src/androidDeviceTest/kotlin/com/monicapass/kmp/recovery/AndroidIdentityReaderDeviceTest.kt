package com.monicapass.kmp.recovery

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.monicapass.kmp.mdbx.MdbxNativeRuntime
import com.monicapass.kmp.platform.AndroidVaultRuntime
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.mdbx.*
import java.nio.file.Files
import java.security.KeyStore
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.*

@RunWith(AndroidJUnit4::class)
class AndroidIdentityReaderDeviceTest {
    @Test fun unavailableInstallationKeyAllowsAuthenticatedReadingButNoWrites() = runBlocking<Unit> {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        org.junit.Assume.assumeTrue(ctx.packageName=="com.monicapass.kmp.storecheck" && InstrumentationRegistry.getArguments().getString("storeFixture")=="true")
        val root=Files.createTempDirectory(MdbxNativeRuntime.privateFilesDirectory(ctx),"mdbx-storecheck-")
        val alias="monica.mdbx.installation-metadata-v1"
        val keys=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        check(!keys.containsAlias(alias))
        val vault=AndroidVaultRuntime.get(ctx)
        val master="fixture-master-for-installation-loss"
        if (vault.hasVault()) check(vault.unlock(master)==com.monicapass.kmp.vault.VaultOpenResult.Success)
        else check(vault.create(master)==com.monicapass.kmp.vault.VaultCreateResult.Success)
        val pw="fixture-mdbx-open-reader"
        MdbxNativeRuntime.initialize(ctx)
        val secrets=AndroidMdbxInstallationStore(ctx)
        val id="mdbx-native-installation-v1"
        val journal=NativeMdbxJournalAccess(vault,root.resolve("install"),secrets)
        val path=root.resolve("sample.mdbx")
        val session=NativeMdbxWorkspaceSession(path,journal)
        try {
            val revision=session.open(pw,null,true,false)
            session.write(revision,MdbxChange.Folder(title="recover-me"))
            session.closeAndWait(); check(keys.containsAlias(alias)); keys.deleteEntry(alias)
            val before=Files.readAllBytes(path)
            val read=NativeMdbxWorkspaceSession(path,journal)
            assertFails { read.open("wrong",null,false,false) }
            val auth=read.open(pw,null,false,false)
            assertTrue(read.readOnlyRecovery); assertTrue(read.folders(expected=auth).items.any { it.title=="recover-me" })
            assertFails { read.write(auth,MdbxChange.Folder(title="refused")) }
            read.closeAndWait(); assertContentEquals(before,Files.readAllBytes(path)); assertFalse(keys.containsAlias(alias))
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                val downloads = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI
                val values = android.content.ContentValues().apply {
                    put("_display_name","storecheck-"+java.util.UUID.randomUUID()+".mdbx")
                    put("mime_type","application/octet-stream"); put("is_pending",1)
                }
                val uri = requireNotNull(ctx.contentResolver.insert(downloads,values))
                try {
                    requireNotNull(ctx.contentResolver.openOutputStream(uri)).use { it.write(before) }
                    androidx.test.core.app.ActivityScenario.launch(com.monicapass.kmp.MainActivity::class.java).use { activity ->
                        lateinit var gateway: AndroidMdbxWorkspaceGateway
                        activity.onActivity { gateway = it.mdbxGateway }
                        val selected = gateway.importSource(uri)
                        val opened = gateway.session(selected.location) as NativeMdbxWorkspaceSession
                        try {
                            val revision = opened.openRecoveryReader(pw,null)
                            assertTrue(opened.folders(expected=revision).items.any { it.title=="recover-me" })
                            val work = MdbxNativeRuntime.privateFilesDirectory(ctx).resolve("native-mdbx").resolve(selected.location.substringAfter(':'))
                            assertFalse(Files.exists(work.resolve("vault.mdbx")))
                            assertContentEquals(before,Files.readAllBytes(work.resolve("imported/vault.mdbx")))
                        } finally { opened.closeAndWait() }
                    }
                    assertFalse(keys.containsAlias(alias))
                } finally { ctx.contentResolver.delete(uri,null,null) }
            }
        } finally { session.lock(); vault.lock(); secrets.delete(id) }
    }
}
