package com.monicapass.kmp.mdbx

import android.graphics.Bitmap
import android.os.Process
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.monicapass.kmp.MainActivity
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.platform.AndroidVaultRuntime
import com.monicapass.kmp.providers.AndroidMdbxWorkspaceGateway
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.password.*
import com.monicapass.kmp.ui.providers.MdbxTokenContent
import com.monicapass.kmp.vault.*
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.*

@RunWith(AndroidJUnit4::class)
class AndroidMdbxImageDeviceTest {
    @Test fun actualAndroidAdapterRecognizesImagesAndNativeEmbeddedCardColdReopens() = runBlocking<Unit> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val args = InstrumentationRegistry.getArguments()
        require(context.packageName == "com.monicapass.kmp.recoverytest" && args.getString("recoveryFixture") == "true")
        require(args.getString("fixtureUserId") == (Process.myUid()/100_000).toString())
        val password = "Synthetic-MDBX-20261129!"
        val vault = AndroidVaultRuntime.get(context)
        if (vault.hasVault()) assertIs<VaultOpenResult.Success>(vault.unlock(password)) else assertIs<VaultCreateResult.Success>(vault.create(password))
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        lateinit var gateway: AndroidMdbxWorkspaceGateway
        scenario.onActivity { gateway = it.mdbxGateway }
        var selection: ExchangeFile? = null
        // Real Android MDBX adapter; synthetic bounded file-selector responses.
        val field = AndroidMdbxWorkspaceGateway::class.java.getDeclaredField("files").apply { isAccessible = true }
        val original = field.get(gateway)
        field.set(gateway, object : ExchangeFileGateway {
            override suspend fun open(types: List<ExchangeFileType>) = selection
            override suspend fun save(request: ExchangeSaveRequest): String? = error("not used")
        })
        val selected = requireNotNull(gateway.choose(true))
        val session = gateway.session(selected.location)
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.RED) }
        try {
            var revision = session.open(password,null,true,false)
            suspend fun accept(result: MdbxWriteResult) { revision=result.revision;result.operation?.let { session.acknowledgeOperation(it) } }
            accept(session.write(revision,MdbxChange.Folder(title="Image fixture")))
            val folder=session.folders(expected=revision).items.single().id
            val payload="""{"schema":"monica.gateway.credential.v1","provider":"gitlab","api_base":"https://gitlab.com/api/v4/","token":"synthetic-content-token-123456"}"""
            for ((format, mime) in listOf(Bitmap.CompressFormat.PNG to "image/png", Bitmap.CompressFormat.JPEG to "image/jpeg", Bitmap.CompressFormat.WEBP to "image/webp")) {
                val bytes=ByteArrayOutputStream().use { stream -> assertTrue(bitmap.compress(format,95,stream));stream.toByteArray() }
                selection=ExchangeFile("extensionless",bytes,"application/octet-stream")
                val picked=assertNotNull(gateway.chooseAttachment()).validatedMdbxImage()
                assertEquals(mime,picked.mimeType);assertContentEquals(bytes,picked.bytes)
                val name="wallet-${java.util.UUID.randomUUID()}"
                val wallet=EmbeddedWalletContent.create(EmbeddedWalletContent.Kind.BANK_CARD,"Synthetic card",buildJsonObject {
                    put("cardNumber","4111111111111111");put("cardholderName","Synthetic");put("expiryMonth","12");put("expiryYear","2030")
                    put("cardFace",buildJsonObject { put("imageAttachmentName",name) })
                }).withAssets(listOf(EmbeddedWalletContent.Asset(name,"extensionless",mime,EmbeddedWalletContent.AssetRole.CARD_FACE,
                    bytes.size.toLong(),MdbxTokenContent.digest(bytes))))
                val metadata=MdbxTokenContent.withFields(MdbxApiTokenMetadata.empty(),EmbeddedWalletContent.put(emptyList(),wallet))
                accept(session.write(revision,MdbxChange.Entry(folder=folder,type="api-token",title=mime,payload=payload,
                    uploads=listOf(MdbxUpload(name,mime,bytes)),tokenMetadata=MdbxTokenMetadata(metadata,false))))
                val item=session.items(folder,revision).items.single { it.title==mime }
                val cold=gateway.session(selected.location)
                try {
                    val fresh=cold.open(password,null,false,false);val detail=cold.reveal(item.id,fresh)
                    assertEquals(mime,detail.attachments.single().mimeType)
                    assertContentEquals(bytes,cold.attachment(fresh,detail.attachments.single()))
                    assertEquals(Json.parseToJsonElement(metadata),Json.parseToJsonElement(detail.tokenMetadata!!.payload))
                } finally { cold.lock() }
                // Independent session opening may invalidate the original handle's frontier observation.
                revision=session.open(password,null,false,false)
                picked.clear()
            }
            val history=session.history(revision).items.map { it.id }
            for (bytes in listOf(byteArrayOf(1,2,3),byteArrayOf(-119,80,78,71,13,10,26,10))) {
                selection=ExchangeFile("pretend.png",bytes,"image/png")
                val picked=assertNotNull(gateway.chooseAttachment())
                try { assertFails { picked.validatedMdbxImage() } } finally { picked.clear() }
                assertContentEquals(ByteArray(bytes.size),bytes)
                assertEquals(history,session.history(revision).items.map { it.id })
            }
            selection=ExchangeFile("opaque",byteArrayOf(9,8,7))
            assertEquals("application/octet-stream",gateway.chooseAttachment()!!.mimeType)
            println("ANDROID_MDBX_IMAGES PNG_JPEG_WEBP=true genericMimeExtensionless=true coldNativeMetadata=true invalidNoCommit=true")
        } finally { session.lock();bitmap.recycle();field.set(gateway,original);scenario.close();vault.lock() }
    }
}
