package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.MonicaExposedDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WalletBankPrimaryFields(bank: VaultBankCardData, onChange: (VaultBankCardData) -> Unit, state: VaultAppState) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        WalletMigrationInput(WalletMigrationField(Res.string.migration_wallet_bank_name, bank.bankName, { onChange(bank.copy(bankName = it)) }), icon = Icons.Default.AccountBalance)
        WalletMigrationInput(WalletMigrationField(Res.string.migration_wallet_bank_branch, bank.bankBranch, { onChange(bank.copy(bankBranch = it)) }), icon = Icons.Default.AccountBalance)
        var expanded by remember { mutableStateOf(false) }
        ExposedDropdownMenuBox(expanded, { expanded = it }) {
            TextField(walletCardTypeText(bank.cardType), {}, readOnly = true, label = { Text(stringResource(Res.string.migration_wallet_card_type)) },
                textStyle = MaterialTheme.typography.bodyMedium,
                leadingIcon = { Icon(MonicaIcons.Navigation.wallet, null) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
                colors = TextFieldDefaults.colors(focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent, unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent))
            MonicaExposedDropdownMenu(expanded, { expanded = false }) {
                listOf(VaultCardType.DEBIT, VaultCardType.CREDIT, VaultCardType.PREPAID).forEach { type ->
                    MonicaDropdownMenuItem(text = { Text(walletCardTypeText(type)) }, onClick = { onChange(bank.copy(cardType = type)); expanded = false },
                        selected = bank.cardType == type)
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            WalletMigrationInput(WalletMigrationField(Res.string.migration_wallet_card_number, bank.cardNumber, { onChange(bank.copy(cardNumber = it.filter { c -> c in '0'..'9' }.take(19))) }, hidden = true), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            WalletCommonNameInput(WalletMigrationField(Res.string.migration_wallet_cardholder_name, bank.cardholderName, { onChange(bank.copy(cardholderName = it)) }), state)
            WalletPaymentExpiryField(
                value = if (bank.expiryYear.isEmpty()) bank.expiryMonth else "${bank.expiryMonth}/${bank.expiryYear}",
                onValueChange = { input ->
                    onChange(bank.copy(expiryMonth = input.substringBefore('/'), expiryYear = input.substringAfter('/', "")))
                },
            )
            WalletMigrationInput(WalletMigrationField(Res.string.migration_wallet_cvv, bank.cvv, { onChange(bank.copy(cvv = it.filter { c -> c in '0'..'9' }.take(4))) }, hidden = true), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
    }
}

@Composable
private fun walletCardTypeText(type: VaultCardType): String = stringResource(when(type) {
    VaultCardType.DEBIT -> Res.string.migration_wallet_debit_card
    VaultCardType.CREDIT -> Res.string.migration_wallet_credit_card
    VaultCardType.PREPAID -> Res.string.migration_wallet_prepaid_card
})

