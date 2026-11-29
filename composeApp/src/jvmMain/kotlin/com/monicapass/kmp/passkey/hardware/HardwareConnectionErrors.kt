package com.monicapass.kmp.passkey.hardware

import java.io.IOException

internal class NoSecurityKey : IOException()
internal class MultipleSecurityKeys : IOException()
internal class SecurityKeyAccessDenied : IOException()
