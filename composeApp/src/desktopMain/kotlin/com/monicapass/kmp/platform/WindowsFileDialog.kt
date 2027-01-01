package com.monicapass.kmp.platform

import com.monicapass.kmp.exchange.ExchangeFileType
import com.monicapass.kmp.exchange.desktopExportTarget
import com.sun.jna.CallbackReference
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.StringArray
import com.sun.jna.WString
import com.sun.jna.platform.win32.COM.COMUtils
import com.sun.jna.platform.win32.COM.Unknown
import com.sun.jna.platform.win32.Guid.GUID
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.platform.win32.WTypes
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinNT.HRESULT
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary
import java.io.File
import java.lang.ref.Reference
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

internal enum class PickerMode { OPEN, SAVE, FOLDER }

internal data class WindowsFileDialog(
    val mode: PickerMode,
    val directory: File? = null,
    val suggestedName: String? = null,
    val types: List<ExchangeFileType> = emptyList(),
    val existsMessage: String? = null,
) {
    // The calling thread owns every COM interface, including the selected shell item.
    fun show(owner: HWND, allFiles: String, active: () -> Boolean, remember: (File) -> Unit, onShow: () -> Unit): File? {
        val ole = Ole32.INSTANCE
        COMUtils.checkRC(ole.CoInitializeEx(null, Ole32.COINIT_APARTMENTTHREADED))
        try {
            val clsid = if (mode == PickerMode.SAVE) CLSID_SAVE else CLSID_OPEN
            val result = PointerByReference()
            COMUtils.checkRC(ole.CoCreateInstance(GUID(clsid), null, WTypes.CLSCTX_INPROC_SERVER, GUID(IID_DIALOG), result))
            val dialog = ShellDialog(result.value)
            try {
                dialog.configure(this, allFiles)
                while (active()) {
                    onShow()
                    val file = if (mode == PickerMode.FOLDER) dialog.show(owner) else dialog.select(owner) { folder ->
                        if (active()) remember(folder)
                    }
                    if (!active()) return null
                    if (file == null) return null
                    file.parentFile?.let(remember)
                    if (mode != PickerMode.SAVE || existsMessage == null || suggestedName == null) return file
                    val target = if (types.isEmpty()) file else desktopExportTarget(file, suggestedName)
                    if (!Files.exists(target.toPath(), NOFOLLOW_LINKS)) return file
                    // Monica publishes new files only. Let the user rename in the same directory.
                    dialog.retry(file, existsMessage)
                }
                return null
            } finally {
                dialog.Release()
            }
        } finally {
            ole.CoUninitialize()
        }
    }
}

private const val CLSID_OPEN = "{DC1C5A9C-E88A-4DDE-A5A1-60F82A20AEF7}"
private const val CLSID_SAVE = "{C0B4E2F3-BA21-4773-8DBA-335EC946EB8B}"
private const val IID_DIALOG = "{42F85136-DB7E-439C-85F1-E4075D135FC8}"
private const val IID_SHELL_ITEM = "{43826D1E-E718-42EE-BC55-A1E261C37BFE}"
private const val CANCELLED = 0x800704C7.toInt()
private const val SIGDN_FILESYSPATH = 0x80058000.toInt()
private const val FOS_OVERWRITEPROMPT = 0x2
private const val FOS_NOCHANGEDIR = 0x8
private const val FOS_PICKFOLDERS = 0x20
private const val FOS_FORCEFILESYSTEM = 0x40
private const val FOS_PATHMUSTEXIST = 0x800
private const val FOS_FILEMUSTEXIST = 0x1000
private const val FOS_NOTESTFILECREATE = 0x10000
private const val FOS_DONTADDTORECENT = 0x2000000
private const val FOS_FORCESHOWHIDDEN = 0x10000000

private interface ShellItems : StdCallLibrary {
    fun SHCreateItemFromParsingName(path: WString, context: Pointer?, iid: GUID, item: PointerByReference): HRESULT
}

// IFileDialog and IShellItem slots from shobjidl_core.h, including their IUnknown base.
private class ShellDialog(pointer: Pointer) : Unknown(pointer) {
    private fun call(slot: Int, vararg args: Any) = COMUtils.checkRC(HRESULT(_invokeNativeInt(slot, arrayOf(pointer, *args))))

    fun configure(request: WindowsFileDialog, allFiles: String) {
        val defaults = IntByReference()
        call(10, defaults) // GetOptions
        var flags = defaults.value or FOS_FORCEFILESYSTEM or FOS_NOCHANGEDIR or FOS_PATHMUSTEXIST or FOS_DONTADDTORECENT
        flags = when (request.mode) {
            PickerMode.FOLDER -> flags or FOS_PICKFOLDERS
            PickerMode.OPEN -> flags or FOS_FILEMUSTEXIST
            PickerMode.SAVE -> (flags and FOS_OVERWRITEPROMPT.inv()) or FOS_NOTESTFILECREATE
        }
        if (request.mode == PickerMode.OPEN && request.types.any { "env" in it.extensions }) flags = flags or FOS_FORCESHOWHIDDEN
        call(9, flags) // SetOptions
        if (request.mode != PickerMode.FOLDER) {
            // COMDLG_FILTERSPEC is an array of pairs of wide-string pointers.
            val filters = windowsFileFilters(request.types, allFiles)
            val strings = filters.flatMap { (label, pattern) -> listOf(WString(label), WString(pattern)) }
            StringArray(strings.toTypedArray()).use { call(4, filters.size, it) } // SetFileTypes
        }
        request.directory?.let(::setFolder)
        if (request.mode == PickerMode.SAVE) {
            request.types.singleOrNull()?.extensions?.singleOrNull()?.takeIf { it.isNotBlank() && it.all(Char::isLetterOrDigit) }
                ?.let { call(22, WString(it)) } // SetDefaultExtension
        }
        request.suggestedName?.let { call(15, WString(File(it).name)) } // SetFileName
    }

