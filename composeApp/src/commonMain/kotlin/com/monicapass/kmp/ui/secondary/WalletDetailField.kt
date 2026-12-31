package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.desktop.isDesktopUi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Store
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.ui.components.SensitiveDetailField
import com.monicapass.kmp.ui.components.SensitiveFieldTile
import com.monicapass.kmp.ui.components.connectedRowShape
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal fun walletCardSuffix(number: String): String {
    val digits = number.filter(Char::isDigit)
    return if (digits.length > 4) "•••• ${digits.takeLast(4)}" else "••••"
}

@Composable
internal fun WalletBankNumberField(number: String, tile: SensitiveFieldTile? = null) {
    if (number.isBlank()) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale
        val stacked = scale > 1.25f || maxWidth < 332.dp
        val maskWidth = if (tile != null) 260.dp * scale else 210.dp * scale + (if (stacked) 12.dp else 150.dp)
        val shortMask = maxWidth < maskWidth || number.count(Char::isDigit) <= 4
        SensitiveDetailField(
            stringResource(Res.string.migration_wallet_card_number),
            number.chunked(4).joinToString(" "), hidden = true, copyValue = number,
            maskedValue = if (shortMask) walletCardSuffix(number) else maskBankCardNumberForPreview(number),
            tile = tile,
        )
    }
}

private data class WalletDetailValue(
    val label: StringResource,
    val value: String,
    val icon: ImageVector,
    val hidden: Boolean = false,
)

@Composable
internal fun WalletPrimaryDetails(
    item: VaultSecureItem,
    template: VaultWalletPassTemplate?,
    wide: Boolean,
    face: @Composable () -> Unit,
) {
    val bank = item.bankCard
    val document = item.document
    val calendar = Icons.Default.CalendarToday
    if (bank != null) {
        val expiry = listOf(bank.expiryMonth, bank.expiryYear).filter(String::isNotBlank).joinToString("/")
        WalletHighlights(
            WalletDetailValue(Res.string.migration_wallet_card_number, bank.cardNumber, MonicaIcons.Navigation.wallet, hidden = true),
            listOf(
                WalletDetailValue(Res.string.expiry_date, expiry, calendar),
                WalletDetailValue(Res.string.migration_wallet_cvv, bank.cvv, MonicaIcons.Navigation.passwords, hidden = true),
            ),
            wide, face,
        )
        WalletDetailRows(
            stringResource(Res.string.card_details), MonicaIcons.Navigation.wallet,
            listOf(
                WalletDetailValue(Res.string.card_holder, bank.cardholderName, MonicaIcons.Field.account),
                WalletDetailValue(Res.string.migration_wallet_bank_name, bank.bankName, Icons.Default.AccountBalance),
                WalletDetailValue(Res.string.migration_wallet_bank_branch, bank.bankBranch, Icons.Default.Store),
            ),
        )
    } else if (document != null) {
        val numberLabel = when (template) {
            null -> Res.string.migration_wallet_document_number
            VaultWalletPassTemplate.TRAVEL -> Res.string.migration_wallet_wallet_pass_booking
            else -> Res.string.migration_wallet_wallet_pass_number
        }
        WalletHighlights(
            WalletDetailValue(numberLabel, document.documentNumber, MonicaIcons.Field.identityDocument, hidden = template == null),
            listOf(
                WalletDetailValue(Res.string.migration_wallet_issued_date, document.issuedDate, calendar),
                WalletDetailValue(Res.string.migration_wallet_expiry_date_label, document.expiryDate, calendar),
            ),
            wide, face,
        )
        if (template != null) {
            val holderLabel = if (template == VaultWalletPassTemplate.TRAVEL) Res.string.migration_wallet_wallet_pass_passenger
                else Res.string.migration_wallet_wallet_pass_holder
            WalletDetailRows(
                stringResource(Res.string.migration_wallet_section_basic_info), MonicaIcons.Field.identityDocument,
                buildList {
                    add(WalletDetailValue(Res.string.migration_wallet_wallet_pass_issuer, document.issuedBy, Icons.Default.AccountBalance))
                    add(WalletDetailValue(holderLabel, document.fullName, MonicaIcons.Field.account))
                    template.walletFields().forEach { (key, label) ->
                        add(WalletDetailValue(label, document.walletFields[key].orEmpty(), MonicaIcons.Field.document))
                    }
                },
            )
        }
    } else face()
}

private val outerCorner = 24.dp
private val innerCorner = 6.dp
private val tileGap = 3.dp

