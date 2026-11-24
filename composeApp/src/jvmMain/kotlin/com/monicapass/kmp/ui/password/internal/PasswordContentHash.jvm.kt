package com.monicapass.kmp.ui.password

import java.security.MessageDigest
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal actual fun passwordContentSha256(bytes: ByteArray): ByteArray =
    MessageDigest.getInstance("SHA-256").digest(bytes)

internal actual fun passwordTimestampLabel(epochMillis: Long, dateOnly: Boolean): String =
    if (epochMillis <= 0) "—" else if (dateOnly) SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(epochMillis))
    else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(epochMillis))
