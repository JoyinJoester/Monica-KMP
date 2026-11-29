package com.monicapass.kmp.passkey.hardware

import com.sun.jna.*
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary

// Layouts from microsoft/webauthn.h. DWORD/LONG/BOOL are always 32-bit, pointers follow the process ABI.

@Structure.FieldOrder("version", "id", "name", "icon")
internal open class RpInfo(pointer: Pointer? = null) : Structure(pointer) {
    @JvmField var version: Int = 1
    @JvmField var id: WString? = null
    @JvmField var name: WString? = null
    @JvmField var icon: WString? = null
}

@Structure.FieldOrder("version", "idSize", "id", "name", "icon", "displayName")
internal open class UserInfo(pointer: Pointer? = null) : Structure(pointer) {
    @JvmField var version: Int = 1
    @JvmField var idSize: Int = 0
    @JvmField var id: Pointer? = null
    @JvmField var name: WString? = null
    @JvmField var icon: WString? = null
    @JvmField var displayName: WString? = null
}

@Structure.FieldOrder("version", "size", "data", "algorithm")
internal open class ClientData(pointer: Pointer? = null) : Structure(pointer) {
    @JvmField var version: Int = 1
    @JvmField var size: Int = 0
    @JvmField var data: Pointer? = null
    @JvmField var algorithm: WString? = WString("SHA-256")
}

@Structure.FieldOrder("version", "type", "algorithm")
internal open class CoseParam(pointer: Pointer? = null) : Structure(pointer) {
    @JvmField var version: Int = 1
    @JvmField var type: WString? = WString("public-key")
    @JvmField var algorithm: Int = -7
}

@Structure.FieldOrder("count", "data")
internal open class CountPointer(pointer: Pointer? = null) : Structure(pointer) {
    @JvmField var count: Int = 0
    @JvmField var data: Pointer? = null
}

@Structure.FieldOrder("version", "size", "id", "type")
internal open class NativeCredential(pointer: Pointer? = null) : Structure(pointer) {
    @JvmField var version: Int = 1
    @JvmField var size: Int = 0
    @JvmField var id: Pointer? = null
    @JvmField var type: WString? = WString("public-key")
}

@Structure.FieldOrder("version", "timeout", "credentials", "extensions", "attachment", "residentRequired", "verification", "attestation", "flags", "cancellation", "excludeList", "enterprise", "largeBlob", "residentPreferred")
internal open class MakeOptions(pointer: Pointer? = null) : Structure(pointer) {
    @JvmField var version: Int = 4
    @JvmField var timeout: Int = 120000
    @JvmField var credentials: CountPointer = CountPointer()
    @JvmField var extensions: CountPointer = CountPointer()
    @JvmField var attachment: Int = 2
    @JvmField var residentRequired: Int = 0
    @JvmField var verification: Int = 2
    @JvmField var attestation: Int = 1
    @JvmField var flags: Int = 0
    @JvmField var cancellation: Pointer? = null
    @JvmField var excludeList: Pointer? = null
    @JvmField var enterprise: Int = 0
    @JvmField var largeBlob: Int = 0
    @JvmField var residentPreferred: Int = 0
}

@Structure.FieldOrder("version", "timeout", "credentials", "extensions", "attachment", "verification", "flags", "appId", "appIdUsed", "cancellation")
internal open class GetOptions(pointer: Pointer? = null) : Structure(pointer) {
    @JvmField var version: Int = 3
    @JvmField var timeout: Int = 120000
    @JvmField var credentials: CountPointer = CountPointer()
    @JvmField var extensions: CountPointer = CountPointer()
    @JvmField var attachment: Int = 2
    @JvmField var verification: Int = 2
    @JvmField var flags: Int = 0
    @JvmField var appId: WString? = null
    @JvmField var appIdUsed: Pointer? = null
    @JvmField var cancellation: Pointer? = null
}

@Structure.FieldOrder("version", "format", "authSize", "authData", "attSize", "attData", "decodeType", "decoded", "objectSize", "attestationObject", "idSize", "id")
internal open class NativeAttestation(pointer: Pointer? = null) : Structure(pointer) {
    @JvmField var version: Int = 0
    @JvmField var format: Pointer? = null
    @JvmField var authSize: Int = 0
    @JvmField var authData: Pointer? = null
    @JvmField var attSize: Int = 0
    @JvmField var attData: Pointer? = null
    @JvmField var decodeType: Int = 0
    @JvmField var decoded: Pointer? = null
    @JvmField var objectSize: Int = 0
    @JvmField var attestationObject: Pointer? = null
    @JvmField var idSize: Int = 0
    @JvmField var id: Pointer? = null
}

@Structure.FieldOrder("version", "authSize", "authData", "signatureSize", "signature", "credential", "userSize", "user")
internal open class NativeAssertion(pointer: Pointer? = null) : Structure(pointer) {
    @JvmField var version: Int = 0
    @JvmField var authSize: Int = 0
    @JvmField var authData: Pointer? = null
    @JvmField var signatureSize: Int = 0
    @JvmField var signature: Pointer? = null
    @JvmField var credential: NativeCredential = NativeCredential()
    @JvmField var userSize: Int = 0
    @JvmField var user: Pointer? = null
}

internal interface WebAuthnLibrary : StdCallLibrary {
    fun WebAuthNGetApiVersionNumber(): Int
    fun WebAuthNGetCancellationId(id: Pointer): Int
    fun WebAuthNCancelCurrentOperation(id: Pointer): Int
    fun WebAuthNAuthenticatorMakeCredential(window: HWND?, rp: RpInfo, user: UserInfo, params: CountPointer,
        client: ClientData, options: MakeOptions, result: PointerByReference): Int
    fun WebAuthNAuthenticatorGetAssertion(window: HWND?, rp: WString, client: ClientData, options: GetOptions,
        result: PointerByReference): Int
    fun WebAuthNFreeCredentialAttestation(result: Pointer)
    fun WebAuthNFreeAssertion(result: Pointer)
}
