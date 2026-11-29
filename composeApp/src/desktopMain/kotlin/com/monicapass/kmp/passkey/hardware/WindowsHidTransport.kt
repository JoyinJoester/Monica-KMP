package com.monicapass.kmp.passkey.hardware

import com.sun.jna.*
import com.sun.jna.platform.win32.*
import com.sun.jna.platform.win32.WinNT.HANDLE
import com.sun.jna.platform.win32.WinBase.OVERLAPPED
import com.sun.jna.ptr.*
import com.sun.jna.win32.StdCallLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/** Windows may reserve FIDO HID access. Website operations use WebAuthn, never elevation. */
internal class WindowsHidTransport private constructor(private val packets: WindowsPackets) : FidoTransport {
    private val framing = CtapHid(packets)
    private val mutex = Mutex()
    override val transportType = TransportType.USB
    override val isConnected get() = packets.connected
    override fun reclaimConnection() { check(isConnected) }
    override suspend fun sendCtapCommand(command: ByteArray) = withContext(Dispatchers.IO) {
        mutex.withLock { framing.command(command) }
    }
    override fun close() = packets.close()

    internal interface Hid : StdCallLibrary {
        fun HidD_GetHidGuid(guid: Guid.GUID)
        fun HidD_GetPreparsedData(handle: HANDLE, data: PointerByReference): Boolean
        fun HidD_FreePreparsedData(data: Pointer): Boolean
        fun HidP_GetCaps(data: Pointer, caps: Pointer): Int
    }
    internal interface AsyncIo : StdCallLibrary {
        fun ReadFile(handle: HANDLE, data: Pointer, size: Int, read: IntByReference?, operation: OVERLAPPED): Boolean
        fun WriteFile(handle: HANDLE, data: Pointer, size: Int, written: IntByReference?, operation: OVERLAPPED): Boolean
        fun CancelIoEx(handle: HANDLE, operation: OVERLAPPED?): Boolean
        fun GetOverlappedResult(handle: HANDLE, operation: OVERLAPPED, count: IntByReference, wait: Boolean): Boolean
    }
    private class WindowsPackets(val handle: HANDLE, override val inputSize: Int, override val outputSize: Int) : HidPackets {
        @Volatile var connected = true
        private val monitor = Any()
        private var released = false
        private val closing = java.util.concurrent.atomic.AtomicBoolean()
        private fun transfer(packet: ByteArray?, size: Int): ByteArray? = synchronized(monitor) {
            check(connected)
            // HID includes a leading report ID; FIDO uses report ID zero.
            Memory((size + 1).toLong()).use { memory ->
                memory.clear()
                packet?.let { memory.write(1, it, 0, it.size) }
                val event = Kernel32.INSTANCE.CreateEvent(null, true, false, null)
                check(event != null && event != WinBase.INVALID_HANDLE_VALUE)
                val operation = OVERLAPPED().apply { hEvent = event; write() }
                try {
                    val started = if (packet == null) io.ReadFile(handle, memory, size + 1, null, operation)
                        else io.WriteFile(handle, memory, size + 1, null, operation)
                    if (!started && Kernel32.INSTANCE.GetLastError() != WinError.ERROR_IO_PENDING) throw IOException("HID I/O unavailable")
                    val count = IntByReference()
                    if (!started && Kernel32.INSTANCE.WaitForSingleObject(event, 750) != WinBase.WAIT_OBJECT_0) {
                        io.CancelIoEx(handle, operation)
                        io.GetOverlappedResult(handle, operation, count, true) // buffer remains owned until cancellation settles
                        if (packet != null || !connected) throw IOException("HID transfer cancelled")
                        return@synchronized null
                    }
                    check(io.GetOverlappedResult(handle, operation, count, true) && count.value == size + 1) { "Incomplete HID transfer" }
                    check(memory.getByte(0) == 0.toByte()) { "Unexpected HID report ID" }
                    memory.getByteArray(1, size)
                } finally { Kernel32.INSTANCE.CloseHandle(event) }
            }
        }
        override fun write(packet: ByteArray) { transfer(packet, outputSize) }
        override fun read() = transfer(null, inputSize)
        override fun close() {
            if (!closing.compareAndSet(false, true)) return
            connected = false
            io.CancelIoEx(handle, null)
            synchronized(monitor) { if (!released) { released = true; Kernel32.INSTANCE.CloseHandle(handle) } }
        }
    }
    companion object {
        private val hid by lazy { Native.load("hid", Hid::class.java) }
        private val io by lazy { Native.load("kernel32", AsyncIo::class.java) }
        internal data class Device(val path: String, val input: Int, val output: Int)
        internal fun devices(): List<Device> {
            if (!Platform.isWindows()) return emptyList()
            val guid = Guid.GUID(); hid.HidD_GetHidGuid(guid)
            val api = SetupApi.INSTANCE
            val set = api.SetupDiGetClassDevs(guid, null, null, SetupApi.DIGCF_PRESENT or SetupApi.DIGCF_DEVICEINTERFACE)
            check(set != WinBase.INVALID_HANDLE_VALUE)
            try {
                val result = mutableListOf<Device>()
                for (index in 0 until 256) {
                    val entry = SetupApi.SP_DEVICE_INTERFACE_DATA()
                    if (!api.SetupDiEnumDeviceInterfaces(set, null, guid, index, entry)) {
                        check(Kernel32.INSTANCE.GetLastError() == WinError.ERROR_NO_MORE_ITEMS)
                        break
                    }
                    val length = IntByReference()
                    api.SetupDiGetDeviceInterfaceDetail(set, entry, null, 0, length, null)
                    require(length.value in 8..65536)
                    Memory(length.value.toLong()).use { detail ->
                        detail.clear(); detail.setInt(0, if (Native.POINTER_SIZE == 8) 8 else 6)
                        check(api.SetupDiGetDeviceInterfaceDetail(set, entry, detail, length.value, length, null))
                        val path = detail.getWideString(4)
                        val handle = Kernel32.INSTANCE.CreateFile(path, 0, 3, null, 3, 0, null)
                        if (handle != WinBase.INVALID_HANDLE_VALUE) try {
                            val data = PointerByReference()
                            if (hid.HidD_GetPreparsedData(handle, data)) try {
                                Memory(64).use { caps ->
                                    caps.clear()
                                    if (hid.HidP_GetCaps(data.value, caps) == 0x110000 &&
                                        caps.getShort(0).toInt() and 65535 == 1 && caps.getShort(2).toInt() and 65535 == 0xf1d0) {
                                        val input = (caps.getShort(4).toInt() and 65535) - 1
                                        val output = (caps.getShort(6).toInt() and 65535) - 1
                                        CtapHid.limit(input); CtapHid.limit(output)
                                        result += Device(path, input, output)
                                    }
                                }
                            } finally { hid.HidD_FreePreparsedData(data.value) }
                        } finally { Kernel32.INSTANCE.CloseHandle(handle) }
                    }
                }
                return result
            } finally { api.SetupDiDestroyDeviceInfoList(set) }
        }
        suspend fun open(): WindowsHidTransport = withContext(Dispatchers.IO) {
            val devices = devices()
            if (devices.isEmpty()) throw NoSecurityKey()
            if (devices.size != 1) throw MultipleSecurityKeys()
            val device = devices.single()
            val handle = Kernel32.INSTANCE.CreateFile(device.path, WinNT.GENERIC_READ or WinNT.GENERIC_WRITE,
                3, null, 3, WinNT.FILE_FLAG_OVERLAPPED, null)
            if (handle == WinBase.INVALID_HANDLE_VALUE) throw SecurityKeyAccessDenied()
            val result = WindowsHidTransport(WindowsPackets(handle, device.input, device.output))
            try { result.framing.initialize(); result } catch (e: Exception) { result.close(); throw e }
        }
    }
}