@Composable
private fun WalletHighlights(
    number: WalletDetailValue,
    metrics: List<WalletDetailValue>,
    wide: Boolean,
    face: @Composable () -> Unit,
) {
    val visible = metrics.filter { it.value.isNotBlank() }
    val hasFields = number.value.isNotBlank() || visible.isNotEmpty()
    if (wide && hasFields) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(.46f)) { face() }
            Box(Modifier.weight(.54f)) { WalletHighlightFields(number, visible) }
        }
    } else {
        face()
        if (hasFields) WalletHighlightFields(number, visible)
    }
}

@Composable
private fun WalletHighlightFields(number: WalletDetailValue, visible: List<WalletDetailValue>) {
    val hasNumber = number.value.isNotBlank()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val desktop = isDesktopUi
        val paired = visible.size == 2 && maxWidth >= (if (desktop) 492.dp else 320.dp) && LocalDensity.current.fontScale <= 1.25f
        val color = MaterialTheme.colorScheme.surfaceContainerHigh
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(tileGap)) {
            if (hasNumber) {
                Surface(shape = connectedRowShape(true, visible.isEmpty(), outerCorner, innerCorner), color = color) {
                    Box(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                        val tile = SensitiveFieldTile(number.icon, prominent = true)
                        if (number.label == Res.string.migration_wallet_card_number) {
                            WalletBankNumberField(number.value, tile)
                        } else {
                            SensitiveDetailField(stringResource(number.label), number.value, number.hidden, tile = tile)
                        }
                    }
                }
            }
            if (paired) {
                val top = if (hasNumber) innerCorner else outerCorner
                // Draw both surfaces at the taller metric's height, including wrapped labels and values.
                Box(Modifier.fillMaxWidth()) {
                    Row(Modifier.matchParentSize(), horizontalArrangement = Arrangement.spacedBy(tileGap)) {
                        val half = Modifier.weight(1f).fillMaxHeight()
                        Spacer(half.background(color, RoundedCornerShape(top, innerCorner, innerCorner, outerCorner)))
                        Spacer(half.background(color, RoundedCornerShape(innerCorner, top, outerCorner, innerCorner)))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(tileGap)) {
                        visible.forEach { field -> WalletMetric(field, Modifier.weight(1f).heightIn(min = if (desktop) 84.dp else 122.dp)) }
                    }
                }
            } else {
                visible.forEachIndexed { index, field ->
                    val shape = connectedRowShape(!hasNumber && index == 0, index == visible.lastIndex, outerCorner, innerCorner)
                    WalletMetric(field, Modifier.fillMaxWidth().background(color, shape))
                }
            }
        }
    }
}

@Composable
private fun WalletMetric(field: WalletDetailValue, modifier: Modifier) {
    SensitiveDetailField(
        stringResource(field.label), field.value, field.hidden,
        modifier = modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        tile = SensitiveFieldTile(field.icon),
    )
}

@Composable
internal fun WalletAdditionalDetails(section: String, title: StringResource, fields: List<WalletMigrationField>) {
    val icon = when (section) {
        "name_parts", "contact", "home_contact", "work_contact" -> MonicaIcons.Field.account
        "address", "address_extra", "billing" -> MonicaIcons.Field.source
        "identity" -> MonicaIcons.Field.identityDocument
        else -> MonicaIcons.Field.document
    }
    val rows = fields.mapNotNull { field ->
        if (field.value.isBlank()) return@mapNotNull null
        if (section == "primary" && field.label in listOf(Res.string.migration_wallet_document_number,
                Res.string.migration_wallet_issued_date, Res.string.migration_wallet_expiry_date_label)) return@mapNotNull null
        val value = if (section == "billing") formatWalletBillingAddress(field.value) else field.value
        WalletDetailValue(field.label, value, icon, field.hidden)
    }
    WalletDetailRows(stringResource(title), icon, rows)
}

@Composable
private fun WalletDetailRows(title: String, icon: ImageVector, fields: List<WalletDetailValue>) {
    val visible = fields.filter { it.value.isNotBlank() }
    if (visible.isEmpty()) return
    WalletDetailSectionHeader(title, icon) {
        visible.forEachIndexed { index, field ->
            key(field.label) {
                Surface(
                    shape = connectedRowShape(index == 0, index == visible.lastIndex, outer = 24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(36.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center) {
                            Icon(field.icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                        SensitiveDetailField(stringResource(field.label), field.value, hidden = field.hidden, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
internal fun WalletDetailSectionHeader(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.padding(horizontal = 4.dp).semantics { heading() },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp), content = content)
    }
}
