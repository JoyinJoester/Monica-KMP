package com.monicapass.kmp.exchange

import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.kmp_import_file_too_large
import monica_kmp.composeapp.generated.resources.kmp_import_read_failed
import org.jetbrains.compose.resources.getString

internal suspend fun localizedExchangeReadError(failure: Exception): String = when (failure) {
    is ExchangeFileTooLargeException -> getString(
        Res.string.kmp_import_file_too_large,
        failure.maxBytes / ExchangeReadLimits.MEBIBYTE,
    )
    else -> getString(Res.string.kmp_import_read_failed)
}
