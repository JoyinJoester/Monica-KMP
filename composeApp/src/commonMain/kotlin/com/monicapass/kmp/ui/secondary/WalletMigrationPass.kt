package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.components.SensitiveBarcodePreview
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopHeroContainer
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal fun VaultWalletPassTemplate.walletFields(): List<Pair<String, StringResource>> = when(this) {
    VaultWalletPassTemplate.MEMBERSHIP -> listOf("tier" to Res.string.migration_wallet_wallet_pass_tier, "website" to Res.string.migration_wallet_wallet_pass_website)
    VaultWalletPassTemplate.REWARDS -> listOf("tier" to Res.string.migration_wallet_wallet_pass_tier, "points" to Res.string.migration_wallet_wallet_pass_points, "pointsExpiry" to Res.string.migration_wallet_wallet_pass_points_expiry, "website" to Res.string.migration_wallet_wallet_pass_website)
    VaultWalletPassTemplate.TRAVEL -> listOf("serviceNumber" to Res.string.migration_wallet_wallet_pass_service, "origin" to Res.string.migration_wallet_wallet_pass_origin,
        "destination" to Res.string.migration_wallet_wallet_pass_destination, "departure" to Res.string.migration_wallet_wallet_pass_departure, "arrival" to Res.string.migration_wallet_wallet_pass_arrival,
        "terminal" to Res.string.migration_wallet_wallet_pass_terminal, "gate" to Res.string.migration_wallet_wallet_pass_gate, "seat" to Res.string.migration_wallet_wallet_pass_seat, "travelClass" to Res.string.migration_wallet_wallet_pass_class)
}

@Composable
internal fun WalletPassEditor(template: VaultWalletPassTemplate, data: VaultDocumentData, state: VaultAppState, onData: (VaultDocumentData) -> Unit) {
    val currentData by rememberUpdatedState(data)
    val currentChange by rememberUpdatedState(onData)
    if (template == VaultWalletPassTemplate.TRAVEL) {
        BoardingPassScanButton(data.boardingPassBarcode != null,
            onRemove = { currentChange(currentData.copy(boardingPassBarcode = null)) },
            scan = state::scanWalletBarcode,
            onScanned = { code ->
                val pass = WalletBoardingPassParser.parse(code.rawValue)
                if (state.isUnlocked && pass != null) currentChange(currentData.copy(boardingPassBarcode = code,
                    issuedBy = pass.carrier, documentNumber = pass.bookingReference, fullName = pass.passenger,
                    walletFields = currentData.walletFields + listOf("serviceNumber" to pass.serviceNumber, "origin" to pass.origin,
                        "destination" to pass.destination, "departure" to pass.departure, "seat" to pass.seat,
                        "travelClass" to pass.compartment).filter { it.second.isNotBlank() }))
            })
    }
    WalletMigrationInput(WalletMigrationField(Res.string.migration_wallet_wallet_pass_issuer, data.issuedBy, { onData(data.copy(issuedBy = it)) }))
    WalletMigrationInput(WalletMigrationField(if (template == VaultWalletPassTemplate.TRAVEL) Res.string.migration_wallet_wallet_pass_booking else Res.string.migration_wallet_wallet_pass_number, data.documentNumber, { onData(data.copy(documentNumber = it)) }))
    WalletMigrationInput(WalletMigrationField(if (template == VaultWalletPassTemplate.TRAVEL) Res.string.migration_wallet_wallet_pass_passenger else Res.string.migration_wallet_wallet_pass_holder, data.fullName, { onData(data.copy(fullName = it)) }))
    template.walletFields().forEach { (key, label) -> WalletMigrationInput(WalletMigrationField(label, data.walletFields[key].orEmpty(), { onData(data.copy(walletFields = data.walletFields + (key to it))) })) }
    WalletMigrationInput(WalletMigrationField(Res.string.migration_wallet_expiry_date_label, data.expiryDate, { onData(data.copy(expiryDate = it)) }))
    if (template == VaultWalletPassTemplate.TRAVEL && data.boardingPassBarcode != null) WalletPassCode(data)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun WalletPassCode(data: VaultDocumentData, onAddCode: (() -> Unit)? = null) {
    val template = VaultWalletPassTemplate.fromStored(data.walletTemplate) ?: return
    val travel = template == VaultWalletPassTemplate.TRAVEL
    if (!travel && data.documentNumber.isBlank()) return
    val code = data.boardingPassBarcode
    val missing = travel && code == null
    if (missing && onAddCode == null) return
    var open by remember(data) { mutableStateOf(false) }
    WalletCodeAction(stringResource(if (missing) Res.string.boarding_code_add else if (travel) Res.string.boarding_code_show else Res.string.wallet_pass_show_code),
        stringResource(if (missing) Res.string.boarding_code_missing else if (travel) Res.string.boarding_code_saved else Res.string.wallet_code_hint),
        if (missing) Icons.Default.QrCodeScanner else Icons.Default.QrCode2,
        modifier = Modifier.testTag(if (travel) "boarding_pass_show_code" else "wallet_pass_show_code"),
        onClick = { if (missing) onAddCode?.invoke() else open = true })
    if (open && travel && code != null) BoardingPassCodePage(code) { open = false }
    else if (open && !travel) {
        val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
        if (desktop) com.monicapass.kmp.ui.TrackDesktopModal()
        Dialog(onDismissRequest = { open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val colors = MaterialTheme.colorScheme
        if (desktop) {
            Surface(
                Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth(0.92f)
                    .heightIn(max = 680.dp)
                    .then(com.monicapass.kmp.ui.desktop.rememberDesktopEntrance(Unit, modal = true)),
                shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
                color = colors.surfaceContainerLow,
                shadowElevation = 16.dp,
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(Res.string.migration_wallet_field_action_show_barcode),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        )
                        IconButton(onClick = { open = false }) { Icon(MonicaIcons.Action.clear, stringResource(Res.string.migration_wallet_close)) }
                    }
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(Res.string.migration_wallet_wallet_pass_number), style = MaterialTheme.typography.titleMedium, color = colors.onSurfaceVariant)
                        SensitiveBarcodePreview(data.documentNumber, stringResource(Res.string.wallet_pass_show_code))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        FilledTonalButton(onClick = { open = false }, shapes = ButtonDefaults.shapes()) {
                            Text(stringResource(Res.string.migration_wallet_close))
                        }
                    }
                }
            }
        } else {
            Surface(Modifier.fillMaxSize(), color = colors.surface) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { open = false }) { Icon(MonicaIcons.Action.clear, stringResource(Res.string.migration_wallet_close)) }
                        Text(stringResource(Res.string.migration_wallet_field_action_show_barcode), style = MaterialTheme.typography.titleLarge)
                    }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                        Text(stringResource(Res.string.migration_wallet_wallet_pass_number), style = MaterialTheme.typography.titleMedium)
                        SensitiveBarcodePreview(data.documentNumber, stringResource(Res.string.wallet_pass_show_code))
                    }
                }
            }
        }
        }
    }
}

