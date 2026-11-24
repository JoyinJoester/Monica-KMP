package com.monicapass.kmp.platform

import android.os.Looper
import android.view.Window
import android.view.WindowManager

actual fun setPlatformScreenCaptureProtection(window: Any, enabled: Boolean): Boolean {
    val androidWindow = window as? Window ?: return false
    check(Looper.myLooper() == Looper.getMainLooper()) { "Window protection must run on the main thread" }
    if (enabled) androidWindow.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    else androidWindow.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    return (androidWindow.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) == enabled
}
