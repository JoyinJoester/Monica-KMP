package com.monicapass.kmp.recovery

import android.os.Process
import android.os.SystemClock
import android.content.ContentValues
import android.provider.MediaStore
import android.os.Environment
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.monicapass.kmp.MainActivity
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultUiPreferences
import com.monicapass.kmp.exchange.PortableImportMode
import com.monicapass.kmp.exchange.PortableVaultData
import com.monicapass.kmp.exchange.encodeKeePassKdbx
import com.monicapass.kmp.exchange.KdbxCredentials
import com.monicapass.kmp.platform.AndroidVaultRuntime
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.providers.keepass.NativeKeePassEntryPatch
import com.monicapass.kmp.providers.keepass.NativeKeePassField
import com.monicapass.kmp.providers.keepass.KeePassProviderException
import com.monicapass.kmp.providers.keepass.KeePassFailureCode
import com.monicapass.kmp.vault.*
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeout
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.*

/** Opt-in synthetic files in an isolated package; seed/cold must be separate processes. */
@RunWith(AndroidJUnit4::class)
class AndroidRecoveryDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val password = "Synthetic-Android-recovery-20261119!"
    private val content = "Independent Android attachment 中文\r\n".encodeToByteArray()
    private fun owned() {
        require(context.packageName == "com.monicapass.kmp.recoverytest")
        require(InstrumentationRegistry.getArguments().getString("recoveryFixture") == "true")
        require(InstrumentationRegistry.getArguments().getString("fixtureUserId") == (Process.myUid() / 100_000).toString())
    }
    private fun root() = File(context.filesDir, "recovery-20261119").also { owned() }
    private fun digest(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
    private fun vault(directory: File) = SecureVaultService(JvmFileVaultStorage(File(directory, "vault.mkv")), JvmVaultCrypto(),
        JvmFileAttachmentBlobStorage(File(directory, "blobs")), workerContext = Dispatchers.IO.limitedParallelism(1))
    private suspend fun timed(label: String, operation: suspend () -> Unit) {
        val started = SystemClock.elapsedRealtime()
        operation()
        println("ANDROID_RECOVERY_BASELINE $label ms=${SystemClock.elapsedRealtime() - started}")
    }

    @Test fun seedIndependentArchiveWithFiveThousandRecordsAndAuthenticatedBlob() = runBlocking {
        val directory = root()
        require(!directory.exists()) { "Refuse to replace prior fixture evidence" }
        assertTrue(directory.mkdirs())
        val service = vault(File(directory, "source"))
        try {
            timed("create-production-kdf") { assertIs<VaultCreateResult.Success>(service.create(password)) }
            timed("bulk-import-5000") {
                service.importPortableData(PortableVaultData(exportedAtEpochMillis = 1, entries = (0 until 5000).map {
                    VaultEntry("android-$it", "Synthetic Android $it", "user-$it", "secret-$it", sortOrder = it)
                }), PortableImportMode.MERGE, 1)
            }
            val blob = service.putAttachmentContent("fixture-blob", content)
            service.upsert(service.getAll().first { it.id == "android-4999" }.copy(attachments = listOf(
                VaultAttachment("fixture-blob", VaultAttachment.SOURCE_LOCAL, "fixture.txt", sizeBytes = blob.plaintextSize,
                    sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath,
                    createdAtEpochMillis = 1, updatedAtEpochMillis = 1))))
            val account = BitwardenVaultAccount("synthetic-account", "https://example.com", "https://example.com", "https://example.com",
                "synthetic@example.com", "synthetic-device", "synthetic-token", vaultKeyBase64 = "synthetic-key")
            service.saveProviderConnections(ProviderConnections(bitwarden = listOf(SavedBitwardenConnection(account,
                BitwardenVaultSnapshot(account.accountId, account.vaultUrl, account.email, "{\"syntheticCiphertext\":\"opaque-original\"}", 1)))), service.sessionGeneration, expected = service.getProviderConnections())
            timed("independent-backup-and-authentication") {
                val backup = service.exportEncryptedBackup()
                try {
                    service.verifyEncryptedBackupForCurrentSession(backup, service.sessionGeneration)
                    File(directory, "independent.monica").writeBytes(backup)
                    assertContentEquals(backup, File(directory, "independent.monica").readBytes())
                } finally { backup.fill(0) }
            }
            val original = File(directory, "source/vault.mkv")
            assertFalse(original.readBytes().decodeToString().contains("secret-4999"))
            File(directory, "receipt.txt").writeText("${Process.myPid()}\n${digest(original)}\n${digest(File(directory, "independent.monica"))}")
            assertEquals(5000, service.getAll().size)
        } finally { service.close() }
    }

    @Test fun distinctProcessRestoresArchiveAndBlobWithoutChangingOriginal() = runBlocking {
        val directory = root()
        val (oldPid, oldDigest, backupDigest) = File(directory, "receipt.txt").readLines()
        assertNotEquals(oldPid.toInt(), Process.myPid(), "Force-stop between seed and cold runs")
        val original = File(directory, "source/vault.mkv")
        val backupFile = File(directory, "independent.monica")
        assertEquals(oldDigest, digest(original)); assertEquals(backupDigest, digest(backupFile))
        val source = vault(File(directory, "source"))
        val restored = vault(File(directory, "restored"))
        try {
            timed("cold-unlock-production-kdf") { assertIs<VaultOpenResult.Success>(source.unlock(password)) }
            val expected = source.getAll()
            val connections = source.getProviderConnections()
            val backup = backupFile.readBytes()
            try {
                timed("restore-independent-archive") { assertIs<VaultRestoreResult.Success>(restored.restoreEncryptedBackup(backup, password)) }
            } finally { backup.fill(0) }
            assertEquals(expected, restored.getAll())
            assertEquals(connections, restored.getProviderConnections())
            assertContentEquals(content, source.readAttachmentContent("fixture-blob"))
            assertContentEquals(content, restored.readAttachmentContent("fixture-blob"))
            timed("search-5000") { repeat(50) { assertEquals("android-4999", restored.getAll().single { entry -> entry.username == "user-4999" }.id) } }
            restored.lock()
            timed("restored-cold-reopen") { assertIs<VaultOpenResult.Success>(restored.unlock(password)) }
            assertEquals(5000, restored.getAll().size)
            assertContentEquals(content, restored.readAttachmentContent("fixture-blob"))
            assertEquals(oldDigest, digest(original)); assertEquals(backupDigest, digest(backupFile))
            File(directory, "cold-receipt.txt").writeText("$oldPid\n${Process.myPid()}\n$oldDigest\n$backupDigest\n5000\nblob-authenticated")
        } finally { source.close(); restored.close() }
    }

    @Test fun assembledMainActivityCreatesNativeKeePassAndHomeRevokesWorkspace() = runBlocking {
        owned()
        val localFile = File(context.filesDir, "monica-vault.mkv")
        require(!localFile.exists()) { "Refuse an existing main vault" }
        require(!File(context.filesDir, "native-keepass").exists())
        val service = AndroidVaultRuntime.get(context)
        assertIs<VaultCreateResult.Success>(service.create(password))
        service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 2, quickSetupCompleted = true, language = "ENGLISH", reduceAnimations = true))
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        var state: VaultAppState? = null
        fun await(check: () -> Boolean) {
            val deadline = SystemClock.elapsedRealtime() + 30_000
            while (!check() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100)
            assertTrue(check(), "Android state transition did not complete")
        }
        try {
            await {
                scenario.onActivity { activity ->
                    state = MainActivity::class.java.getDeclaredField("workspaceState").apply { isAccessible = true }.get(activity) as? VaultAppState
                }
                state?.isInitialized == true
            }
            instrumentation.runOnMainSync { state!!.unlock(password) }
            await { state?.isUnlocked == true }
            val providers = state!!.providers
            assertTrue(providers.available)
            instrumentation.runOnMainSync { providers.chooseKeePass(true, "Synthetic native KDBX", password) }
            await { !providers.busy && providers.keepassWorkspace != null }
            assertNull(providers.problem)
            val group = providers.keepassWorkspace!!.rootGroupId
            instrumentation.runOnMainSync { providers.saveKeePass(null, group, NativeKeePassEntryPatch(listOf(
                NativeKeePassField("Title", "Synthetic native entry", false), NativeKeePassField("Password", "native-secret", true)))) }
            await { !providers.busy && providers.keepassWorkspace?.entries?.size == 1 }
            assertNull(providers.problem)
            val selected = providers.connections.localKeePass.single()
            val nativeFile = File(context.filesDir, "native-keepass/${selected.location.removePrefix("monica-kdbx:")}.kdbx")
            val before = digest(nativeFile)
            instrumentation.uiAutomation.executeShellCommand("input keyevent KEYCODE_HOME").close()
            await { providers.keepassWorkspace == null && !providers.busy }
            assertNull(providers.keepassDetail); assertNull(providers.protectedDetail)
            assertEquals(before, digest(nativeFile))
            assertEquals(selected, service.getProviderConnections().localKeePass.single())
            println("ANDROID_MAIN_ASSEMBLY nativeKdbxWrite=true homeRevoked=true encryptedFileUnchanged=true")
        } finally {
            scenario.close(); service.lock()
            // Keep task-owned files until host-side receipts and cleanup, never replace them.
        }
    }

    @Test fun nativeContentSourceKeepsOriginalReadOnlyAndPickerCancellationReturnsNoSelection() = runBlocking {
        owned()
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        var gateway: AndroidLocalKeePassGateway? = null
        scenario.onActivity {
            gateway = MainActivity::class.java.getDeclaredField("keepassGateway").apply { isAccessible = true }.get(it) as AndroidLocalKeePassGateway
        }
        val resolver = context.contentResolver
        val bytes = encodeKeePassKdbx(PortableVaultData(exportedAtEpochMillis = 1, entries = listOf(
            VaultEntry("saf-fixture", "Synthetic native content", "fixture", "synthetic-secret"))), KdbxCredentials(password))
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "monica-recovery-${UUID.randomUUID()}.kdbx")
            put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/MonicaRecoveryFixture")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values))
        try {
            resolver.openOutputStream(uri)!!.use { it.write(bytes) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            context.grantUriPermission(context.packageName, uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val source = gateway!!.source(uri.toString())
            assertFalse(source.writable)
            val original = source.read()
            try {
                assertContentEquals(bytes, original.bytes)
                val failure = assertFailsWith<KeePassProviderException> { source.write(original.revision, original.bytes, original.bytes) {} }
                assertEquals(KeePassFailureCode.READ_ONLY, failure.code)
                val copy = gateway!!.copyForEditing(uri.toString())
                assertTrue(copy.source.writable)
                val copied = copy.source.read()
                try { assertContentEquals(original.bytes, copied.bytes) } finally { copied.bytes.fill(0) }
                assertContentEquals(bytes, resolver.openInputStream(uri)!!.use { it.readBytes() })
            } finally { original.bytes.fill(0) }
            val pending = async(Dispatchers.Default) { gateway!!.choose(false) }
            withTimeout(15_000) { while (!gateway!!.isSelectionPending) kotlinx.coroutines.delay(100) }
            // This acts only inside the hidden Android instance, using its real system picker.
            kotlinx.coroutines.delay(1_000)
            instrumentation.uiAutomation.executeShellCommand("input keyevent KEYCODE_BACK").use {
                android.os.ParcelFileDescriptor.AutoCloseInputStream(it).use { stream -> stream.readBytes() }
            }
            assertNull(withTimeout(15_000) { pending.await() })
            assertFalse(gateway!!.isSelectionPending)
            assertContentEquals(bytes, resolver.openInputStream(uri)!!.use { it.readBytes() })
            println("ANDROID_NATIVE_CONTENT readOnly=true explicitCopy=true actualPickerCancel=true originalUnchanged=true")
        } finally {
            resolver.delete(uri, null, null)
            context.revokeUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            bytes.fill(0); scenario.close()
        }
    }
}