@Composable
internal fun BoardingPassScanButton(hasCode: Boolean, onRemove: () -> Unit,
    scan: suspend () -> VaultBoardingPassBarcode?, onScanned: (VaultBoardingPassBarcode) -> Unit) {
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val currentScan by rememberUpdatedState(scan)
    val currentScanned by rememberUpdatedState(onScanned)
    WalletCodeAction(stringResource(if (hasCode) Res.string.boarding_code_rescan else Res.string.wallet_pass_scan_boarding_pass),
        stringResource(if (hasCode) Res.string.boarding_code_draft_hint else Res.string.wallet_pass_scan_boarding_pass_hint),
        Icons.Default.QrCodeScanner, Modifier.testTag("wallet_pass_scan_boarding_pass"), enabled = !scanning,
        onClick = {
            if (!scanning) {
                scanning = true; failed = false
                scope.launch {
                    try { currentScan()?.let(currentScanned) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { failed = true }
                    finally { scanning = false }
                }
            }
        })
    if (failed) Text(stringResource(Res.string.boarding_code_unavailable), color = MaterialTheme.colorScheme.error)
    if (hasCode) TextButton(onClick = onRemove, enabled = !scanning, modifier = Modifier.testTag("boarding_pass_remove_code")) {
        Icon(Icons.Default.DeleteOutline, null); Spacer(Modifier.width(8.dp)); Text(stringResource(Res.string.boarding_code_remove))
    }
}

@Composable
private fun WalletCodeAction(title: String, supporting: String, icon: ImageVector, modifier: Modifier = Modifier,
    enabled: Boolean = true, onClick: () -> Unit) {
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    if (desktop) {
        Surface(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.fillMaxWidth(),
            shape = DesktopExpressive.pane,
            color = colors.surfaceContainerLow,
        ) {
            Row(
                Modifier.fillMaxWidth().desktopHeroContainer(DesktopExpressive.pane)
                    .padding(16.dp).heightIn(min = 52.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(shape = RoundedCornerShape(14.dp), color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
                    Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(24.dp)) }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                    Text(supporting, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(20.dp), tint = colors.primary)
            }
        }
        return
    }
    Surface(onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp),
        color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
        Row(Modifier.padding(16.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Surface(shape = RoundedCornerShape(18.dp), color = colors.primary, contentColor = colors.onPrimary) {
                Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(28.dp)) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(supporting, style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(20.dp))
        }
    }
}
