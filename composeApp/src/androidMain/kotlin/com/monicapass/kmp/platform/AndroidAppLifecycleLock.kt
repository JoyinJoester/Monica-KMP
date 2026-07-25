package com.monicapass.kmp.platform

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.activity.ComponentActivity
import android.os.Handler
import android.os.Looper

class AndroidAppLifecycleLock(
    private val activity: ComponentActivity,
) : AppLifecycleLock, DefaultLifecycleObserver {
    private var callback: (() -> Unit)? = null
    private var gracePeriodMillis = 30_000L
    private val handler = Handler(Looper.getMainLooper())
    private val lockRunnable = Runnable { callback?.invoke() }

    override fun attach(onBackground: () -> Unit) {
        callback = onBackground
        activity.lifecycle.addObserver(this)
    }

    override fun detach() {
        activity.lifecycle.removeObserver(this)
        handler.removeCallbacks(lockRunnable)
        callback = null
    }

    override fun onStop(owner: LifecycleOwner) {
        handler.removeCallbacks(lockRunnable)
        handler.postDelayed(lockRunnable, gracePeriodMillis)
    }

    override fun onStart(owner: LifecycleOwner) {
        handler.removeCallbacks(lockRunnable)
    }

    override fun updateGracePeriodMillis(gracePeriodMillis: Long) {
        this.gracePeriodMillis = gracePeriodMillis.coerceAtLeast(1L)
    }
}
