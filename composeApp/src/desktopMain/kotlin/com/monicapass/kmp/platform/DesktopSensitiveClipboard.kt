package com.monicapass.kmp.platform

import java.awt.Toolkit
import java.awt.datatransfer.Clipboard
import java.awt.datatransfer.ClipboardOwner
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.ensureActive

class DesktopSensitiveClipboard(
    private val clipboard: Clipboard = Toolkit.getDefaultToolkit().systemClipboard,
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor(DaemonThreadFactory),
) : SensitiveClipboard {
    private val lock = Any()
    private var currentToken: String? = null
    private var expiry: ScheduledFuture<*>? = null

    override suspend fun copySensitive(text: String, expiresAfterMillis: Long) {
        publish(text, expiresAfterMillis) { true }
    }

    override suspend fun copySensitiveIfCurrent(text: String, expiresAfterMillis: Long, current: () -> Boolean): Boolean {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        return publish(text, expiresAfterMillis, current)
    }

    private fun publish(text: String, expiresAfterMillis: Long, current: () -> Boolean): Boolean {
        val token = UUID.randomUUID().toString()
        val transferable = OwnedTransferable(text, token)
        synchronized(lock) {
            if (!current()) return false
            expiry?.cancel(false)
            currentToken = token
            clipboard.setContents(transferable, OwnershipLost)
            expiry = if (expiresAfterMillis > 0L) {
                scheduler.schedule({ clearIfOwned(token) }, expiresAfterMillis, TimeUnit.MILLISECONDS)
            } else {
                null
            }
            return true
        }
    }

    override fun clearOwned() {
        val token = synchronized(lock) { currentToken } ?: return
        clearIfOwned(token)
    }

    override fun close() {
        clearOwned()
        synchronized(lock) {
            expiry?.cancel(false)
            expiry = null
            currentToken = null
        }
        scheduler.shutdownNow()
    }

    private fun clearIfOwned(token: String) {
        synchronized(lock) {
            if (currentToken != token) return
            try {
                val value = clipboard.getContents(null)
                val actual = if (value.isDataFlavorSupported(TOKEN_FLAVOR)) {
                    value.getTransferData(TOKEN_FLAVOR) as? String
                } else null
                if (actual != token) return
                clipboard.setContents(StringSelection(""), null)
                currentToken = null
                expiry = null
            } catch (_: IllegalStateException) {
                // Another process owns the clipboard; ownership-safe clearing must fail closed.
            } catch (_: UnsupportedFlavorException) {
                // The clipboard changed while it was being inspected.
            } catch (_: java.io.IOException) {
                // The clipboard changed while it was being inspected.
            }
        }
    }

    private object OwnershipLost : ClipboardOwner {
        override fun lostOwnership(clipboard: Clipboard?, contents: Transferable?) = Unit
    }

    private class OwnedTransferable(
        private val text: String,
        private val token: String,
    ) : Transferable {
        override fun getTransferDataFlavors(): Array<DataFlavor> = arrayOf(
            DataFlavor.stringFlavor,
            TOKEN_FLAVOR,
        )

        override fun isDataFlavorSupported(flavor: DataFlavor): Boolean =
            flavor == DataFlavor.stringFlavor || flavor == TOKEN_FLAVOR

        override fun getTransferData(flavor: DataFlavor): Any = when {
            flavor == DataFlavor.stringFlavor -> text
            flavor == TOKEN_FLAVOR -> token
            else -> throw UnsupportedFlavorException(flavor)
        }
    }

    private object DaemonThreadFactory : ThreadFactory {
        override fun newThread(runnable: Runnable): Thread = Thread(runnable, "monica-clipboard-expiry").apply {
            isDaemon = true
        }
    }

    private companion object {
        val TOKEN_FLAVOR = DataFlavor("application/x-monica-clipboard-token;class=java.lang.String")
    }
}