    private fun setFolder(directory: File) {
        val item = PointerByReference()
        val shell = Native.load("shell32", ShellItems::class.java)
        // A previously selected removable drive may have disappeared.
        if (shell.SHCreateItemFromParsingName(WString(directory.absolutePath), null, GUID(IID_SHELL_ITEM), item).toInt() < 0) return
        try {
            call(12, item.value) // SetFolder
        } finally {
            Unknown(item.value).Release()
        }
    }

    fun retry(file: File, message: String) {
        file.parentFile?.let(::setFolder)
        call(15, WString(file.name))
        call(17, WString(message)) // SetTitle
    }

    fun select(owner: HWND, remember: (File) -> Unit): File? {
        // After Show returns, GetFolder can already refer to the starting directory again.
        var lastFolder: File? = null
        val events = FolderEvents { folder()?.let { lastFolder = it } }
        val cookie = IntByReference()
        call(7, events.instance, cookie) // Advise
        try {
            val file = show(owner)
            if (file == null) lastFolder?.let(remember)
            return file
        } finally {
            try {
                call(8, cookie.value) // Unadvise
            } finally {
                Reference.reachabilityFence(events)
            }
        }
    }

    fun show(owner: HWND): File? {
        val status = _invokeNativeInt(3, arrayOf(pointer, owner)) // IModalWindow.Show
        if (status == CANCELLED) return null
        COMUtils.checkRC(HRESULT(status))
        return path(20) // GetResult
    }

    private fun folder(): File? = runCatching { path(13) }.getOrNull() // GetFolder may be a virtual location.

    private fun path(slot: Int): File {
        val item = PointerByReference()
        call(slot, item)
        val shellItem = ShellItem(item.value)
        return try { shellItem.file() } finally { shellItem.Release() }
    }
}

// IFileDialogEvents, in shobjidl_core.h vtable order. The STA keeps the sink alive through Unadvise.
private class FolderEvents(onFolderChange: () -> Unit) {
    private fun interface Ref : StdCallLibrary.StdCallCallback { fun invoke(self: Pointer): Int }
    private fun interface Event : StdCallLibrary.StdCallCallback { fun invoke(self: Pointer, dialog: Pointer): Int }
    private fun interface ItemEvent : StdCallLibrary.StdCallCallback {
        fun invoke(self: Pointer, dialog: Pointer, item: Pointer): Int
    }
    private fun interface Response : StdCallLibrary.StdCallCallback {
        fun invoke(self: Pointer, dialog: Pointer, item: Pointer, response: Pointer): Int
    }

    private val unknown = GUID("{00000000-0000-0000-C000-000000000046}")
    private val events = GUID("{973510DB-7D7F-452B-8975-74A85828D354}")
    private var references = 1
    private val ignore = Event { _, _ -> 0 }
    private val defaultResponse = Response { _, _, _, response ->
        response.setInt(0, 0)
        0
    }
    private val callbacks = listOf(
        ItemEvent { self, iid, output -> // QueryInterface
            val id = GUID(iid)
            if (id == unknown || id == events) {
                output.setPointer(0, self)
                references++
                0
            } else {
                output.setPointer(0, null)
                0x80004002.toInt() // E_NOINTERFACE
            }
        },
        Ref { ++references }, Ref { --references },
        ignore, // OnFileOk
        ItemEvent { _, _, _ -> 0 }, // OnFolderChanging
        Event { _, _ -> onFolderChange(); 0 },
        ignore, defaultResponse, ignore, defaultResponse, // Selection, sharing, type and overwrite
    )
    private val stride = Native.POINTER_SIZE.toLong()
    private val table = Memory(stride * callbacks.size).apply {
        callbacks.forEachIndexed { index, callback -> setPointer(index * stride, CallbackReference.getFunctionPointer(callback)) }
    }
    val instance = Memory(stride).apply { setPointer(0, table) }
}

private class ShellItem(pointer: Pointer) : Unknown(pointer) {
    fun file(): File {
        val name = PointerByReference()
        COMUtils.checkRC(HRESULT(_invokeNativeInt(5, arrayOf(pointer, SIGDN_FILESYSPATH, name)))) // GetDisplayName
        return try { File(name.value.getWideString(0)) } finally { Ole32.INSTANCE.CoTaskMemFree(name.value) }
    }
}

internal fun windowsFileFilters(types: List<ExchangeFileType>, allFiles: String): List<Pair<String, String>> = buildList {
    for (type in types) {
        val extensions = type.extensions.filter { ext -> ext.isNotBlank() && ext.all { it.isLetterOrDigit() || it in "._-" } }
        if (extensions.isEmpty()) continue
        val pattern = extensions.joinToString(";") { "*.$it" }
        add("${type.label} ($pattern)" to pattern)
    }
    add(allFiles to "*.*")
}
