package com.monicapass.kmp.exchange

/** Existing Android database ZIP layout; platform vault files and hardware key handles are not portable. */
expect fun encodeAndroidArchive(data: PortableVaultData): ByteArray
