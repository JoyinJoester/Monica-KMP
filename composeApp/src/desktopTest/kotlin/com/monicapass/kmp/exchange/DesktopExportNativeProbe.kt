package com.monicapass.kmp.exchange

import java.awt.BorderLayout
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE
import java.time.Instant
import java.util.Locale
import javax.swing.JButton
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.SwingUtilities
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Manual native picker fixture. Uses production gateway; never opens an application vault. */
object DesktopExportNativeProbe {
    @JvmStatic fun main(args: Array<String>) {
        require(args.size == 1)
        val directory = Path.of(args[0]).toAbsolutePath().normalize()
        require(Files.isDirectory(directory) && directory.fileName.toString() == "native-fixture")
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val log = directory.resolve("probe-events.txt")
        fun record(value: String) { Files.writeString(log, "${Instant.now()} $value\n", CREATE, APPEND) }
        SwingUtilities.invokeLater {
            val frame = JFrame("Monica synthetic export picker probe")
            val status = JLabel("Synthetic files only; application vault is not opened.")
            val button = JButton("Export synthetic CSV")
            val gateway = DesktopExchangeFileGateway(frame) {
                DesktopExportFileChooser().apply { currentDirectory = directory.toFile() }
            }
            button.addActionListener {
                button.isEnabled = false
                status.text = "Picker open"
                record("OPEN")
                scope.launch {
                    val result = try {
                        gateway.save(ExchangeSaveRequest("synthetic.csv", "title,value\nSynthetic,export-only\n".toByteArray(), "text/csv"))
                            ?.let { "SAVED $it" } ?: "CANCELLED"
                    } catch (cancelled: CancellationException) {
                        "CANCELLED"
                    } catch (failure: Exception) {
                        "FAILED ${failure.message}"
                    }
                    record(result)
                    SwingUtilities.invokeLater { status.text = result; button.isEnabled = true }
                }
            }
            frame.add(button, BorderLayout.CENTER)
            frame.add(status, BorderLayout.SOUTH)
            frame.defaultCloseOperation = JFrame.DISPOSE_ON_CLOSE
            frame.addWindowListener(object : WindowAdapter() {
                override fun windowClosed(event: WindowEvent) { scope.cancel(); record("CLOSED") }
            })
            frame.setSize(650, 200)
            frame.setLocationRelativeTo(null)
            frame.isVisible = true
            record("READY")
        }
    }
}
