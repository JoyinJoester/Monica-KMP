package com.monicapass.kmp.mdbx

import android.net.Uri
import android.os.Process
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.monicapass.kmp.MainActivity
import com.monicapass.kmp.exchange.AndroidExchangeFileGateway
import com.monicapass.kmp.providers.mdbx.*
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.*

@RunWith(AndroidJUnit4::class)
class AndroidMdbxMimeIoDeviceTest {
    @Test fun realProviderSlowOrFailedMimeDoesNotBlockMainOrRejectValidBytes() = runBlocking<Unit> {
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        val args=InstrumentationRegistry.getArguments()
        require(context.packageName=="com.monicapass.kmp.recoverytest" && args.getString("recoveryFixture")=="true")
        require(args.getString("fixtureUserId")== (Process.myUid()/100_000).toString())
        val scenario=ActivityScenario.launch(MainActivity::class.java)
        lateinit var files:AndroidExchangeFileGateway
        scenario.onActivity { files=MainActivity::class.java.getDeclaredField("exchangeGateway").apply { isAccessible=true }.get(it) as AndroidExchangeFileGateway }
        fun uri(mode:String)=Uri.parse("content://${instrumentation.context.packageName}.mdbxfixture/$mode")
        try {
            var ticks=0
            val heartbeat=launch(Dispatchers.Main.immediate) { while(isActive) { ticks++;delay(30) } }
            try {
                val start=android.os.SystemClock.elapsedRealtime()
                val file=withContext(Dispatchers.Main.immediate) { files.readSelectedFile(uri("slow"),emptyList(),1024*1024) }
                assertTrue(android.os.SystemClock.elapsedRealtime()-start>=1_100)
                assertTrue(ticks>=10,"Main thread remained responsive during real provider MIME RPC: $ticks")
                try { assertEquals("image/png",MdbxUpload(file.displayName,file.mimeType,file.bytes).validatedMdbxImage().mimeType) }
                finally { file.bytes.fill(0) }
                val fallback=files.readSelectedFile(uri("type-failure"),emptyList(),1024*1024)
                try { assertNull(fallback.mimeType);assertEquals("image/png",MdbxUpload(fallback.displayName,fallback.mimeType,fallback.bytes).validatedMdbxImage().mimeType) }
                finally { fallback.bytes.fill(0) }
                var delivered=false
                val cancelled=launch(Dispatchers.Main.immediate) { files.readSelectedFile(uri("slow"),emptyList(),1024*1024);delivered=true }
                delay(150);cancelled.cancelAndJoin();assertFalse(delivered)
            } finally { heartbeat.cancelAndJoin() }
        } finally { scenario.close() }
    }
}
