package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultSecureItem
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal fun walletExpiryDate(item: VaultSecureItem): LocalDate? {
    if (item.isDeleted || item.isArchived) return null
    item.bankCard?.let { card ->
        val month = card.expiryMonth.trim().toIntOrNull() ?: return null
        val year = card.expiryYear.trim()
        if (year.length !in setOf(2, 4) || year.any { !it.isDigit() } || month !in 1..12) return null
        val fullYear = year.toInt() + if (year.length == 2) 2000 else 0
        return YearMonth.of(fullYear, month).atEndOfMonth()
    }
    val date = item.document?.expiryDate?.trim()?.replace('/', '-') ?: return null
    return runCatching { LocalDate.parse(date, if (date.length == 8 && '-' !in date)
        DateTimeFormatter.BASIC_ISO_DATE else DateTimeFormatter.ISO_LOCAL_DATE) }.getOrNull()
}

@Composable
internal fun WalletExpiryNotice(items: List<VaultSecureItem>, open: (String) -> Unit) {
    val today by produceState(LocalDate.now()) {
        while (true) {
            delay(60_000)
            value = LocalDate.now()
        }
    }
    val due = remember(items, today) {
        val limit = today.plusDays(30)
        items.mapNotNull { item -> walletExpiryDate(item)?.takeIf { it <= limit }?.let { item to it } }
            .sortedBy { it.second }
    }
    if (due.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    val expired = due.count { it.second < today }
    val past = stringResource(Res.string.wallet_expired)
    val soon = stringResource(Res.string.wallet_due_soon)
    FilledTonalButton(onClick = { expanded = true }, modifier = Modifier.padding(horizontal = 12.dp)) {
        Text(listOfNotNull(if (expired > 0) past + " · " + expired else null,
            if (due.size > expired) soon + " · " + (due.size - expired) else null).joinToString("    "))
    }
    if (expanded) AlertDialog(onDismissRequest = { expanded = false }, title = { Text(stringResource(Res.string.expiry_date)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                items(due, key = { it.first.id }) { (item, date) ->
                    TextButton(onClick = { expanded = false; open(item.id) }) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(item.title)
                            Text((if (date < today) past else soon) + " · " + date,
                                color = if (date < today) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { expanded = false }) { Text(stringResource(Res.string.close)) } })
}
