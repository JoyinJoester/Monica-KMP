package com.monicapass.kmp.ui.platform

import androidx.compose.runtime.staticCompositionLocalOf
import com.monicapass.kmp.platform.ExternalAttachmentGateway
import com.monicapass.kmp.platform.UnavailableExternalAttachmentGateway

val LocalExternalAttachmentGateway = staticCompositionLocalOf<ExternalAttachmentGateway> { UnavailableExternalAttachmentGateway }
