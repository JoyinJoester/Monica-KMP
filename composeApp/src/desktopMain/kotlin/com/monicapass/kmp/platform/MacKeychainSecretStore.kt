package com.monicapass.kmp.platform

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import com.sun.jna.ptr.PointerByReference
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Generic-password items in the user's Keychain; secret values never become process arguments. */
internal class MacKeychainSecretStore(private val directory: File) : SecureSecretStore {
    private interface CF : Library {
        fun CFDictionaryCreateMutable(allocator: Pointer?, capacity: NativeLong, keys: Pointer, values: Pointer): Pointer
        fun CFDictionarySetValue(dictionary: Pointer, key: Pointer, value: Pointer)
        fun CFStringCreateWithCString(allocator: Pointer?, value: String, encoding: Int): Pointer
        fun CFDataCreate(allocator: Pointer?, bytes: Pointer, length: NativeLong): Pointer
        fun CFDataGetLength(data: Pointer): NativeLong
        fun CFDataGetBytePtr(data: Pointer): Pointer
        fun CFRelease(value: Pointer)
    }
    private interface Security : Library {
        fun SecItemAdd(attributes: Pointer, result: PointerByReference?): Int
        fun SecItemUpdate(query: Pointer, attributes: Pointer): Int
        fun SecItemCopyMatching(query: Pointer, result: PointerByReference): Int
        fun SecItemDelete(query: Pointer): Int
    }
    private val cfLibrary by lazy { NativeLibrary.getInstance("/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation") }
    private val securityLibrary by lazy { NativeLibrary.getInstance("/System/Library/Frameworks/Security.framework/Security") }
    private val cf by lazy { Native.load(cfLibrary.name, CF::class.java) }
    private val security by lazy { Native.load(securityLibrary.name, Security::class.java) }
    private fun key(name: String) = securityLibrary.getGlobalVariableAddress(name).getPointer(0)
    private inline fun <T> dictionary(action: (Pointer, MutableList<Pointer>) -> T): T {
        val owned = mutableListOf<Pointer>()
        val value = cf.CFDictionaryCreateMutable(null, NativeLong(0), cfLibrary.getGlobalVariableAddress("kCFTypeDictionaryKeyCallBacks"),
            cfLibrary.getGlobalVariableAddress("kCFTypeDictionaryValueCallBacks"))
        try { return action(value, owned) }
        finally { cf.CFRelease(value); owned.forEach(cf::CFRelease) }
    }
    private fun query(value: Pointer, owned: MutableList<Pointer>, alias: String) {
        cf.CFDictionarySetValue(value, key("kSecClass"), key("kSecClassGenericPassword"))
        for ((attribute, text) in listOf("kSecAttrService" to "com.monicapass.kmp", "kSecAttrAccount" to desktopSecretAccount(directory, alias))) {
            val string = cf.CFStringCreateWithCString(null, text, 0x08000100); owned.add(string)
            cf.CFDictionarySetValue(value, key(attribute), string)
        }
        cf.CFDictionarySetValue(value, key("kSecUseAuthenticationUI"), key("kSecUseAuthenticationUIFail"))
    }
    override suspend fun put(alias: String, secret: ByteArray) {
        require(secret.size <= 1_048_576) { "Secret is too large" }
        val ownedBytes = secret.copyOf()
        try { withContext(Dispatchers.IO) {
            Memory(ownedBytes.size.toLong().coerceAtLeast(1)).use { memory ->
                memory.write(0, ownedBytes, 0, ownedBytes.size)
                try { dictionary { attributes, owned ->
                    query(attributes, owned, alias)
                    val data = cf.CFDataCreate(null, memory, NativeLong(ownedBytes.size.toLong())); owned.add(data)
                    cf.CFDictionarySetValue(attributes, key("kSecValueData"), data)
                    val status = security.SecItemAdd(attributes, null)
                    if (status == -25299) dictionary { lookup, refs ->
                        query(lookup, refs, alias)
                        dictionary { update, _ ->
                            cf.CFDictionarySetValue(update, key("kSecValueData"), data)
                            check(security.SecItemUpdate(lookup, update) == 0) { "Keychain is unavailable or locked" }
                        }
                    } else check(status == 0) { "Keychain is unavailable or locked" }
                } } finally { memory.clear() }
            }
        } } finally { ownedBytes.fill(0) }
    }
    override suspend fun get(alias: String): ByteArray? = withContext(Dispatchers.IO) {
        dictionary { lookup, owned ->
            query(lookup, owned, alias)
            cf.CFDictionarySetValue(lookup, key("kSecReturnData"), cfLibrary.getGlobalVariableAddress("kCFBooleanTrue").getPointer(0))
            cf.CFDictionarySetValue(lookup, key("kSecMatchLimit"), key("kSecMatchLimitOne"))
            val result = PointerByReference()
            val status = security.SecItemCopyMatching(lookup, result)
            try {
                if (status == -25300) null else {
                    check(status == 0 && result.value != null) { "Keychain is unavailable or locked" }
                    val length = cf.CFDataGetLength(result.value).toLong()
                    require(length in 0..1_048_576)
                    if (length == 0L) ByteArray(0) else cf.CFDataGetBytePtr(result.value).getByteArray(0, length.toInt())
                }
            } finally { result.value?.let(cf::CFRelease) }
        }
    }
    override suspend fun contains(alias: String): Boolean = withSecret(alias) { it != null }
    override suspend fun delete(alias: String) = withContext(Dispatchers.IO) {
        dictionary { lookup, owned ->
            query(lookup, owned, alias)
            check(security.SecItemDelete(lookup) in setOf(0, -25300)) { "Keychain is unavailable or locked" }
        }
    }
}
