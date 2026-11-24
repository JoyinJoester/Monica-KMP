package com.monicapass.kmp.ui.password

import androidx.compose.runtime.Composable
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.ui.components.SensitiveBarcodePreview
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Android barcode entries store their payload in password; KMP also has an explicit payload field. */
@Composable
internal fun PasswordBarcodeDetail(entry: VaultEntry) {
    val payload = entry.barcodePayload.ifEmpty { entry.password }
    val label = stringResource(Res.string.barcode_payload_label)
    PasswordDetailSurface {
        SensitiveBarcodePreview(payload, label, tagPrefix = "password_barcode")
        PasswordDetailField(label, payload)
    }
}
