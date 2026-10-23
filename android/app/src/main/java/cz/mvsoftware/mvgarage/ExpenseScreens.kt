package cz.mvsoftware.mvgarage

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private val expenseKinds = listOf("STK","Emise","Pojištění","Dálniční známka",
    "Parkování","Mýtné","Pokuta","Mytí vozidla","Příslušenství","Ostatní výdaj")

private class DraftExpense(kind: String = expenseKinds.first()) {
    var category by mutableStateOf(kind)
    var amount by mutableStateOf("")
    var expanded by mutableStateOf(false)
}

@Composable
fun ExpenseEntryPage(vm: GarageViewModel, vehicleId: String, onBack: () -> Unit) {
    val vehicle by vm.observeVehicle(vehicleId).collectAsStateWithLifecycle(initialValue = null)
    var date by remember { mutableStateOf(LocalDate.now().toString()) }
    var time by remember { mutableStateOf(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))) }
    var km by remember { mutableStateOf("") }
    var place by remember { mutableStateOf("") }
    var driver by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val lines = remember { mutableStateListOf(DraftExpense()) }
    val parsed = lines.map { item ->
        runCatching {
            item.amount.trim().replace(" ", "").replace(',', '.')
                .toBigDecimal().multiply(BigDecimal(100)).longValueExact()
        }.getOrNull()
    }
    val total = runCatching {
        parsed.filterNotNull().fold(0L) { sum, amount -> Math.addExact(sum, amount) }
    }.getOrNull()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Nový výdaj", style = MaterialTheme.typography.headlineSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(date, { date = it }, label = { Text("Datum") },
                singleLine = true, modifier = Modifier.weight(1.4f))
            OutlinedTextField(time, { time = it }, label = { Text("Čas") },
                singleLine = true, modifier = Modifier.weight(1f))
        }
        OutlinedTextField(km, { km = it }, label = { Text("Tachometr (km) – nepovinné") },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth())
        OutlinedTextField(place, { place = it }, label = { Text("Místo / poskytovatel") },
            modifier = Modifier.fillMaxWidth())
        OutlinedTextField(driver, { driver = it }, label = { Text("Řidič (nepovinné)") },
            modifier = Modifier.fillMaxWidth())
        OutlinedTextField(note, { note = it }, label = { Text("Poznámka") },
            modifier = Modifier.fillMaxWidth())
        Text("Druhy výdajů", style = MaterialTheme.typography.titleMedium)
        lines.forEachIndexed { index, item ->
            Card(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(Modifier.weight(1.5f)) {
                        OutlinedButton(
                            onClick = { item.expanded = true },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Text(item.category, maxLines = 1,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        DropdownMenu(expanded = item.expanded,
                            onDismissRequest = { item.expanded = false }) {
                            expenseKinds.forEach { kind ->
                                DropdownMenuItem(text = { Text(kind) },
                                    onClick = { item.category = kind; item.expanded = false })
                            }
                        }
                    }
                    OutlinedTextField(item.amount, { item.amount = it },
                        placeholder = { Text("Kč") }, singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(0.8f))
                    IconButton(enabled = lines.size > 1,
                        onClick = { lines.remove(item) }, modifier = Modifier.size(30.dp)) {
                        Text("−", color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
        }
        TextButton(onClick = { lines.add(DraftExpense()) }) {
            Text("+ Přidat další druh výdaje")
        }
        Text("Celkem: " +
            (total?.let { BigDecimal(it).divide(BigDecimal(100)).toPlainString() + " Kč" }
                ?: "Neplatná částka"), style = MaterialTheme.typography.titleLarge)
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        Button(enabled = vehicle?.canInteract == true && !saving, onClick = {
            val d = runCatching { LocalDate.parse(date) }.getOrNull()
            val t = runCatching { LocalTime.parse(time) }.getOrNull()
            val odo = km.toLongOrNull()
            if (d == null || t == null || parsed.any { it == null || it < 0 } ||
                total == null || km.isNotBlank() && (odo == null || odo < 0)) {
                error = "Zkontroluj datum, čas, tachometr a částky všech výdajů."
            } else {
                saving = true
                error = ""
                vm.addExpense(vehicleId, d, t, odo,
                    lines.mapIndexed { index, item -> item.category to requireNotNull(parsed[index]) },
                    place, driver, note) { ok ->
                    saving = false
                    if (ok) onBack() else error = "Výdaj se nepodařilo uložit."
                }
            }
        }, modifier = Modifier.fillMaxWidth()) { Text(if (saving) "Ukládám…" else "Uložit výdaje") }
        TextButton(onClick = onBack) { Text("Zpět") }
    }
}
