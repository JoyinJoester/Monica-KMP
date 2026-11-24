package com.monicapass.kmp.passkey

import android.content.Context
import androidx.credentials.provider.CallingAppInfo
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object AndroidPasskeyOrigin {
    internal fun isStillInstalled(context: Context, caller: AndroidCallerIdentity): Boolean = runCatching {
        val current = context.packageManager.getPackageInfo(caller.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
            ?: return@runCatching false
        val certificates = current.apkContentsSigners.map { it.toByteArray() }
        AndroidCallerIdentity.checked(caller.packageName, certificates, certificates).key == caller.key
    }.getOrDefault(false)

    /** Request JSON cannot supply an authoritative origin. */
    internal suspend fun resolveAssociation(context: Context, rpId: String, callingAppInfo: CallingAppInfo?): AndroidPasskeyAssociation = withContext(Dispatchers.IO) {
        val info = requireNotNull(callingAppInfo) { "Missing calling application identity" }
        val installed = context.packageManager.getPackageInfo(info.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
            ?: error("Calling application has no signing identity")
        val identity = AndroidCallerIdentity.checked(info.packageName,
            info.signingInfo.apkContentsSigners.map { it.toByteArray() }, installed.apkContentsSigners.map { it.toByteArray() })
        val association = if (info.isOriginPopulated()) {
            val pins = context.assets.open("passkey_privileged_apps.json").bufferedReader().use { it.readText() }
            AndroidPasskeyAssociation.browser(identity, requireNotNull(info.getOrigin(pins)), rpId, pins)
        } else {
            AndroidPasskeyAssociation.nativeApp(identity, rpId, AndroidAssetLinks.fetch(rpId))
        }
        // Package replacement while DAL is fetched invalidates this proof.
        val current = context.packageManager.getPackageInfo(info.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
            ?: error("Calling application disappeared")
        AndroidCallerIdentity.checked(info.packageName, info.signingInfo.apkContentsSigners.map { it.toByteArray() },
            current.apkContentsSigners.map { it.toByteArray() })
        association
    }
}
