package com.monicapass.kmp.passkey

import android.app.Activity
import android.app.PendingIntent
import android.content.*
import android.hardware.usb.*
import android.nfc.NfcAdapter
import android.nfc.Tag
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.monicapass.kmp.passkey.hardware.*
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import java.util.UUID

@Composable
internal actual fun rememberHardwareConnector(controller: HardwareKeyController): HardwareConnectActions {
    val context = LocalContext.current
    val activity = remember(context) { generateSequence(context) { (it as? ContextWrapper)?.baseContext }.filterIsInstance<Activity>().first() }
    val lifecycle = (activity as LifecycleOwner).lifecycle
    val scope = rememberCoroutineScope()
    val usb = remember(context) { context.getSystemService(Context.USB_SERVICE) as UsbManager }
    val nfc = remember(context) { NfcAdapter.getDefaultAdapter(context) }
    val action = remember { "${context.packageName}.HARDWARE_USB.${UUID.randomUUID()}" }
    var awaiting by remember { mutableStateOf<Int?>(null) }
    var selectedDevice by remember { mutableStateOf<Int?>(null) }
    fun open(device: UsbDevice) {
        selectedDevice = device.deviceId
        controller.connect { UsbTransport.connect(usb, device) }
    }
    fun finishPermission() {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        val id = awaiting ?: return
        val device = usb.deviceList.values.singleOrNull { it.deviceId == id }
        if (device != null && usb.hasPermission(device)) { awaiting = null; open(device) }
    }
    DisposableEffect(controller, activity) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val device = intent?.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE) ?: return
                if (intent.action == UsbManager.ACTION_USB_DEVICE_DETACHED && selectedDevice == device.deviceId) {
                    selectedDevice = null; controller.disconnect()
                }
                if (intent.action == action && awaiting == device.deviceId) {
                    if (usb.hasPermission(device)) finishPermission()
                    else { awaiting = null; controller.error(Res.string.hardware_key_permission_denied) }
                }
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter().apply {
            addAction(action); addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        fun enableReader() {
            nfc?.enableReaderMode(activity, { tag: Tag -> scope.launch {
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    selectedDevice = null
                    controller.connect { NfcTransport.connect(tag) }
                }
            } }, NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK, null)
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> { runCatching { enableReader() }; finishPermission() }
                Lifecycle.Event.ON_PAUSE -> { nfc?.let { runCatching { it.disableReaderMode(activity) } }; controller.disconnect() }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) runCatching { enableReader() }
        onDispose {
            awaiting = null
            lifecycle.removeObserver(observer); runCatching { context.unregisterReceiver(receiver) }
            nfc?.let { runCatching { it.disableReaderMode(activity) } }
            controller.disconnect()
        }
    }
    return HardwareConnectActions(usb = {
        val devices = UsbTransport.candidates(usb)
        when (devices.size) {
            0 -> controller.error(Res.string.hardware_key_no_usb)
            1 -> {
                val device = devices.single()
                if (usb.hasPermission(device)) open(device)
                else {
                    awaiting = device.deviceId
                    usb.requestPermission(device, PendingIntent.getBroadcast(context, device.deviceId,
                        Intent(action).setPackage(context.packageName), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                }
            }
            else -> controller.error(Res.string.hardware_key_multiple_usb)
        }
    })
}

@Composable internal actual fun HardwarePlatformHelp() = Unit
