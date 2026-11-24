package com.monicapass.kmp.platform

import android.content.ClipData
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AndroidExternalAttachmentGateway(activity: ComponentActivity) : ExternalAttachmentGateway by
    LeasedExternalAttachmentGateway(
        cacheDirectory = activity.cacheDir,
        launchFile = { file, name, mimeType, isCurrent ->
            withContext(Dispatchers.Main.immediate) {
                if (!isCurrent()) false else {
                    val displayName = name.substringAfterLast('/').substringAfterLast('\\')
                        .filterNot { it.code < 32 }.take(200).ifBlank { "attachment" }
                    val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.attachment-preview", file, displayName)
                    activity.startActivity(Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, mimeType)
                        clipData = ClipData.newRawUri(displayName, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    })
                    true
                }
            }
        },
        revokeFile = { file ->
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.attachment-preview", file)
            activity.revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        },
    )
