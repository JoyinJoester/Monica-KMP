package com.monicapass.kmp.platform

import androidx.compose.runtime.Composable

/** Hosts native scanning inside the current app theme and authenticated composition. */
@Composable
internal expect fun PlatformScannerHost(scanner: QrScanner)
