package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultSecureItem
import java.time.DateTimeException
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.delay
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private val numericDate = Regex("""([0-9]{4})([-/.])([0-9]{1,2})\2([0-9]{1,2})""")
private val chineseDate = Regex("""([0-9]{4})年([0-9]{1,2})月([0-9]{1,2})日""")
private val compactDate = Regex("""([0-9]{4})([0-9]{2})([0-9]{2})""")
private const val warningDays = 30L

internal fun walletExpiryDate(item: VaultSecureItem): LocalDate? {
    if (item.isDeleted || item.isArchived) return null
    item.bankCard?.let { card ->
        val month = card.expiryMonth.trim()
        val year = card.expiryYear.trim()
        if (month.length !in 1..2 || (year.length != 2 && year.length != 4) ||
            month.any { it !in '0'..'9' } || year.any { it !in '0'..'9' }) return null
        val fullYear = year.toInt() + if (year.length == 2) 2000 else 0
        if (fullYear == 0 || month.toInt() !in 1..12) return null
        return YearMonth.of(fullYear, month.toInt()).atEndOfMonth()
    }
    val raw = item.document?.expiryDate?.trim() ?: return null
    // Older desktop imports also use an undelimited yyyyMMdd date.
    val parts = numericDate.matchEntire(raw)?.groupValues?.let { listOf(it[1], it[3], it[4]) }
        ?: chineseDate.matchEntire(raw)?.destructured?.toList()
        ?: compactDate.matchEntire(raw)?.destructured?.toList() ?: return null
    val (year, month, day) = parts.map(String::toInt)
    if (year == 0) return null
    return try { LocalDate.of(year, month, day) } catch (_: DateTimeException) { null }
}

internal enum class WalletExpiryStatus(val label: StringResource) {
    EXPIRED(Res.string.wallet_expired), TODAY(Res.string.wallet_expiry_today),
    SOON(Res.string.wallet_expiry_soon), VALID(Res.string.wallet_expiry_valid),
}

internal fun walletExpiryStatus(expiry: LocalDate, today: LocalDate): WalletExpiryStatus =
    when (ChronoUnit.DAYS.between(today, expiry)) {
        in Long.MIN_VALUE until 0L -> WalletExpiryStatus.EXPIRED
        0L -> WalletExpiryStatus.TODAY
        in 1L..warningDays -> WalletExpiryStatus.SOON
        else -> WalletExpiryStatus.VALID
    }

@Composable
internal fun rememberWalletToday(): LocalDate {
    val today by produceState(LocalDate.now()) {
        while (true) {
            delay(60_000)
            value = LocalDate.now()
        }
    }
    return today
}

@Composable
internal fun WalletExpiryNotice(items: List<VaultSecureItem>, open: (String) -> Unit) {
    val today = rememberWalletToday()
    val due = remember(items, today) {
        val limit = today.plusDays(warningDays)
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
                            Text(stringResource(walletExpiryStatus(date, today).label) + " · " + date,
                                color = if (date < today) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { expanded = false }) { Text(stringResource(Res.string.close)) } })
}
