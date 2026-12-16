package cz.mvsoftware.mvgarage

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cz.mvsoftware.mvgarage.data.FuelEntry
import cz.mvsoftware.mvgarage.data.ServiceWithActions
import cz.mvsoftware.mvgarage.data.ExpenseWithLines
import cz.mvsoftware.mvgarage.data.IncomeEntry
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun detailDate(timestamp: Long): String =
    Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))

private fun detailMoney(cents: Long?): String =
    cents?.let { String.format(Locale.forLanguageTag("cs-CZ"), "%.2f Kč", it / 100.0) }
        ?: "Neuvedeno"

private fun detailQuantity(milli: Long, unit: String): String =
    String.format(Locale.forLanguageTag("cs-CZ"), "%.3f %s", milli / 1000.0, unit)

@Composable
private fun DetailRow(label: String, value: String) {
    if (value.isBlank()) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun DetailSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary)
            HorizontalDivider()
            content()
        }
    }
}

@Composable
private fun FuelRecordDetail(record: FuelEntry) {
    val context = LocalContext.current
    var receiptError by remember(record.id) { mutableStateOf(false) }
    val electric = record.energyType == "ELECTRICITY"
    val unit = when (record.energyType) {
        "ELECTRICITY" -> "kWh"
        "CNG", "HYDROGEN" -> "kg"
        else -> "l"
    }
    DetailSection(if (electric) "Nabíjení" else "Tankování") {
        DetailRow("Datum a čas", detailDate(record.filledAt))
        DetailRow("Tachometr", record.odometerKm.toString() + " km")
        DetailRow("Druh energie", when (record.energyType) {
            "PETROL" -> "Benzín"
            "DIESEL" -> "Nafta"
            "ELECTRICITY" -> "Elektřina"
            else -> record.energyType
        })
        DetailRow("Množství", detailQuantity(record.litersMilli, unit))
        DetailRow("Celková cena", if (record.isFree) "Zdarma" else detailMoney(record.totalPriceCents))
        if (record.litersMilli > 0 && !record.isFree) {
            val price = record.totalPriceCents * 1000.0 / record.litersMilli / 100.0
            DetailRow("Cena za jednotku",
                String.format(Locale.forLanguageTag("cs-CZ"), "%.2f Kč/%s", price, unit))
        }
        DetailRow("Druh paliva", record.fuelGrade)
        if (record.premiumFuel) DetailRow("Palivo", "Prémiové")
        DetailRow("Značka / stanice", record.fuelBrand)
        DetailRow("Místo", record.place)
        DetailRow("Způsob platby", record.paymentMethod)
        if (record.fullTank && !electric) DetailRow("Nádrž", "Plná")
        if (record.levelBefore != null) DetailRow("Úroveň před", record.levelBefore.toString() + " %")
        if (record.levelAfter != null) DetailRow("Úroveň po", record.levelAfter.toString() + " %")
        if (record.durationMinutes != null) DetailRow("Doba nabíjení", record.durationMinutes.toString() + " min")
        DetailRow("Poznámka", record.note)
    }
    if (record.receiptUri.isNotBlank()) {
        DetailSection("Účtenka") {
            val file = File(record.receiptUri)
            if (file.isFile) {
                OutlinedButton(onClick = {
                    try {
                        val uri = FileProvider.getUriForFile(
                            context, context.packageName + ".fileprovider", file)
                        val mime = if (file.extension.equals("png", ignoreCase = true)) "image/png"
                            else "image/jpeg"
                        context.startActivity(Intent(Intent.ACTION_VIEW)
                            .setDataAndType(uri, mime)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    } catch (_: Exception) {
                        receiptError = true
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text("Zobrazit účtenku") }
                if (receiptError) Text("Účtenku se nepodařilo otevřít.",
                    color = MaterialTheme.colorScheme.error)
            } else {
                Text("Soubor účtenky už není v zařízení k dispozici.",
                    color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun ServiceRecordDetail(record: ServiceWithActions) {
    DetailSection("Servis") {
        DetailRow("Datum a čas", detailDate(record.event.performedAt))
        DetailRow("Tachometr", record.event.odometerKm.toString() + " km")
        DetailRow("Místo / servis", record.event.place)
        DetailRow("Poznámka", record.event.note)
        val amounts = record.actions.mapNotNull { it.action.finalPriceCents }
        DetailRow("Celková cena", if (amounts.isNotEmpty()) detailMoney(amounts.sum()) else "Neuvedeno")
    }
    record.actions.sortedBy { it.action.position }.forEachIndexed { index, entry ->
        DetailSection((index + 1).toString() + ". " + entry.action.catalogName) {
            DetailRow("Cena úkonu", detailMoney(entry.action.finalPriceCents))
            if (entry.action.manualPrice) DetailRow("Způsob stanovení ceny", "Ručně")
            entry.parts.sortedBy { it.position }.forEach { part ->
                DetailRow("Položka / náhradní díl", part.label)
                DetailRow("Množství", part.amount)
                DetailRow("Cena položky", detailMoney(part.priceCents))
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun ExpenseRecordDetail(record: ExpenseWithLines) {
    DetailSection("Výdaj") {
        DetailRow("Datum a čas", detailDate(record.entry.occurredAt))
        record.entry.odometerKm?.let { DetailRow("Tachometr", it.toString() + " km") }
        DetailRow("Místo / poskytovatel", record.entry.place)
        DetailRow("Řidič", record.entry.driver)
        DetailRow("Poznámka", record.entry.note)
        DetailRow("Celková cena", detailMoney(record.entry.amountCents))
    }
    DetailSection("Položky výdaje") {
        if (record.lines.isEmpty()) DetailRow("Druh výdaje", record.entry.category)
        record.lines.sortedBy { it.position }.forEachIndexed { index, line ->
            DetailRow((index + 1).toString() + ". " + line.category, detailMoney(line.amountCents))
        }
    }
}

@Composable
private fun IncomeRecordDetail(record: IncomeEntry) {
    DetailSection("Příjem") {
        DetailRow("Datum a čas", detailDate(record.occurredAt))
        record.odometerKm?.let { DetailRow("Tachometr", it.toString() + " km") }
        DetailRow("Druh příjmu", record.category)
        DetailRow("Zdroj příjmu", record.source)
        DetailRow("Částka", detailMoney(record.amountCents))
        DetailRow("Poznámka", record.note)
    }
}

@Composable
fun RecordDetailScreen(
    vm: GarageViewModel,
    vehicleId: String,
    kind: String,
    recordId: String,
    onBack: () -> Unit,
    onEdit: () -> Unit
) {
    val vehicle by remember(vehicleId) { vm.observeVehicle(vehicleId) }
        .collectAsStateWithLifecycle(initialValue = null)
    val fuels by remember(vehicleId) { vm.observeFuel(vehicleId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val services by remember(vehicleId) { vm.observeServices(vehicleId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val expenses by remember(vehicleId) { vm.observeExpenses(vehicleId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val incomes by remember(vehicleId) { vm.observeIncomes(vehicleId) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    var deleteConfirm by remember(vehicleId, kind, recordId) { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf("") }
    val recordExists = when (kind) {
        "FUEL" -> fuels.any { it.id == recordId }
        "SERVICE" -> services.any { it.event.id == recordId }
        "EXPENSE" -> expenses.any { it.entry.id == recordId }
        "INCOME" -> incomes.any { it.id == recordId }
        else -> false
    }
    val canChange = recordExists && vehicle?.canInteract == true &&
        cz.mvsoftware.mvgarage.data.supportsLocalRecordMutation(vehicle?.serverId, kind)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton(onClick = onBack) { Text("← Zpět na záznamy") }
        Text("Detail záznamu", style = MaterialTheme.typography.headlineSmall)
        if (vehicle?.canInteract != true) {
            Text("Záznam tohoto vozidla není dostupný.")
        } else {
            when (kind) {
                "FUEL" -> {
                    val record = fuels.firstOrNull { it.id == recordId }
                    if (record != null) FuelRecordDetail(record) else Text("Záznam nebyl nalezen.")
                }
                "SERVICE" -> {
                    val record = services.firstOrNull { it.event.id == recordId }
                    if (record != null) ServiceRecordDetail(record) else Text("Záznam nebyl nalezen.")
                }
                "EXPENSE" -> {
                    val record = expenses.firstOrNull { it.entry.id == recordId }
                    if (record != null) ExpenseRecordDetail(record) else Text("Záznam nebyl nalezen.")
                }
                "INCOME" -> {
                    val record = incomes.firstOrNull { it.id == recordId }
                    if (record != null) IncomeRecordDetail(record) else Text("Záznam nebyl nalezen.")
                }
                else -> Text("Neznámý typ záznamu.")
            }
        }
        if (recordExists && vehicle?.canInteract == true) {
            if (canChange) {
                Button(onClick = onEdit, modifier = Modifier.fillMaxWidth()) {
                    Text("Upravit záznam")
                }
                OutlinedButton(onClick = { deleteConfirm = true },
                    modifier = Modifier.fillMaxWidth()) {
                    Text("Odstranit záznam", color = MaterialTheme.colorScheme.error)
                }
            } else {
                Text("Serverově synchronizované tankování a servis zatím nelze upravovat ani mazat.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        if (deleteError.isNotBlank()) {
            Text(deleteError, color = MaterialTheme.colorScheme.error)
        }
    }
    if (deleteConfirm) {
        AlertDialog(
            onDismissRequest = { if (!deleting) deleteConfirm = false },
            title = { Text("Odstranit záznam?") },
            text = { Text("Záznam a všechny jeho položky budou nevratně smazány.") },
            confirmButton = {
                TextButton(enabled = !deleting, onClick = {
                    deleting = true
                    val receipt = if (kind == "FUEL") {
                        fuels.firstOrNull { it.id == recordId }?.receiptUri.orEmpty()
                    } else ""
                    vm.deleteRecord(vehicleId, kind, recordId) { result ->
                        deleting = false
                        deleteConfirm = false
                        if (result == cz.mvsoftware.mvgarage.data.RecordSaveResult.Saved) {
                            if (receipt.isNotBlank()) File(receipt).delete()
                            onBack()
                        } else {
                            deleteError = recordSaveMessage(result, null, "Záznam se nepodařilo odstranit.")
                        }
                    }
                }) { Text("Nevratně odstranit", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(enabled = !deleting, onClick = { deleteConfirm = false }) {
                    Text("Zrušit")
                }
            }
        )
    }

}
