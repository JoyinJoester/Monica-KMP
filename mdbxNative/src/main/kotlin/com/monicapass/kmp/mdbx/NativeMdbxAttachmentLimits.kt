package com.monicapass.kmp.mdbx

/** Android NativeApiTokenAssets boundary; each move may create and retire 128 immutable assets. */
object NativeMdbxAttachmentLimits {
    const val MAX_COUNT = 128
    const val MAX_COMMANDS = MAX_COUNT * 2
    const val MAX_BYTES = 64L * 1024 * 1024
}
